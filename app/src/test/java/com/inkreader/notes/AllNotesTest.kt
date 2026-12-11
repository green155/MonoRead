package com.inkreader.notes

import com.inkreader.settings.Highlight
import com.inkreader.settings.RecentBook
import com.inkreader.ui.reader.parseGoTo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AllNotesTest {
    private val a = RecentBook("u:a", "Анна Каренина", 0, author = "Лев Толстой")
    private val b = RecentBook("u:b", "Junkie", 0)
    private val quotes = listOf(
        Quote(a, Highlight(id = "2", text = "Все счастливые семьи", page = 0, progress = 0.5f, note = "начало", updated = 2)),
        Quote(a, Highlight(id = "1", text = "Всё смешалось", page = 0, progress = 0.1f, updated = 1)),
        Quote(b, Highlight(id = "3", text = "Junk is not a kick", page = 0, progress = 0.3f, updated = 3)),
    )

    @Test fun filterBySearchAndBook() {
        assertEquals(1, AllNotes.filter(quotes, "НАЧАЛО", null).size)       // in the note
        assertEquals(2, AllNotes.filter(quotes, "толстой", null).size)      // by author
        assertEquals(1, AllNotes.filter(quotes, "", "u:b").size)
        assertEquals(0, AllNotes.filter(quotes, "kick", "u:a").size)
    }

    @Test fun markdownGroupsByBookInBookOrder() {
        val md = AllNotes.markdown(quotes) { "D" }
        assertTrue(md.startsWith("# Анна Каренина\n\n*Лев Толстой*\n"))
        assertTrue("book order", md.indexOf("Всё смешалось") < md.indexOf("Все счастливые"))
        assertTrue(md.contains("> Все счастливые семьи\n\nначало\n\n— 50%, D\n"))
        assertTrue(md.contains("# Junkie"))
    }

    @Test fun fileName() {
        assertEquals("Заметки — Анна Каренина.md", AllNotes.fileName(quotes.take(2)))
        assertEquals("Заметки MonoRead.md", AllNotes.fileName(quotes))
    }

    @Test fun goToParsing() {
        assertEquals(119, parseGoTo("120", 300))
        assertEquals(299, parseGoTo("1000", 300))
        assertEquals(0, parseGoTo("0", 300))
        assertEquals(150, parseGoTo("50%", 301))
        assertEquals(150, parseGoTo("50 %", 301))
        assertNull(parseGoTo("abc", 300))
        assertNull(parseGoTo("", 300))
    }
}
