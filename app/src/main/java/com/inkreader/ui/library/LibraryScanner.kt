package com.inkreader.ui.library

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import com.inkreader.engine.BookFormat
import com.inkreader.engine.DocumentOpener
import com.inkreader.engine.ZipBooks
import com.inkreader.settings.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Fills the library in the background: finds books in the chosen folders and reads each new
 * book's title, author and cover. One book at a time, so it doesn't compete with reading.
 */
class LibraryScanner(private val context: Context, private val repo: SettingsRepository) {
    /** "Reading books: 3 of 40", or null when idle. */
    data class Progress(val done: Int, val total: Int, val stage: String)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()
    private var job: Job? = null
    private val _progress = MutableStateFlow<Progress?>(null)
    val progress: StateFlow<Progress?> = _progress

    /** Rescans all folders, then reads metadata of every book not scanned yet. */
    fun refresh() {
        if (job?.isActive == true) return
        job = scope.launch {
            mutex.withLock {
                try {
                    val folders = repo.settings.first().folders
                    for ((i, tree) in folders.withIndex()) {
                        _progress.value = Progress(i, folders.size, "Ищу книги в папках")
                        val found = runCatching { unpackZips(listBooks(Uri.parse(tree))) }.getOrDefault(emptyList())
                        if (found.isNotEmpty()) repo.addBooks(found, fromFolder = true)
                    }
                    val todo = repo.settings.first().library.filter { !it.scanned }
                    for ((i, book) in todo.withIndex()) {
                        _progress.value = Progress(i, todo.size, "Читаю книги")
                        scanBook(book.uri)
                    }
                    // Series: also for books scanned by older versions (only the file's head is read).
                    val noSeries = repo.settings.first().library.filter { it.metaVer < com.inkreader.settings.RecentBook.META_VERSION }
                    for ((i, book) in noSeries.withIndex()) {
                        _progress.value = Progress(i, noSeries.size, "Ищу серии")
                        repo.setSeries(book.uri, readSeries(book.uri))
                    }
                } finally {
                    _progress.value = null
                }
            }
        }
    }

    /** ZIP archives in a folder: their books instead; archives without books are left out. */
    private suspend fun unpackZips(found: List<Pair<String, String>>): List<Pair<String, String>> {
        val library = repo.settings.first().library.mapTo(HashSet()) { it.uri }
        val out = mutableListOf<Pair<String, String>>()
        for (b in found) {
            if (out.size >= MAX_BOOKS) break
            if (!ZipBooks.isZip(b.second)) { out += b; continue }
            val books = runCatching { ZipBooks.contents(context, Uri.parse(b.first)).books }.getOrDefault(emptyList())
            // Opened as a whole by an older version: its place and notes go to the book inside.
            if (books.isNotEmpty() && b.first in library) repo.moveBook(b.first, books[0].first)
            out += books
        }
        return out.take(MAX_BOOKS)
    }

    private suspend fun scanBook(uri: String) {
        var title: String? = null
        var author: String? = null
        runCatching {
            DocumentOpener.open(context, Uri.parse(uri)).use { doc ->
                title = doc.title
                author = doc.author
                if (!Covers.exists(context, uri)) {
                    // A phone-sized page: the cover is page 1 as the reader would show it.
                    if (doc.isReflowable) doc.layout(300f, 520f, 9f)
                    Covers.save(context, uri, doc)
                }
            }
        }
        // Marked scanned even if it failed (missing file, DRM): not retried on every start.
        repo.setScanned(uri, title, author)
        com.inkreader.sync.BookId.of(context, Uri.parse(uri))?.let { repo.setFingerprint(uri, it) }
    }

    private fun readSeries(uri: String): com.inkreader.engine.BookSeries? = runCatching {
        val u = Uri.parse(uri)
        val name = DocumentOpener.displayName(context, u)
        val format = BookFormat.fromName(name) ?: return null
        val input = DocumentOpener.input(context, u) ?: return null
        input.buffered().use { com.inkreader.engine.BookSeries.read(format, it) }
    }.getOrNull()

    /** A folder chosen in the app's own browser (with "all files" access). */
    private fun listFiles(root: java.io.File): List<Pair<String, String>> {
        val out = mutableListOf<Pair<String, String>>()
        fun walk(dir: java.io.File, depth: Int) {
            if (depth > 8 || out.size >= 5000) return
            for (f in dir.listFiles().orEmpty()) {
                if (f.name.startsWith(".")) continue
                if (f.isDirectory) walk(f, depth + 1)
                else if (BookFormat.fromName(f.name)?.let { it !in NOT_BOOKS } == true) out += Uri.fromFile(f).toString() to f.name
            }
        }
        walk(root, 0)
        return out
    }

    private companion object {
        /** Openable, but in a folder these are photos, not books. */
        val NOT_BOOKS = setOf(BookFormat.IMAGE, BookFormat.SVG)
        const val MAX_BOOKS = 5000
    }

    /** Every supported book in a document tree, recursively (depth and count capped). */
    private fun listBooks(tree: Uri): List<Pair<String, String>> {
        if (tree.scheme == "file") return listFiles(java.io.File(tree.path ?: return emptyList()))
        val out = mutableListOf<Pair<String, String>>()
        val rootId = DocumentsContract.getTreeDocumentId(tree)
        fun walk(docId: String, depth: Int) {
            if (depth > 8 || out.size >= 5000) return
            val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, docId)
            context.contentResolver.query(
                children,
                arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME, DocumentsContract.Document.COLUMN_MIME_TYPE),
                null, null, null,
            )?.use { c ->
                val dirs = mutableListOf<String>()
                while (c.moveToNext()) {
                    val id = c.getString(0) ?: continue
                    val name = c.getString(1) ?: continue
                    val mime = c.getString(2)
                    if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                        if (!name.startsWith(".")) dirs += id
                    } else if (BookFormat.fromName(name)?.let { it !in NOT_BOOKS } == true) {
                        out += DocumentsContract.buildDocumentUriUsingTree(tree, id).toString() to name
                    }
                }
                dirs.forEach { walk(it, depth + 1) }
            }
        }
        walk(rootId, 0)
        return out
    }
}
