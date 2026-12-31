package com.inkreader.ui.library

import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.Button
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.inkreader.InkReaderApp
import com.inkreader.display.DisplayDetector
import com.inkreader.display.DisplayMode
import com.inkreader.display.DisplayProfile
import com.inkreader.engine.BookFormat
import com.inkreader.engine.DocumentOpener
import com.inkreader.engine.ZipBooks
import com.inkreader.settings.AnnotationStore
import com.inkreader.settings.RecentBook
import com.inkreader.settings.Settings
import com.inkreader.settings.SettingsRepository
import com.inkreader.translate.Translator
import com.inkreader.ui.theme.LocalDisplayProfile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.activity.result.IntentSenderRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.CommonStatusCodes
import com.inkreader.sync.GoogleDrive

private val ANY_FILE = arrayOf("*/*") // filtered by extension; many book types have no reliable MIME

private enum class Sort(val label: String) { TITLE("Название"), AUTHOR("Автор"), SERIES("Серии"), ADDED("Новые") }

@Composable
fun LibraryScreen(settings: Settings, repo: SettingsRepository, onOpenFile: (Uri, String) -> Unit, onOpen: (String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val scanner = remember { (context.applicationContext as InkReaderApp).scanner }
    val scan by scanner.progress.collectAsState()
    var showSettings by remember { mutableStateOf(false) }
    var toRemove by remember { mutableStateOf<Pair<RecentBook, Boolean>?>(null) }   // book, from the recent tab
    var removed by remember { mutableStateOf<Removal?>(null) }
    var reviewFor by remember { mutableStateOf<RecentBook?>(null) }
    // Recent first once something was read; an empty app opens on the library.
    var tab by rememberSaveable { mutableStateOf(if (settings.recent.isEmpty()) 1 else 0) }

    fun persist(uri: Uri) = runCatching {
        context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }

    val openOne = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        uri ?: return@rememberLauncherForActivityResult
        persist(uri)
        onOpenFile(uri, DocumentOpener.displayName(context, uri))
    }
    val addMany = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris: List<Uri> ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        scope.launch {
            val files = withContext(Dispatchers.IO) { uris.map { persist(it); it to DocumentOpener.displayName(context, it) } }
            repo.addBooks(withContext(Dispatchers.IO) { unzipped(context, files) })
            scanner.refresh()
        }
    }
    val addFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree: Uri? ->
        tree ?: return@rememberLauncherForActivityResult
        persist(tree)
        scope.launch { repo.addFolder(tree.toString()); scanner.refresh() }
    }

    var browse by remember { mutableStateOf<BrowseMode?>(null) }
    var bulk by remember { mutableStateOf<List<RecentBook>?>(null) }
    browse?.let { mode ->
        FileBrowser(
            mode,
            onCancel = { browse = null },
            onSystemPicker = { browse = null; if (mode == BrowseMode.OPEN) openOne.launch(ANY_FILE) else addMany.launch(ANY_FILE) },
            onOpen = { f ->
                browse = null
                onOpenFile(Uri.fromFile(f), f.name)
            },
            onAdd = { files, folder ->
                browse = null
                scope.launch {
                    if (folder != null) repo.addFolder(Uri.fromFile(folder).toString())
                    else repo.addBooks(withContext(Dispatchers.IO) { unzipped(context, files.map { Uri.fromFile(it) to it.name }) })
                    scanner.refresh()
                }
            },
        )
    }

    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.safeDrawingPadding().padding(horizontal = 16.dp, vertical = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("MonoRead", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.weight(1f))
                IconButton(onClick = { showSettings = true }) { Icon(Icons.Filled.Settings, contentDescription = "Настройки") }
            }
            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("Недавние", "Книги · ${settings.library.size}", "Заметки").forEachIndexed { i, label ->
                    FilterChip(
                        selected = tab == i, onClick = { tab = i },
                        label = { Text(label, maxLines = 1, modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center) },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            scan?.let { p ->
                Text("${p.stage}: ${p.done + 1} из ${p.total}", style = MaterialTheme.typography.bodySmall)
                LinearProgressIndicator(
                    progress = { if (p.total == 0) 0f else (p.done + 1f) / p.total },
                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp), drawStopIndicator = {},
                )
            }
            if (tab == 0) RecentTab(settings, onOpen, onOpenFile = { browse = BrowseMode.OPEN }, onLongClick = { toRemove = it to true })
            else if (tab == 2) NotesTab(settings, onOpen)
            else LibraryTab(
                settings, repo,
                onOpen = onOpen,
                onAddFiles = { browse = BrowseMode.ADD },
                onAddFolder = { addFolder.launch(null) },
                onRefresh = { scanner.refresh() },
                onLongClick = { toRemove = it to false },
                onRemoveMany = { bulk = it },
            )
        }
    }

    if (showSettings) SettingsDialog(settings, repo) { showSettings = false }
    bulk?.let { chosen ->
        BulkRemoveDialog(chosen.size, onDismiss = { bulk = null }) { withNotes, withFile ->
            bulk = null
            // The same book in other folders (hidden as a duplicate) goes too.
            val fps = chosen.mapNotNull { it.fp }.toSet()
            val all = (chosen + settings.library.filter { it.fp != null && it.fp in fps }).distinctBy { it.uri }
            removed?.let { finishRemoval(context, it) }
            scope.launch { repo.removeBooks(all.map { it.uri }) }
            removed = Removal(all, withNotes, withFile)
        }
    }
    toRemove?.let { (book, fromRecent) ->
        BookActionsDialog(
            book, fromRecent, settings.collections,
            onDismiss = { toRemove = null },
            onForgetRecent = { toRemove = null; scope.launch { repo.forgetRecent(book.uri) } },
            onMeta = { shelf, cols -> scope.launch { repo.setMeta(book.uri, shelf, cols) } },
            onReview = { reviewFor = book; toRemove = null },
        ) { withNotes, withFile ->
            toRemove = null
            removed?.let { finishRemoval(context, it) }
            scope.launch { repo.removeBook(book.uri) }
            removed = Removal(listOf(book), withNotes, withFile)
        }
    }
    reviewFor?.let { b ->
        com.inkreader.ui.reader.ReviewDialog(b.title, b.rating, b.review, onDismiss = { reviewFor = null }) { stars, words ->
            reviewFor = null
            scope.launch { repo.setReview(b.uri, stars, words) }
        }
    }
    // Leaving the library (opening a book) ends the undo time at once.
    val removedNow by rememberUpdatedState(removed)
    DisposableEffect(Unit) { onDispose { removedNow?.let { finishRemoval(context, it) } } }
    // The removal is done for good only once the "Вернуть" bar has gone.
    removed?.let { rm ->
        LaunchedEffect(rm) {
            delay(if (rm.books.size > 1) UNDO_MANY_MS else UNDO_MS)
            removed = null
            finishRemoval(context, rm)
        }
        UndoBar(if (rm.books.size == 1) rm.books[0].title else booksCount(rm.books.size), onUndo = {
            removed = null
            scope.launch { repo.restoreBooks(rm.books) }
        })
    }
}

