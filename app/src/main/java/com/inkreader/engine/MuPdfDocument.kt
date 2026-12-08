package com.inkreader.engine

import android.graphics.Bitmap
import com.artifex.mupdf.fitz.Matrix
import com.artifex.mupdf.fitz.Outline
import com.artifex.mupdf.fitz.Page
import com.artifex.mupdf.fitz.Point
import com.artifex.mupdf.fitz.Link
import com.artifex.mupdf.fitz.Quad
import com.artifex.mupdf.fitz.Rect
import com.artifex.mupdf.fitz.StructuredText
import com.artifex.mupdf.fitz.SeekableInputStream
import com.artifex.mupdf.fitz.android.AndroidDrawDevice
import com.artifex.mupdf.fitz.Document as FitzDocument

/** MuPDF-backed document. All calls are serialized: MuPDF documents are not thread-safe. */
class MuPdfDocument private constructor(
    private val doc: FitzDocument,
    override val format: BookFormat,
    private val onClose: () -> Unit,
) : Document {

    override val title: String? =
        runCatching { doc.getMetaData(FitzDocument.META_INFO_TITLE) }.getOrNull()?.takeIf { it.isNotBlank() }

    override val author: String? =
        runCatching { doc.getMetaData(FitzDocument.META_INFO_AUTHOR) }.getOrNull()?.takeIf { it.isNotBlank() }

    override val isReflowable: Boolean = doc.isReflowable

    @Volatile private var count = doc.countPages()
    override val pageCount: Int get() = count

    private var laidOut: Triple<Float, Float, Float>? = null

    @Synchronized
    override fun layout(widthPt: Float, heightPt: Float, emPt: Float) {
        if (!isReflowable || closed) return
        val key = Triple(widthPt, heightPt, emPt)
        if (key == laidOut) return
        doc.layout(widthPt, heightPt, emPt)
        laidOut = key
        count = doc.countPages()
    }

    @Synchronized
    override fun render(index: Int, width: Int, height: Int): Bitmap {
        check(!closed) { "document closed" }
        val page = doc.loadPage(index.coerceIn(0, count - 1))
        try {
            return AndroidDrawDevice.drawPageFit(page, width, height)
        } finally {
            page.destroy()
        }
    }

    override val hasText: Boolean = format !in setOf(BookFormat.CBZ, BookFormat.IMAGE)

    private inline fun <T> withPage(index: Int, block: (Page) -> T): T {
        check(!closed) { "document closed" }
        val page = doc.loadPage(index.coerceIn(0, count - 1))
        try { return block(page) } finally { page.destroy() }
    }

    private fun Quad.box(m: Matrix): TextRect {
        val r = transformed(m).toRect()
        return TextRect(r.x0, r.y0, r.x1, r.y1)
    }

    @Synchronized
    override fun pageText(index: Int): String = withPage(index) { page ->
        val st = page.toStructuredText()
        try { st.asText() } finally { st.destroy() }
    }

    @Synchronized
    override fun find(index: Int, width: Int, height: Int, needle: String): List<List<TextRect>> {
        if (needle.isBlank()) return emptyList()
        return withPage(index) { page ->
            val m = AndroidDrawDevice.fitPage(page, width, height)
            page.search(needle)?.map { hit -> hit.map { it.box(m) } } ?: emptyList()
        }
    }

    @Synchronized
    override fun select(index: Int, width: Int, height: Int, x0: Float, y0: Float, x1: Float, y1: Float): TextSelection? =
        withPage(index) { page ->
            val m = AndroidDrawDevice.fitPage(page, width, height)
            val inv = Matrix.Inverted(m)
            val a = Point(x0, y0).transform(inv)
            val b = Point(x1, y1).transform(inv)
            val st: StructuredText = page.toStructuredText()
            try {
                // snapSelection moves a and b in place to the word edges (mid-line height).
                // Its returned quad's corners sit on line edges and would leak into the line above.
                st.snapSelection(a, b, StructuredText.SELECT_WORDS) ?: return@withPage null
                val quads = st.highlight(a, b) ?: return@withPage null
                val text = st.copy(a, b)?.trim().orEmpty()
                if (text.isEmpty() || quads.isEmpty()) null
                else TextSelection(text.replace(Regex("\\s+"), " "), quads.map { it.box(m) })
            } finally { st.destroy() }
        }

    @Synchronized
    override fun links(index: Int, width: Int, height: Int): List<PageLink> = withPage(index) { page ->
        val m = AndroidDrawDevice.fitPage(page, width, height)
        val links = runCatching { page.links }.getOrNull() ?: return@withPage emptyList()
        if (links.isEmpty()) return@withPage emptyList()
        val st = page.toStructuredText()
        try {
            links.mapNotNull { l ->
                val uri = l.uri ?: return@mapNotNull null
                val b = l.bounds
                val midY = (b.y0 + b.y1) / 2
                val label = runCatching { st.copy(Point(b.x0 + 0.5f, midY), Point(b.x1 - 0.5f, midY)) }.getOrNull().orEmpty().trim()
                val r = Rect(b).transform(m)
                PageLink(TextRect(r.x0, r.y0, r.x1, r.y1), uri, Link.isExternal(uri), label)
            }
        } finally { st.destroy() }
    }

    @Synchronized
    override fun resolveLink(uri: String, label: String): LinkTarget? {
        val dest = runCatching { doc.resolveLinkDestination(uri) }.getOrNull() ?: return null
        val target = runCatching { doc.pageNumberFromLocation(dest) }.getOrDefault(-1)
        if (target !in 0 until count) return null
        val y = if (dest.hasY() && !dest.y.isNaN()) dest.y else 0f
        return LinkTarget(target, runCatching { footnoteText(target, y, label) }.getOrDefault(""))
    }

    /**
     * Text of the note that starts near [y] on page [index]: its paragraphs without the note's
     * own label ("1", "[1]"), up to the next note. MuPDF's target position for FB2 notes is off
     * by the page margin, so the note is found by its number (from the link's [label]) among the
     * paragraphs around [y]; without a number, paragraphs below [y] are taken.
     */
    private fun footnoteText(index: Int, y: Float, label: String): String {
        val number = label.filter(Char::isDigit)
        val blocks = mutableListOf<String>()
        var p = index
        var fromY = if (number.isNotEmpty()) y - 60f else y + 0.5f
        while (p < count && p <= index + 1) {
            withPage(p) { page ->
                val st = page.toStructuredText()
                try {
                    st.blocks.orEmpty()
                        .filter { !it.lines.isNullOrEmpty() && it.bbox.y1 > fromY }
                        .sortedBy { it.bbox.y0 }
                        .forEach { b ->
                            val text = b.lines.joinToString(" ") { line ->
                                buildString { line.chars.orEmpty().forEach { appendCodePoint(it.c) } }.trim()
                            }.replace(WS, " ").trim()
                            if (text.isNotEmpty()) blocks += text
                        }
                } finally { st.destroy() }
            }
            // Also the next page: the note may start at the bottom of this one and go on there.
            p++; fromY = -1f
        }
        var list: List<String> = blocks
        if (number.isNotEmpty()) {
            val at = blocks.indexOfFirst { b ->
                (NOTE_LABEL.matches(b) && b.filter(Char::isDigit) == number) ||
                    NOTE_START.find(b)?.value?.filter(Char::isDigit) == number
            }
            if (at >= 0) list = blocks.drop(at)
        }
        if (list.firstOrNull()?.let { NOTE_LABEL.matches(it) } == true) list = list.drop(1)
        val out = StringBuilder()
        for ((i, b) in list.withIndex()) {
            if (i > 0 && (NOTE_LABEL.matches(b) || NOTE_START.containsMatchIn(b) || out.length >= 300)) break
            if (out.isNotEmpty()) out.append("\n\n")
            out.append(b)
            if (out.length > 2000) break
        }
        return out.toString()
    }

    @Synchronized
    override fun toc(): List<TocItem> {
        val out = mutableListOf<TocItem>()
        fun walk(items: Array<Outline>?, level: Int) {
            items ?: return
            for (o in items) {
                val page = runCatching { doc.pageNumberFromLocation(doc.resolveLink(o)) }.getOrDefault(-1)
                out += TocItem(o.title ?: "—", page, level)
                walk(o.down, level + 1)
            }
        }
        runCatching { walk(doc.loadOutline(), 0) }
        return out
    }

    @Volatile private var closed = false

    @Synchronized
    override fun close() {
        if (closed) return
        closed = true
        doc.destroy()
        onClose()
    }

    companion object {
        @Volatile private var css: String? = null

        /**
         * Sets the CSS reflowable books are laid out with (see [BookFonts.css]). MuPDF reads
         * it when a document is opened, so a change needs the book opened again.
         */
        @Synchronized
        fun setStyle(newCss: String) {
            if (newCss == css) return
            com.artifex.mupdf.fitz.Context.setUserCSS(newCss)
            css = newCss
        }

        init {
            setStyle(BookFonts.css(1.4f, BookFonts.builtIn.first(), justify = true))
            com.artifex.mupdf.fitz.Context.useDocumentCSS(true)
        }

        /** [magic] is a file name or MIME type MuPDF uses to pick its handler, e.g. "book.epub". */
        fun open(stream: SeekableInputStream, magic: String, format: BookFormat, onClose: () -> Unit = {}): MuPdfDocument =
            wrap(FitzDocument.openDocument(stream, magic), format, onClose)

        // Note: the (bytes, magic, Archive) overload aborts in MuPDF 1.28's JNI; don't use it.
        fun open(bytes: ByteArray, magic: String, format: BookFormat): MuPdfDocument =
            wrap(FitzDocument.openDocument(bytes, magic), format, {})

        fun open(path: String, format: BookFormat): MuPdfDocument =
            wrap(FitzDocument.openDocument(path), format, {})

        private fun wrap(doc: FitzDocument, format: BookFormat, onClose: () -> Unit): MuPdfDocument {
            if (doc.needsPassword()) {
                doc.destroy(); onClose()
                throw PasswordProtectedException()
            }
            return MuPdfDocument(doc, format, onClose)
        }
    }
}

private val WS = Regex("\\s+")
/** A note's label on its own line: "1", "[12]", "(3)", "4.", "*". */
private val NOTE_LABEL = Regex("""^(\[?\(?\d{1,4}[\]).]?|\*{1,3})$""")
/** A paragraph that starts with a note label: "2. Text", "[2] Text". */
private val NOTE_START = Regex("""^(\[\d{1,4}]|\(\d{1,4}\)|\d{1,4}[.)])\s""")

class PasswordProtectedException : Exception("Документ защищён паролем")
