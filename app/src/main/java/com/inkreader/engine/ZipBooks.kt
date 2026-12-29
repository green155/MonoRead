package com.inkreader.engine

import android.content.Context
import android.net.Uri
import org.apache.commons.compress.archivers.zip.ZipArchiveEntry
import org.apache.commons.compress.archivers.zip.ZipFile
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

/**
 * Books packed in a plain .zip. Each has an address of its own, the archive's URI with the
 * entry's name in the fragment (`file:///…/books.zip#zip=dir/a.epub`), so the library keeps
 * a place, notes and cover per book. The archive stays as it is; a book is unpacked into the
 * cache only while it is read.
 */
object ZipBooks {
    private const val MARK = "zip="

    /** [books]: address and file name of each. [pictures]: no books, but images (a comic or photos). */
    class Contents(val books: List<Pair<String, String>>, val pictures: Boolean)

    fun isEntry(uri: Uri): Boolean = uri.fragment?.startsWith(MARK) == true
    fun isEntry(uri: String): Boolean = "#$MARK" in uri
    fun archiveOf(uri: Uri): Uri = uri.buildUpon().fragment(null).build()
    fun entryName(uri: Uri): String = uri.fragment.orEmpty().removePrefix(MARK)
    fun entryUri(archive: Uri, entry: String): Uri = archive.buildUpon().fragment(MARK + entry).build()

    fun isZip(name: String): Boolean = BookFormat.fromName(name) == BookFormat.ZIP

    /** Reads the archive's table of contents only. Throws if it is damaged or can't be read. */
    fun contents(context: Context, archive: Uri): Contents = withZip(context, archive) { zip ->
        val names = zip.files().map { nameOf(it) }
        Contents(
            pickBooks(names).map { entryUri(archive, it).toString() to it.substringAfterLast('/') },
            names.any { ImageArchiveDocument.isImage(it) },
        )
    }

    /**
     * The books among an archive's file [names]. Text and web files count only when there is
     * nothing better (next to a book they are a readme) and no pictures. An archive that is itself
     * a document (EPUB, DOCX, ODT named .zip) has none.
     */
    fun pickBooks(names: List<String>): List<String> {
        val lower = names.map { it.lowercase() }
        if ("meta-inf/container.xml" in lower || "[content_types].xml" in lower || ("mimetype" in lower && "content.xml" in lower)) return emptyList()
        val visible = names.filter { n -> n.split('/').none { it.startsWith(".") || it == "__MACOSX" } }
        val books = visible.filter { BookFormat.fromName(it)?.let { f -> f !in NOT_BOOKS && f !in PLAIN } == true }
        val found = books.ifEmpty {
            if (visible.any { ImageArchiveDocument.isImage(it) }) emptyList()
            else visible.filter { BookFormat.fromName(it) in PLAIN }
        }
        return found.sortedWith(ImageArchiveDocument.naturalOrder)
    }

    private val NOT_BOOKS = setOf(BookFormat.IMAGE, BookFormat.ZIP, BookFormat.SVG)
    private val PLAIN = setOf(BookFormat.TXT, BookFormat.MARKDOWN, BookFormat.HTML)

    /** Unpacks the book at [uri] into [out]. */
    fun extract(context: Context, uri: Uri, out: File) = withZip(context, archiveOf(uri)) { zip ->
        val entry = find(zip, uri)
        if (entry.generalPurposeBit.usesEncryption()) error("Архив защищён паролем: распакуйте его и откройте книгу отдельно")
        if (!zip.canReadEntryData(entry)) error("Этот способ сжатия ZIP не поддерживается")
        val input: InputStream = zip.getInputStream(entry)
        input.use { i -> out.outputStream().use { i.copyTo(it) } }
    }

    fun size(context: Context, uri: Uri): Long = withZip(context, archiveOf(uri)) { find(it, uri).size }

    private fun find(zip: ZipFile, uri: Uri): ZipArchiveEntry = entryName(uri).let { name ->
        zip.files().firstOrNull { nameOf(it) == name } ?: error("В архиве больше нет файла «${name.substringAfterLast('/')}»")
    }

    private fun ZipFile.files() = entries.asSequence().filter { !it.isDirectory }.toList()

    private fun nameOf(e: ZipArchiveEntry): String {
        val raw = e.rawName
        val known = raw == null || e.generalPurposeBit.usesUTF8ForNames() ||
            e.nameSource == ZipArchiveEntry.NameSource.UNICODE_EXTRA_FIELD
        return (if (known) e.name else decodeName(raw!!)).replace('\\', '/')
    }

    /** Names without a UTF-8 mark: often UTF-8 all the same, else the DOS code page of Russian Windows. */
    fun decodeName(raw: ByteArray): String = runCatching {
        Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(raw)).toString()
    }.getOrElse { String(raw, runCatching { Charset.forName("IBM866") }.getOrDefault(Charsets.ISO_8859_1)) }

    /** Reads in place; an archive that can't be read at random (a cloud app's pipe) through a copy. */
    private fun <T> withZip(context: Context, archive: Uri, block: (ZipFile) -> T): T {
        val pfd = context.contentResolver.openFileDescriptor(archive, "r") ?: error("Не удалось открыть архив")
        pfd.use {
            FileInputStream(it.fileDescriptor).use { input ->
                val ch = input.channel
                if (it.statSize > 0 && runCatching { ch.position(0) }.isSuccess)
                    return ZipFile.builder().setSeekableByteChannel(ch).get().use(block)
            }
        }
        val copy = DocumentOpener.cacheCopy(context, archive, "archive.zip")
        return ZipFile.builder().setFile(copy).get().use(block)
    }
}
