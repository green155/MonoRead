package com.inkreader

import com.inkreader.ai.ClaudeAssistant
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.ServerSocket
import kotlin.concurrent.thread

/**
 * The Anthropic SDK runs on the device: the request goes out and a streamed answer is read back.
 * A local server stands in for the API (the test device may have no internet).
 */
class AiDeviceTest {
    private fun sse(vararg events: Pair<String, String>) = events.joinToString("") { (e, d) -> "event: $e\ndata: $d\n\n" }

    @Test fun streamsAnswerOnDevice() {
        val body = sse(
            "message_start" to """{"type":"message_start","message":{"id":"msg_1","type":"message","role":"assistant","model":"claude-sonnet-5-5","content":[],"stop_reason":null,"stop_sequence":null,"usage":{"input_tokens":10,"output_tokens":1}}}""",
            "content_block_start" to """{"type":"content_block_start","index":0,"content_block":{"type":"text","text":""}}""",
            "content_block_delta" to """{"type":"content_block_delta","index":0,"delta":{"type":"text_delta","text":"Dziegieć — "}}""",
            "content_block_delta" to """{"type":"content_block_delta","index":0,"delta":{"type":"text_delta","text":"дёготь."}}""",
            "content_block_stop" to """{"type":"content_block_stop","index":0}""",
            "message_delta" to """{"type":"message_delta","delta":{"stop_reason":"end_turn","stop_sequence":null},"usage":{"output_tokens":5}}""",
            "message_stop" to """{"type":"message_stop"}""",
        ).toByteArray()
        val server = ServerSocket(0)
        var request = ""
        thread {
            server.accept().use { s ->
                val input = s.getInputStream()
                val raw = java.io.ByteArrayOutputStream()
                while (!raw.toString("UTF-8").contains("\r\n\r\n")) { val c = input.read(); if (c < 0) break; raw.write(c) }
                val head = raw.toString("UTF-8")
                val len = Regex("(?i)content-length:\\s*(\\d+)").find(head)?.groupValues?.get(1)?.toInt() ?: 0
                val bodyIn = ByteArray(len); var n = 0
                while (n < len) { val r = input.read(bodyIn, n, len - n); if (r < 0) break; n += r }
                request = head + String(bodyIn, 0, n, Charsets.UTF_8)
                s.getOutputStream().apply {
                    write("HTTP/1.1 200 OK\r\nContent-Type: text/event-stream\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n".toByteArray())
                    write(body); flush()
                }
            }
        }
        ClaudeAssistant.baseUrl = "http://127.0.0.1:${server.localPort}"
        val seen = mutableListOf<String>()
        try {
            val book = ClaudeAssistant.Book("Огнём и мечом", "Генрик Сенкевич", 12, "Текст страницы.", "dziegciem")
            val answer = runBlocking { ClaudeAssistant.ask("sk-ant-test", book, emptyList(), "Объясни этот фрагмент.") { seen += it } }
            assertEquals("Dziegieć — дёготь.", answer)
            assertEquals(listOf("Dziegieć — ", "Dziegieć — дёготь."), seen)
            android.util.Log.i("AITEST", request)
            assertTrue(request, request.contains("\"model\":\"claude-sonnet-5-5\""))
            assertTrue(request, request.contains("server-side-fallback-2026-07-01"))
            assertTrue(request, request.contains("dziegciem"))
        } finally {
            ClaudeAssistant.baseUrl = null
            server.close()
        }
    }
}
