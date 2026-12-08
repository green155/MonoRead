package com.inkreader.settings

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import androidx.datastore.preferences.core.floatPreferencesKey
import com.inkreader.display.DisplayMode
import com.inkreader.display.DisplayProfile
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore("settings")

data class Settings(
    val displayMode: DisplayMode = DisplayMode.AUTO,
    /** E-ink: full refresh every N page turns (0 = never). */
    val fullRefreshEvery: Int = 6,
    val recentBooks: List<RecentBook> = emptyList(),
    /** Text settings are kept per display profile: Palma and a phone need different sizes. */
    val text: Map<DisplayProfile, TextSettings> = DisplayProfile.entries.associateWith { TextSettings.default(it) },
    /** Language code selected text is translated into. */
    val translateTo: String = "ru",
)

/** Page colours. AUTO follows the phone's dark theme. SEPIA is offered on colour screens only. */
enum class PageTheme { AUTO, DAY, NIGHT, SEPIA }

data class TextSettings(val fontSizePt: Float, val marginDp: Int, val theme: PageTheme = PageTheme.AUTO) {
    companion object {
        fun default(p: DisplayProfile) = when (p) {
            DisplayProfile.EINK -> TextSettings(fontSizePt = 8f, marginDp = 12, theme = PageTheme.DAY)
            DisplayProfile.COLOR -> TextSettings(fontSizePt = 7f, marginDp = 16)
        }
    }
}

/** [progress] (0..1) restores the position when re-pagination changes page numbers. */
data class RecentBook(
    val uri: String,
    val title: String,
    val page: Int,
    val progress: Float = 0f,
    val author: String? = null,
)

class SettingsRepository(private val context: Context) {
    private object K {
        val displayMode = stringPreferencesKey("display_mode")
        val fullRefreshEvery = intPreferencesKey("full_refresh_every")
        val recent = stringPreferencesKey("recent_books")
        val translateTo = stringPreferencesKey("translate_to")
        fun fontSize(p: DisplayProfile) = floatPreferencesKey("font_size_${p.name}")
        fun margin(p: DisplayProfile) = intPreferencesKey("margin_${p.name}")
        fun theme(p: DisplayProfile) = stringPreferencesKey("theme_${p.name}")
    }

    val settings: Flow<Settings> = context.dataStore.data.map { p ->
        Settings(
            displayMode = p[K.displayMode]?.let { runCatching { DisplayMode.valueOf(it) }.getOrNull() }
                ?: DisplayMode.AUTO,
            fullRefreshEvery = p[K.fullRefreshEvery] ?: 6,
            recentBooks = decodeRecent(p[K.recent]),
            translateTo = p[K.translateTo] ?: "ru",
            text = DisplayProfile.entries.associateWith { prof ->
                val d = TextSettings.default(prof)
                TextSettings(
                    p[K.fontSize(prof)] ?: d.fontSizePt,
                    p[K.margin(prof)] ?: d.marginDp,
                    p[K.theme(prof)]?.let { runCatching { PageTheme.valueOf(it) }.getOrNull() } ?: d.theme,
                )
            },
        )
    }

    suspend fun setDisplayMode(mode: DisplayMode) =
        context.dataStore.edit { it[K.displayMode] = mode.name }

    suspend fun setTranslateTo(lang: String) =
        context.dataStore.edit { it[K.translateTo] = lang }

    suspend fun setFullRefreshEvery(n: Int) =
        context.dataStore.edit { it[K.fullRefreshEvery] = n.coerceIn(0, 50) }

    suspend fun setText(profile: DisplayProfile, t: TextSettings) = context.dataStore.edit {
        it[K.fontSize(profile)] = t.fontSizePt.coerceIn(4f, 24f)
        it[K.margin(profile)] = t.marginDp.coerceIn(0, 64)
        it[K.theme(profile)] = t.theme.name
    }

    /** Moves the book to the top of the recent list and stores its position. */
    suspend fun touchBook(book: RecentBook) = context.dataStore.edit { p ->
        val list = listOf(book) + decodeRecent(p[K.recent]).filter { it.uri != book.uri }
        p[K.recent] = encodeRecent(list.take(MAX_RECENT))
    }

    /** Adds a book opened from another app without losing a saved position. */
    suspend fun touchBookIfNew(uri: String, title: String) = context.dataStore.edit { p ->
        val list = decodeRecent(p[K.recent])
        val existing = list.firstOrNull { it.uri == uri } ?: RecentBook(uri, title, 0)
        p[K.recent] = encodeRecent((listOf(existing) + list.filter { it.uri != uri }).take(MAX_RECENT))
    }

    /** Removes a book from the recent list (the file itself is not touched). */
    suspend fun removeBook(uri: String) = context.dataStore.edit { p ->
        p[K.recent] = encodeRecent(decodeRecent(p[K.recent]).filter { it.uri != uri })
    }

    private fun encodeRecent(list: List<RecentBook>): String = org.json.JSONArray().apply {
        list.forEach { b ->
            put(org.json.JSONObject().apply {
                put("uri", b.uri); put("title", b.title); put("page", b.page)
                put("progress", b.progress.toDouble()); b.author?.let { put("author", it) }
            })
        }
    }.toString()

    private fun decodeRecent(s: String?): List<RecentBook> {
        if (s.isNullOrBlank()) return emptyList()
        if (s.trimStart().startsWith("[")) return runCatching {
            val arr = org.json.JSONArray(s)
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                RecentBook(
                    uri = o.getString("uri"), title = o.optString("title"), page = o.optInt("page"),
                    progress = o.optDouble("progress", 0.0).toFloat(),
                    author = o.optString("author").takeIf { it.isNotBlank() },
                )
            }
        }.getOrDefault(emptyList())
        // v0.1/0.2 tab-separated format
        return s.lines().mapNotNull { line ->
            val parts = line.split('\t', limit = 4)
            when (parts.size) {
                4 -> RecentBook(parts[3], parts[2], parts[0].toIntOrNull() ?: 0, parts[1].toFloatOrNull() ?: 0f)
                3 -> RecentBook(parts[2], parts[1], parts[0].toIntOrNull() ?: 0)
                else -> null
            }
        }
    }

    private companion object { const val MAX_RECENT = 30 }
}
