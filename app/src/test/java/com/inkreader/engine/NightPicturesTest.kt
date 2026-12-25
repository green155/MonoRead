package com.inkreader.engine

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NightPicturesTest {
    private fun px(vararg parts: Pair<Int, Int>) = parts.flatMap { (c, n) -> List(n) { c } }.toIntArray()
    private val white = 0xFFFFFFFF.toInt()
    private val black = 0xFF000000.toInt()

    @Test fun drawingOnWhiteIsInverted() = assertTrue(NightPictures.isPaper(px(white to 80, black to 20), false))
    @Test fun photoIsKept() = assertFalse(NightPictures.isPaper(px(0xFF4060A0.toInt() to 60, white to 20, black to 20), false))
    @Test fun yellowedScanIsInvertedButBrightPhotoIsKept() {
        val yellow = px(0xFFE8D8B0.toInt() to 90, black to 10)
        assertTrue(NightPictures.isPaper(yellow, true))
        assertFalse(NightPictures.isPaper(yellow, false))
    }
}
