package com.inkreader.engine

import android.graphics.Bitmap

/**
 * Which pictures keep their own colours at night. Photos, covers and paintings turn into
 * negatives when a page is inverted; drawings, formulas and scans on white paper should be
 * inverted with the text, or they glare on a black page.
 */
object NightPictures {
    private const val GRID = 48

    /** [rects] of [page] to be shown as they are. [fixed]: a fixed-layout page, maybe a scan. */
    fun keep(page: Bitmap, rects: List<TextRect>, fixed: Boolean): List<TextRect> = rects.mapNotNull { r ->
        val x0 = r.left.toInt().coerceIn(0, page.width); val x1 = kotlin.math.ceil(r.right).toInt().coerceIn(0, page.width)
        val y0 = r.top.toInt().coerceIn(0, page.height); val y1 = kotlin.math.ceil(r.bottom).toInt().coerceIn(0, page.height)
        val w = x1 - x0; val h = y1 - y0
        if (w < 8 || h < 8) return@mapNotNull null
        val nx = minOf(GRID, w); val ny = minOf(GRID, h)
        val px = IntArray(nx * ny) { i -> page.getPixel(x0 + (i % nx) * w / nx, y0 + (i / nx) * h / ny) }
        val wholePage = fixed && w.toLong() * h > page.width.toLong() * page.height * 8 / 10
        if (isPaper(px, wholePage)) null else TextRect(x0.toFloat(), y0.toFloat(), x1.toFloat(), y1.toFloat())
    }

    /** Mostly blank white; for a [wholePage] scan also yellowed or grey paper. */
    fun isPaper(px: IntArray, wholePage: Boolean): Boolean {
        if (px.isEmpty()) return true
        var white = 0
        var sum = 0L
        for (c in px) {
            val r = (c shr 16) and 0xFF; val g = (c shr 8) and 0xFF; val b = c and 0xFF
            if (minOf(r, g, b) > 225) white++
            sum += (r * 3 + g * 6 + b) / 10
        }
        return white * 2 > px.size || (wholePage && sum / px.size > 150)
    }
}