/** Files picked by hand, with the books of ZIP archives in place of the archives (a ZIP of pictures is a comic). */
private fun unzipped(context: android.content.Context, files: List<Pair<Uri, String>>): List<Pair<String, String>> = files.flatMap { (uri, name) ->
    val books = if (ZipBooks.isZip(name))
        runCatching { ZipBooks.contents(context, uri).books }.getOrDefault(emptyList()) else emptyList()
    books.ifEmpty { listOf(uri.toString() to name) }
}

private const val UNDO_MS = 6000L
private const val UNDO_MANY_MS = 12000L

private data class Removal(val books: List<RecentBook>, val withNotes: Boolean, val withFile: Boolean)

/** "1 книга", "3 книги", "12 книг". */
internal fun booksCount(n: Int): String {
    val word = when {
        n % 100 in 11..14 -> "книг"
        n % 10 == 1 -> "книга"
        n % 10 in 2..4 -> "книги"
        else -> "книг"
    }
    return "$n $word"
}

/** After the undo time: the cover, the notes (if asked), the read permission, the file (if asked). */
private fun finishRemoval(context: android.content.Context, rm: Removal) {
    kotlin.concurrent.thread {
        var failed = 0
        // Books inside a ZIP: the archive goes only when every book in it does.
        val uris = rm.books.mapTo(HashSet()) { it.uri }
        val archives = rm.books.filter { ZipBooks.isEntry(it.uri) }.map { ZipBooks.archiveOf(Uri.parse(it.uri)) }.distinct()
        val whole = if (!rm.withFile) emptyList() else archives.filter { a ->
            runCatching { ZipBooks.contents(context, a).books.all { it.first in uris } }.getOrDefault(false)
        }
        for (book in rm.books) if (!finishOne(context, book.uri, rm)) failed++
        for (a in whole) if (!deleteFile(context, a)) failed++
        val kept = rm.withFile && whole.size < archives.size
        if (kept && failed == 0) android.os.Handler(android.os.Looper.getMainLooper()).post {
            android.widget.Toast.makeText(context, "ZIP-архив остался: в нём есть другие книги", android.widget.Toast.LENGTH_LONG).show()
        }
        if (failed > 0) android.os.Handler(android.os.Looper.getMainLooper()).post {
            android.widget.Toast.makeText(context,
                if (rm.books.size == 1) "Файл удалить не удалось: приложение-источник не разрешает"
                else "Не удалось удалить файлов: $failed", android.widget.Toast.LENGTH_LONG).show()
        }
    }
}

private fun deleteFile(context: android.content.Context, u: Uri): Boolean =
    if (u.scheme == "file") java.io.File(u.path!!).delete()
    else runCatching { DocumentsContract.deleteDocument(context.contentResolver, u) }.getOrDefault(false)

