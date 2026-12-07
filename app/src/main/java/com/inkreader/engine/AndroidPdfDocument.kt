package com.inkreader.engine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor

/**
 * Temporary PDF engine on the platform PdfRenderer, so the reader works before
 * MuPDF is integrated. PdfRenderer is not thread-safe: calls are synchronized.
 */
class AndroidPdfDocument private constructor(
    private val fd: ParcelFileDescriptor,
    private val renderer: PdfRenderer,
) : Document {

    override val pageCount: Int get() = renderer.pageCount

    @Synchronized
    override fun pageSize(index: Int): Pair<Int, Int> =
        renderer.openPage(index).use { it.width to it.height }

    @Synchronized
    override fun render(index: Int, width: Int, height: Int): Bitmap {
        renderer.openPage(index).use { page ->
            val scale = minOf(width.toFloat() / page.width, height.toFloat() / page.height)
            val w = (page.width * scale).toInt().coerceAtLeast(1)
            val h = (page.height * scale).toInt().coerceAtLeast(1)
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            bmp.eraseColor(Color.WHITE)
            val m = Matrix().apply { setScale(scale, scale) }
            page.render(bmp, null, m, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            return bmp
        }
    }

    @Synchronized
    override fun close() {
        renderer.close()
        fd.close()
    }

    companion object {
        fun open(context: Context, uri: Uri): AndroidPdfDocument {
            val fd = context.contentResolver.openFileDescriptor(uri, "r")
                ?: error("Cannot open $uri")
            return try {
                AndroidPdfDocument(fd, PdfRenderer(fd))
            } catch (t: Throwable) {
                fd.close(); throw t
            }
        }
    }
}
