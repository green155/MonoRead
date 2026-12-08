package com.inkreader

import android.graphics.Bitmap
import android.net.Uri
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.inkreader.engine.DocumentOpener
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Opens every sample book pushed to /data/local/tmp/books and renders its first page.
 * adb push books /data/local/tmp/ && adb shell am instrument -w ...
 */
@RunWith(AndroidJUnit4::class)
class FormatsDeviceTest {
    @Test fun openAndRenderAllSamples() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val names = InstrumentationRegistry.getArguments().getString("books")?.split(",")
            ?: error("pass -e books a.epub,b.fb2")
        val failures = mutableListOf<String>()
        for (name in names) {
            val uri = Uri.fromFile(File("/data/local/tmp/books", name))
            val res = runCatching {
                DocumentOpener.open(ctx, uri).use { doc ->
                    doc.layout(200f, 400f, 10f)
                    val bmp = doc.render(0, 600, 1200)
                    val ink = inkRatio(bmp)
                    val toc = doc.toc()
                    val textInfo = if (!doc.hasText) "text=no" else {
                        // Text layer: page text, search for one of its words, select a word and a range.
                        val words = doc.pageText(0).split(Regex("\\s+")).filter { it.length >= 5 && it.all(Char::isLetter) }
                        val word = words.firstOrNull() ?: ""
                        val hits = if (word.isEmpty()) emptyList() else doc.find(0, 600, 1200, word)
                        val box = hits.firstOrNull()?.firstOrNull()
                        val one = box?.let { doc.select(0, 600, 1200, (it.left + it.right) / 2, (it.top + it.bottom) / 2, (it.left + it.right) / 2, (it.top + it.bottom) / 2) }
                        val range = box?.let { doc.select(0, 600, 1200, it.left + 1, (it.top + it.bottom) / 2, 590f, it.bottom + 60f) }
                        if (word.isNotEmpty() && (hits.isEmpty() || one?.text != word))
                            error("text layer: word=$word hits=${hits.size} one=${one?.text}")
                        "word=$word hits=${hits.size} one='${one?.text}' range=${range?.rects?.size}r '${range?.text?.take(50)}'"
                    }
                    // Footnotes: every internal link on the first pages resolves, with its text.
                    val notes = (0 until minOf(doc.pageCount, 3)).flatMap { p -> doc.links(p, 600, 1200) }
                        .filter { !it.external }.map { l -> doc.resolveLink(l.uri, l.label)?.let { "${l.label}->${it.page}:${it.text.take(40).replace('\n', '/')}" } }
                    val linkInfo = "links=${notes}"
                    "fmt=${doc.format} reflow=${doc.isReflowable} pages=${doc.pageCount} title=${doc.title} " +
                        "bmp=${bmp.width}x${bmp.height} ink=${"%.3f".format(ink)} toc=${toc.size} ${toc.take(2).map { it.title to it.page }} $textInfo $linkInfo"
                        .also { if (doc.pageCount < 1 || ink <= 0.0005) error("blank page: $it") }
                }
            }
            val line = res.fold({ "OK   $name: $it" }, { "FAIL $name: ${it.javaClass.simpleName}: ${it.message}" })
            Log.i("FormatsTest", line)
            println(line)
            if (res.isFailure) failures += line
        }
        assertTrue(failures.joinToString("\n"), failures.isEmpty())
    }

    /** Share of pixels that differ from white: proves something was drawn. */
    private fun inkRatio(b: Bitmap): Double {
        var n = 0; var ink = 0
        for (y in 0 until b.height step 4) for (x in 0 until b.width step 4) {
            val c = b.getPixel(x, y); n++
            if ((c and 0xFF) < 240 || ((c shr 8) and 0xFF) < 240 || ((c shr 16) and 0xFF) < 240) ink++
        }
        return ink.toDouble() / n
    }
}
