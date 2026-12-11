package com.inkreader

import android.graphics.Bitmap
import android.net.Uri
import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import com.inkreader.engine.BookFonts
import com.inkreader.engine.Darken
import com.inkreader.engine.DocumentOpener
import com.inkreader.engine.MuPdfDocument
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Hyphenation, paragraph indent and darkness change what the page looks like. */
class TypographyDeviceTest {
    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext
    private val fonts = BookFonts(File(ctx.filesDir, "fonts"))

    private val words = ("Достопримечательности высокопревосходительство переосвидетельствование " +
        "электрификация непредсказуемость человеконенавистничество ").repeat(30)

    private fun html(lang: String?): File = File(ctx.cacheDir, "hy-${lang ?: "none"}.html").apply {
        writeText("<html${lang?.let { " lang=\"$it\"" } ?: ""}><body><p>$words</p><p>$words</p></body></html>")
    }

    private fun look(file: File, hyphens: Boolean, indent: Boolean = false): Pair<Int, Int> {
        MuPdfDocument.setStyle(BookFonts.css(1.4f, fonts.find("book"), true, indent, hyphens))
        return DocumentOpener.open(ctx, Uri.fromFile(file)).use { doc ->
            doc.layout(200f, 300f, 9f)
            val bmp = doc.render(0, 400, 600)
            val px = IntArray(400 * 600).also { bmp.getPixels(it, 0, 400, 0, 0, 400, 600) }
            doc.pageCount to px.contentHashCode()
        }
    }

    @Test fun hyphensAndIndent() {
        val ru = html("ru")
        val on = look(ru, true); val off = look(ru, false)
        Log.i("TYPO", "ru: hyphens on ${on.first} pages, off ${off.first}")
        assertNotEquals("hyphenation changes the layout", on, off)
        val none = html(null)
        val nOn = look(none, true); val nOff = look(none, false)
        Log.i("TYPO", "no lang: on $nOn off $nOff, same=${nOn == nOff}")
        assertNotEquals("indent changes the layout", look(ru, false, true), off)
        for (book in listOf("01-epub.epub", "02-fb2.fb2")) {
            val f = File("/data/local/tmp/books", book)
            if (!f.exists()) continue
            val a = look(f, true); val b = look(f, false)
            Log.i("TYPO", "$book: hyphens changes=${a != b} pages ${a.first}/${b.first}")
            assertNotEquals("$book: the book's language reaches the text", a, b)
        }
        MuPdfDocument.setStyle(BookFonts.css(1.4f, fonts.find("book"), true))
    }

    @Test fun darkenMakesGreyDarker() {
        val b = Bitmap.createBitmap(4, 1, Bitmap.Config.ARGB_8888)
        b.setPixels(intArrayOf(0xFFFFFFFF.toInt(), 0xFF808080.toInt(), 0xFF000000.toInt(), 0xFFFFFFFF.toInt()), 0, 4, 0, 0, 4, 1)
        val out = Darken.apply(b, 2)
        val px = IntArray(4).also { out.getPixels(it, 0, 4, 0, 0, 4, 1) }
        assertTrue("white stays white", px[0] == 0xFFFFFFFF.toInt())
        assertTrue("grey darker", (px[1] and 0xFF) < 0x80)
        assertTrue("stroke grows right", (px[3] and 0xFF) == 0)
    }

    @Test fun cropMarginsZoomsIntoText() {
        val f = File("/data/local/tmp/books", "10-pdf.pdf")
        DocumentOpener.open(ctx, Uri.fromFile(f)).use { doc ->
            fun ink(b: Bitmap): Double {
                val px = IntArray(b.width * b.height).also { b.getPixels(it, 0, b.width, 0, 0, b.width, b.height) }
                return px.count { (it and 0xFF) < 128 }.toDouble() / px.size
            }
            val plain = doc.render(0, 600, 1200)
            doc.cropMargins = true
            val cropped = doc.render(0, 600, 1200)
            val words = doc.pageText(0).split(Regex("\\s+")).filter { it.length >= 4 && it.all(Char::isLetter) }
            val hit = words.firstOrNull()?.let { doc.find(0, 600, 1200, it).firstOrNull()?.firstOrNull() }
            Log.i("TYPO", "crop: ${plain.width}x${plain.height} ink ${ink(plain)} -> ${cropped.width}x${cropped.height} ink ${ink(cropped)}, word ${words.firstOrNull()} at $hit")
            assertTrue("more of the page is text", ink(cropped) > ink(plain) * 1.5)
            assertTrue("fills the width or height", cropped.width >= 590 || cropped.height >= 1190)
            if (hit != null) assertTrue("hit inside the cropped page", hit.left >= 0 && hit.right <= cropped.width && hit.top >= 0 && hit.bottom <= cropped.height)
        }
    }
}
