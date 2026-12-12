package com.inkreader.ai

import com.anthropic.client.AnthropicClient
import com.anthropic.client.okhttp.AnthropicOkHttpClient
import com.anthropic.errors.AnthropicServiceException
import com.anthropic.errors.AnthropicIoException
import com.anthropic.errors.PermissionDeniedException
import com.anthropic.errors.RateLimitException
import com.anthropic.errors.UnauthorizedException
import com.anthropic.models.beta.AnthropicBeta
import com.anthropic.models.beta.messages.BetaOutputConfig
import com.anthropic.models.beta.messages.MessageCreateParams
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext

/**
 * Questions about a passage of the book, answered by Claude with the user's own API key.
 * Only the passage, the text of the current page, the title and author leave the device.
 */
object ClaudeAssistant {
    const val MODEL = "claude-sonnet-5-5"
    private const val MAX_PAGE_CHARS = 6000

    /** What is being read: sent with every question. */
    data class Book(val title: String, val author: String?, val percent: Int, val pageText: String, val passage: String)

    data class Turn(val question: String, val answer: String)

    class Failure(message: String) : Exception(message)

    private var client: Pair<String, AnthropicClient>? = null

    /** Tests only: a local server in place of the API. */
    @androidx.annotation.VisibleForTesting
    var baseUrl: String? = null

    private fun client(key: String): AnthropicClient = synchronized(this) {
        val id = key + (baseUrl ?: "")
        client?.takeIf { it.first == id }?.second
            ?: AnthropicOkHttpClient.builder().apiKey(key).apply { baseUrl?.let { baseUrl(it) } }.build().also { client = id to it }
    }

    private fun system(b: Book) = buildString {
        append("Ты помощник внутри читалки электронных книг. ")
        append("Человек читает «").append(b.title.ifBlank { "без названия" }).append("»")
        b.author?.takeIf { it.isNotBlank() }?.let { append(", автор: ").append(it) }
        append(", сейчас примерно на ").append(b.percent).append("% книги. ")
        append("Он выделил фрагмент текста и спрашивает о нём.\n\n")
        append("Отвечай по-русски, коротко: обычно 2–5 предложений, без вступлений. ")
        append("Пиши простым текстом без markdown: экран читалки не показывает разметку. ")
        append("Объясняй смысл в контексте этой сцены: кто говорит и о ком, исторические и культурные реалии, ")
        append("устаревшие, диалектные и иностранные слова (с переводом). ")
        append("Не рассказывай, что произойдёт дальше в книге: никаких спойлеров дальше текущего места. ")
        append("Если из текста ответ неясен, так и скажи.")
    }

    private fun firstMessage(b: Book, question: String) = buildString {
        append("Текст текущей страницы:\n<page>\n").append(b.pageText.take(MAX_PAGE_CHARS)).append("\n</page>\n\n")
        append("Выделенный фрагмент: «").append(b.passage).append("»\n\n")
        append(question)
    }

    /**
     * Asks [question] about the passage, after the earlier [history] of this conversation.
     * [onText] gets the answer so far as it streams in. Returns the whole answer.
     */
    suspend fun ask(key: String, book: Book, history: List<Turn>, question: String, onText: (String) -> Unit): String =
        withContext(Dispatchers.IO) {
            val params = MessageCreateParams.builder()
                .model(MODEL)
                .maxTokens(4000L)
                .system(system(book))
                .outputConfig(BetaOutputConfig.builder().effort(BetaOutputConfig.Effort.LOW).build())
                // A refused request is retried on a fallback model chosen by the server.
                .addBeta(AnthropicBeta.SERVER_SIDE_FALLBACK_2026_07_01)
                .fallbacksDefault()
                .apply {
                    history.forEachIndexed { i, t ->
                        addUserMessage(if (i == 0) firstMessage(book, t.question) else t.question)
                        addAssistantMessage(t.answer)
                    }
                    addUserMessage(if (history.isEmpty()) firstMessage(book, question) else question)
                }
                .build()
            val out = StringBuilder()
            var refused = false
            try {
                client(key).beta().messages().createStreaming(params).use { stream ->
                    val it = stream.stream().iterator()
                    while (it.hasNext()) {
                        coroutineContext.ensureActive()
                        val event = it.next()
                        event.contentBlockDelta().flatMap { d -> d.delta().text() }.ifPresent { t ->
                            out.append(t.text()); onText(out.toString())
                        }
                        event.messageDelta().flatMap { d -> d.delta().stopReason() }.ifPresent { r ->
                            if (r.toString() == "refusal") refused = true
                        }
                    }
                }
            } catch (e: UnauthorizedException) {
                throw Failure("Ключ API не подходит. Проверьте его в настройках.")
            } catch (e: PermissionDeniedException) {
                throw Failure("У ключа нет доступа к модели.")
            } catch (e: RateLimitException) {
                throw Failure("Слишком много запросов. Подождите немного.")
            } catch (e: AnthropicIoException) {
                throw Failure("Нет связи с сервером Claude.")
            } catch (e: AnthropicServiceException) {
                throw Failure("Ошибка Claude (${e.statusCode()}): ${e.message?.take(200)}")
            }
            if (refused && out.isBlank()) throw Failure("Claude отказался отвечать на этот вопрос.")
            out.toString().trim()
        }
}
