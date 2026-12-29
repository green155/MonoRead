package com.inkreader

import android.net.Uri
import androidx.test.platform.app.InstrumentationRegistry
import com.inkreader.engine.DocumentOpener
import com.inkreader.engine.ZipBooks
import com.inkreader.sync.BookId
import com.inkreader.ui.library.Covers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.apache.commons.compress.archivers.zip.ZipArchiveEntry
import org.apache.commons.compress.archivers.zip.ZipArchiveOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Books inside plain ZIP archives: listed, opened, read by the folder scan. */
class ZipDeviceTest {
    private val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as InkReaderApp
    private val samples = File("/data/local/tmp/books")

    private fun zip(out: File, encoding: String, files: Map<String, File?>) = out.also {
        it.parentFile!!.mkdirs()
        ZipArchiveOutputStream(it).use { z ->
            z.setEncoding(encoding); z.setUseLanguageEncodingFlag(false)
            for ((name, f) in files) {
                z.putArchiveEntry(ZipArchiveEntry(name)); z.write(f?.readBytes() ?: "readme".toByteArray()); z.closeArchiveEntry()
            }
        }
    }

    @Test fun booksInZip() = runBlocking {
        val dir = File(app.filesDir, "ziptest").apply { deleteRecursively() }
        val epub = File(samples, "01-epub.epub"); val fb2 = File(samples, "02-fb2.fb2")
        val many = zip(File(dir, "много книг.zip"), "IBM866", linkedMapOf("Папка/Война #1 100%.epub" to epub, "Мир.fb2" to fb2,
            "3.pdf" to File(samples, "10-pdf.pdf"), "4.djvu" to File(samples, "14-djvu.djvu"), "readme.txt" to null))
        val uri = Uri.fromFile(many)
        val books = ZipBooks.contents(app, uri).books
        assertEquals(listOf("3.pdf", "4.djvu", "Мир.fb2", "Война #1 100%.epub").sorted(), books.map { it.second }.sorted())
        for ((u, name) in books) {
            assertEquals(name, DocumentOpener.displayName(app, Uri.parse(u)))
            DocumentOpener.open(app, Uri.parse(u)).use { d -> assertTrue(name, d.pageCount > 0) }
        }
        // The same book unpacked elsewhere syncs with this one.
        assertEquals(BookId.of(app, Uri.fromFile(epub)), BookId.of(app, Uri.parse(books.first { it.second.endsWith("epub") }.first)))
        // A Russian name in a plain fb2.zip.
        DocumentOpener.open(app, Uri.fromFile(zip(File(dir, "one.fb2.zip"), "IBM866", mapOf("Мир.fb2" to fb2)))).use { assertTrue(it.pageCount > 0) }

        val tree = Uri.fromFile(dir).toString()
        app.settings.addFolder(tree); app.scanner.refresh()
        suspend fun found() = app.settings.settings.first().library.filter { it.uri.startsWith("$tree/") }
        withTimeout(150_000) { while (found().let { it.size < 5 || it.any { b -> !b.scanned || b.fp == null } }) delay(500) }
        val lib = found()
        assertEquals(5, lib.size)
        assertTrue(lib.all { Covers.exists(app, it.uri) })
        app.settings.removeFolder(tree); app.settings.removeBooks(lib.map { it.uri }); dir.deleteRecursively()
        Unit
    }
}