/** Returns false if the file was to be deleted and couldn't be. */
private fun finishOne(context: android.content.Context, uri: String, rm: Removal): Boolean {
    run {
        Covers.delete(context, uri)
        if (rm.withNotes || rm.withFile) AnnotationStore(context, uri).delete()
        val u = Uri.parse(uri)
        // The archive and its read permission are shared by all the books in it.
        if (ZipBooks.isEntry(u)) return true
        val ok = !rm.withFile || deleteFile(context, u)
        // Keep the read permission while notes are kept (the book can come back), and for folder books.
        if ((rm.withNotes || rm.withFile) && u.scheme == "content" && !DocumentsContract.isTreeUri(u)) runCatching {
            context.contentResolver.releasePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return ok
    }
}

/** "Удалено · Вернуть" at the bottom, without animation. */
@Composable
private fun UndoBar(title: String, onUndo: () -> Unit) {
    Box(Modifier.fillMaxSize().safeDrawingPadding(), contentAlignment = Alignment.BottomCenter) {
        Surface(
            Modifier.fillMaxWidth().padding(12.dp).border(1.dp, MaterialTheme.colorScheme.outline),
            color = MaterialTheme.colorScheme.surface,
        ) {
            Row(Modifier.padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Удалено: $title", modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                TextButton(onClick = onUndo) { Text("Вернуть") }
            }
        }
    }
}

@Composable
private fun RecentTab(settings: Settings, onOpen: (String) -> Unit, onOpenFile: () -> Unit, onLongClick: (RecentBook) -> Unit) {
    OutlinedButton(onClick = onOpenFile, modifier = Modifier.fillMaxWidth()) { Text("Открыть файл") }
    val recent = settings.recent
    if (recent.isEmpty()) {
        Text(
            "Здесь появятся ${Settings.RECENT_COUNT} последних открытых книг. Добавить много книг сразу или целую папку — в разделе «Библиотека».",
            modifier = Modifier.padding(top = 16.dp),
        )
        return
    }
    PagedList(8.dp, Modifier.padding(top = 8.dp)) {
        items(recent, key = { it.uri }) { book -> BookRow(book, 84.dp, onLongClick = { onLongClick(book) }) { onOpen(book.uri) } }
    }
}

@Composable
private fun LibraryTab(
    settings: Settings,
    repo: SettingsRepository,
    onOpen: (String) -> Unit,
    onAddFiles: () -> Unit,
    onAddFolder: () -> Unit,
    onRefresh: () -> Unit,
    onLongClick: (RecentBook) -> Unit,
    onRemoveMany: (List<RecentBook>) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var query by rememberSaveable { mutableStateOf("") }
    // Selection mode: taps tick books, then remove them together.
    var selecting by rememberSaveable { mutableStateOf(false) }
    var selected by remember { mutableStateOf(setOf<String>()) }
    var sort by rememberSaveable { mutableStateOf(Sort.TITLE) }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        OutlinedButton(onClick = onAddFiles, modifier = Modifier.weight(1f)) { Text("+ Книги или папка", maxLines = 1) }
        if (settings.folders.isNotEmpty()) IconButton(onClick = onRefresh) { Icon(Icons.Filled.Refresh, "Обновить папки") }
    }
    if (settings.library.isEmpty()) {
        Text(
            "Библиотека пуста. «+ Книги или папка»: отметьте файлы или нажмите «Вся папка» — все книги из папки " +
                "(например Documents/Books), новые файлы из неё появятся сами.\n\nФорматы: EPUB, FB2, MOBI, AZW3, PDF, " +
                "DjVu, XPS, DOCX, ODT, RTF, TXT, HTML, Markdown, CBZ, CBR, CB7. Книги внутри ZIP тоже найдутся.",
            modifier = Modifier.padding(top = 16.dp),
        )
        return
    }
    OutlinedTextField(
        query, { query = it }, singleLine = true,
        placeholder = { Text("Название, автор, серия") },
        leadingIcon = { Icon(Icons.Filled.Search, null) },
        trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Filled.Close, "Очистить") } },
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
    )
    FlowRow(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Sort.entries.forEach { s ->
            FilterChip(selected = sort == s, onClick = { sort = s }, label = { Text(s.label, maxLines = 1) })
        }
    }
    var shelf by rememberSaveable { mutableStateOf<String?>(null) }    // Shelf name or "c:collection"
    val counts = remember(settings.library) { uniqueBooks(settings.library).groupingBy { it.status }.eachCount() }
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        FilterChip(selected = shelf == null, onClick = { shelf = null }, label = { Text("Все", maxLines = 1) })
        listOf(com.inkreader.settings.Shelf.READING, com.inkreader.settings.Shelf.WANT, com.inkreader.settings.Shelf.DONE).forEach { sh ->
            FilterChip(selected = shelf == sh.name, onClick = { shelf = if (shelf == sh.name) null else sh.name },
                label = { Text("${sh.label} · ${counts[sh] ?: 0}", maxLines = 1) })
        }
        settings.collections.forEach { c ->
            FilterChip(selected = shelf == "c:$c", onClick = { shelf = if (shelf == "c:$c") null else "c:$c" },
                label = { Text(c, maxLines = 1) })
        }
        FilterChip(selected = !settings.covers, onClick = { scope.launch { repo.setCovers(!settings.covers) } },
            label = { Text("Списком", maxLines = 1) })
        FilterChip(selected = selecting, onClick = { selecting = !selecting; selected = emptySet() },
            label = { Text("Выбрать", maxLines = 1) })
    }
    val books = remember(settings.library, query, sort, shelf) {
        val q = query.trim().lowercase()
        uniqueBooks(settings.library)
            .filter { b ->
                when {
                    shelf == null -> true
                    shelf!!.startsWith("c:") -> shelf!!.removePrefix("c:") in b.collections
                    else -> b.status.name == shelf
                }
            }
            .filter { q.isEmpty() || it.title.lowercase().contains(q) || it.author.orEmpty().lowercase().contains(q) || it.series.lowercase().contains(q) }
            .let { list ->
                when (sort) {
                    Sort.TITLE -> list.sortedBy { it.title.lowercase() }
                    // Within an author, a series stays together and in order.
                    Sort.AUTHOR -> list.sortedWith(compareBy({ it.author.isNullOrBlank() }, { lastName(it.author).lowercase() },
                        { it.series.isEmpty() }, { it.series.lowercase() }, { it.seriesNo }, { it.title.lowercase() }))
                    Sort.SERIES -> list.sortedWith(compareBy({ it.series.isEmpty() }, { it.series.lowercase() }, { it.seriesNo }, { it.title.lowercase() }))
                    Sort.ADDED -> list.sortedByDescending { it.added }
                }
            }
    }
    if (books.isEmpty()) Text("Ничего не найдено", Modifier.padding(top = 12.dp))
    if (selecting) {
        val visible = books.mapTo(HashSet()) { it.uri }
        val chosen = selected intersect visible
        Text("Выбрано: ${chosen.size} из ${books.size}", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp))
        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedButton(onClick = { selected = if (chosen.size == visible.size) emptySet() else visible }, modifier = Modifier.weight(1f)) {
                Text(if (chosen.size == visible.size && visible.isNotEmpty()) "Снять все" else "Все", maxLines = 1)
            }
            Button(onClick = { onRemoveMany(books.filter { it.uri in chosen }); selecting = false; selected = emptySet() },
                enabled = chosen.isNotEmpty(), modifier = Modifier.weight(1f)) { Text("Удалить…", maxLines = 1) }
            OutlinedButton(onClick = { selecting = false; selected = emptySet() }, modifier = Modifier.weight(1f)) { Text("Готово", maxLines = 1) }
        }
    }
    if (sort == Sort.SERIES && books.isNotEmpty() && books.none { it.series.isNotEmpty() })
        Text("В книгах не указаны серии. Их берут из FB2 и EPUB (поле серии, как в Calibre).",
            style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(vertical = 4.dp))
    PagedList(6.dp, Modifier.padding(top = 4.dp)) {
        books.forEachIndexed { i, book ->
            // Series view: a heading where a series begins (and one for books outside any series).
            if (sort == Sort.SERIES && (i == 0 || books[i - 1].series != book.series)) {
                item(key = "h:" + book.series) {
                    val n = books.count { it.series == book.series }
                    Text(if (book.series.isEmpty()) "Без серии" else "${book.series} · $n",
                        style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp))
                }
            }
            item(key = book.uri) {
                val tap = {
                    if (selecting) selected = if (book.uri in selected) selected - book.uri else selected + book.uri
                    else onOpen(book.uri)
                }
                val long = { if (!selecting) onLongClick(book) else tap() }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (selecting) Checkbox(checked = book.uri in selected, onCheckedChange = { tap() })
                    Box(Modifier.weight(1f)) {
                        if (settings.covers) BookRow(book, 60.dp, onLongClick = long, onClick = tap)
                        else BookLine(book, onLongClick = long, onClick = tap)
                    }
                }
            }
        }
    }
}

