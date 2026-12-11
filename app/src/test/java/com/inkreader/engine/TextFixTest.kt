package com.inkreader.engine

import org.junit.Assert.assertEquals
import org.junit.Test

class TextFixTest {
    @Test fun joinsHyphenatedWords() {
        assertEquals("сноска здесь", TextFix.dehyphenate("сно-\nска здесь"))
        assertEquals("сноска", TextFix.dehyphenate("сно­\n ска"))
        assertEquals("Глава\nОн", TextFix.dehyphenate("Глава\nОн"))          // a new line, not a broken word
        assertEquals("1941 -\nгод", TextFix.dehyphenate("1941 -\nгод"))      // a dash between words stays
    }
}
