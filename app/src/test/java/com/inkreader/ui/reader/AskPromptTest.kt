package com.inkreader.ui.reader

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AskPromptTest {
    @Test fun promptCarriesBookPassageAndPage() {
        val p = TextActions.askPrompt("Огнём и мечом", "Генрик Сенкевич", 12, "x".repeat(5000), "dziegciem")
        assertTrue(p.contains("«Огнём и мечом» (Генрик Сенкевич)"))
        assertTrue(p.contains("примерно на 12%"))
        assertTrue(p.contains("Фрагмент: «dziegciem»"))
        assertTrue(p.contains("Не рассказывай, что будет дальше"))
        assertTrue("page text is cut", p.length < 3600)
    }

    @Test fun noPageNoAuthor() {
        val p = TextActions.askPrompt("", null, 0, "  ", "слово")
        assertTrue(p.startsWith("Я читаю «книгу», "))
        assertFalse(p.contains("Текст страницы"))
    }
}
