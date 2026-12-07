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
)

data class TextSettings(val fontSizePt: Float, val marginDp: Int) {
    companion object {
        fun default(p: DisplayProfile) = when (p) {
            DisplayProfile.EINK -> TextSettings(fontSizePt = 10f, marginDp = 12)
            DisplayProfile.COLOR -> TextSettings(fontSizePt = 10f, marginDp = 16)
        }
    }
}

/** [progress] (0..1) restores the position when re-pagination changes page numbers. */
data class RecentBook(val uri: String, val title: String, val page: Int, val progress: Float = 0f)

class SettingsRepository(private val context: Context) {
    private object K {
        val displayMode = stringPreferencesKey("display_mode")
        val fullRefreshEvery = intPreferencesKey("full_refresh_every")
        val recent = stringPreferencesKey("recent_books")
        fun fontSize(p: DisplayProfile) = floatPreferencesKey("font_size_${p.name}")
        fun margin(p: DisplayProfile) = intPreferencesKey("margin_${p.name}")
    }

    val settings: Flow<Settings> = context.dataStore.data.map { p ->
        Settings(
            displayMode = p[K.displayMode]?.let { runCatching { DisplayMode.valueOf(it) }.getOrNull() }
                ?: DisplayMode.AUTO,
            fullRefreshEvery = p[K.fullRefreshEvery] ?: 6,
            recentBooks = decodeRecent(p[K.recent]),
            text = DisplayProfile.entries.associateWith { prof ->
                val d = TextSettings.default(prof)
                TextSettings(p[K.fontSize(prof)] ?: d.fontSizePt, p[K.margin(prof)] ?: d.marginDp)
            },
        )
    }

    suspend fun setDisplayMode(mode: DisplayMode) =
        context.dataStore.edit { it[K.displayMode] = mode.name }

    suspend fun setFullRefreshEvery(n: Int) =
        context.dataStore.edit { it[K.fullRefreshEvery] = n.coerceIn(0, 50) }

    suspend fun setText(profile: DisplayProfile, t: TextSettings) = context.dataStore.edit {
        it[K.fontSize(profile)] = t.fontSizePt.coerceIn(5f, 30f)
        it[K.margin(profile)] = t.marginDp.coerceIn(0, 64)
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

    // Simple line-based storage; replaced by Room in v0.1 library work.
    private fun encodeRecent(list: List<RecentBook>) =
        list.joinToString("\n") { "${it.page}\t${it.progress}\t${it.title.replace('\t', ' ').replace('\n', ' ')}\t${it.uri}" }

    private fun decodeRecent(s: String?): List<RecentBook> =
        s.orEmpty().lines().mapNotNull { line ->
            val parts = line.split('\t', limit = 4)
            when (parts.size) {
                4 -> RecentBook(parts[3], parts[2], parts[0].toIntOrNull() ?: 0, parts[1].toFloatOrNull() ?: 0f)
                3 -> RecentBook(parts[2], parts[1], parts[0].toIntOrNull() ?: 0)
                else -> null
            }
        }

    private companion object { const val MAX_RECENT = 30 }
}
