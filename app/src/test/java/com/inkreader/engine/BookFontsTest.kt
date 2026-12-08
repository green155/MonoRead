package com.inkreader.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

class BookFontsTest {
    @Test fun familiesAndStyles() {
        assertEquals("Literata", BookFonts.familyOf("Literata-Regular"))
        assertEquals("Literata", BookFonts.familyOf("Literata-BoldItalic"))
        assertEquals("PT Serif", BookFonts.familyOf("PT Serif Bold"))
        assertEquals("bolditalic", BookFonts.styleOf("Literata-BoldItalic"))
        assertEquals("bold", BookFonts.styleOf("PT Serif Bold"))
        assertEquals("italic", BookFonts.styleOf("Font_Italic"))
        assertEquals("regular", BookFonts.styleOf("Bookerly"))
    }

    @Test fun userFontsAreGrouped() {
        val dir = Files.createTempDirectory("fonts").toFile()
        listOf("Literata-Regular.ttf", "Literata-Bold.ttf", "Literata-Italic.ttf", "Solo.otf", "notes.txt").forEach { java.io.File(dir, it).writeText("x") }
        val user = BookFonts(dir).all().filter { it.user }
        assertEquals(listOf("Literata", "Solo"), user.map { it.name })
        val lit = user.first()
        assertTrue(lit.faces[0]!!.endsWith("Literata-Regular.ttf"))
        assertTrue(lit.faces[1]!!.endsWith("Literata-Bold.ttf"))
        assertEquals(null, lit.faces[3])
    }

    @Test fun css() {
        val book = BookFonts.css(1.6f, BookFonts.builtIn.first(), justify = true)
        assertTrue("line-height: 1.60 !important" in book)
        assertFalse("font-family" in book)
        val font = BookFonts.Font("user:X", "X", faces = listOf("/f/X-Regular.ttf", "/f/X-Bold.ttf", null, null), user = true)
        val css = BookFonts.css(1.4f, font, justify = false)
        assertTrue("src:url('/f/X-Regular.ttf')" in css)
        assertTrue("font-weight:bold;src:url('/f/X-Bold.ttf')" in css)
        assertTrue("text-align: left !important" in css)
    }
}
