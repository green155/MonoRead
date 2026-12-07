package com.inkreader.engine

import android.graphics.Bitmap
import com.artifex.mupdf.fitz.Archive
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
        /** [magic] is a file name or MIME type MuPDF uses to pick its handler, e.g. "book.epub". */
        fun open(stream: SeekableInputStream, magic: String, format: BookFormat, onClose: () -> Unit = {}): MuPdfDocument =
            wrap(FitzDocument.openDocument(stream, magic), format, onClose)

        fun open(bytes: ByteArray, magic: String, format: BookFormat, archive: Archive? = null): MuPdfDocument =
            wrap(
                if (archive != null) FitzDocument.openDocument(bytes, magic, archive)
                else FitzDocument.openDocument(bytes, magic),
                format, {},
            )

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
