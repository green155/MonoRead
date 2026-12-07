package com.inkreader.ui.reader

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.materialIcon
import androidx.compose.material.icons.materialPath
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.inkreader.engine.TocItem
import com.inkreader.settings.Bookmark
import com.inkreader.settings.Highlight
import java.util.Locale

/** Material "bookmark" icons (not in icons-core). */
object BookIcons {
    val Bookmark: ImageVector = materialIcon("Filled.Bookmark") {
        materialPath {
            moveTo(17f, 3f); horizontalLineTo(7f)
            curveToRelative(-1.1f, 0f, -2f, 0.9f, -2f, 2f)
            verticalLineToRelative(16f); lineToRelative(7f, -3f); lineToRelative(7f, 3f)
            verticalLineTo(5f)
            curveToRelative(0f, -1.1f, -0.9f, -2f, -2f, -2f); close()
        }
    }
    val BookmarkBorder: ImageVector = materialIcon("Outlined.BookmarkBorder") {
        materialPath {
            moveTo(17f, 3f); horizontalLineTo(7f)
            curveToRelative(-1.1f, 0f, -2f, 0.9f, -2f, 2f)
            verticalLineToRelative(16f); lineToRelative(7f, -3f); lineToRelative(7f, 3f)
            verticalLineTo(5f)
            curveToRelative(0f, -1.1f, -0.9f, -2f, -2f, -2f); close()
            moveTo(17f, 18f); lineToRelative(-5f, -2.18f); lineTo(7f, 18f); verticalLineTo(5f)
            horizontalLineToRelative(10f); verticalLineToRelative(13f); close()
        }
    }
}

/** Actions for selected text: copy, share and translate go to other apps. */
object TextActions {
    fun copy(context: Context, text: String) {
        val cm = context.getSystemService(ClipboardManager::class.java)
        cm.setPrimaryClip(ClipData.newPlainText("text", text))
        // Android 13+ shows its own confirmation.
        if (android.os.Build.VERSION.SDK_INT < 33) Toast.makeText(context, "Скопировано", Toast.LENGTH_SHORT).show()
    }

    fun share(context: Context, text: String) {
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
        context.startActivity(Intent.createChooser(send, "Поделиться"))
    }

    /** Google Translate app if installed, else any "translate" text processor, else the website. */
    fun translate(context: Context, text: String) {
        val gt = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
            .setPackage("com.google.android.apps.translate")
        try { context.startActivity(gt); return } catch (_: ActivityNotFoundException) {}
        val tl = Locale.getDefault().language.ifBlank { "ru" }
        val web = Intent(Intent.ACTION_VIEW,
            Uri.parse("https://translate.google.com/?sl=auto&tl=$tl&op=translate&text=" + Uri.encode(text)))
        try { context.startActivity(web) } catch (_: ActivityNotFoundException) {
            Toast.makeText(context, "Нет приложения для перевода", Toast.LENGTH_SHORT).show()
        }
    }
}

/** Bar shown under a finished selection. */
@Composable
fun SelectionBar(
    modifier: Modifier,
    onCopy: () -> Unit,
    onHighlight: () -> Unit,
    onNote: () -> Unit,
    onTranslate: () -> Unit,
    onShare: () -> Unit,
) {
    ActionBar(modifier, listOf(
        "Копировать" to onCopy, "Выделить" to onHighlight, "Заметка" to onNote,
        "Перевести" to onTranslate, "Поделиться" to onShare,
    ))
}

/** Bar for a long press on an existing highlight. */
@Composable
fun HighlightBar(modifier: Modifier, hasNote: Boolean, onNote: () -> Unit, onCopy: () -> Unit, onTranslate: () -> Unit, onDelete: () -> Unit) {
    ActionBar(modifier, listOf(
        (if (hasNote) "Заметка" else "Добавить заметку") to onNote, "Копировать" to onCopy,
        "Перевести" to onTranslate, "Удалить" to onDelete,
    ))
}

