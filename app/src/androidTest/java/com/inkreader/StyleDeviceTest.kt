package com.inkreader

import android.net.Uri
import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import com.inkreader.engine.BookFonts
import com.inkreader.engine.DocumentOpener
import com.inkreader.engine.MuPdfDocument
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Line spacing, fonts and alignment reach MuPDF: each changes how the book is laid out. */
class StyleDeviceTest {
    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext
    private val fonts = BookFonts(File(ctx.filesDir, "fonts"))

    private fun look(book: String, spacing: Float, font: String, justify: Boolean): Pair<Int, Int> {
        MuPdfDocument.setStyle(BookFonts.css(spacing, fonts.find(font), justify))
        return DocumentOpener.open(ctx, Uri.fromFile(File("/data/local/tmp/books", book))).use { doc ->
            doc.layout(200f, 300f, 9f)
            val bmp = doc.render(0, 400, 600)
            val px = IntArray(400 * 600).also { bmp.getPixels(it, 0, 400, 0, 0, 400, 600) }
            doc.pageCount to px.contentHashCode()
        }
    }

    @Test fun styleChangesLayout() {
        Log.i("STYLE", "fonts: " + fonts.all().joinToString { "${it.id}=${it.faces}" })
        for (book in listOf("01-epub.epub", "02-fb2.fb2")) {
            val base = look(book, 1.4f, "book", true)
            assertEquals("same style, same look", base, look(book, 1.4f, "book", true))
            val looks = mapOf(
                "spacing 2.0" to look(book, 2.0f, "book", true),
                "spacing 1.0" to look(book, 1.0f, "book", true),
                "sans" to look(book, 1.4f, "sans", true),
                "mono" to look(book, 1.4f, "mono", true),
                "noto-serif" to look(book, 1.4f, "noto-serif", true),
                "roboto" to look(book, 1.4f, "roboto", true),
                "left" to look(book, 1.4f, "book", false),
            )
            looks.forEach { (k, v) -> Log.i("STYLE", "$book $k: pages ${v.first} (base ${base.first})"); assertNotEquals("$book $k", base, v) }
            assertTrue("wider lines, more pages", looks.getValue("spacing 2.0").first > base.first)
        }
        MuPdfDocument.setStyle(BookFonts.css(1.4f, fonts.find("book"), true))
    }
}
