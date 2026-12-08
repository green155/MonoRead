package com.inkreader

import android.net.Uri
import androidx.test.platform.app.InstrumentationRegistry
import com.inkreader.settings.AnnotationStore
import com.inkreader.settings.Annotations
import com.inkreader.settings.Highlight
import com.inkreader.settings.RecentBook
import com.inkreader.sync.BookId
import com.inkreader.sync.SyncBook
import com.inkreader.sync.SyncCodec
import com.inkreader.sync.SyncState
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Two devices through one sync file: the "Palma" is simulated by writing the file directly. */
class SyncDeviceTest {
    @Test fun positionsAndNotesTravelBothWays() = runBlocking {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as InkReaderApp
        val repo = app.settings
        val book = Uri.fromFile(File("/data/local/tmp/books/02-fb2.fb2")).toString() + "?sync"
        val fp = BookId.of(app, Uri.parse(book))
        assertNotNull(fp)
        val file = File(app.cacheDir, "sync-test.json").apply { delete() }
        try {
            repo.addBooks(listOf(book to "02-fb2.fb2"))
            repo.touchBook(RecentBook(book, "Тестовая FB2", 1, 0.1f))
            // The other device read to 50% later and highlighted something.
            val h = Highlight("h-palma", "снег скрипел", 5, 0.5f, note = "с Palma")
            val palma = SyncBook(fp!!, "Тестовая FB2", null, 0.5f, 5, System.currentTimeMillis() + 5000, "palma-id", "Palma", Annotations(highlights = listOf(h)))
            file.writeText(SyncCodec.encode(SyncState(mapOf(fp to palma))))
            repo.setSyncUri(Uri.fromFile(file).toString())

            app.sync.syncNow()
            assertEquals(null, app.sync.status.value.error)
            val local = repo.settings.first().library.first { it.uri == book }
            assertEquals(0.5f, local.progress)
            assertEquals("Palma", local.posDeviceName)
            // Other copies of the same file on this device may add their own notes: look for this one.
            assertEquals("с Palma", AnnotationStore(app, book).load().highlights.single { it.id == "h-palma" }.note)

            // Back on this device: read further, delete the note; the file gets both.
            Thread.sleep(6000)
            repo.touchBook(RecentBook(book, "Тестовая FB2", 7, 0.7f))
            val store = AnnotationStore(app, book)
            store.save(store.load().removeHighlight("h-palma"))
            app.sync.syncNow()
            val shared = SyncCodec.decode(file.readText()).books.getValue(fp)
            assertEquals(0.7f, shared.progress)
            assertTrue(shared.notes.highlights.none { it.id == "h-palma" })
            assertTrue("h-palma" in shared.notes.deleted)
        } finally {
            repo.setSyncUri(null)
            repo.removeBook(book)
            AnnotationStore(app, book).delete()
        }
    }
}
