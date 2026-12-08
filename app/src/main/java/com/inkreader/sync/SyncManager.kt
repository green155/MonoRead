package com.inkreader.sync

import android.content.Context
import android.net.Uri
import com.inkreader.settings.AnnotationStore
import com.inkreader.settings.Annotations
import com.inkreader.settings.RecentBook
import com.inkreader.settings.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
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
    data class Status(val running: Boolean = false, val lastOk: Long = 0, val error: String? = null)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()
    private var pending: Job? = null

    private val _status = MutableStateFlow(Status())
    val status: StateFlow<Status> = _status

    /** Bumped when a sync changed local notes: open screens reload them. */
    private val _version = MutableStateFlow(0)
    val version: StateFlow<Int> = _version

    /** Sync now, in the background (app start, app goes to background, book closed). */
    fun syncSoon() {
        pending?.cancel(); pending = null
        scope.launch { runCatching { syncNow() } }
    }

    /** Sync within a minute; repeated calls meanwhile are merged into that one sync. */
    fun requestSync() {
        if (pending?.isActive == true) return
        pending = scope.launch { delay(60_000); runCatching { syncNow() } }
    }

    suspend fun syncNow() = mutex.withLock {
        val settings = repo.settings.first()
        val file = settings.syncUri?.let(Uri::parse) ?: return@withLock
        _status.value = _status.value.copy(running = true)
        try {
            // Fingerprints first: they link this device's files to the other device's.
            for (b in settings.library) if (b.fp == null && (b.posAt > 0 || b.opened > 0)) {
                BookId.of(context, Uri.parse(b.uri))?.let { repo.setFingerprint(b.uri, it) }
            }
            val library = repo.settings.first().library.filter { it.fp != null }
            val local = localState(library)
            val remoteText = read(file)
            val remote = if (remoteText.isBlank()) SyncState() else
                runCatching { SyncCodec.decode(remoteText) }.getOrElse { throw IOException("файл синхронизации повреждён или не от MonoRead") }
            val merged = SyncMerge.merge(local, remote)
            val text = SyncCodec.encode(merged)
            if (text != remoteText) write(file, text)
            apply(library, merged)
            _status.value = Status(running = false, lastOk = System.currentTimeMillis())
        } catch (e: Exception) {
            _status.value = _status.value.copy(running = false, error = e.message ?: e.javaClass.simpleName)
        }
    }

    /** This device's books that have something to share: a position or notes. */
    private fun localState(library: List<RecentBook>): SyncState {
        val books = library.groupBy { it.fp!! }.mapNotNull { (fp, copies) ->
            val newest = copies.maxBy { it.posAt }
            val notes = copies.map { AnnotationStore(context, it.uri).load() }.reduce(SyncMerge::mergeNotes)
            if (newest.posAt == 0L && notes.isEmpty) null
            else fp to SyncBook(fp, newest.title, newest.author, newest.progress, newest.page,
                newest.posAt, newest.posDevice, newest.posDeviceName, notes)
        }
        return SyncState(books.toMap())
    }

    private suspend fun apply(library: List<RecentBook>, merged: SyncState) {
        val positions = merged.books.mapValues { (_, s) ->
            RecentBook("", s.title, s.page, s.progress, s.author, posAt = s.posAt, posDevice = s.posDevice, posDeviceName = s.posDeviceName)
        }
        repo.applySyncedPositions(positions)
        var changed = false
        for (b in library) {
            val shared = merged.books[b.fp]?.notes ?: continue
            val store = AnnotationStore(context, b.uri)
            val mine = store.load()
            val result = SyncMerge.mergeNotes(mine, shared)
            if (result != mine) { store.save(result); changed = true }
        }
        if (changed) _version.value++
    }

    private fun read(file: Uri): String =
        context.contentResolver.openInputStream(file)?.use { it.bufferedReader().readText() }
            ?: throw IOException("нет доступа к файлу синхронизации")

    private fun write(file: Uri, text: String) {
        // "wt" truncates; some cloud providers only know "w" (and truncate anyway).
        val out = runCatching { context.contentResolver.openOutputStream(file, "wt") }.getOrNull()
            ?: context.contentResolver.openOutputStream(file, "w")
            ?: throw IOException("нет доступа к файлу синхронизации")
        out.use { it.write(text.toByteArray()) }
    }
}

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
            )
        })
    }
}