@Composable
private fun ActionBar(modifier: Modifier, actions: List<Pair<String, () -> Unit>>) {
    Surface(modifier, color = MaterialTheme.colorScheme.surface, shadowElevation = 0.dp, tonalElevation = 0.dp) {
        Column {
            HorizontalDivider(color = MaterialTheme.colorScheme.outline)
            // Wraps to two lines on narrow screens instead of squeezing the labels.
            androidx.compose.foundation.layout.FlowRow(
                Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
            ) {
                actions.forEach { (label, action) -> TextButton(onClick = action) { Text(label, maxLines = 1) } }
            }
        }
    }
}

/** Note editor for a new or existing highlight. */
@Composable
fun NoteDialog(quote: String, initial: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var note by remember { mutableStateOf(initial) }
    val focus = remember { FocusRequester() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Заметка") },
        text = {
            Column {
                Text("«$quote»", maxLines = 4, overflow = TextOverflow.Ellipsis, fontStyle = FontStyle.Italic,
                    style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(bottom = 8.dp))
                OutlinedTextField(note, { note = it }, modifier = Modifier.fillMaxWidth().focusRequester(focus), minLines = 3)
            }
        },
        confirmButton = { TextButton(onClick = { onSave(note.trim()) }) { Text("Сохранить") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена") } },
    )
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
}

data class SearchResult(val page: Int, val snippet: String)

/** Search dialog: the query field and results that stream in while pages are scanned. */
@Composable
fun SearchDialog(
    query: String,
    results: List<SearchResult>,
    running: Boolean,
    scanned: Int,
    total: Int,
    onQuery: (String) -> Unit,
    onPick: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    var text by remember { mutableStateOf(query) }
    val focus = remember { FocusRequester() }
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text("Закрыть") } },
        title = { Text("Поиск") },
        text = {
            Column {
                OutlinedTextField(
                    text, { text = it },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().focusRequester(focus),
                    trailingIcon = { IconButton(onClick = { onQuery(text) }) { Icon(Icons.Filled.Search, "Найти") } },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { onQuery(text) }),
                )
                val status = when {
                    query.isBlank() -> ""
                    running -> "Ищу… ${scanned}/$total стр., найдено ${results.size}"
                    results.isEmpty() -> "Ничего не найдено"
                    else -> "Найдено: ${results.size}${if (results.size >= SEARCH_LIMIT) "+" else ""}"
                }
                if (status.isNotEmpty()) Text(status, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(vertical = 6.dp))
                LazyColumn(Modifier.heightIn(max = 420.dp)) {
                    items(results) { r ->
                        Column(Modifier.fillMaxWidth().clickable { onPick(r.page) }.padding(vertical = 8.dp)) {
                            Text("Стр. ${r.page + 1}", style = MaterialTheme.typography.labelMedium)
                            Text(r.snippet, style = MaterialTheme.typography.bodyMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
                        }
                        HorizontalDivider()
                    }
                }
            }
        },
    )
    LaunchedEffect(Unit) { if (query.isEmpty()) runCatching { focus.requestFocus() } }
}

const val SEARCH_LIMIT = 500

/** Thin bar over the page while search hits are shown: previous/next hit, back to the list, close. */
@Composable
fun SearchBar(modifier: Modifier, query: String, index: Int, count: Int, onPrev: () -> Unit, onNext: () -> Unit, onList: () -> Unit, onClose: () -> Unit) {
    Surface(modifier, color = MaterialTheme.colorScheme.surface) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 4.dp)) {
                IconButton(onClick = onPrev, enabled = index > 0) { Icon(Icons.Filled.KeyboardArrowLeft, "Предыдущее") }
                Text(
                    "«$query»  ${index + 1}/$count", maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).clickable(onClick = onList).padding(vertical = 8.dp),
                )
                IconButton(onClick = onNext, enabled = index < count - 1) { Icon(Icons.Filled.KeyboardArrowRight, "Следующее") }
                IconButton(onClick = onClose) { Icon(Icons.Filled.Close, "Закрыть поиск") }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outline)
        }
    }
}

