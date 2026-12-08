package com.inkreader.translate

import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Translation shown in a card inside the reader. Uses Google Translate's public web
 * endpoint (the one the translate.google.com page uses): no key, same quality as the app,
 * dictionary variants for single words. Needs the network; the card offers the
 * Google Translate app as a fallback.
 */
object Translator {
    /** [dict]: part of speech to its translations, for single words. */
    data class Result(
        val source: String,
        val sourceLang: String,
        val targetLang: String,
        val translation: String,
        val dict: List<Pair<String, List<String>>>,
    )

    /** Longer passages go to the app: a GET request can't carry them. */
    const val MAX_CHARS = 1500

    val languages = listOf("ru" to "Русский", "uk" to "Українська", "en" to "English", "pl" to "Polski", "de" to "Deutsch")

    private val cache = LruCache<String, Result>(64)

    suspend fun translate(text: String, to: String): Result = withContext(Dispatchers.IO) {
        val key = "$to\u0000$text"
        cache.get(key) ?: run {
            var r = request(text, to)
            // Text already in the target language (a Russian book, Russian target): translate to the other one.
            if (r.sourceLang == to) r = request(text, if (to == "en") "ru" else "en")
            r.also { cache.put(key, it) }
        }
    }

    private fun request(text: String, to: String): Result {
        val url = URL(
            "https://translate.googleapis.com/translate_a/single?client=gtx&sl=auto&tl=$to&hl=$to&dt=t&dt=bd&dj=1&q=" +
                URLEncoder.encode(text, "UTF-8"),
        )
        val conn = url.openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 8000
            conn.readTimeout = 8000
            conn.setRequestProperty("User-Agent", "Mozilla/5.0")
            if (conn.responseCode != 200) throw IOException("HTTP ${conn.responseCode}")
            return parse(text, to, conn.inputStream.bufferedReader().readText())
        } finally {
            conn.disconnect()
        }
    }

    /** Parses the `dj=1` JSON form: {sentences:[{trans}], dict:[{pos, terms}], src}. */
    fun parse(source: String, to: String, json: String): Result {
        val o = JSONObject(json)
        val sentences = o.optJSONArray("sentences")
        val translation = buildString {
            if (sentences != null) for (i in 0 until sentences.length()) append(sentences.getJSONObject(i).optString("trans"))
        }.trim()
        val dict = mutableListOf<Pair<String, List<String>>>()
        o.optJSONArray("dict")?.let { arr ->
            for (i in 0 until arr.length()) {
                val d = arr.getJSONObject(i)
                val terms = d.optJSONArray("terms") ?: continue
                val list = (0 until terms.length()).map { terms.getString(it) }.take(8)
                if (list.isNotEmpty()) dict += d.optString("pos") to list
            }
        }
        if (translation.isEmpty() && dict.isEmpty()) throw IOException("empty translation")
        return Result(source, o.optString("src"), to, translation, dict)
    }
}
