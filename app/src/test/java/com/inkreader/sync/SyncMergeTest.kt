package com.inkreader.sync

import com.inkreader.settings.Annotations
import com.inkreader.settings.Bookmark
import com.inkreader.settings.Highlight
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncMergeTest {
    private val now = System.currentTimeMillis()

    private fun book(progress: Float, posAt: Long, notes: Annotations = Annotations(), device: String = "phone") =
        SyncBook("fp", "Яма", "Куприн", progress, (progress * 100).toInt(), posAt, device, device, notes)

    @Test fun furtherPositionWinsEvenIfOlder() {
        val palma = book(0.5f, now - 1000, device = "palma")
        val phone = book(0.2f, now, device = "phone")
        assertEquals(0.5f, SyncMerge.mergeBook(phone, palma).progress)
        assertEquals(0.5f, SyncMerge.mergeBook(palma, phone).progress)
    }

    @Test fun newerPositionWins() {
        val phone = book(0.2f, now - 1000, device = "phone")
        val palma = book(0.5f, now, device = "palma")
        val m = SyncMerge.mergeBook(phone, palma)
        assertEquals(0.5f, m.progress)
        assertEquals("palma", m.posDevice)
        assertEquals(m, SyncMerge.mergeBook(palma, phone).copy(notes = m.notes))
    }

    @Test fun notesAreUnited() {
        val a = Annotations(bookmarks = listOf(Bookmark("b1", 1, 0.1f, "", now - 10)))
        val b = Annotations(highlights = listOf(Highlight("h1", "текст", 2, 0.2f, created = now - 5)))
        val m = SyncMerge.mergeNotes(a, b)
        assertEquals(listOf("b1"), m.bookmarks.map { it.id })
        assertEquals(listOf("h1"), m.highlights.map { it.id })
    }

    @Test fun deletionBeatsOlderCopyButNotLaterEdit() {
        val h = Highlight("h1", "текст", 2, 0.2f, created = now - 100)
        val deletedHere = Annotations(deleted = mapOf("h1" to now - 50))
        val keptThere = Annotations(highlights = listOf(h))
        assertTrue(SyncMerge.mergeNotes(deletedHere, keptThere).highlights.isEmpty())
        assertTrue(SyncMerge.mergeNotes(keptThere, deletedHere).highlights.isEmpty())

        val editedLater = Annotations(highlights = listOf(h.copy(note = "заметка", updated = now - 10)))
        assertEquals("заметка", SyncMerge.mergeNotes(deletedHere, editedLater).highlights.single().note)
    }

    @Test fun laterNoteEditWins() {
        val h = Highlight("h1", "текст", 2, 0.2f, created = now - 100)
        val a = Annotations(highlights = listOf(h.copy(note = "старая", updated = now - 50)))
        val b = Annotations(highlights = listOf(h.copy(note = "новая", updated = now - 10)))
        assertEquals("новая", SyncMerge.mergeNotes(a, b).highlights.single().note)
        assertEquals("новая", SyncMerge.mergeNotes(b, a).highlights.single().note)
    }

    @Test fun booksFromBothSidesAreKept() {
        val a = SyncState(mapOf("x" to book(0.1f, now).copy(fp = "x")))
        val b = SyncState(mapOf("y" to book(0.3f, now).copy(fp = "y")))
        assertEquals(setOf("x", "y"), SyncMerge.merge(a, b).books.keys)
    }

    @Test fun differentFileOfTheSameBookMatchesByTitle() {
        val s = book(0.4f, now).copy(fp = "palma-fp", title = "Anthony Kiedis-Scar_Tissue-2004eng")
        assertTrue(SyncMerge.sameBook(s, "phone-fp", "Anthony Kiedis - Scar Tissue 2004eng", null))
        assertTrue(SyncMerge.sameBook(s, "palma-fp", "другое", null))
        assertTrue(!SyncMerge.sameBook(s, "phone-fp", "Scar Tissue", null))
        assertTrue(!SyncMerge.sameBook(s, "phone-fp", "Anthony Kiedis-Scar_Tissue-2004eng", "Другой Автор"))
    }

    @Test fun laterShelfAndCollectionsWinIndependentlyOfPosition() {
        val palma = book(0.5f, now - 1000, device = "palma").copy(shelf = "done", collections = listOf("Классика"), metaAt = now - 5000)
        val phone = book(0.2f, now, device = "phone").copy(shelf = "", collections = listOf("Россия"), metaAt = now)
        val m = SyncMerge.mergeBook(palma, phone)
        assertEquals(0.5f, m.progress)
        assertEquals(listOf("Россия"), m.collections)
        assertEquals(now, m.metaAt)
        val back = SyncCodec.decode(SyncCodec.encode(SyncState(mapOf("fp" to m)))).books.getValue("fp")
        assertEquals(m.collections, back.collections)
        assertEquals(m.metaAt, back.metaAt)
    }
}
