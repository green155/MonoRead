package com.inkreader.settings

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import androidx.datastore.preferences.core.floatPreferencesKey
import com.inkreader.display.DisplayMode
import com.inkreader.display.DisplayProfile
import com.inkreader.sync.Device
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore("settings")

data class Settings(
    val displayMode: DisplayMode = DisplayMode.AUTO,
    /** E-ink: full refresh every N page turns (0 = never). */
    val fullRefreshEvery: Int = 6,
    /** Every book in the library, unordered. */
    val library: List<RecentBook> = emptyList(),
    /** Text settings are kept per display profile: Palma and a phone need different sizes. */
    val text: Map<DisplayProfile, TextSettings> = DisplayProfile.entries.associateWith { TextSettings.default(it) },
    /** Language code selected text is translated into. */
    val translateTo: String = "ru",
    /** Folders (document tree URIs) scanned for books. */
    val folders: List<String> = emptyList(),
    /** The shared sync file (a document in Google Drive or another cloud app), or null. */
    val syncUri: String? = null,
    /** Synced through the app's own hidden folder in the user's Google Drive (signed in). */
    val syncDrive: Boolean = false,
    /** The Google account the Drive sync is signed in with, for display. */
    val syncAccount: String? = null,
) {
    /** Last opened books, newest first. */
    val recent: List<RecentBook> get() = library.filter { it.opened > 0 }.sortedByDescending { it.opened }.take(RECENT_COUNT)

    companion object { const val RECENT_COUNT = 8 }
}

/** Page colours. AUTO follows the phone's dark theme. SEPIA is offered on colour screens only. */
enum class PageTheme { AUTO, DAY, NIGHT, SEPIA }

/**
 * [lineSpacing]: line height in ems; [font]: a [com.inkreader.engine.BookFonts] id ("book" keeps
 * the book's own fonts); [justify]: paragraphs justified, or aligned left.
 */
data class TextSettings(
    val fontSizePt: Float,
    val marginDp: Int,
    val theme: PageTheme = PageTheme.AUTO,
    val lineSpacing: Float = 1.4f,
    val font: String = "book",
    val justify: Boolean = true,
) {
    companion object {
        fun default(p: DisplayProfile) = when (p) {
            DisplayProfile.EINK -> TextSettings(fontSizePt = 8f, marginDp = 12, theme = PageTheme.DAY)
            DisplayProfile.COLOR -> TextSettings(fontSizePt = 7f, marginDp = 16)
        }
    }
}

/**
 * A book in the library. [progress] (0..1) restores the position when re-pagination changes
 * page numbers. [opened] is when it was last opened (0 = never, or removed from the recent list),
 * [added] when it entered the library. [scanned]: title, author and cover were read from the file.
 */
data class RecentBook(
    val uri: String,
    val title: String,
    val page: Int,
    val progress: Float = 0f,
    val author: String? = null,
    val opened: Long = 0,
    val added: Long = 0,
    val scanned: Boolean = false,
    /** Content fingerprint: the same book on another device has the same one. */
    val fp: String? = null,
    /** When the position last changed, and on which device (for sync). */
    val posAt: Long = 0,
    val posDevice: String = "",
    val posDeviceName: String = "",
)

class SettingsRepository(private val context: Context) {
    private object K {
        val displayMode = stringPreferencesKey("display_mode")
        val fullRefreshEvery = intPreferencesKey("full_refresh_every")
        val recent = stringPreferencesKey("recent_books")
        val translateTo = stringPreferencesKey("translate_to")
        val folders = stringSetPreferencesKey("library_folders")
        /** Books removed by hand: a folder rescan doesn't bring them back. */
        val ignored = stringSetPreferencesKey("library_ignored")
        val syncUri = stringPreferencesKey("sync_uri")
        val syncDrive = booleanPreferencesKey("sync_drive")
        val syncAccount = stringPreferencesKey("sync_account")
        fun fontSize(p: DisplayProfile) = floatPreferencesKey("font_size_${p.name}")
        fun margin(p: DisplayProfile) = intPreferencesKey("margin_${p.name}")
        fun theme(p: DisplayProfile) = stringPreferencesKey("theme_${p.name}")
        fun lineSpacing(p: DisplayProfile) = floatPreferencesKey("line_spacing_${p.name}")
        fun font(p: DisplayProfile) = stringPreferencesKey("font_${p.name}")
        fun justify(p: DisplayProfile) = booleanPreferencesKey("justify_${p.name}")
    }

