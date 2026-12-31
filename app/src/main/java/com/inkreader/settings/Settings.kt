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
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore("settings")

data class Settings(
    val displayMode: DisplayMode = DisplayMode.AUTO,
    /** E-ink: full refresh every N page turns (0 = never). */
    val fullRefreshEvery: Int = 0,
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
    val tapZones: TapZones = TapZones.CENTER,
    /** Mirror the zones left-right (for the left hand). */
    val leftHanded: Boolean = false,
    /** Volume up turns forward instead of back. */
    val invertVolume: Boolean = false,
    /** Library rows with covers, or a plain list (draws faster on e-ink). */
    val covers: Boolean = true,
    /** Named text looks the user saved, per display profile. */
    val presets: Map<DisplayProfile, List<Preset>> = emptyMap(),
    /**
     * While reading, minutes the screen stays on after the last page turn, per profile:
     * 0 = the phone's own timeout, [AWAKE_ALWAYS] = never off while a book is open.
     */
    val awake: Map<DisplayProfile, Int> = DisplayProfile.entries.associateWith { defaultAwake(it) },
) {
    /** Every collection name in use, sorted. */
    val collections: List<String> get() = library.flatMap { it.collections }.distinct().sortedBy { it.lowercase() }

    /** Last opened books, newest first. */
    val recent: List<RecentBook> get() = library.filter { it.opened > 0 }.sortedByDescending { it.opened }.take(RECENT_COUNT)

    companion object {
        const val AWAKE_ALWAYS = -1
        val AWAKE_CHOICES = listOf(0, 5, 10, 30, AWAKE_ALWAYS)
        fun defaultAwake(p: DisplayProfile) = if (p == DisplayProfile.COLOR) 10 else 0
        const val RECENT_COUNT = 8
    }
}

/** Page colours. AUTO follows the phone's dark theme. SEPIA is offered on colour screens only. */
enum class PageTheme { AUTO, DAY, NIGHT, SEPIA }

