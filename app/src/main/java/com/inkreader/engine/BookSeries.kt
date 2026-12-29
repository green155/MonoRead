package com.inkreader.engine

import java.io.InputStream
import java.util.zip.ZipInputStream

/**
 * The series a book belongs to and its number in it, from the book's own metadata:
 * FB2 `<sequence name=".." number="..">`, EPUB 2 `calibre:series` / `calibre:series_index`,
 * EPUB 3 `belongs-to-collection` with `group-position`.
 */
data class BookSeries(val name: String, val number: Float) {
    companion object {
        private val FB2_SEQ = Regex("<sequence\\b([^>]*)>")
        private val ATTR = Regex("""(\w+)\s*=\s*["']([^"']*)["']""")
        private val CALIBRE_NAME = Regex("""<meta\b[^>]*name=["']calibre:series["'][^>]*>""")
        private val CALIBRE_INDEX = Regex("""<meta\b[^>]*name=["']calibre:series_index["'][^>]*>""")
        private val CONTENT = Regex("""content=["']([^"']*)["']""")
        private val COLLECTION = Regex("""<meta\b([^>]*)property=["']belongs-to-collection["']([^>]*)>([^<]+)</meta>""")
        private val ID = Regex("""id=["']([^"']+)["']""")

        /** From an FB2 file's text (the title info sits in its first part). */
        fun fromFb2(text: String): BookSeries? {
            val head = text.substringBefore("</title-info>", text.take(100_000))
            val attrs = FB2_SEQ.find(head)?.groupValues?.get(1) ?: return null
            val map = ATTR.findAll(attrs).associate { it.groupValues[1].lowercase() to it.groupValues[2] }
            val name = map["name"]?.let(::unescape)?.trim().orEmpty()
            if (name.isEmpty()) return null
            return BookSeries(name, map["number"]?.trim()?.toFloatOrNull() ?: 0f)
        }

        /** From an EPUB's OPF package document. */
        fun fromOpf(opf: String): BookSeries? {
            CALIBRE_NAME.find(opf)?.let { m ->
                val name = CONTENT.find(m.value)?.groupValues?.get(1)?.let(::unescape)?.trim().orEmpty()
                if (name.isNotEmpty()) {
                    val n = CALIBRE_INDEX.find(opf)?.let { CONTENT.find(it.value)?.groupValues?.get(1) }?.trim()?.toFloatOrNull() ?: 0f
                    return BookSeries(name, n)
                }
            }
            val c = COLLECTION.find(opf) ?: return null
            val name = unescape(c.groupValues[3]).trim()
            if (name.isEmpty()) return null
            val id = ID.find(c.groupValues[1] + c.groupValues[2])?.groupValues?.get(1)
            val pos = id?.let {
                Regex("""<meta\b[^>]*refines=["']#${Regex.escape(it)}["'][^>]*property=["']group-position["'][^>]*>([^<]+)</meta>""")
                    .find(opf)?.groupValues?.get(1)?.trim()?.toFloatOrNull()
            } ?: 0f
            return BookSeries(name, pos)
        }

        /** Reads a book stream of the given format; null if it has no series or can't be read. */
        fun read(format: BookFormat, input: InputStream): BookSeries? = runCatching {
            when (format) {
                BookFormat.FB2 -> fromFb2(decode(head(input)))
                BookFormat.FB2_ZIP -> ZipInputStream(input, Charsets.ISO_8859_1).use { z ->
                    generateSequence { z.nextEntry }.firstOrNull { it.name.lowercase().endsWith(".fb2") }
                        ?.let { fromFb2(decode(head(z))) }
                }
                BookFormat.EPUB -> ZipInputStream(input, Charsets.ISO_8859_1).use { z ->
                    generateSequence { z.nextEntry }.firstOrNull { it.name.lowercase().endsWith(".opf") }
                        ?.let { fromOpf(String(head(z, 1_000_000), Charsets.UTF_8)) }
                }
                else -> null
            }
        }.getOrNull()

        /** Up to [max] bytes (InputStream.readNBytes needs Android 13). */
        private fun head(input: InputStream, max: Int = 300_000): ByteArray {
            val buf = ByteArray(max)
            var n = 0
            while (n < max) { val r = input.read(buf, n, max - n); if (r < 0) break; n += r }
            return buf.copyOf(n)
        }

        /** FB2 is UTF-8 or a single-byte encoding named in its XML declaration (often windows-1251). */
        private fun decode(bytes: ByteArray): String {
            val head = String(bytes, 0, minOf(200, bytes.size), Charsets.ISO_8859_1)
            val enc = Regex("""encoding=["']([\w-]+)["']""").find(head)?.groupValues?.get(1)
            val cs = enc?.let { runCatching { charset(it) }.getOrNull() } ?: Charsets.UTF_8
            return String(bytes, cs)
        }

        private fun unescape(s: String) = s.replace("&quot;", "\"").replace("&apos;", "'").replace("&lt;", "<")
            .replace("&gt;", ">").replace("&amp;", "&")

        /** "Ведьмак, №3" for the library. */
        fun label(name: String, number: Float): String = when {
            number <= 0f -> name
            number == number.toInt().toFloat() -> "$name, №${number.toInt()}"
            else -> "$name, №${"%.1f".format(java.util.Locale.US, number)}"
        }
    }
}
