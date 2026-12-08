package com.inkreader.ui.library

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import com.inkreader.translate.Translator
import androidx.compose.ui.draw.clip
import com.inkreader.settings.AnnotationStore
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.inkreader.display.DisplayDetector
import com.inkreader.display.DisplayMode
import com.inkreader.display.DisplayProfile
import com.inkreader.engine.BookFormat
import com.inkreader.engine.DocumentOpener
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.inkreader.settings.RecentBook
import com.inkreader.settings.Settings
import com.inkreader.settings.SettingsRepository
import com.inkreader.ui.theme.LocalDisplayProfile
import kotlinx.coroutines.launch

private val SUPPORTED_MIME = arrayOf("*/*") // filtered by DocumentOpener; many book types have no reliable MIME

@Composable
fun LibraryScreen(settings: Settings, repo: SettingsRepository, onOpen: (String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var showSettings by remember { mutableStateOf(false) }
    var toRemove by remember { mutableStateOf<RecentBook?>(null) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        uri ?: return@rememberLauncherForActivityResult
        runCatching {
            context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val title = DocumentOpener.displayName(context, uri)
        scope.launch { repo.touchBookIfNew(uri.toString(), title) }
        onOpen(uri.toString())
    }

    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.safeDrawingPadding().padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Библиотека", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.weight(1f))
                IconButton(onClick = { showSettings = true }) {
                    Icon(Icons.Filled.Settings, contentDescription = "Настройки")
                }
            }
            Spacer(Modifier.padding(8.dp))
            Button(onClick = { picker.launch(SUPPORTED_MIME) }, modifier = Modifier.fillMaxWidth()) {
                Text("Открыть книгу")
            }
            Spacer(Modifier.padding(8.dp))
            if (settings.recentBooks.isEmpty()) {
                Text(
                    "Пока пусто. Поддерживаются: EPUB, FB2, FB2.ZIP, MOBI, AZW3, PDF, XPS, DOCX, ODT, RTF, TXT, " +
                        "HTML, Markdown, CBZ, CBR, CB7, DjVu и изображения.",
                )
            } else {
                Text("Недавние", style = MaterialTheme.typography.titleMedium)
                Text("Долгое нажатие на книгу убирает её из списка", style = MaterialTheme.typography.bodySmall)
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
                    items(settings.recentBooks, key = { it.uri }) { book ->
                        BookRow(book, onLongClick = { toRemove = book }) { onOpen(book.uri) }
                    }
                }
            }
        }
    }

    if (showSettings) SettingsDialog(settings, repo) { showSettings = false }
    toRemove?.let { book ->
        var withNotes by remember(book.uri) { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { toRemove = null },
            title = { Text("Убрать из списка?") },
            text = {
                Column {
                    Text("«${book.title}» исчезнет из библиотеки. Сам файл останется на месте.")
                    Row(
                        Modifier.fillMaxWidth().padding(top = 12.dp)
                            .toggleable(withNotes) { withNotes = it },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(checked = withNotes, onCheckedChange = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Удалить и закладки с заметками")
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val uri = book.uri
                    toRemove = null
                    scope.launch {
                        repo.removeBook(uri)
                        withContext(Dispatchers.IO) {
                            Covers.delete(context, uri)
                            if (withNotes) AnnotationStore(context, uri).delete()
                            // Give back the read permission unless notes are kept for reopening it later.
                            if (withNotes) runCatching {
                                context.contentResolver.releasePersistableUriPermission(Uri.parse(uri), Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                        }
                    }
                }) { Text("Убрать") }
            },
            dismissButton = { TextButton(onClick = { toRemove = null }) { Text("Отмена") } },
        )
    }
}

@Composable
private fun BookRow(book: RecentBook, onLongClick: () -> Unit, onClick: () -> Unit) {
    val eink = LocalDisplayProfile.current == DisplayProfile.EINK
    val context = LocalContext.current
    val cover by produceState<android.graphics.Bitmap?>(null, book.uri) {
        value = withContext(Dispatchers.IO) { Covers.load(context, book.uri) }
    }
    Card(
        modifier = Modifier.fillMaxWidth().clip(CardDefaults.shape).combinedClickable(onLongClick = onLongClick, onClick = onClick),
        // E-ink: thin black frame instead of elevation shadow.
        border = if (eink) BorderStroke(1.dp, MaterialTheme.colorScheme.outline) else null,
        elevation = if (eink) CardDefaults.cardElevation(0.dp) else CardDefaults.cardElevation(),
    ) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(width = 56.dp, height = 84.dp)
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    .background(Color.White),
                contentAlignment = Alignment.Center,
            ) {
                val c = cover
                if (c != null) Image(c.asImageBitmap(), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                else Text(BookFormat.fromName(book.title)?.label ?: "📖", style = MaterialTheme.typography.labelSmall, color = Color.Black)
            }
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(book.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                book.author?.let {
                    Text(it, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Spacer(Modifier.padding(2.dp))
                val pct = (book.progress * 100).toInt()
                Text(if (book.progress > 0f || book.page > 0) "Прочитано $pct%" else "Не начата", style = MaterialTheme.typography.bodySmall)
                if (book.progress > 0f) {
                    LinearProgressIndicator(
                        progress = { book.progress },
                        modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                        drawStopIndicator = {},
                    )
                }
            }
        }
    }
}

@Composable
private fun SettingsDialog(settings: Settings, repo: SettingsRepository, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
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
            }
        },
    )
}