/** Contents, bookmarks and notes in one dialog with tabs. */
@Composable
fun BookDialog(
    toc: List<TocItem>?,
    bookmarks: List<Bookmark>,
    highlights: List<Highlight>,
    currentPage: Int,
    pageOf: (page: Int, progress: Float) -> Int,
    initialTab: Int,
    onPick: (Int) -> Unit,
    onDeleteBookmark: (Bookmark) -> Unit,
    onDeleteHighlight: (Highlight) -> Unit,
    onEditNote: (Highlight) -> Unit,
    onDismiss: () -> Unit,
) {
    var tab by remember { mutableIntStateOf(initialTab) }
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text("Закрыть") } },
        text = {
            Column {
                PrimaryTabRow(selectedTabIndex = tab) {
                    listOf("Оглавление", "Закладки", "Заметки").forEachIndexed { i, t ->
                        Tab(selected = tab == i, onClick = { tab = i }, text = { Text(t, maxLines = 1, softWrap = false) })
                    }
                }
                Column(Modifier.heightIn(min = 120.dp, max = 480.dp).padding(top = 8.dp)) {
                    when (tab) {
                        0 -> TocList(toc, currentPage, onPick)
                        1 -> if (bookmarks.isEmpty()) Text("Закладок нет. Добавить: значок закладки в меню.", Modifier.padding(8.dp))
                        else LazyColumn {
                            items(bookmarks.sortedBy { it.progress }, key = { it.id }) { b ->
                                val p = pageOf(b.page, b.progress)
                                Row(Modifier.fillMaxWidth().clickable { onPick(p) }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text("Стр. ${p + 1}", style = MaterialTheme.typography.labelMedium)
                                        Text(b.snippet.ifBlank { "—" }, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    }
                                    IconButton(onClick = { onDeleteBookmark(b) }) { Icon(Icons.Filled.Delete, "Удалить закладку") }
                                }
                                HorizontalDivider()
                            }
                        }
                        else -> if (highlights.isEmpty()) Text("Выделений и заметок нет. Долгое нажатие на текст выделяет слово, потяните, чтобы выделить больше.", Modifier.padding(8.dp))
                        else LazyColumn {
                            items(highlights.sortedBy { it.progress }, key = { it.id }) { h ->
                                val p = pageOf(h.page, h.progress)
                                Row(Modifier.fillMaxWidth().clickable { onPick(p) }.padding(vertical = 6.dp), verticalAlignment = Alignment.Top) {
                                    Column(Modifier.weight(1f)) {
                                        Text("Стр. ${p + 1}", style = MaterialTheme.typography.labelMedium)
                                        Text("«${h.text}»", maxLines = 4, overflow = TextOverflow.Ellipsis)
                                        if (h.note.isNotBlank()) Text(h.note, fontStyle = FontStyle.Italic, fontWeight = FontWeight.Medium,
                                            modifier = Modifier.padding(top = 2.dp))
                                    }
                                    IconButton(onClick = { onEditNote(h) }) { Icon(Icons.Filled.Edit, "Заметка") }
                                    IconButton(onClick = { onDeleteHighlight(h) }) { Icon(Icons.Filled.Delete, "Удалить") }
                                }
                                HorizontalDivider()
                            }
                        }
                    }
                }
            }
        },
    )
}

@Composable
private fun TocList(list: List<TocItem>?, current: Int, onPick: (Int) -> Unit) {
    when {
        list == null -> Text("Загрузка…")
        list.isEmpty() -> Text("В книге нет оглавления", Modifier.padding(8.dp))
        else -> {
            // Bold for the chapter we are in; start scrolled to it.
            val currentIdx = list.indexOfLast { it.page in 0..current }.coerceAtLeast(0)
            val state = rememberLazyListState(initialFirstVisibleItemIndex = (currentIdx - 3).coerceAtLeast(0))
            LazyColumn(state = state) {
                itemsIndexed(list) { i, item ->
                    Row(
                        Modifier.fillMaxWidth()
                            .clickable(enabled = item.page >= 0) { onPick(item.page) }
                            .padding(start = (item.level * 16).dp, top = 10.dp, bottom = 10.dp),
                    ) {
                        Text(item.title, modifier = Modifier.weight(1f),
                            fontWeight = if (i == currentIdx) FontWeight.Bold else FontWeight.Normal)
                        if (item.page >= 0) Text("${item.page + 1}", modifier = Modifier.padding(start = 8.dp))
                    }
                }
            }
        }
    }
}