/** "Лев Толстой" -> "Толстой"; "Толстой, Лев" stays sortable as is. */
private fun lastName(author: String?): String {
    val a = author?.trim().orEmpty()
    if (a.isEmpty() || a.contains(',')) return a
    return a.substringAfterLast(' ')
}

/**
 * The same book in two folders (same content fingerprint) is shown once: the copy read
 * furthest, else the one opened last.
 */
private fun uniqueBooks(list: List<RecentBook>): List<RecentBook> {
    val (withFp, without) = list.partition { it.fp != null }
    return without + withFp.groupBy { it.fp }.values.map { copies ->
        copies.maxWith(compareBy<RecentBook>({ it.progress }, { it.opened }))
    }
}

/** Long press on a book: shelf, collections, remove. */
@Composable
private fun BookActionsDialog(
    book: RecentBook,
    fromRecent: Boolean,
    allCollections: List<String>,
    onDismiss: () -> Unit,
    onForgetRecent: () -> Unit,
    onMeta: (shelf: String, collections: List<String>) -> Unit,
    onReview: () -> Unit,
    onRemove: (withNotes: Boolean, withFile: Boolean) -> Unit,
) {
    var shelf by remember(book.uri) { mutableStateOf(book.shelf) }
    var cols by remember(book.uri) { mutableStateOf(book.collections) }
    var newCol by remember { mutableStateOf("") }
    var withNotes by remember(book.uri) { mutableStateOf(false) }
    var withFile by remember(book.uri) { mutableStateOf(false) }
    var confirmRemove by remember(book.uri) { mutableStateOf(false) }
    fun save(sh: String = shelf, c: List<String> = cols) { shelf = sh; cols = c; onMeta(sh, c) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(book.title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (!confirmRemove) {
                    Text("Статус: ${book.copy(shelf = shelf).status.label}", style = MaterialTheme.typography.bodySmall)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(selected = shelf == RecentBook.SHELF_WANT,
                            onClick = { save(sh = if (shelf == RecentBook.SHELF_WANT) "" else RecentBook.SHELF_WANT) },
                            label = { Text("Хочу прочитать") })
                        FilterChip(selected = shelf == RecentBook.SHELF_DONE,
                            onClick = { save(sh = if (shelf == RecentBook.SHELF_DONE) "" else RecentBook.SHELF_DONE) },
                            label = { Text("Прочитано") })
                    }
                    Text("Коллекции", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        (allCollections + cols).distinct().forEach { c ->
                            FilterChip(selected = c in cols, onClick = { save(c = if (c in cols) cols - c else cols + c) }, label = { Text(c) })
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(newCol, { newCol = it }, singleLine = true, placeholder = { Text("Новая коллекция") },
                            modifier = Modifier.weight(1f))
                        TextButton(onClick = {
                            val c = newCol.trim()
                            if (c.isNotEmpty()) { save(c = (cols + c).distinct()); newCol = "" }
                        }) { Text("Добавить") }
                    }
                    TextButton(onClick = onReview) {
                        Text(if (book.rating > 0) "Оценка: " + "★".repeat(book.rating) + " · изменить" else "Оценить и написать отзыв")
                    }
                    if (book.review.isNotBlank()) Text(book.review, style = MaterialTheme.typography.bodySmall,
                        maxLines = 4, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 12.dp))
                    HorizontalDivider(Modifier.padding(vertical = 8.dp))
                    if (fromRecent) {
                        TextButton(onClick = onForgetRecent) { Text("Убрать из недавних") }
                    }
                    TextButton(onClick = { confirmRemove = true }) { Text("Удалить из библиотеки…") }
                } else {
                    Text("Книга уйдёт из библиотеки. Пока внизу видна кнопка «Вернуть», это можно отменить.")
                    Row(
                        Modifier.fillMaxWidth().padding(top = 8.dp).toggleable(withNotes) { withNotes = it },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(checked = withNotes || withFile, onCheckedChange = null)
                        Spacer(Modifier.width(8.dp))
                        Text("И закладки с заметками")
                    }
                    Row(
                        Modifier.fillMaxWidth().toggleable(withFile) { withFile = it },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(checked = withFile, onCheckedChange = null)
                        Spacer(Modifier.width(8.dp))
                        Text(if (ZipBooks.isEntry(book.uri)) "И ZIP-архив, если в нём нет других книг" else "И сам файл с устройства")
                    }
                    TextButton(onClick = { onRemove(withNotes || withFile, withFile) }) { Text("Удалить") }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(if (confirmRemove) "Отмена" else "Готово") } },
    )
}

/** Removing the ticked books: notes and files optional, undo afterwards. */
@Composable
private fun BulkRemoveDialog(count: Int, onDismiss: () -> Unit, onRemove: (withNotes: Boolean, withFile: Boolean) -> Unit) {
    var withNotes by remember { mutableStateOf(false) }
    var withFile by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Удалить ${booksCount(count)} из библиотеки?") },
        text = {
            Column {
                Text("Пока внизу видна кнопка «Вернуть», это можно отменить. Книги из папок библиотеки при обновлении не вернутся.")
                Row(Modifier.fillMaxWidth().padding(top = 8.dp).toggleable(withNotes) { withNotes = it }, verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = withNotes || withFile, onCheckedChange = null)
                    Spacer(Modifier.width(8.dp))
                    Text("И закладки с заметками")
                }
                Row(Modifier.fillMaxWidth().toggleable(withFile) { withFile = it }, verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = withFile, onCheckedChange = null)
                    Spacer(Modifier.width(8.dp))
                    Text("И сами файлы с устройства")
                }
            }
        },
        confirmButton = { TextButton(onClick = { onRemove(withNotes || withFile, withFile) }) { Text("Удалить") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена") } },
    )
}

