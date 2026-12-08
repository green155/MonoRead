package com.inkreader

import android.net.Uri
import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import com.inkreader.ui.library.Covers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Adds the sample books to the library at once and waits for the scanner to read them. */
class LibraryScanTest {
    @Test fun addManyAndScan() = runBlocking {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as InkReaderApp
        val names = listOf("01-epub.epub", "02-fb2.fb2", "10-pdf.pdf", "14-djvu.djvu", "07-rtf.rtf")
        val books = names.map { Uri.fromFile(File("/data/local/tmp/books", it)).toString() + "?scan" to it }
        app.settings.addBooks(books)
        app.scanner.refresh()
        withTimeout(240_000) {
            while (app.settings.settings.first().library.filter { it.uri.endsWith("?scan") }.any { !it.scanned }) delay(500)
        }
        val lib = app.settings.settings.first().library.filter { it.uri.endsWith("?scan") }
        lib.forEach { Log.i("ScanTest", "${it.title} | ${it.author} | cover=${Covers.exists(app, it.uri)}") }
        assertTrue(lib.size == names.size && lib.all { Covers.exists(app, it.uri) })
        lib.forEach { app.settings.removeBook(it.uri) }
    }
}
