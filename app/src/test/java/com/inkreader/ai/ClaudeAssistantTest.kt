package com.inkreader.ai

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Builds a real request; with a wrong key the server answers 401, shown as a plain message. */
class ClaudeAssistantTest {
    @Test fun wrongKeyIsExplained() {
        assumeTrue(System.getenv("MONOREAD_NET_TESTS") == "1")
        val book = ClaudeAssistant.Book("Огнём и мечом", "Генрик Сенкевич", 12, "Текст страницы.", "dziegciem")
        val msg = try {
            runBlocking { ClaudeAssistant.ask("sk-ant-invalid", book, emptyList(), "Объясни этот фрагмент.") {} }
            "no error"
        } catch (e: ClaudeAssistant.Failure) { e.message }
        assertEquals("Ключ API не подходит. Проверьте его в настройках.", msg)
    }
}
