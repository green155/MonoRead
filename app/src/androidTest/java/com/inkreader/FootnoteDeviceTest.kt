package com.inkreader

import android.net.Uri
import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import com.inkreader.engine.BookFonts
import com.inkreader.engine.DocumentOpener
import com.inkreader.engine.MuPdfDocument
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Footnotes resolve to their text, with or without hyphenation, and the text has no broken words. */
class FootnoteDeviceTest {
    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext
    private val fonts = BookFonts(File(ctx.filesDir, "fonts"))

    @Test fun notesWithAndWithoutHyphens() {
        for (hyphens in listOf(false, true)) for (book in listOf("02-fb2.fb2", "03-fb2zip.fb2.zip", "01-epub.epub")) {
            MuPdfDocument.setStyle(BookFonts.css(1.4f, fonts.find("book"), true, false, hyphens))
            DocumentOpener.open(ctx, Uri.fromFile(File("/data/local/tmp/books", book))).use { doc ->
                // Narrow pages: many line ends, so hyphenation really happens.
                doc.layout(120f, 300f, 10f)
                val links = (0 until minOf(doc.pageCount, 3)).flatMap { p -> doc.links(p, 400, 1000) }.filter { !it.external }
                Log.i("NOTES", "$book hyphens=$hyphens links=${links.size}")
                for (l in links) {
                    val t = doc.resolveLink(l.uri, l.label)
                    Log.i("NOTES", "  ${l.label} ${l.uri} -> ${t?.page}: ${t?.text}")
                    assertTrue("$book ${l.uri} resolves", t != null)
                    if (book.contains("fb2")) assertTrue("$book ${l.label}: note text", !t!!.text.isBlank())
                    assertFalse("$book: broken word in '${t!!.text}'", Regex("\\p{L}[-\u00AD\u2010] \\p{Ll}").containsMatchIn(t.text))
                }
            }
        }
        MuPdfDocument.setStyle(BookFonts.css(1.4f, fonts.find("book"), true))
    }
}