/** A library row without a cover: faster to draw on e-ink, more books on a screen. */
@Composable
private fun BookLine(book: RecentBook, onLongClick: () -> Unit, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().combinedClickable(onLongClick = onLongClick, onClick = onClick).padding(vertical = 6.dp)) {
        Text(book.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
        val pct = (book.progress * 100).toInt()
        val status = when (book.status) {
            com.inkreader.settings.Shelf.READING -> "$pct%"
            else -> book.status.label
        }
        val series = book.series.takeIf { it.isNotEmpty() }?.let { com.inkreader.engine.BookSeries.label(it, book.seriesNo) }
        Text(listOfNotNull(book.author, series, status).joinToString(" · "), style = MaterialTheme.typography.bodySmall,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        HorizontalDivider(Modifier.padding(top = 6.dp))
    }
}

@Composable
private fun BookRow(book: RecentBook, coverHeight: Dp, onLongClick: () -> Unit, onClick: () -> Unit) {
    val night = com.inkreader.ui.theme.LocalNight.current
    val eink = LocalDisplayProfile.current == DisplayProfile.EINK
    val context = LocalContext.current
    // Keyed by "scanned" too: the cover appears when the background scan has made it.
    val cover by produceState<android.graphics.Bitmap?>(null, book.uri, book.scanned) {
        value = withContext(Dispatchers.IO) { Covers.load(context, book.uri) }
    }
    Card(
        modifier = Modifier.fillMaxWidth().clip(CardDefaults.shape).combinedClickable(onLongClick = onLongClick, onClick = onClick),
        // E-ink: thin black frame instead of elevation shadow.
        border = if (eink) BorderStroke(1.dp, MaterialTheme.colorScheme.outline) else null,
        elevation = if (eink) CardDefaults.cardElevation(0.dp) else CardDefaults.cardElevation(),
    ) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(width = coverHeight * 2 / 3, height = coverHeight)
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    .background(if (night) MaterialTheme.colorScheme.surfaceVariant else Color.White),
                contentAlignment = Alignment.Center,
            ) {
                val c = cover
                if (c != null) Image(c.asImageBitmap(), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize(),
                    // White covers glare on a black screen.
                    colorFilter = if (night) androidx.compose.ui.graphics.ColorFilter.tint(Color(if (eink) 0xFF707070 else 0xFFA0A0A0), androidx.compose.ui.graphics.BlendMode.Modulate) else null)
                else Text(BookFormat.fromName(book.uri.substringAfterLast("%2F"))?.label ?: "📖",
                    style = MaterialTheme.typography.labelSmall, color = if (night) MaterialTheme.colorScheme.onSurface else Color.Black)
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(book.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                book.author?.let {
                    Text(it, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (book.series.isNotEmpty()) Text(com.inkreader.engine.BookSeries.label(book.series, book.seriesNo),
                    style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val pct = (book.progress * 100).toInt()
                val status = when (book.status) {
                    com.inkreader.settings.Shelf.READING -> "Прочитано $pct%"
                    com.inkreader.settings.Shelf.DONE -> "Прочитана"
                    else -> book.status.label
                } + book.collections.takeIf { it.isNotEmpty() }?.joinToString(", ", prefix = " · ").orEmpty()
                Text(status, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 2.dp))
                if (book.progress > 0f && book.progress < 0.995f) {
                    LinearProgressIndicator(
                        progress = { book.progress },
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                        drawStopIndicator = {},
                    )
                }
            }
        }
    }
}

/** "primary:Documents/Books" -> "Documents/Books". */
private fun folderName(tree: String): String = runCatching {
    if (tree.startsWith("file:")) return Uri.parse(tree).path.orEmpty()
        .removePrefix(android.os.Environment.getExternalStorageDirectory().path).trim('/').ifBlank { "Память устройства" }
    DocumentsContract.getTreeDocumentId(Uri.parse(tree)).substringAfter(':').ifBlank { "Память устройства" }
}.getOrDefault(tree)

@Composable
private fun SettingsDialog(settings: Settings, repo: SettingsRepository, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text("Готово") } },
        title = { Text("Настройки") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("Режим экрана", style = MaterialTheme.typography.titleSmall)
                val autoLabel = "Авто (сейчас: ${if (DisplayDetector.isEinkDevice()) "e-ink" else "цвет"})"
                listOf(
                    DisplayMode.AUTO to autoLabel,
                    DisplayMode.EINK to "Монохром (e-ink)",
                    DisplayMode.COLOR to "Цветной (телефон)",
                ).forEach { (mode, label) ->
                    Row(
                        Modifier.fillMaxWidth()
                            .selectable(settings.displayMode == mode) { scope.launch { repo.setDisplayMode(mode) } }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = settings.displayMode == mode, onClick = null)
                        Spacer(Modifier.width(8.dp))
                        Text(label)
                    }
                }
                HorizontalDivider(Modifier.padding(vertical = 12.dp))
                val profile = LocalDisplayProfile.current
                com.inkreader.ui.reader.ThemeRow(settings.text[profile] ?: com.inkreader.settings.TextSettings.default(profile), profile, compact = true) { t ->
                    scope.launch { repo.setText(profile, t) }
                }
                HorizontalDivider(Modifier.padding(vertical = 12.dp))
                Text("Переводить на", style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Translator.languages.forEach { (code, name) ->
                        FilterChip(
                            selected = settings.translateTo == code,
                            onClick = { scope.launch { repo.setTranslateTo(code) } },
                            label = { Text(name) },
                        )
                    }
                }
                HorizontalDivider(Modifier.padding(vertical = 12.dp))
                Text("Полное обновление e-ink", style = MaterialTheme.typography.titleSmall)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedButton(onClick = { scope.launch { repo.setFullRefreshEvery(settings.fullRefreshEvery - 1) } }) { Text("−") }
                    Text(
                        if (settings.fullRefreshEvery == 0) "никогда" else "каждые ${settings.fullRefreshEvery} стр.",
                        modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                    )
                    OutlinedButton(onClick = { scope.launch { repo.setFullRefreshEvery(settings.fullRefreshEvery + 1) } }) { Text("+") }
                }
                Text("Очистить экран сейчас: долгое нажатие на нижнюю строку страницы.", style = MaterialTheme.typography.bodySmall)
                HorizontalDivider(Modifier.padding(vertical = 12.dp))
                AwakeSection(settings, repo)
                HorizontalDivider(Modifier.padding(vertical = 12.dp))
                TapZonesSection(settings, repo)
                HorizontalDivider(Modifier.padding(vertical = 12.dp))
                SyncSection(settings, repo)
                HorizontalDivider(Modifier.padding(vertical = 12.dp))
                Text("Папки библиотеки", style = MaterialTheme.typography.titleSmall)
                if (settings.folders.isEmpty()) Text("Нет. Добавить: «+ Книги или папка» → «Вся папка».", style = MaterialTheme.typography.bodySmall)
                settings.folders.forEach { tree ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(folderName(tree), modifier = Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
                        TextButton(onClick = {
                            scope.launch {
                                repo.removeFolder(tree)
                                runCatching { context.contentResolver.releasePersistableUriPermission(Uri.parse(tree), Intent.FLAG_GRANT_READ_URI_PERMISSION) }
                            }
                        }) { Text("Убрать") }
                    }
                }
            }
        },
    )
}

