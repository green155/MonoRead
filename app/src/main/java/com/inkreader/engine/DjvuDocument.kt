package com.inkreader.engine

import android.graphics.Bitmap

/** DjVu via DjVuLibre (native, libinkdjvu.so). Calls are serialized. */
class DjvuDocument private constructor(private var handle: Long, override val title: String?) : Document {

    override val format = BookFormat.DJVU
    override val isReflowable = false
    override val pageCount: Int = nativePageCount(handle)

    @Synchronized
    override fun render(index: Int, width: Int, height: Int): Bitmap {
        val packed = nativePageSize(handle, index)
        val pw = (packed ushr 32).toInt().coerceAtLeast(1)
        val ph = (packed and 0xffffffffL).toInt().coerceAtLeast(1)
        val scale = minOf(width.toFloat() / pw, height.toFloat() / ph)
        val bmp = Bitmap.createBitmap((pw * scale).toInt().coerceAtLeast(1), (ph * scale).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        nativeRender(handle, index, bmp)
        return bmp
    }

    @Synchronized
    override fun toc(): List<TocItem> = nativeOutline(handle).mapNotNull { line ->
        val p = line.split('\t', limit = 3)
        if (p.size == 3) TocItem(p[2], p[1].toIntOrNull() ?: -1, p[0].toIntOrNull() ?: 0) else null
    }

    @Synchronized
    override fun close() {
        if (handle != 0L) nativeClose(handle)
        handle = 0
    }

    companion object {
        init { System.loadLibrary("inkdjvu") }

        fun open(path: String, title: String?): DjvuDocument = DjvuDocument(nativeOpen(path), title)

        @JvmStatic private external fun nativeOpen(path: String): Long
        @JvmStatic private external fun nativePageCount(h: Long): Int
        @JvmStatic private external fun nativePageSize(h: Long, index: Int): Long
        @JvmStatic private external fun nativeRender(h: Long, index: Int, bitmap: Bitmap)
        @JvmStatic private external fun nativeOutline(h: Long): Array<String>
        @JvmStatic private external fun nativeClose(h: Long)
    }
}
