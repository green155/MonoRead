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
import com.artifex.mupdf.fitz.StructuredTextWalker
import com.artifex.mupdf.fitz.Font
import com.artifex.mupdf.fitz.Image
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

    @Volatile private var crop = false
    override var cropMargins: Boolean
        get() = crop
        set(v) { crop = v && !isReflowable }

    /** Content box of each page (page coordinates), or null where there is nothing to crop. */
    private val boxes = HashMap<Int, Rect?>()

    /** Where ink is on the page: drawn small, the non-white pixels' bounds, with a little air. */
    private fun contentBox(index: Int, page: Page): Rect? = boxes.getOrPut(index) {
        runCatching {
            val bounds = page.bounds
            val m = AndroidDrawDevice.fitPage(page, 400, 560)
            val bmp = AndroidDrawDevice.drawPage(page, m)
            val w = bmp.width; val h = bmp.height
            val px = IntArray(w * h).also { bmp.getPixels(it, 0, w, 0, 0, w, h) }
            bmp.recycle()
            var x0 = w; var y0 = h; var x1 = -1; var y1 = -1
            for (y in 0 until h) for (x in 0 until w) {
                val c = px[y * w + x]
                val lum = (((c shr 16) and 0xFF) * 3 + ((c shr 8) and 0xFF) * 6 + (c and 0xFF)) / 10
                if (lum < 200) { if (x < x0) x0 = x; if (x > x1) x1 = x; if (y < y0) y0 = y; if (y > y1) y1 = y }
            }
            if (x1 < 0) return@runCatching null
            val tb = Rect(bounds).transform(m)
            val pad = 6f
            val r = Rect(tb.x0 + x0 - pad, tb.y0 + y0 - pad, tb.x0 + x1 + 1 + pad, tb.y0 + y1 + 1 + pad).transform(Matrix.Inverted(m))
            val box = Rect(maxOf(r.x0, bounds.x0), maxOf(r.y0, bounds.y0), minOf(r.x1, bounds.x1), minOf(r.y1, bounds.y1))
            val area = (box.x1 - box.x0) * (box.y1 - box.y0)
            val full = (bounds.x1 - bounds.x0) * (bounds.y1 - bounds.y0)
            // Almost the whole page, or a speck: draw the page as it is.
            if (area > full * 0.92f || area < full * 0.001f) null else box
        }.onFailure { android.util.Log.w("MuPdfDocument", "crop of page $index failed", it) }.getOrNull()
    }

    /** Page to bitmap: the whole page fitted, or its content box fitted when cropping. */
    private fun matrix(index: Int, page: Page, width: Int, height: Int): Pair<Matrix, Rect?> {
        val box = if (crop) contentBox(index, page) else null
        if (box == null) return AndroidDrawDevice.fitPage(page, width, height) to null
        val s = minOf(width / (box.x1 - box.x0), height / (box.y1 - box.y0))
        return Matrix.Translate(-box.x0, -box.y0).concat(Matrix.Scale(s)) to box
    }

    @Synchronized
    override fun render(index: Int, width: Int, height: Int): Bitmap {
        check(!closed) { "document closed" }
        val i = index.coerceIn(0, count - 1)
        val page = doc.loadPage(i)
        try {
            val (m, box) = matrix(i, page, width, height)
            if (box == null) return AndroidDrawDevice.drawPageFit(page, width, height)
            val r = Rect(box).transform(m)
            val bmp = Bitmap.createBitmap(
                kotlin.math.ceil(r.x1 - r.x0).toInt().coerceIn(1, width),
                kotlin.math.ceil(r.y1 - r.y0).toInt().coerceIn(1, height),
                Bitmap.Config.ARGB_8888,
            )
            bmp.eraseColor(android.graphics.Color.WHITE)
            val dev = AndroidDrawDevice(bmp, 0, 0)
            try { page.run(dev, m, null); dev.close() } finally { dev.destroy() }
            return bmp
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
        try { TextFix.dehyphenate(st.asText()) } finally { st.destroy() }
    }

    @Synchronized
    override fun find(index: Int, width: Int, height: Int, needle: String): List<List<TextRect>> {
        if (needle.isBlank()) return emptyList()
        return withPage(index) { page ->
            val m = matrix(index, page, width, height).first
            page.search(needle)?.map { hit -> hit.map { it.box(m) } } ?: emptyList()
        }
    }

    @Synchronized
    override fun select(index: Int, width: Int, height: Int, x0: Float, y0: Float, x1: Float, y1: Float): TextSelection? =
        withPage(index) { page ->
            val m = matrix(index, page, width, height).first
            val inv = Matrix.Inverted(m)
            val a = Point(x0, y0).transform(inv)
            val b = Point(x1, y1).transform(inv)
            val st: StructuredText = page.toStructuredText()
            try {
                // snapSelection moves a and b in place to the word edges (mid-line height).
                // Its returned quad's corners sit on line edges and would leak into the line above.
                st.snapSelection(a, b, StructuredText.SELECT_WORDS) ?: return@withPage null
                val quads = st.highlight(a, b) ?: return@withPage null
                val text = TextFix.dehyphenate(st.copy(a, b)?.trim().orEmpty())
                if (text.isEmpty() || quads.isEmpty()) null
                else TextSelection(text.replace(Regex("\\s+"), " "), quads.map { it.box(m) })
            } finally { st.destroy() }
        }

    override val isPictures: Boolean = format == BookFormat.CBZ || format == BookFormat.IMAGE

    @Synchronized
    override fun pictures(index: Int, width: Int, height: Int): List<TextRect> = withPage(index) { page ->
        val m = matrix(index, page, width, height).first
        val out = mutableListOf<TextRect>()
        val st = page.toStructuredText("preserve-images")
        try {
            st.walk(object : StructuredTextWalker {
                override fun onImageBlock(bbox: Rect, transform: Matrix, image: Image) {
                    val r = Rect(bbox).transform(m)
                    out += TextRect(r.x0, r.y0, r.x1, r.y1)
                }
                override fun beginTextBlock(bbox: Rect, flags: Int) {}
                override fun endTextBlock() {}
                override fun beginLine(bbox: Rect, wmode: Int, dir: Point) {}
                override fun endLine() {}
                override fun onChar(c: Int, origin: Point, font: Font, size: Float, q: Quad, argb: Int, flags: Int, bidi: Int) {}
                override fun beginStruct(standard: String?, raw: String?, index: Int) {}
                override fun endStruct() {}
                override fun onVector(bbox: Rect, info: StructuredTextWalker.VectorInfo, argb: Int) {}
            })
        } finally { st.destroy() }
        out
    }

    @Synchronized
    override fun links(index: Int, width: Int, height: Int): List<PageLink> = withPage(index) { page ->
        val m = matrix(index, page, width, height).first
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
        return LinkTarget(target, runCatching { footnoteText(target, y, label, nextNote(uri)) }.getOrDefault(""))
    }

    /** Where the note after [uri] starts ("#fn16" -> "#fn17"), as (page, y): the end of this note. */
    private fun nextNote(uri: String): Pair<Int, Float>? {
        val m = TRAILING_NUMBER.find(uri) ?: return null
        val next = uri.substring(0, m.range.first) + (m.value.toLong() + 1) + uri.substring(m.range.last + 1)
        val dest = runCatching { doc.resolveLinkDestination(next) }.getOrNull() ?: return null
        val page = runCatching { doc.pageNumberFromLocation(dest) }.getOrDefault(-1)
        if (page !in 0 until count || !dest.hasY() || dest.y.isNaN()) return null
        return page to dest.y
    }

    private class NoteBlock(val page: Int, val y0: Float, val y1: Float, val text: String)

    /**
     * Text of the note at [y] on page [index], up to [end] (where the next note starts) or the
     * next numbered note. Notes that carry their own number ("1", "[1]") are found by it, since
     * some books' target positions are off; otherwise the note is the paragraph at [y].
     */
    private fun footnoteText(index: Int, y: Float, label: String, end: Pair<Int, Float>?): String {
        val number = label.filter(Char::isDigit)
        val blocks = mutableListOf<NoteBlock>()
        var p = index
        while (p < count && p <= index + 1) {
            withPage(p) { page ->
                val st = page.toStructuredText()
                try {
                    st.blocks.orEmpty()
                        .filter { !it.lines.isNullOrEmpty() && (p > index || it.bbox.y1 > y - 60f) }
                        .sortedBy { it.bbox.y0 }
                        .forEach { b ->
                            val text = TextFix.dehyphenate(b.lines.joinToString("\n") { line ->
                                buildString { line.chars.orEmpty().forEach { appendCodePoint(it.c) } }.trim()
                            }).replace(WS, " ").trim()
                            if (text.isNotEmpty()) blocks += NoteBlock(p, b.bbox.y0, b.bbox.y1, text)
                        }
                } finally { st.destroy() }
            }
            // Also the next page: the note may start at the bottom of this one and go on there.
            p++
        }
        val byNumber = if (number.isEmpty()) -1 else blocks.indexOfFirst { b ->
            (NOTE_LABEL.matches(b.text) && b.text.filter(Char::isDigit) == number) ||
                NOTE_START.find(b.text)?.value?.filter(Char::isDigit) == number
        }
        val start = if (byNumber >= 0) byNumber
            else blocks.indexOfFirst { it.page > index || it.y1 > y + 0.5f }.takeIf { it >= 0 } ?: return ""
        var list = blocks.drop(start)
        if (list.firstOrNull()?.let { NOTE_LABEL.matches(it.text) } == true) list = list.drop(1)
        val out = StringBuilder()
        for ((i, b) in list.withIndex()) {
            if (i > 0) {
                if (end != null && (b.page > end.first || (b.page == end.first && b.y1 > end.second + 0.5f))) break
                if (NOTE_LABEL.matches(b.text) || NOTE_START.containsMatchIn(b.text)) break
                if (end == null && out.length >= 300) break
            }
            if (out.isNotEmpty()) out.append("\n\n")
            out.append(b.text)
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
private val TRAILING_NUMBER = Regex("""\d+(?=\D*$)""")
/** A note's label on its own line: "1", "[12]", "(3)", "4.", "*". */
private val NOTE_LABEL = Regex("""^(\[?\(?\d{1,4}[\]).]?|\*{1,3})$""")
/** A paragraph that starts with a note label: "2. Text", "[2] Text". */
private val NOTE_START = Regex("""^(\[\d{1,4}]|\(\d{1,4}\)|\d{1,4}[.)])\s""")

class PasswordProtectedException : Exception("Документ защищён паролем")