/**
 * Sync setup: one shared file, created on the first device ("Создать") and picked on the
 * others ("Выбрать"), in Google Drive or any other cloud app the picker shows.
 */
@Composable
private fun SyncSection(settings: Settings, repo: SettingsRepository) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sync = remember { (context.applicationContext as InkReaderApp).sync }
    val status by sync.status.collectAsState()
    var signInError by remember { mutableStateOf<String?>(null) }
    var signingIn by remember { mutableStateOf(false) }

    fun connect(uri: Uri?) {
        uri ?: return
        runCatching {
            context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        }
        scope.launch { repo.setSyncUri(uri.toString()); sync.syncNow() }
    }
    val create = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { connect(it) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { connect(it) }

    // Google sign-in: the consent screen comes back here.
    suspend fun signedIn(r: AuthorizationResult) {
        val email = withContext(Dispatchers.IO) { r.accessToken?.let(GoogleDrive::email) }
        repo.setSyncDrive(true, email)
        signingIn = false
        sync.syncNow()
    }
    val consent = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { res ->
        scope.launch {
            runCatching { GoogleDrive.resultFromIntent(context, res.data) }
                .onSuccess { signedIn(it) }
                .onFailure {
                    // Shown even when Google just closed its window: picking an account and
                    // coming back with nothing is what a sign-in that Google refused looks like.
                    android.util.Log.w("MonoRead", "Google sign-in failed, result ${res.resultCode}", it)
                    signingIn = false
                    signInError = if (res.data == null) "Google закрыл окно входа без ответа. $SETUP_HINT" else describeSignIn(it)
                }
        }
    }
    fun signIn() {
        signInError = null; signingIn = true
        scope.launch {
            runCatching { GoogleDrive.authorize(context) }
                .onSuccess { r ->
                    val pi = r.pendingIntent
                    if (r.hasResolution() && pi != null) consent.launch(IntentSenderRequest.Builder(pi.intentSender).build())
                    else signedIn(r)
                }
                .onFailure { signingIn = false; signInError = describeSignIn(it) }
        }
    }
    fun disconnect() = scope.launch {
        settings.syncUri?.let { file ->
            runCatching {
                context.contentResolver.releasePersistableUriPermission(Uri.parse(file), Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            }
        }
        repo.setSyncUri(null); repo.setSyncDrive(false)
    }

    Text("Синхронизация", style = MaterialTheme.typography.titleSmall)
    val file = settings.syncUri
    if (!settings.syncDrive && file == null) {
        Text(
            "Позиция, закладки и заметки общие для всех ваших устройств. Войдите в один и тот же Google-аккаунт " +
                "на каждом: MonoRead хранит данные в своей скрытой папке на Google Диске и не видит другие файлы.",
            style = MaterialTheme.typography.bodySmall,
        )
        OutlinedButton(onClick = { signIn() }, enabled = !signingIn, modifier = Modifier.fillMaxWidth().padding(top = 6.dp)) {
            Text(if (signingIn) "Вход…" else "Войти через Google", maxLines = 1)
        }
        signInError?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
        Text("Или через файл в другом облаке (Dropbox, Syncthing...):", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 4.dp)) {
            OutlinedButton(onClick = { create.launch("monoread-sync.json") }, modifier = Modifier.weight(1f)) { Text("Создать", maxLines = 1) }
            OutlinedButton(onClick = { pick.launch(arrayOf("application/json", "application/octet-stream", "text/plain", "*/*")) }, modifier = Modifier.weight(1f)) { Text("Выбрать", maxLines = 1) }
        }
        return
    }
    if (settings.syncDrive) {
        Text("Google Диск" + (settings.syncAccount?.let { ": $it" } ?: ""), style = MaterialTheme.typography.bodyMedium)
    } else if (file != null) {
        val name = remember(file) { DocumentOpener.displayName(context, Uri.parse(file)) }
        val where = remember(file) {
            when (Uri.parse(file).authority) {
                "com.google.android.apps.docs.storage" -> "приложение Google Диск"
                "com.android.externalstorage.documents", "com.android.providers.downloads.documents" -> "память устройства"
                else -> Uri.parse(file).authority.orEmpty()
            }
        }
        Text("Файл: $name ($where)", style = MaterialTheme.typography.bodyMedium)
    }
    val time = java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT)
    Text(
        when {
            status.running -> "Синхронизирую…"
            status.error != null -> "Ошибка: ${status.error}"
            status.lastOk > 0 -> "Синхронизировано в ${time.format(java.util.Date(status.lastOk))}"
            else -> "Ещё не синхронизировано"
        },
        style = MaterialTheme.typography.bodySmall,
    )
    if (status.lastOk > 0 && status.error == null) {
        Text("В облаке книг: ${status.inFile}, из них есть здесь: ${status.matched}", style = MaterialTheme.typography.bodySmall)
        if (status.elsewhere.isNotEmpty()) Text(
            "Читаются на другом устройстве, здесь не найдены: " + status.elsewhere.take(5).joinToString("; "),
            style = MaterialTheme.typography.bodySmall,
        )
    }
    if (settings.syncDrive && status.error == GoogleDrive.NotSignedIn().message) {
        OutlinedButton(onClick = { signIn() }, enabled = !signingIn, modifier = Modifier.fillMaxWidth().padding(top = 6.dp)) { Text("Войти снова", maxLines = 1) }
        signInError?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
        OutlinedButton(onClick = { sync.syncSoon(force = true) }, enabled = !status.running, modifier = Modifier.weight(1f)) { Text("Сейчас", maxLines = 1) }
        OutlinedButton(onClick = { disconnect() }, modifier = Modifier.weight(1f)) { Text("Отключить", maxLines = 1) }
    }
}

