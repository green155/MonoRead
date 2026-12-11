package com.inkreader.engine

import android.graphics.Bitmap
import kotlin.math.pow

/**
 * Makes a rendered page darker for e-ink, where thin and light fonts look pale.
 * Level 1: gamma (grey anti-aliasing edges become darker, white stays white).
 * Level 2..3: also thickens strokes by 1..2 px (each pixel takes the darkest of its left neighbours).
 */
object Darken {
    private val tables = HashMap<Int, IntArray>()

    private fun table(level: Int): IntArray = synchronized(tables) {
        tables.getOrPut(level) {
            val g = 1f + 0.6f * level.coerceAtMost(2)
            IntArray(256) { v -> (255f * (v / 255f).pow(g)).toInt().coerceIn(0, 255) }
        }
    }

    fun apply(bmp: Bitmap, level: Int): Bitmap {
        if (level <= 0) return bmp
        val b = if (bmp.isMutable && bmp.config == Bitmap.Config.ARGB_8888) bmp else bmp.copy(Bitmap.Config.ARGB_8888, true)
        val w = b.width; val h = b.height
        val px = IntArray(w * h)
        b.getPixels(px, 0, w, 0, 0, w, h)
        process(px, w, h, level)
        b.setPixels(px, 0, w, 0, 0, w, h)
        return b
    }

    /** Pure function on ARGB pixels, for tests. */
    fun process(px: IntArray, w: Int, h: Int, level: Int) {
        val t = table(level)
        val grow = (level - 1).coerceIn(0, 2)
        val row = IntArray(w)
        for (y in 0 until h) {
            val o = y * w
            if (grow > 0) {
                System.arraycopy(px, o, row, 0, w)
                for (x in 0 until w) {
                    var c = row[x]
                    for (k in 1..grow) if (x - k >= 0) c = darker(c, row[x - k])
                    px[o + x] = c
                }
            }
            for (x in 0 until w) {
                val c = px[o + x]
                px[o + x] = (c and 0xFF000000.toInt()) or (t[(c shr 16) and 0xFF] shl 16) or
                    (t[(c shr 8) and 0xFF] shl 8) or t[c and 0xFF]
            }
        }
    }

    /** Channel-wise minimum: the darker of two pixels. */
    private fun darker(a: Int, b: Int): Int =
        (a and 0xFF000000.toInt()) or
            (minOf((a shr 16) and 0xFF, (b shr 16) and 0xFF) shl 16) or
            (minOf((a shr 8) and 0xFF, (b shr 8) and 0xFF) shl 8) or
            minOf(a and 0xFF, b and 0xFF)
}
