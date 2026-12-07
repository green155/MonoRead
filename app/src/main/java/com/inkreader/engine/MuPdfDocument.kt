package com.inkreader.engine

import android.graphics.Bitmap
import com.artifex.mupdf.fitz.Outline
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
        if (!isReflowable) return
        val key = Triple(widthPt, heightPt, emPt)
        if (key == laidOut) return
        doc.layout(widthPt, heightPt, emPt)
        laidOut = key
        count = doc.countPages()
    }

    @Synchronized
    override fun render(index: Int, width: Int, height: Int): Bitmap {
        val page = doc.loadPage(index.coerceIn(0, count - 1))
        try {
            return AndroidDrawDevice.drawPageFit(page, width, height)
        } finally {
            page.destroy()
        }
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

    @Synchronized
    override fun close() {
        doc.destroy()
        onClose()
    }

    companion object {
        /**
         * The reader controls margins itself (per display profile), so MuPDF's built-in
         * page/body margins are removed; paragraphs are justified like in printed books.
         */
        private const val USER_CSS = """
            @page { margin: 0 !important; }
            html, body { margin: 0 !important; padding: 0 !important; }
            p { text-align: justify; }
            body, p, div, li, blockquote { line-height: 1.4 !important; }
        """

        init {
            com.artifex.mupdf.fitz.Context.setUserCSS(USER_CSS)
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

class PasswordProtectedException : Exception("Документ защищён паролем")