/** What went wrong with Google sign-in, in words; the common causes have their own. */
private const val SETUP_HINT = "Проверьте в Google Cloud Console: включён Google Drive API; в Data access добавлено право drive.appdata; " +
    "в Audience приложение опубликовано (или ваш адрес добавлен в Test users); в Clients есть клиент типа Android " +
    "с пакетом com.inkreader и SHA-1 A0:50:D2:BD:82:19:FA:81:67:A2:46:E1:BF:0F:6F:79:F2:94:67:DF."

private fun describeSignIn(e: Throwable): String {
    val code = (e as? ApiException)?.statusCode
    return when (code) {
        CommonStatusCodes.DEVELOPER_ERROR -> "Google не узнал приложение (код 10). $SETUP_HINT"
        CommonStatusCodes.NETWORK_ERROR -> "Нет интернета."
        CommonStatusCodes.API_NOT_CONNECTED, CommonStatusCodes.SERVICE_DISABLED, 1 ->
            "На этом устройстве нет сервисов Google Play: используйте синхронизацию через файл."
        CommonStatusCodes.CANCELED, 12501 -> "Вход не завершён (код $code). Если вы его не отменяли: $SETUP_HINT"
        null -> "Не удалось войти: ${e.message ?: e.javaClass.simpleName}"
        else -> "Не удалось войти (код $code): ${e.message}"
    }
}

/** 3×3 grid over the page: each cell switches Назад → Вперёд → Меню on tap. */
/** How long the screen stays on while reading, for the current display profile. */
@Composable
private fun AwakeSection(settings: Settings, repo: SettingsRepository) {
    val scope = rememberCoroutineScope()
    val profile = LocalDisplayProfile.current
    val current = settings.awake[profile] ?: Settings.defaultAwake(profile)
    Text("Экран при чтении гаснет", style = MaterialTheme.typography.titleSmall)
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Settings.AWAKE_CHOICES.forEach { m ->
            FilterChip(
                selected = current == m,
                onClick = { scope.launch { repo.setAwake(profile, m) } },
                label = { Text(when (m) { 0 -> "Как в системе"; Settings.AWAKE_ALWAYS -> "Никогда"; else -> "$m мин" }) },
            )
        }
    }
    Text("Отсчёт идёт от последнего перелистывания. Для ${if (profile == DisplayProfile.EINK) "e-ink" else "цветного экрана"}.",
        style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun TapZonesSection(settings: Settings, repo: SettingsRepository) {
    val scope = rememberCoroutineScope()
    Text("Касания страницы", style = MaterialTheme.typography.titleSmall)
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        for (layout in com.inkreader.settings.TapZones.entries) Column(
            Modifier.weight(1f).combinedClickable(onClick = { scope.launch { repo.setTapZones(layout) } }),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            TapZonesPicture(layout, settings.leftHanded)
            Row(verticalAlignment = Alignment.CenterVertically) {
                RadioButton(selected = settings.tapZones == layout, onClick = null)
                Text(layout.label, Modifier.padding(start = 4.dp, top = 6.dp, bottom = 6.dp), style = MaterialTheme.typography.bodySmall)
            }
        }
    }
    Text("← назад, → вперёд. Свайп тоже листает.", style = MaterialTheme.typography.bodySmall)
    Row(Modifier.fillMaxWidth().toggleable(settings.leftHanded) { on -> scope.launch { repo.setLeftHanded(on) } },
        verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked = settings.leftHanded, onCheckedChange = null)
        Spacer(Modifier.width(8.dp))
        Text("Для левой руки (зеркально)")
    }
    Row(Modifier.fillMaxWidth().toggleable(settings.invertVolume) { on -> scope.launch { repo.setInvertVolume(on) } },
        verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked = settings.invertVolume, onCheckedChange = null)
        Spacer(Modifier.width(8.dp))
        Text("Громкость вверх — вперёд")
    }
}

/** A small page with its tap zones outlined. */
@Composable
private fun TapZonesPicture(layout: com.inkreader.settings.TapZones, mirror: Boolean) {
    val line = MaterialTheme.colorScheme.outline
    Box(Modifier.size(width = 90.dp, height = 150.dp).border(1.dp, line)) {
        @Composable
        fun zone(l: Float, t: Float, r: Float, b: Float, mark: String, border: Boolean) = Box(
            Modifier.offset(90.dp * l, 150.dp * t).size(90.dp * (r - l), 150.dp * (b - t))
                .then(if (border) Modifier.background(MaterialTheme.colorScheme.surface).border(1.dp, line) else Modifier),
            contentAlignment = Alignment.Center,
        ) { Text(mark, style = MaterialTheme.typography.bodyMedium, maxLines = 1) }
        val bottom = 0.65f
        if (mirror) zone(0f, bottom, 0.72f, 1f, "→", false) else zone(0.28f, bottom, 1f, 1f, "→", false)
        // Drawn in reverse: the zone that wins lies on top.
        layout.zones(mirror).asReversed().forEach { (z, a) ->
            zone(z.left, z.top, z.right, z.bottom, if (a == com.inkreader.settings.TapZones.Action.MENU) "☰" else "←", true)
        }
    }
}