    val settings: Flow<Settings> = context.dataStore.data.map { p ->
        Settings(
            displayMode = p[K.displayMode]?.let { runCatching { DisplayMode.valueOf(it) }.getOrNull() }
                ?: DisplayMode.AUTO,
            fullRefreshEvery = p[K.fullRefreshEvery] ?: 6,
            library = decodeRecent(p[K.recent]),
            folders = p[K.folders].orEmpty().sorted(),
            syncUri = p[K.syncUri],
            syncDrive = p[K.syncDrive] ?: false,
            syncAccount = p[K.syncAccount],
            translateTo = p[K.translateTo] ?: "ru",
            text = DisplayProfile.entries.associateWith { prof ->
                val d = TextSettings.default(prof)
                TextSettings(
                    p[K.fontSize(prof)] ?: d.fontSizePt,
                    p[K.margin(prof)] ?: d.marginDp,
                    p[K.theme(prof)]?.let { runCatching { PageTheme.valueOf(it) }.getOrNull() } ?: d.theme,
                    p[K.lineSpacing(prof)] ?: d.lineSpacing,
                    p[K.font(prof)] ?: d.font,
                    p[K.justify(prof)] ?: d.justify,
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
        it[K.lineSpacing(profile)] = ((t.lineSpacing * 10).roundToInt() / 10f).coerceIn(1.0f, 2.5f)
        it[K.font(profile)] = t.font
        it[K.justify(profile)] = t.justify
    }

    /** Stores the reading position and marks the book as just opened. */
    suspend fun touchBook(book: RecentBook) = context.dataStore.edit { p ->
        val list = decodeRecent(p[K.recent])
        val old = list.firstOrNull { it.uri == book.uri }
        val now = System.currentTimeMillis()
        // The sync position time moves only when the reader actually moved: merely opening a
        // book on a stale device must not beat the newer position from the other one.
        val moved = old == null || old.page != book.page || kotlin.math.abs(old.progress - book.progress) > 1e-4f
        val updated = book.copy(
            opened = now,
            added = old?.added?.takeIf { it > 0 } ?: now,
            scanned = true,
            author = book.author ?: old?.author,
            fp = book.fp ?: old?.fp,
            posAt = if (moved) now else old!!.posAt,
            posDevice = if (moved) Device.id(context) else old!!.posDevice,
            posDeviceName = if (moved) Device.name else old!!.posDeviceName,
        )
        p[K.recent] = encodeRecent(list.filter { it.uri != book.uri } + updated)
    }

    /** Adds a book opened from another app or the picker without losing a saved position. */
    suspend fun touchBookIfNew(uri: String, title: String) = addBooks(listOf(uri to title))

    /** Adds books not yet in the library (title = file name until the file is scanned). */
    suspend fun addBooks(books: List<Pair<String, String>>, fromFolder: Boolean = false) = context.dataStore.edit { p ->
        val list = decodeRecent(p[K.recent])
        val have = list.mapTo(HashSet()) { it.uri }
        val ignored = p[K.ignored].orEmpty()
        val now = System.currentTimeMillis()
        val fresh = books.filter { (uri, _) -> uri !in have && !(fromFolder && uri in ignored) }
            .distinctBy { it.first }
            .map { (uri, name) -> RecentBook(uri, titleFromFileName(name), 0, added = now) }
        if (fresh.isNotEmpty()) p[K.recent] = encodeRecent(list + fresh)
        // Added by hand: a book removed earlier is welcome back in folder rescans.
        if (!fromFolder) p[K.ignored]?.let { ig -> p[K.ignored] = ig - books.map { it.first }.toSet() }
    }

    /** Title and author read from the file by the library scanner. */
    suspend fun setScanned(uri: String, title: String?, author: String?) = context.dataStore.edit { p ->
        p[K.recent] = encodeRecent(decodeRecent(p[K.recent]).map {
            if (it.uri != uri) it else it.copy(title = title?.takeIf { t -> t.isNotBlank() } ?: it.title, author = author ?: it.author, scanned = true)
        })
    }

    suspend fun setFingerprint(uri: String, fp: String) = context.dataStore.edit { p ->
        p[K.recent] = encodeRecent(decodeRecent(p[K.recent]).map { if (it.uri == uri) it.copy(fp = fp) else it })
    }

    /**
     * Takes positions that are newer on another device. [positions]: fingerprint -> book from
     * the sync file. The book also moves up in "recent" (it was read there).
     */
    /** [positions]: by book uri, the furthest shared position; taken if it is further than here. */
    suspend fun applySyncedPositions(positions: Map<String, RecentBook>) = context.dataStore.edit { p ->
        p[K.recent] = encodeRecent(decodeRecent(p[K.recent]).map { b ->
            val r = positions[b.uri]
            if (r == null || r.progress < b.progress || (r.progress == b.progress && r.posAt <= b.posAt)) b
            else b.copy(
                progress = r.progress, page = r.page, posAt = r.posAt, posDevice = r.posDevice,
                posDeviceName = r.posDeviceName, opened = maxOf(b.opened, r.posAt),
                author = b.author ?: r.author,
            )
        })
    }

    suspend fun setSyncUri(uri: String?) = context.dataStore.edit {
        if (uri == null) it.remove(K.syncUri) else { it[K.syncUri] = uri; it[K.syncDrive] = false }
    }

    /** Turns the Google Drive sync on (with the account's name, if known) or off. */
    suspend fun setSyncDrive(on: Boolean, account: String? = null) = context.dataStore.edit {
        it[K.syncDrive] = on
        if (on) it.remove(K.syncUri)
        if (account != null) it[K.syncAccount] = account else if (!on) it.remove(K.syncAccount)
    }

    /** Removes a book from the recent list only; it stays in the library. */
    suspend fun forgetRecent(uri: String) = context.dataStore.edit { p ->
        p[K.recent] = encodeRecent(decodeRecent(p[K.recent]).map { if (it.uri == uri) it.copy(opened = 0) else it })
    }

    suspend fun addFolder(tree: String) = context.dataStore.edit { it[K.folders] = it[K.folders].orEmpty() + tree }

    suspend fun removeFolder(tree: String) = context.dataStore.edit { it[K.folders] = it[K.folders].orEmpty() - tree }

    /** Removes a book from the library (the file itself is not touched). */
    suspend fun removeBook(uri: String) = context.dataStore.edit { p ->
        p[K.recent] = encodeRecent(decodeRecent(p[K.recent]).filter { it.uri != uri })
        p[K.ignored] = p[K.ignored].orEmpty() + uri
    }

    private fun encodeRecent(list: List<RecentBook>): String = org.json.JSONArray().apply {
        list.forEach { b ->
            put(org.json.JSONObject().apply {
                put("uri", b.uri); put("title", b.title); put("page", b.page)
                put("progress", b.progress.toDouble()); b.author?.let { put("author", it) }
                put("opened", b.opened); put("added", b.added); put("scanned", b.scanned)
                b.fp?.let { put("fp", it) }
                put("posAt", b.posAt); put("posDevice", b.posDevice); put("posDeviceName", b.posDeviceName)
            })
        }
    }.toString()

    private fun decodeRecent(s: String?): List<RecentBook> {
        if (s.isNullOrBlank()) return emptyList()
        if (s.trimStart().startsWith("[")) return runCatching {
            val arr = org.json.JSONArray(s)
            // Before v0.6 the list was "recent, newest first" without timestamps: keep that order.
            val legacyBase = System.currentTimeMillis() - 1000L * arr.length()
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                val legacy = !o.has("opened")
                RecentBook(
                    uri = o.getString("uri"), title = o.optString("title"), page = o.optInt("page"),
                    progress = o.optDouble("progress", 0.0).toFloat(),
                    author = o.optString("author").takeIf { it.isNotBlank() },
                    opened = if (legacy) legacyBase + 1000L * (arr.length() - i) else o.optLong("opened"),
                    added = if (legacy) legacyBase else o.optLong("added"),
                    scanned = if (legacy) true else o.optBoolean("scanned"),
                    fp = o.optString("fp").takeIf { it.isNotBlank() },
                    posAt = o.optLong("posAt"),
                    posDevice = o.optString("posDevice"),
                    posDeviceName = o.optString("posDeviceName"),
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

    private companion object {
        /** "Theroux, Paul - Kowloon Tong.fb2.zip" -> "Theroux, Paul - Kowloon Tong". */
        fun titleFromFileName(name: String): String {
            val lower = name.lowercase()
            val ext = com.inkreader.engine.BookFormat.entries.flatMap { it.extensions }
                .filter { lower.endsWith(".$it") }.maxByOrNull { it.length }
            return if (ext != null) name.dropLast(ext.length + 1) else name
        }
    }
}
