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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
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
import com.inkreader.settings.AnnotationStore
import com.inkreader.settings.RecentBook
import com.inkreader.settings.Settings
import com.inkreader.settings.SettingsRepository
import com.inkreader.translate.Translator
import com.inkreader.ui.theme.LocalDisplayProfile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.activity.result.IntentSenderRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.CommonStatusCodes
import com.inkreader.sync.GoogleDrive

private val ANY_FILE = arrayOf("*/*") // filtered by extension; many book types have no reliable MIME

private enum class Sort(val label: String) { TITLE("Название"), AUTHOR("Автор"), ADDED("Новые") }

@Composable
fun LibraryScreen(settings: Settings, repo: SettingsRepository, onOpen: (String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val scanner = remember { (context.applicationContext as InkReaderApp).scanner }
    val scan by scanner.progress.collectAsState()
    var showSettings by remember { mutableStateOf(false) }
    var toRemove by remember { mutableStateOf<Pair<RecentBook, Boolean>?>(null) }   // book, from the recent tab
    // Recent first once something was read; an empty app opens on the library.
    var tab by rememberSaveable { mutableStateOf(if (settings.recent.isEmpty()) 1 else 0) }

    fun persist(uri: Uri) = runCatching {
        context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }

    val openOne = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        uri ?: return@rememberLauncherForActivityResult
        persist(uri)
        val name = DocumentOpener.displayName(context, uri)
        scope.launch { repo.touchBookIfNew(uri.toString(), name) }
        onOpen(uri.toString())
    }
    val addMany = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris: List<Uri> ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        scope.launch {
            val books = withContext(Dispatchers.IO) { uris.map { persist(it); it.toString() to DocumentOpener.displayName(context, it) } }
            repo.addBooks(books)
            scanner.refresh()
        }
    }
    val addFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree: Uri? ->
        tree ?: return@rememberLauncherForActivityResult
        persist(tree)
        scope.launch { repo.addFolder(tree.toString()); scanner.refresh() }
    }

    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.safeDrawingPadding().padding(horizontal = 16.dp, vertical = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("MonoRead", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.weight(1f))
                IconButton(onClick = { showSettings = true }) { Icon(Icons.Filled.Settings, contentDescription = "Настройки") }
            }
            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("Недавние", "Библиотека · ${settings.library.size}").forEachIndexed { i, label ->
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
            if (tab == 0) RecentTab(settings, onOpen, onOpenFile = { openOne.launch(ANY_FILE) }, onLongClick = { toRemove = it to true })
            else LibraryTab(
                settings,
                onOpen = onOpen,
                onAddFiles = { addMany.launch(ANY_FILE) },
                onAddFolder = { addFolder.launch(null) },
                onRefresh = { scanner.refresh() },
                onLongClick = { toRemove = it to false },
            )
        }
    }

    if (showSettings) SettingsDialog(settings, repo) { showSettings = false }
    toRemove?.let { (book, fromRecent) ->
        RemoveDialog(book, fromRecent, onDismiss = { toRemove = null }, onForgetRecent = {
            toRemove = null
            scope.launch { repo.forgetRecent(book.uri) }
        }) { withNotes ->
            toRemove = null
            val uri = book.uri
            scope.launch {
                repo.removeBook(uri)
                withContext(Dispatchers.IO) {
                    Covers.delete(context, uri)
                    if (withNotes) AnnotationStore(context, uri).delete()
                    // Keep the read permission while notes are kept (the book can come back), and for folder books.
                    if (withNotes && !DocumentsContract.isTreeUri(Uri.parse(uri))) runCatching {
                        context.contentResolver.releasePersistableUriPermission(Uri.parse(uri), Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                }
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
    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
        items(recent, key = { it.uri }) { book -> BookRow(book, 84.dp, onLongClick = { onLongClick(book) }) { onOpen(book.uri) } }
    }
}

@Composable
private fun LibraryTab(
    settings: Settings,
    onOpen: (String) -> Unit,
    onAddFiles: () -> Unit,
    onAddFolder: () -> Unit,
    onRefresh: () -> Unit,
    onLongClick: (RecentBook) -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    var sort by rememberSaveable { mutableStateOf(Sort.TITLE) }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        OutlinedButton(onClick = onAddFiles, modifier = Modifier.weight(1f)) { Text("+ Файлы", maxLines = 1) }
        OutlinedButton(onClick = onAddFolder, modifier = Modifier.weight(1f)) { Text("+ Папка", maxLines = 1) }
        if (settings.folders.isNotEmpty()) IconButton(onClick = onRefresh) { Icon(Icons.Filled.Refresh, "Обновить папки") }
    }
    if (settings.library.isEmpty()) {
        Text(
            "Библиотека пуста. «+ Файлы» добавляет сразу много книг, «+ Папка» — все книги из папки " +
                "(например Documents/Books), новые файлы из неё появятся сами.\n\nФорматы: EPUB, FB2, FB2.ZIP, MOBI, AZW3, PDF, " +
                "DjVu, XPS, DOCX, ODT, RTF, TXT, HTML, Markdown, CBZ, CBR, CB7.",
            modifier = Modifier.padding(top = 16.dp),
        )
        return
    }
    OutlinedTextField(
        query, { query = it }, singleLine = true,
        placeholder = { Text("Название или автор") },
        leadingIcon = { Icon(Icons.Filled.Search, null) },
        trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Filled.Close, "Очистить") } },
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
    )
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Sort.entries.forEach { s ->
            FilterChip(selected = sort == s, onClick = { sort = s }, label = { Text(s.label, maxLines = 1) })
        }
    }
    val books = remember(settings.library, query, sort) {
        val q = query.trim().lowercase()
        settings.library
            .filter { q.isEmpty() || it.title.lowercase().contains(q) || it.author.orEmpty().lowercase().contains(q) }
            .let { list ->
                when (sort) {
                    Sort.TITLE -> list.sortedBy { it.title.lowercase() }
                    Sort.AUTHOR -> list.sortedWith(compareBy({ it.author.isNullOrBlank() }, { lastName(it.author).lowercase() }, { it.title.lowercase() }))
                    Sort.ADDED -> list.sortedByDescending { it.added }
                }
            }
    }
    if (books.isEmpty()) Text("Ничего не найдено", Modifier.padding(top = 12.dp))
    LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 4.dp)) {
        items(books, key = { it.uri }) { book -> BookRow(book, 60.dp, onLongClick = { onLongClick(book) }) { onOpen(book.uri) } }
    }
}

