package com.inkreader.settings

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.inkreader.display.DisplayMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore("settings")

data class Settings(
    val displayMode: DisplayMode = DisplayMode.AUTO,
    /** E-ink: full refresh every N page turns (0 = never). */
    val fullRefreshEvery: Int = 6,
    val recentBooks: List<RecentBook> = emptyList(),
)

data class RecentBook(val uri: String, val title: String, val page: Int)

class SettingsRepository(private val context: Context) {
    private object K {
        val displayMode = stringPreferencesKey("display_mode")
        val fullRefreshEvery = intPreferencesKey("full_refresh_every")
        val recent = stringPreferencesKey("recent_books")
    }

    val settings: Flow<Settings> = context.dataStore.data.map { p ->
        Settings(
            displayMode = p[K.displayMode]?.let { runCatching { DisplayMode.valueOf(it) }.getOrNull() }
                ?: DisplayMode.AUTO,
            fullRefreshEvery = p[K.fullRefreshEvery] ?: 6,
            recentBooks = decodeRecent(p[K.recent]),
        )
    }

    suspend fun setDisplayMode(mode: DisplayMode) =
        context.dataStore.edit { it[K.displayMode] = mode.name }

    suspend fun setFullRefreshEvery(n: Int) =
        context.dataStore.edit { it[K.fullRefreshEvery] = n.coerceIn(0, 50) }

    /** Moves the book to the top of the recent list and stores its position. */
    suspend fun touchBook(book: RecentBook) = context.dataStore.edit { p ->
        val list = listOf(book) + decodeRecent(p[K.recent]).filter { it.uri != book.uri }
        p[K.recent] = encodeRecent(list.take(MAX_RECENT))
    }

    // Simple line-based storage; replaced by Room in v0.1 library work.
    private fun encodeRecent(list: List<RecentBook>) =
        list.joinToString("\n") { "${it.page}\t${it.title.replace('\t', ' ').replace('\n', ' ')}\t${it.uri}" }

    private fun decodeRecent(s: String?): List<RecentBook> =
        s.orEmpty().lines().mapNotNull { line ->
            val parts = line.split('\t', limit = 3)
            if (parts.size == 3) RecentBook(parts[2], parts[1], parts[0].toIntOrNull() ?: 0) else null
        }

    private companion object { const val MAX_RECENT = 30 }
}
