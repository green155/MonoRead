package com.inkreader.engine

import java.io.File
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/**
 * MuPDF hyphenates by the `lang` attribute of the HTML it lays out, but books usually state
 * their language only in metadata (FB2 `<lang>`, EPUB `<dc:language>`). These copy that
 * language onto the text so hyphenation works. Bytes are handled as ISO-8859-1 so any
 * encoding passes through unchanged (only ASCII is inserted).
 */
object BookLanguage {
    private val FB2_LANG = Regex("<lang>\\s*([A-Za-z]{2,3})")
    private val OPF_LANG = Regex("<dc:language[^>]*>\\s*([A-Za-z]{2,3})")
    private val FB2_BODY = Regex("<body(?![^>]*\\blang=)(?=[\\s>/])")
    private val HTML_TAG = Regex("<html(?![^>]*\\blang=)(?=[\\s>])")

    /** An FB2 file with its language on every `<body>`; unchanged when it has none. */
    fun fb2(bytes: ByteArray): ByteArray {
        val text = String(bytes, Charsets.ISO_8859_1)
        val lang = FB2_LANG.find(text.take(200_000))?.groupValues?.get(1)?.lowercase() ?: return bytes
        if (!FB2_BODY.containsMatchIn(text)) return bytes
        return text.replace(FB2_BODY, "<body xml:lang=\"$lang\" lang=\"$lang\"").toByteArray(Charsets.ISO_8859_1)
    }

    /** The language an EPUB declares, or null. */
    fun epubLanguage(zip: ZipFile): String? {
        val opf = zip.entries().asSequence().firstOrNull { it.name.lowercase().endsWith(".opf") } ?: return null
        val text = zip.getInputStream(opf).use { String(it.readBytes(), Charsets.ISO_8859_1) }
        return OPF_LANG.find(text)?.groupValues?.get(1)?.lowercase()
    }

    /**
     * Writes [out]: [epub] with its language on the `<html>` of every chapter. Returns false
     * (and writes nothing) when the book states no language or every chapter already has one.
     */
    fun epub(epub: File, out: File): Boolean = ZipFile(epub).use { zip ->
        val lang = epubLanguage(zip) ?: return false
        val entries = zip.entries().toList()
        fun isHtml(e: ZipEntry) = e.name.lowercase().let { it.endsWith(".xhtml") || it.endsWith(".html") || it.endsWith(".htm") }
        val needs = entries.any { e -> isHtml(e) && zip.getInputStream(e).use { HTML_TAG.containsMatchIn(String(it.readBytes(), Charsets.ISO_8859_1)) } }
        if (!needs) return false
        val tmp = File(out.parentFile, out.name + ".tmp")
        ZipOutputStream(tmp.outputStream().buffered()).use { zo ->
            // "mimetype" first and stored, as EPUB requires.
            for (e in entries.sortedBy { if (it.name == "mimetype") 0 else 1 }) {
                if (e.isDirectory) continue
                var data = zip.getInputStream(e).use { it.readBytes() }
                if (isHtml(e)) data = String(data, Charsets.ISO_8859_1)
                    .replaceFirst(HTML_TAG, "<html lang=\"$lang\" xml:lang=\"$lang\"").toByteArray(Charsets.ISO_8859_1)
                val n = ZipEntry(e.name)
                if (e.name == "mimetype") {
                    n.method = ZipEntry.STORED; n.size = data.size.toLong(); n.compressedSize = data.size.toLong()
                    n.crc = CRC32().apply { update(data) }.value
                }
                zo.putNextEntry(n); zo.write(data); zo.closeEntry()
            }
        }
        tmp.renameTo(out)
    }
}