/** "Лев Толстой" -> "Толстой"; "Толстой, Лев" stays sortable as is. */
private fun lastName(author: String?): String {
    val a = author?.trim().orEmpty()
    if (a.isEmpty() || a.contains(',')) return a
    return a.substringAfterLast(' ')
}

@Composable
private fun RemoveDialog(
    book: RecentBook,
    fromRecent: Boolean,
    onDismiss: () -> Unit,
    onForgetRecent: () -> Unit,
    onRemove: (withNotes: Boolean) -> Unit,
) {
    var withNotes by remember(book.uri) { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(book.title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        text = {
            Column {
                if (fromRecent) {
                    TextButton(onClick = onForgetRecent) { Text("Убрать из недавних") }
                    Text("Книга останется в библиотеке.", style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(start = 12.dp, bottom = 12.dp))
                    HorizontalDivider()
                }
                TextButton(onClick = { onRemove(withNotes) }) { Text("Удалить из библиотеки") }
                Text("Сам файл останется на месте.", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(start = 12.dp))
                Row(
                    Modifier.fillMaxWidth().padding(top = 8.dp).toggleable(withNotes) { withNotes = it },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(checked = withNotes, onCheckedChange = null)
                    Spacer(Modifier.width(8.dp))
                    Text("И закладки с заметками")
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена") } },
    )
}

@Composable
private fun BookRow(book: RecentBook, coverHeight: Dp, onLongClick: () -> Unit, onClick: () -> Unit) {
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
                    .background(Color.White),
                contentAlignment = Alignment.Center,
            ) {
                val c = cover
                if (c != null) Image(c.asImageBitmap(), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                else Text(BookFormat.fromName(book.uri.substringAfterLast("%2F"))?.label ?: "📖",
                    style = MaterialTheme.typography.labelSmall, color = Color.Black)
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(book.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                book.author?.let {
                    Text(it, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                val pct = (book.progress * 100).toInt()
                val status = when {
                    book.progress >= 0.995f -> "Прочитана"
                    book.progress > 0f || book.page > 0 -> "Прочитано $pct%"
                    else -> "Не начата"
                }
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
                HorizontalDivider(Modifier.padding(vertical = 12.dp))
                SyncSection(settings, repo)
                HorizontalDivider(Modifier.padding(vertical = 12.dp))
                Text("Папки библиотеки", style = MaterialTheme.typography.titleSmall)
                if (settings.folders.isEmpty()) Text("Нет. Добавить: «+ Папка» в разделе «Библиотека».", style = MaterialTheme.typography.bodySmall)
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