/** Highlights and notes of all books in one list: search, one book only, open at the place, export. */
@Composable
private fun NotesTab(settings: Settings, onOpen: (String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val syncVersion by (context.applicationContext as InkReaderApp).sync.version.collectAsState()
    val all by produceState<List<com.inkreader.notes.Quote>?>(null, settings.library, syncVersion) {
        value = withContext(Dispatchers.IO) { com.inkreader.notes.AllNotes.load(context, settings.library) }
    }
    var query by rememberSaveable { mutableStateOf("") }
    var bookUri by rememberSaveable { mutableStateOf<String?>(null) }
    var pickBook by remember { mutableStateOf(false) }
    val list = all ?: run { Text("Загрузка…", Modifier.padding(top = 12.dp)); return }
    if (list.isEmpty()) {
        Text(
            "Здесь соберутся выделения и заметки из всех книг. В книге выдели текст долгим нажатием и выбери «Выделить» или «Заметка».",
            modifier = Modifier.padding(top = 16.dp),
        )
        return
    }
    val shown = remember(list, query, bookUri) { com.inkreader.notes.AllNotes.filter(list, query, bookUri) }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/markdown")) { uri: Uri? ->
        uri ?: return@rememberLauncherForActivityResult
        val md = com.inkreader.notes.AllNotes.markdown(shown)
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching { context.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(md.toByteArray()) } }.isSuccess
            }
            android.widget.Toast.makeText(context, if (ok) "Сохранено" else "Не удалось сохранить", android.widget.Toast.LENGTH_SHORT).show()
        }
    }
    OutlinedTextField(
        query, { query = it }, singleLine = true,
        placeholder = { Text("Текст, заметка или книга") },
        leadingIcon = { Icon(Icons.Filled.Search, null) },
        trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Filled.Close, "Очистить") } },
        modifier = Modifier.fillMaxWidth(),
    )
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        OutlinedButton(onClick = { pickBook = true }, modifier = Modifier.weight(1f)) {
            Text(bookUri?.let { u -> list.firstOrNull { it.book.uri == u }?.book?.title } ?: "Все книги",
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        OutlinedButton(onClick = { save.launch(com.inkreader.notes.AllNotes.fileName(shown)) }, enabled = shown.isNotEmpty()) {
            Text("В файл", maxLines = 1)
        }
        OutlinedButton(onClick = {
            com.inkreader.ui.reader.TextActions.share(context, com.inkreader.notes.AllNotes.markdown(shown))
        }, enabled = shown.isNotEmpty()) { Text("Отправить", maxLines = 1) }
    }
    Text("${shown.size} из ${list.size}", style = MaterialTheme.typography.bodySmall)
    PagedList(6.dp, Modifier.padding(top = 4.dp)) {
        items(shown, key = { it.book.uri + it.h.id }) { x ->
            Card(
                modifier = Modifier.fillMaxWidth().clip(CardDefaults.shape).combinedClickable(onClick = {
                    com.inkreader.notes.PendingJump.target = x.book.uri to x.h
                    onOpen(x.book.uri)
                }),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                elevation = CardDefaults.cardElevation(0.dp),
            ) {
                Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                    Text("«${x.h.text.trim()}»", style = MaterialTheme.typography.bodyMedium, maxLines = 6, overflow = TextOverflow.Ellipsis)
                    if (x.h.note.isNotBlank()) Text(
                        x.h.note.trim(), style = MaterialTheme.typography.bodyMedium.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold),
                        modifier = Modifier.padding(top = 4.dp), maxLines = 6, overflow = TextOverflow.Ellipsis,
                    )
                    Text("${x.book.title} · ${(x.h.progress * 100).toInt()}%", style = MaterialTheme.typography.bodySmall,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
                }
            }
        }
    }
    if (pickBook) {
        val books = remember(list) { list.groupBy { it.book.uri }.map { (_, g) -> g.first().book to g.size }.sortedBy { it.first.title.lowercase() } }
        AlertDialog(
            onDismissRequest = { pickBook = false },
            title = { Text("Книга") },
            text = {
                LazyColumn {
                    item {
                        TextButton(onClick = { bookUri = null; pickBook = false }) { Text("Все книги · ${list.size}") }
                    }
                    items(books, key = { it.first.uri }) { (b, n) ->
                        TextButton(onClick = { bookUri = b.uri; pickBook = false }) {
                            Text("${b.title} · $n", maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { pickBook = false }) { Text("Отмена") } },
        )
    }
}

/**
 * A list that, on e-ink, also turns by whole screens: two buttons in the corner (and no
 * long smear of partial updates from dragging). On colour screens it is a plain list.
 */
@Composable
internal fun PagedList(spacing: Dp, modifier: Modifier, content: androidx.compose.foundation.lazy.LazyListScope.() -> Unit) {
    val state = androidx.compose.foundation.lazy.rememberLazyListState()
    val eink = LocalDisplayProfile.current == DisplayProfile.EINK
    val scope = rememberCoroutineScope()
    Box(modifier.fillMaxSize()) {
        LazyColumn(
            state = state, verticalArrangement = Arrangement.spacedBy(spacing),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = if (eink) 64.dp else 0.dp),
            content = content,
        )
        if (eink && (state.canScrollForward || state.canScrollBackward)) Row(
            Modifier.align(Alignment.BottomEnd).padding(4.dp)
                .background(MaterialTheme.colorScheme.surface).border(1.dp, MaterialTheme.colorScheme.outline),
        ) {
            fun turn(dir: Int) = scope.launch {
                val h = state.layoutInfo.viewportSize.height
                state.scrollBy(dir * (h * 0.9f))
            }
            TextButton(onClick = { turn(-1) }, enabled = state.canScrollBackward) { Text("▲ Выше") }
            TextButton(onClick = { turn(1) }, enabled = state.canScrollForward) { Text("Ниже ▼") }
        }
    }
}
