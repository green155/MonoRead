package com.inkreader.sync

import android.content.Context
import android.net.Uri
import com.inkreader.settings.AnnotationStore
import com.inkreader.settings.Annotations
import com.inkreader.settings.RecentBook
import com.inkreader.settings.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import java.io.IOException

/**
 * Syncs reading positions, bookmarks and notes through one JSON file that both devices can
 * open: a document in Google Drive (or Dropbox, OneDrive, a Syncthing folder...) picked with
 * the system file picker. Every sync reads the file, merges it with this device's state,
 * writes the result back and applies what came from the other device.
 */
class SyncManager(private val context: Context, private val repo: SettingsRepository) {
    /**
     * [inFile]: books in the sync file; [matched]: of those, found in this device's library;
     * [elsewhere]: titles read on another device that this device doesn't have.
     */
    data class Status(
        val running: Boolean = false,
        val lastOk: Long = 0,
        val error: String? = null,
        val inFile: Int = 0,
        val matched: Int = 0,
        val elsewhere: List<String> = emptyList(),
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()

    private val _status = MutableStateFlow(Status())
    val status: StateFlow<Status> = _status

    /** Bumped when a sync changed local notes: open screens reload them. */
    private val _version = MutableStateFlow(0)
    val version: StateFlow<Int> = _version

    /** Sync now, in the background (app start, app goes to background, book closed). */
    fun syncSoon(force: Boolean = false) {
        scope.launch { runCatching { syncNow(force) } }
    }

    /** Safe to call from any thread: the work itself runs on the IO dispatcher. */
    suspend fun syncNow(force: Boolean = false): Unit = withContext(Dispatchers.IO) { syncLocked(force) }

    /** This device's state at the last successful sync, and when: see [SKIP_WINDOW_MS]. */
    private var lastLocal: String? = null
    private var lastAt = 0L

    private suspend fun syncLocked(force: Boolean) = mutex.withLock {
        val settings = repo.settings.first()
        val store: SyncStore = when {
            settings.syncDrive -> DriveStore(context)
            settings.syncUri != null -> FileStore(context, Uri.parse(settings.syncUri))
            else -> return@withLock
        }
        _status.value = _status.value.copy(running = true)
        try {
            // Fingerprints first: they link this device's files to the other device's.
            for (b in settings.library) if (b.fp == null && (b.posAt > 0 || b.opened > 0 || b.metaAt > 0)) {
                BookId.of(context, Uri.parse(b.uri))?.let { repo.setFingerprint(b.uri, it) }
            }
            val all = repo.settings.first().library
            val library = all.filter { it.fp != null }
            val local = localState(library)
            // Opening the app and then a book a few seconds later, or closing a book and then
            // the screen, would sync twice with nothing new here: one request is enough.
            // (The key includes where the sync goes: a newly chosen place is always synced.)
            val localText = (if (settings.syncDrive) "drive" else settings.syncUri) + SyncCodec.encode(local)
            if (!force && localText == lastLocal && System.currentTimeMillis() - lastAt < SKIP_WINDOW_MS) {
                _status.value = _status.value.copy(running = false)
                return@withLock
            }
            val remoteText = store.read()
            val remote = if (remoteText.isBlank()) SyncState() else
                runCatching { SyncCodec.decode(remoteText) }.getOrElse { throw IOException("файл синхронизации повреждён или не от MonoRead") }
            val merged = SyncMerge.merge(local, remote)
            val text = SyncCodec.encode(merged)
            if (text != remoteText) store.write(text)
            val found = apply(all, merged)
            lastLocal = localText
            lastAt = System.currentTimeMillis()
            val me = Device.id(context)
            _status.value = Status(
                running = false, lastOk = System.currentTimeMillis(),
                inFile = merged.books.size, matched = found.size,
                elsewhere = merged.books.values.filter { it.fp !in found && it.posDevice != me }
                    .sortedByDescending { it.posAt }.map { it.title },
            )
        } catch (e: Exception) {
            _status.value = _status.value.copy(running = false, error = e.message ?: e.javaClass.simpleName)
        }
    }

    /** This device's books that have something to share: a position or notes. */
    private fun localState(library: List<RecentBook>): SyncState {
        val books = library.groupBy { it.fp!! }.mapNotNull { (fp, copies) ->
            val newest = copies.maxWith(compareBy<RecentBook>({ it.progress }, { it.posAt }))
            val notes = copies.map { AnnotationStore(context, it.uri).load() }.reduce(SyncMerge::mergeNotes)
            val meta = copies.maxBy { it.metaAt }
            if (newest.posAt == 0L && notes.isEmpty && meta.metaAt == 0L) null
            else fp to SyncBook(fp, newest.title, newest.author, newest.progress, newest.page,
                newest.posAt, newest.posDevice, newest.posDeviceName, notes, meta.shelf, meta.collections, meta.rating, meta.review, meta.metaAt)
        }
        return SyncState(books.toMap())
    }

    /** Applies the merged state to this device; returns the fingerprints of the books it found here. */
    private suspend fun apply(library: List<RecentBook>, merged: SyncState): Set<String> {
        // Each local book takes the furthest position among the shared entries for the same
        // book: the same file, or (a different file of it) the same title and author.
        val found = mutableSetOf<String>()
        val positions = library.mapNotNull { b ->
            val same = merged.books.values.filter { SyncMerge.sameBook(it, b.fp, b.title, b.author) }
            same.forEach { found += it.fp }
            same.reduceOrNull(SyncMerge::further)?.let { s ->
                b.uri to RecentBook("", s.title, s.page, s.progress, s.author, posAt = s.posAt, posDevice = s.posDevice, posDeviceName = s.posDeviceName)
            }
        }.toMap()
        repo.applySyncedPositions(positions)
        // Shelf and collections: the latest change among the same book's entries.
        val meta = library.mapNotNull { b ->
            merged.books.values.filter { SyncMerge.sameBook(it, b.fp, b.title, b.author) }
                .maxByOrNull { it.metaAt }?.takeIf { it.metaAt > b.metaAt }
                ?.let { s -> b.uri to b.copy(shelf = s.shelf, collections = s.collections, rating = s.rating, review = s.review, metaAt = s.metaAt) }
        }.toMap()
        if (meta.isNotEmpty()) repo.applySyncedMeta(meta)
        var changed = false
        for (b in library) {
            val shared = merged.books[b.fp]?.notes ?: continue
            val store = AnnotationStore(context, b.uri)
            val mine = store.load()
            val result = SyncMerge.mergeNotes(mine, shared)
            if (result != mine) { store.save(result); changed = true }
        }
        if (changed) _version.value++
        return found
    }
}

private const val SKIP_WINDOW_MS = 30_000L

/** The sync file: {"app":"MonoRead","version":1,"books":{fingerprint:{...}}}. */
object SyncCodec {
    fun encode(s: SyncState): String = JSONObject().apply {
        put("app", "MonoRead"); put("version", 1)
        put("books", JSONObject().apply {
            s.books.toSortedMap().forEach { (fp, b) ->
                put(fp, JSONObject().apply {
                    put("title", b.title); b.author?.let { put("author", it) }
                    put("progress", b.progress.toDouble()); put("page", b.page)
                    put("posAt", b.posAt); put("posDevice", b.posDevice); put("posDeviceName", b.posDeviceName)
                    put("notes", AnnotationStore.toJson(b.notes))
                    if (b.metaAt > 0) {
                        put("shelf", b.shelf); put("collections", org.json.JSONArray(b.collections)); put("metaAt", b.metaAt)
                        put("rating", b.rating); put("review", b.review)
                    }
                })
            }
        })
    }.toString(1)

    fun decode(text: String): SyncState {
        val o = JSONObject(text)
        if (o.optString("app") != "MonoRead") throw IOException("not a MonoRead sync file")
        val books = o.optJSONObject("books") ?: JSONObject()
        return SyncState(books.keys().asSequence().associateWith { fp ->
            val b = books.getJSONObject(fp)
            SyncBook(
                fp = fp, title = b.optString("title"), author = b.optString("author").takeIf { it.isNotBlank() },
                progress = b.optDouble("progress", 0.0).toFloat(), page = b.optInt("page"),
                posAt = b.optLong("posAt"), posDevice = b.optString("posDevice"), posDeviceName = b.optString("posDeviceName"),
                notes = b.optJSONObject("notes")?.let(AnnotationStore::fromJson) ?: Annotations(),
                shelf = b.optString("shelf"),
                collections = b.optJSONArray("collections")?.let { a -> (0 until a.length()).map { a.getString(it) } }.orEmpty(),
                rating = b.optInt("rating"),
                review = b.optString("review"),
                metaAt = b.optLong("metaAt"),
            )
        })
    }
}
