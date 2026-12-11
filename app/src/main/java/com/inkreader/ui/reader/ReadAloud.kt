package com.inkreader.ui.reader

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.Locale
import kotlin.coroutines.resume

/**
 * Reads pages aloud with the system's text-to-speech. One page at a time: [speakPage]
 * returns when the page has been read (true) or the engine failed (false); cancelling the
 * call stops the voice.
 */
class ReadAloud(context: Context) {
    private val ready = CompletableDeferred<Boolean>()
    private val tts = TextToSpeech(context.applicationContext) { status -> ready.complete(status == TextToSpeech.SUCCESS) }
    @Volatile var rate = 1.0f

    suspend fun available(): Boolean = ready.await()

    suspend fun speakPage(text: String): Boolean {
        if (!ready.await()) return false
        val chunks = chunks(text)
        if (chunks.isEmpty()) return true
        tts.language = languageOf(text)
        tts.setSpeechRate(rate)
        return suspendCancellableCoroutine { cont ->
            val last = "p${System.nanoTime()}-${chunks.lastIndex}"
            tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(id: String?) {}
                override fun onDone(id: String?) { if (id == last && cont.isActive) cont.resume(true) }
                @Deprecated("Deprecated in Java")
                override fun onError(id: String?) { if (cont.isActive) cont.resume(false) }
                override fun onError(id: String?, code: Int) { if (cont.isActive) cont.resume(false) }
            })
            chunks.forEachIndexed { i, c ->
                val id = if (i == chunks.lastIndex) last else "c$i"
                tts.speak(c, if (i == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD, null, id)
            }
            cont.invokeOnCancellation { tts.stop() }
        }
    }

    fun stop() { tts.stop() }
    fun shutdown() { tts.stop(); tts.shutdown() }

    /** Russian if the text is mostly Cyrillic, else English when the engine has it, else the phone's language. */
    private fun languageOf(text: String): Locale {
        val letters = text.filter { it.isLetter() }
        val cyr = letters.count { it in 'Ѐ'..'ӿ' }
        val want = if (letters.isNotEmpty() && cyr * 2 > letters.length) Locale("ru") else Locale.ENGLISH
        return if (tts.isLanguageAvailable(want) >= TextToSpeech.LANG_AVAILABLE) want else Locale.getDefault()
    }

    companion object {
        /** Page text joined into lines of prose (words hyphenated at line ends rejoined), split under the engine's limit. */
        fun chunks(text: String): List<String> {
            val prose = text.replace(Regex("(\\p{L})[-­]\\n(\\p{Ll})"), "$1$2").replace(Regex("\\s+"), " ").trim()
            if (prose.isEmpty()) return emptyList()
            val max = minOf(runCatching { TextToSpeech.getMaxSpeechInputLength() }.getOrDefault(3000), 3000).coerceAtLeast(500)
            val out = mutableListOf<String>()
            val cur = StringBuilder()
            for (s in prose.split(Regex("(?<=[.!?…])\\s+"))) {
                if (cur.isNotEmpty() && cur.length + s.length + 1 > max) { out += cur.toString(); cur.clear() }
                if (s.length > max) { s.chunked(max).forEach { out += it }; continue }
                if (cur.isNotEmpty()) cur.append(' ')
                cur.append(s)
            }
            if (cur.isNotEmpty()) out += cur.toString()
            return out
        }
    }
}