/** Text colour of the night theme (steps of brightness on e-ink); the background is always pure black. */
enum class NightTone { GREY, WARM, AMBER }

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
    /** 0..3: thin fonts drawn darker (and bolder from 2) — pale text on e-ink. */
    val darkness: Int = 0,
    /** First-line indent of paragraphs. */
    val indent: Boolean = false,
    /** Words broken at line ends (MuPDF's own hyphenation tables, by the book's language). */
    val hyphens: Boolean = true,
    /** PDF and other fixed pages: white margins cut off, the text drawn larger. */
    val crop: Boolean = false,
    val nightTone: NightTone = NightTone.GREY,
) {
    companion object {
        const val MAX_DARKNESS = 3
        fun default(p: DisplayProfile) = when (p) {
            DisplayProfile.EINK -> TextSettings(fontSizePt = 8f, marginDp = 12, theme = PageTheme.DAY, darkness = 1, font = "literata")
            DisplayProfile.COLOR -> TextSettings(fontSizePt = 7f, marginDp = 16, font = "literata")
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
    /** Set by hand: [SHELF_WANT], [SHELF_DONE] or "" (status follows the progress). */
    val shelf: String = "",
    /** The user's collections this book is in. */
    val collections: List<String> = emptyList(),
    /** 0 = not rated, 1..5. */
    val rating: Int = 0,
    val review: String = "",
    /** When [shelf], [collections], [rating] or [review] last changed (for sync: the later change wins). */
    val metaAt: Long = 0,
    /** Series from the book's metadata ("" = none) and the number in it (0 = unknown). */
    val series: String = "",
    val seriesNo: Float = 0f,
    /** Which metadata the scanner has read: [META_VERSION] once series are known too. */
    val metaVer: Int = 0,
) {
    val started get() = progress > 0f || page > 0
    val status: Shelf get() = when {
        shelf == SHELF_DONE || progress >= 0.995f -> Shelf.DONE
        started -> Shelf.READING
        shelf == SHELF_WANT -> Shelf.WANT
        else -> Shelf.NONE
    }

    companion object {
        const val META_VERSION = 1
        const val SHELF_WANT = "want"
        const val SHELF_DONE = "done"
    }
}

/** A saved look: everything in [text] but the page theme and cropping, which stay as they are. */
data class Preset(val name: String, val text: TextSettings) {
    fun applyTo(t: TextSettings) = this.text.copy(theme = t.theme, crop = t.crop, nightTone = t.nightTone)

    companion object {
        fun encode(list: List<Preset>): String = org.json.JSONArray().apply {
            list.forEach { p ->
                put(org.json.JSONObject().put("name", p.name).put("size", p.text.fontSizePt.toDouble()).put("margin", p.text.marginDp)
                    .put("spacing", p.text.lineSpacing.toDouble()).put("font", p.text.font).put("justify", p.text.justify)
                    .put("darkness", p.text.darkness).put("indent", p.text.indent).put("hyphens", p.text.hyphens))
            }
        }.toString()

        fun decode(s: String?, profile: DisplayProfile): List<Preset> = runCatching {
            val a = org.json.JSONArray(s ?: return emptyList())
            val d = TextSettings.default(profile)
            (0 until a.length()).map { i ->
                val o = a.getJSONObject(i)
                Preset(o.getString("name"), d.copy(
                    fontSizePt = o.optDouble("size", d.fontSizePt.toDouble()).toFloat(), marginDp = o.optInt("margin", d.marginDp),
                    lineSpacing = o.optDouble("spacing", d.lineSpacing.toDouble()).toFloat(), font = o.optString("font", d.font),
                    justify = o.optBoolean("justify", d.justify), darkness = o.optInt("darkness", d.darkness),
                    indent = o.optBoolean("indent", d.indent), hyphens = o.optBoolean("hyphens", d.hyphens),
                ))
            }
        }.getOrDefault(emptyList())
    }
}

enum class Shelf(val label: String) { READING("Читаю"), WANT("Хочу прочитать"), DONE("Прочитано"), NONE("Не начата") }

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
        fun nightTone(p: DisplayProfile) = stringPreferencesKey("night_tone_${p.name}")
        fun theme(p: DisplayProfile) = stringPreferencesKey("theme_${p.name}")
        fun lineSpacing(p: DisplayProfile) = floatPreferencesKey("line_spacing_${p.name}")
        fun font(p: DisplayProfile) = stringPreferencesKey("font_${p.name}")
        fun justify(p: DisplayProfile) = booleanPreferencesKey("justify_${p.name}")
        fun darkness(p: DisplayProfile) = intPreferencesKey("darkness_${p.name}")
        fun indent(p: DisplayProfile) = booleanPreferencesKey("indent_${p.name}")
        fun hyphens(p: DisplayProfile) = booleanPreferencesKey("hyphens_${p.name}")
        fun crop(p: DisplayProfile) = booleanPreferencesKey("crop_${p.name}")
        val tapZones = stringPreferencesKey("tap_layout")
        val leftHanded = booleanPreferencesKey("left_handed")
        val invertVolume = booleanPreferencesKey("invert_volume")
        val covers = booleanPreferencesKey("library_covers")
        fun presets(p: DisplayProfile) = stringPreferencesKey("presets_${p.name}")
        fun awake(p: DisplayProfile) = intPreferencesKey("awake_${p.name}")
    }

    /** Read off the main thread: the whole library is decoded each time, also after every page turn. */
    val settings: Flow<Settings> = context.dataStore.data.map { p ->
        Settings(
            displayMode = p[K.displayMode]?.let { runCatching { DisplayMode.valueOf(it) }.getOrNull() }
                ?: DisplayMode.AUTO,
            fullRefreshEvery = p[K.fullRefreshEvery] ?: 0,
            library = decodeRecent(p[K.recent]),
            folders = p[K.folders].orEmpty().sorted(),
            syncUri = p[K.syncUri],
            syncDrive = p[K.syncDrive] ?: false,
            syncAccount = p[K.syncAccount],
            translateTo = p[K.translateTo] ?: "ru",
            tapZones = TapZones.entries.firstOrNull { it.name == p[K.tapZones] } ?: TapZones.CENTER,
            leftHanded = p[K.leftHanded] ?: false,
            invertVolume = p[K.invertVolume] ?: false,
            covers = p[K.covers] ?: true,
            presets = DisplayProfile.entries.associateWith { Preset.decode(p[K.presets(it)], it) },
            awake = DisplayProfile.entries.associateWith { p[K.awake(it)] ?: Settings.defaultAwake(it) },
            text = DisplayProfile.entries.associateWith { prof ->
                val d = TextSettings.default(prof)
                TextSettings(
                    p[K.fontSize(prof)] ?: d.fontSizePt,
                    p[K.margin(prof)] ?: d.marginDp,
                    p[K.theme(prof)]?.let { runCatching { PageTheme.valueOf(it) }.getOrNull() } ?: d.theme,
                    p[K.lineSpacing(prof)] ?: d.lineSpacing,
                    p[K.font(prof)] ?: d.font,
                    p[K.justify(prof)] ?: d.justify,
                    p[K.darkness(prof)] ?: d.darkness,
                    p[K.indent(prof)] ?: d.indent,
                    p[K.hyphens(prof)] ?: d.hyphens,
                    p[K.crop(prof)] ?: d.crop,
                    p[K.nightTone(prof)]?.let { runCatching { NightTone.valueOf(it) }.getOrNull() } ?: d.nightTone,
                )
            },
        )
    }.flowOn(kotlinx.coroutines.Dispatchers.Default)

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
        it[K.darkness(profile)] = t.darkness.coerceIn(0, TextSettings.MAX_DARKNESS)
        it[K.indent(profile)] = t.indent
        it[K.hyphens(profile)] = t.hyphens
        it[K.crop(profile)] = t.crop
        it[K.nightTone(profile)] = t.nightTone.name
    }

    suspend fun setTapZones(zones: TapZones) = context.dataStore.edit { it[K.tapZones] = zones.name }
    suspend fun setLeftHanded(on: Boolean) = context.dataStore.edit { it[K.leftHanded] = on }
    suspend fun setInvertVolume(on: Boolean) = context.dataStore.edit { it[K.invertVolume] = on }
    suspend fun setCovers(on: Boolean) = context.dataStore.edit { it[K.covers] = on }
    suspend fun setAwake(profile: DisplayProfile, minutes: Int) = context.dataStore.edit { it[K.awake(profile)] = minutes }

    /** Saves [text] under [name] (replacing a preset of that name). */
    suspend fun savePreset(profile: DisplayProfile, name: String, text: TextSettings) = context.dataStore.edit {
        val list = Preset.decode(it[K.presets(profile)], profile).filter { p -> p.name != name.trim() }
        it[K.presets(profile)] = Preset.encode(list + Preset(name.trim(), text))
    }

    suspend fun deletePreset(profile: DisplayProfile, name: String) = context.dataStore.edit {
        it[K.presets(profile)] = Preset.encode(Preset.decode(it[K.presets(profile)], profile).filter { p -> p.name != name })
    }

    /** Shelf and collections of a book, set by hand. */
    suspend fun setMeta(uri: String, shelf: String, collections: List<String>) = context.dataStore.edit { p ->
        val now = System.currentTimeMillis()
        p[K.recent] = encodeRecent(decodeRecent(p[K.recent]).map {
            if (it.uri != uri) it else it.copy(shelf = shelf, collections = collections.map(String::trim).filter(String::isNotEmpty).distinct(), metaAt = now)
        })
    }

    /** Rating (0..5) and review; a rated book counts as read. */
    suspend fun setReview(uri: String, rating: Int, review: String) = context.dataStore.edit { p ->
        val now = System.currentTimeMillis()
        p[K.recent] = encodeRecent(decodeRecent(p[K.recent]).map {
            if (it.uri != uri) it
            else it.copy(rating = rating.coerceIn(0, 5), review = review.trim(), metaAt = now,
                shelf = if (rating > 0 && it.status != Shelf.DONE) RecentBook.SHELF_DONE else it.shelf)
        })
    }

    /** Renames or (with [to] = null) removes a collection in every book. */
    suspend fun renameCollection(from: String, to: String?) = context.dataStore.edit { p ->
        val now = System.currentTimeMillis()
        p[K.recent] = encodeRecent(decodeRecent(p[K.recent]).map { b ->
            if (from !in b.collections) b
            else b.copy(collections = b.collections.mapNotNull { if (it == from) to?.trim()?.takeIf(String::isNotEmpty) else it }.distinct(), metaAt = now)
        })
    }

    /** [meta]: by book uri, a newer shelf and collections from another device. */
    suspend fun applySyncedMeta(meta: Map<String, RecentBook>) = context.dataStore.edit { p ->
        p[K.recent] = encodeRecent(decodeRecent(p[K.recent]).map { b ->
            val r = meta[b.uri]
            if (r == null || r.metaAt <= b.metaAt) b
            else b.copy(shelf = r.shelf, collections = r.collections, rating = r.rating, review = r.review, metaAt = r.metaAt)
        })
    }

    /** Puts a removed book back as it was (undo). */
    suspend fun restoreBook(book: RecentBook) = restoreBooks(listOf(book))

    suspend fun restoreBooks(books: List<RecentBook>) = context.dataStore.edit { p ->
        val uris = books.mapTo(HashSet()) { it.uri }
        p[K.recent] = encodeRecent(decodeRecent(p[K.recent]).filter { it.uri !in uris } + books)
        p[K.ignored]?.let { ig -> p[K.ignored] = ig - uris }
    }

    /** Removes several books at once (files untouched); folder rescans don't bring them back. */
    suspend fun removeBooks(uris: Collection<String>) = context.dataStore.edit { p ->
        val set = uris.toHashSet()
        p[K.recent] = encodeRecent(decodeRecent(p[K.recent]).filter { it.uri !in set })
        p[K.ignored] = p[K.ignored].orEmpty() + set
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

    /**
     * The book at [from] is now reached at [to] (permission lost, file found again): its place,
     * shelf and notes move along. If [to] is already in the library, the entry read further wins.
     */
    suspend fun moveBook(from: String, to: String) {
        if (from == to) return
        context.dataStore.edit { p ->
            val list = decodeRecent(p[K.recent])
            val old = list.firstOrNull { it.uri == from } ?: return@edit
            val there = list.firstOrNull { it.uri == to }
            val moved = if (there != null && there.progress > old.progress) there else old.copy(uri = to)
            p[K.recent] = encodeRecent(list.filter { it.uri != from && it.uri != to } + moved)
        }
        val notesFrom = AnnotationStore(context, from)
        val notesTo = AnnotationStore(context, to)
        if (notesTo.load().isEmpty && !notesFrom.load().isEmpty) notesTo.save(notesFrom.load())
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

    suspend fun setSeries(uri: String, series: com.inkreader.engine.BookSeries?) = context.dataStore.edit { p ->
        p[K.recent] = encodeRecent(decodeRecent(p[K.recent]).map {
            if (it.uri != uri) it
            else it.copy(series = series?.name.orEmpty(), seriesNo = series?.number ?: 0f, metaVer = RecentBook.META_VERSION)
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

    /**
     * Adds a library folder. Chosen by hand, so books from it removed earlier are welcome again
     * (otherwise re-adding a folder after clearing the library would bring nothing).
     */
    suspend fun addFolder(tree: String) = context.dataStore.edit { p ->
        p[K.folders] = p[K.folders].orEmpty() + tree
        p[K.ignored]?.let { ig -> p[K.ignored] = ig.filterNot { isInFolder(it, tree) }.toSet() }
    }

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
                if (b.shelf.isNotEmpty()) put("shelf", b.shelf)
                if (b.collections.isNotEmpty()) put("collections", org.json.JSONArray(b.collections))
                if (b.rating > 0) put("rating", b.rating)
                if (b.review.isNotEmpty()) put("review", b.review)
                if (b.metaAt > 0) put("metaAt", b.metaAt)
                if (b.series.isNotEmpty()) { put("series", b.series); put("seriesNo", b.seriesNo.toDouble()) }
                if (b.metaVer > 0) put("metaVer", b.metaVer)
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
                    shelf = o.optString("shelf"),
                    collections = o.optJSONArray("collections")?.let { a -> (0 until a.length()).map { a.getString(it) } }.orEmpty(),
                    rating = o.optInt("rating"),
                    review = o.optString("review"),
                    metaAt = o.optLong("metaAt"),
                    series = o.optString("series"),
                    seriesNo = o.optDouble("seriesNo", 0.0).toFloat(),
                    metaVer = o.optInt("metaVer"),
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

/** A book uri inside a library folder: a plain path below it, or a document of that tree. */
internal fun isInFolder(uri: String, tree: String): Boolean =
    if (tree.startsWith("file:")) uri.startsWith(tree.trimEnd('/') + "/")
    else uri.startsWith(tree.trimEnd('/') + "/document/")
