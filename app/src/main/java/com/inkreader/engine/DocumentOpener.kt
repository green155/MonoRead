package com.inkreader.engine

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.inkreader.engine.convert.OdtToHtml
import com.inkreader.engine.convert.RtfToHtml
import java.io.File
import java.security.MessageDigest
import java.util.zip.ZipFile

/** Picks the right engine for a file: MuPDF directly, via a converter, or the image-archive reader. */
object DocumentOpener {

    fun displayName(context: Context, uri: Uri): String =
        if (ZipBooks.isEntry(uri)) ZipBooks.entryName(uri).substringAfterLast('/')
        else runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
        }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/') ?: "book"

    /** The book's bytes, wherever it lies (a book inside a ZIP is unpacked first). */
    fun input(context: Context, uri: Uri): java.io.InputStream? = context.contentResolver.openInputStream(plain(context, uri))

    /** [uri] itself, or the unpacked copy of a book inside a ZIP. */
    fun plain(context: Context, uri: Uri): Uri =
        if (ZipBooks.isEntry(uri)) Uri.fromFile(cacheCopy(context, uri, displayName(context, uri))) else uri

    fun open(context: Context, uri: Uri): Document = open(context, plain(context, uri), displayName(context, uri))

    private fun open(context: Context, uri: Uri, name: String): Document {
        val head = context.contentResolver.openInputStream(uri)?.use { s ->
            val b = ByteArray(512); val n = s.read(b); if (n > 0) b.copyOf(n) else ByteArray(0)
        } ?: error("Не удалось прочитать файл")
        val byMagic = BookFormat.fromMagic(head)
        var format = BookFormat.fromName(name) ?: byMagic
            ?: throw UnsupportedFormatException(name.substringAfterLast('.', "?"))
        // Trust the content over the extension for archives and mislabelled files.
        if (byMagic != null && byMagic != BookFormat.ZIP && byMagic != format &&
            format !in setOf(BookFormat.MOBI, BookFormat.CBR, BookFormat.CB7)) format = byMagic
        if (format == BookFormat.ZIP || (byMagic == BookFormat.ZIP && format == BookFormat.CBR)) {
            format = refineZip(context, uri, name)
            // Books in the archive, and it was opened as a whole: the first one.
            if (format == BookFormat.ZIP) runCatching { ZipBooks.contents(context, uri).books.firstOrNull() }.getOrNull()
                ?.let { return open(context, Uri.parse(it.first)) }
        }
        val base = name.substringBeforeLast('.')

        return when (format) {
            // The book's language copied onto its text, so MuPDF can hyphenate (see BookLanguage).
            BookFormat.FB2 -> MuPdfDocument.open(BookLanguage.fb2(readAll(context, uri)), magicFor(format, name), format)
            BookFormat.EPUB -> withLanguage(context, uri, name)?.let { MuPdfDocument.open(it.absolutePath, format) }
                ?: openMuPdf(context, uri, magicFor(format, name), format)

            BookFormat.PDF, BookFormat.XPS, BookFormat.CBZ,
            BookFormat.TXT, BookFormat.HTML, BookFormat.MARKDOWN, BookFormat.SVG,
            BookFormat.DOCX, BookFormat.XLSX, BookFormat.PPTX -> openMuPdf(context, uri, magicFor(format, name), format)

            // MuPDF's MOBI handler also reads AZW/AZW3/PRC (same PalmDB container) when told it is a .mobi
            BookFormat.MOBI -> openMuPdf(context, uri, "book.mobi", format)

            BookFormat.IMAGE -> {
                val ext = name.substringAfterLast('.', "").lowercase()
                if (ext in setOf("webp", "gif", "bmp", "heic", "heif", "avif"))
                    ImageArchiveDocument(SingleImageSource(readAll(context, uri), name), format, base)
                else openMuPdf(context, uri, name, format)
            }

            BookFormat.FB2_ZIP -> {
                val file = cacheCopy(context, uri, name)
                val bytes = ZipFile(file, ANY_NAMES).use { z ->
                    val e = z.entries().toList().firstOrNull { it.name.lowercase().endsWith(".fb2") }
                        ?: error("В архиве нет файла .fb2")
                    z.getInputStream(e).use { it.readBytes() }
                }
                MuPdfDocument.open(BookLanguage.fb2(bytes), "book.fb2", format)
            }

            BookFormat.ODT -> {
                val file = cacheCopy(context, uri, name)
                val html = ZipFile(file).use { z ->
                    val e = z.getEntry("content.xml") ?: error("Повреждённый ODT: нет content.xml")
                    val image = { href: String -> z.getEntry(href)?.let { pic -> z.getInputStream(pic).use { it.readBytes() } } }
                    z.getInputStream(e).use { OdtToHtml.convert(it, base, image) }
                }
                MuPdfDocument.open(html.toByteArray(), "book.html", format)
            }

            BookFormat.RTF -> MuPdfDocument.open(RtfToHtml.convert(readAll(context, uri), base).toByteArray(), "book.html", format)

            BookFormat.CBR -> ImageArchiveDocument(RarImageSource(cacheCopy(context, uri, name)), format, base)
            BookFormat.CB7 -> ImageArchiveDocument(SevenZImageSource(cacheCopy(context, uri, name)), format, base)
            BookFormat.ZIP -> ImageArchiveDocument(ZipImageSource(cacheCopy(context, uri, name)), BookFormat.CBZ, base)

            // DjVuLibre needs a path; a cache copy also covers content:// URIs from any app.
            BookFormat.DJVU -> DjvuDocument.open(cacheCopy(context, uri, name).absolutePath, base)
        }
    }

    /**
     * An EPUB whose chapters don't say their language: a copy that does, kept in the cache
     * next to the book copies. Null when the book needs none (or it could not be made).
     */
    private fun withLanguage(context: Context, uri: Uri, name: String): File? = runCatching {
        val src = cacheCopy(context, uri, name)
        // Named by the copy's size: a changed book makes a new one.
        val tag = "${src.nameWithoutExtension}.${src.length()}"
        val out = File(src.parentFile, "$tag.lang.epub")
        val none = File(src.parentFile, "$tag.nolang")
        when {
            out.exists() -> out
            none.exists() -> null
            BookLanguage.epub(src, out) -> out
            else -> { none.writeText(""); null }
        }?.also { it.setLastModified(System.currentTimeMillis()) }
    }.getOrNull()

    private fun magicFor(format: BookFormat, name: String): String =
        if (BookFormat.fromName(name) == format) name else "book.${format.extensions.first()}"

    private fun openMuPdf(context: Context, uri: Uri, magic: String, format: BookFormat): Document {
        val pfd = context.contentResolver.openFileDescriptor(uri, "r") ?: error("Не удалось открыть файл")
        val stream = SeekableFd(pfd)
        return try {
            MuPdfDocument.open(stream, magic, format, onClose = stream::close)
        } catch (t: Throwable) {
            stream.close(); throw t
        }
    }

    /** A plain .zip may hold an FB2 book, an EPUB without extension, or comic images. */
    private fun refineZip(context: Context, uri: Uri, name: String): BookFormat {
        val names = ZipFile(cacheCopy(context, uri, name), ANY_NAMES).use { z -> z.entries().toList().map { it.name.lowercase() } }
        return when {
            names.any { it.endsWith(".fb2") } -> BookFormat.FB2_ZIP
            "mimetype" in names && names.any { it.endsWith("content.opf") || it.endsWith(".opf") } -> BookFormat.EPUB
            "content.xml" in names && "mimetype" in names -> BookFormat.ODT
            "word/document.xml" in names -> BookFormat.DOCX
            else -> BookFormat.ZIP
        }
    }

    /** Accepts file names in any encoding (UTF-8 ones are marked as such); only extensions matter here. */
    private val ANY_NAMES = Charsets.ISO_8859_1

    private fun readAll(context: Context, uri: Uri): ByteArray =
        context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: error("Не удалось прочитать файл")

    /**
     * Libraries that need a real file (ZIP/RAR/7z random access) get a copy in the cache.
     * Keyed by URI so reopening a book reuses it; old copies are trimmed.
     */
    fun cacheCopy(context: Context, uri: Uri, name: String): File {
        val dir = File(context.cacheDir, "books").apply { mkdirs() }
        val key = MessageDigest.getInstance("SHA-1").digest(uri.toString().toByteArray()).joinToString("") { "%02x".format(it) }
        val ext = name.substringAfterLast('.', "bin").take(8)
        val file = File(dir, "$key.$ext")
        // Already a copy (a book unpacked from a ZIP).
        if (uri.scheme == "file" && uri.path?.startsWith(dir.path + "/") == true) return File(uri.path!!)
        val zipped = ZipBooks.isEntry(uri)
        val size = runCatching {
            if (zipped) return@runCatching ZipBooks.size(context, uri)
            context.contentResolver.openFileDescriptor(uri, "r")?.use { it.statSize }
        }.getOrNull() ?: -1L
        if (!file.exists() || (size > 0 && file.length() != size)) {
            val tmp = File(dir, "$key.tmp")
            if (zipped) ZipBooks.extract(context, uri, tmp)
            else context.contentResolver.openInputStream(uri)?.use { input -> tmp.outputStream().use { input.copyTo(it) } }
                ?: error("Не удалось прочитать файл")
            tmp.renameTo(file)
        }
        file.setLastModified(System.currentTimeMillis())
        trimCache(dir, keep = file)
        return file
    }

    private fun trimCache(dir: File, keep: File, maxBytes: Long = 500L * 1024 * 1024) {
        val files = dir.listFiles()?.sortedByDescending { it.lastModified() } ?: return
        var total = 0L
        for (f in files) {
            total += f.length()
            if (total > maxBytes && f != keep) f.delete()
        }
    }
}

class UnsupportedFormatException(val ext: String, message: String = "Формат .$ext не поддерживается") : Exception(message)
