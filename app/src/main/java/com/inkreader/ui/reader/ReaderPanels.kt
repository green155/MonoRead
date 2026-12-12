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
import androidx.compose.material3.FilterChip
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.material3.Surface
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
import com.inkreader.translate.Translator
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import com.inkreader.settings.Bookmark
import com.inkreader.settings.Highlight
import java.util.Locale
import kotlinx.coroutines.launch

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

    /**
     * Google Translate's own popup over the reader (its "Translate" text action), else the
     * full app, else the website.
     */
    fun openTranslateApp(context: Context, text: String) {
        val popup = Intent(Intent.ACTION_PROCESS_TEXT).setType("text/plain")
            .putExtra(Intent.EXTRA_PROCESS_TEXT, text)
            .putExtra(Intent.EXTRA_PROCESS_TEXT_READONLY, true)
            .setPackage("com.google.android.apps.translate")
        try { context.startActivity(popup); return } catch (_: ActivityNotFoundException) {}
        translate(context, text)
    }

    /**
     * A dictionary: the apps that offer an action on selected text (dictionaries, Google
     * Translate's popup, Wikipedia...), else a web search for the definition.
     */
    fun define(context: Context, text: String) {
        val word = text.trim().trim { !it.isLetterOrDigit() }.ifBlank { text.trim() }
        val pt = Intent(Intent.ACTION_PROCESS_TEXT).setType("text/plain")
            .putExtra(Intent.EXTRA_PROCESS_TEXT, word)
            .putExtra(Intent.EXTRA_PROCESS_TEXT_READONLY, true)
        val apps = context.packageManager.queryIntentActivities(pt, 0)
        if (apps.isNotEmpty()) {
            try { context.startActivity(Intent.createChooser(pt, "Словарь")); return } catch (_: ActivityNotFoundException) {}
        }
        openUrl(context, "https://www.google.com/search?q=" + Uri.encode("определение $word"))
    }

    fun openUrl(context: Context, url: String) {
        try { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) } catch (_: ActivityNotFoundException) {
            Toast.makeText(context, "Нет приложения для ссылки", Toast.LENGTH_SHORT).show()
        }
    }

    /** Google Translate app if installed, else the website. */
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
    onDefine: () -> Unit,
    onShare: () -> Unit,
    onAsk: () -> Unit,
) {
    ActionBar(modifier, listOf(
        "Спросить ИИ" to onAsk, "Перевести" to onTranslate, "Словарь" to onDefine, "Выделить" to onHighlight,
        "Заметка" to onNote, "Копировать" to onCopy, "Поделиться" to onShare,
    ))
}

/** Bar for a long press on an existing highlight. */
@Composable
fun HighlightBar(modifier: Modifier, hasNote: Boolean, onNote: () -> Unit, onCopy: () -> Unit, onTranslate: () -> Unit, onDelete: () -> Unit, onStyle: () -> Unit) {
    ActionBar(modifier, listOf(
        (if (hasNote) "Заметка" else "Добавить заметку") to onNote, "Стиль" to onStyle, "Копировать" to onCopy,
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
        modifier = Modifier.fillMaxWidth(0.94f),
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
        confirmButton = { TextButton(onClick = onDismiss) { Text("Закрыть") } },
        text = {
            Column {
                // Equal chips, like the theme row: tab labels with tab padding don't fit a phone-width dialog.
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("Главы", "Закладки", "Заметки").forEachIndexed { i, t ->
                        FilterChip(
                            selected = tab == i, onClick = { tab = i },
                            label = { Text(t, maxLines = 1, softWrap = false, modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center) },
                            modifier = Modifier.weight(1f),
                        )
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

/** Card at the bottom of the page with the translation of the selected text. */
@Composable
fun TranslateCard(
    modifier: Modifier,
    text: String,
    to: String,
    onCopy: (String) -> Unit,
    onOpenApp: () -> Unit,
    onClose: () -> Unit,
) {
    val state by androidx.compose.runtime.produceState<Result<Translator.Result>?>(null, text, to) {
        value = if (text.length > Translator.MAX_CHARS) Result.failure(IllegalArgumentException("long"))
        else runCatching { Translator.translate(text, to) }
    }
    CardSurface(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            val r = state?.getOrNull()
            Text(
                if (r != null) "${r.sourceLang.uppercase()} → ${r.targetLang.uppercase()}" else "Перевод",
                style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f),
            )
            IconButton(onClick = onClose) { Icon(Icons.Filled.Close, "Закрыть") }
        }
        Column(Modifier.heightIn(max = 300.dp).verticalScroll(rememberScrollState())) {
            Text(text, fontStyle = FontStyle.Italic, maxLines = 3, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodySmall)
            val r = state
            when {
                r == null -> Text("Перевожу…", Modifier.padding(vertical = 12.dp))
                r.isFailure -> Text(
                    if (text.length > Translator.MAX_CHARS) "Слишком длинный фрагмент для карточки, откройте Google Переводчик."
                    else "Не удалось перевести: нет сети или сервис недоступен.",
                    Modifier.padding(vertical = 12.dp),
                )
                else -> {
                    val t = r.getOrThrow()
                    Text(t.translation, style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(top = 8.dp))
                    t.dict.forEach { (pos, terms) ->
                        Text(
                            androidx.compose.ui.text.buildAnnotatedString {
                                if (pos.isNotBlank()) {
                                    pushStyle(androidx.compose.ui.text.SpanStyle(fontStyle = FontStyle.Italic)); append(pos); append(": "); pop()
                                }
                                append(terms.joinToString(", "))
                            },
                            style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            state?.getOrNull()?.let { t -> TextButton(onClick = { onCopy(t.translation) }) { Text("Копировать") } }
            TextButton(onClick = onOpenApp) { Text("Google Переводчик") }
        }
    }
}

/** A footnote or link opened from the page. [target] is null for external links. */
data class LinkPopup(val uri: String, val external: Boolean, val target: com.inkreader.engine.LinkTarget?)

@Composable
fun FootnoteCard(modifier: Modifier, popup: LinkPopup, onGo: () -> Unit, onOpenUrl: () -> Unit, onClose: () -> Unit) {
    CardSurface(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(if (popup.external) "Ссылка" else "Сноска", style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
            IconButton(onClick = onClose) { Icon(Icons.Filled.Close, "Закрыть") }
        }
        Text(
            if (popup.external) popup.uri else popup.target?.text?.ifBlank { null } ?: "Текст сноски не найден",
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState()),
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            if (popup.external) TextButton(onClick = onOpenUrl) { Text("Открыть") }
            else popup.target?.let { TextButton(onClick = onGo) { Text("Перейти, стр. ${it.page + 1}") } }
        }
    }
}

/** Another device is further in this book. */
@Composable
fun RemotePositionBar(modifier: Modifier, device: String, page: Int, percent: Int, onGo: () -> Unit, onClose: () -> Unit) {
    Surface(modifier, color = MaterialTheme.colorScheme.surface) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 4.dp)) {
                TextButton(onClick = onGo, modifier = Modifier.weight(1f)) {
                    Text("$device: стр. ${page + 1} ($percent%) — перейти", maxLines = 2)
                }
                IconButton(onClick = onClose) { Icon(Icons.Filled.Close, "Остаться здесь") }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outline)
        }
    }
}

/** "Back to page N" after following a link. */
@Composable
fun ReturnBar(modifier: Modifier, page: Int, onReturn: () -> Unit, onClose: () -> Unit) {
    Surface(modifier, color = MaterialTheme.colorScheme.surface) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 4.dp)) {
                TextButton(onClick = onReturn, modifier = Modifier.weight(1f)) { Text("← Вернуться на стр. ${page + 1}") }
                IconButton(onClick = onClose) { Icon(Icons.Filled.Close, "Скрыть") }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outline)
        }
    }
}

@Composable
private fun CardSurface(modifier: Modifier, content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    Surface(modifier, color = MaterialTheme.colorScheme.surface) {
        Column {
            HorizontalDivider(color = MaterialTheme.colorScheme.outline)
            Column(Modifier.padding(start = 16.dp, end = 4.dp, bottom = 4.dp), content = content)
            HorizontalDivider(color = MaterialTheme.colorScheme.outline)
        }
    }
}

/**
 * Picks the font for reflowable books; each name is drawn in its own typeface. User fonts
 * (.ttf/.otf) are copied into the app, so they work even if the original file goes away.
 */
@Composable
fun FontDialog(
    fonts: com.inkreader.engine.BookFonts,
    current: String,
    onPick: (String) -> Unit,
    onChanged: () -> Unit,
    onClose: () -> Unit,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var version by remember { mutableIntStateOf(0) }
    val list = remember(version) { fonts.all() }
    var message by remember { mutableStateOf<String?>(null) }
    val add = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        scope.launch {
            val added = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { importFonts(context, fonts, uris) }
            message = if (added.isEmpty()) "Это не файлы шрифтов: нужны .ttf или .otf." else null
            version++; onChanged()
            // A single new family is most likely the one wanted.
            added.singleOrNull()?.let(onPick)
        }
    }
    AlertDialog(
        onDismissRequest = onClose,
        confirmButton = { TextButton(onClick = onClose) { Text("Готово") } },
        title = { Text("Шрифт") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                list.forEach { f ->
                    Row(
                        Modifier.fillMaxWidth().clickable { onPick(f.id) }.padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        androidx.compose.material3.RadioButton(selected = f.id == current, onClick = { onPick(f.id) })
                        Text(
                            f.name, fontFamily = remember(f) { previewFamily(f) },
                            style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f),
                        )
                        if (f.user) IconButton(onClick = {
                            fonts.delete(f)
                            if (f.id == current) onPick(com.inkreader.engine.BookFonts.builtIn.first().id)
                            version++; onChanged()
                        }) { Icon(Icons.Filled.Delete, "Удалить шрифт") }
                    }
                }
                androidx.compose.material3.OutlinedButton(
                    onClick = { add.launch(arrayOf("*/*")) },
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                ) { Text("Добавить шрифт…") }
                Text(
                    "Файлы .ttf или .otf. Начертания одного шрифта (…-Regular, -Bold, -Italic) выбирайте вместе.",
                    style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp),
                )
                message?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
            }
        },
    )
}

private fun previewFamily(f: com.inkreader.engine.BookFonts.Font): androidx.compose.ui.text.font.FontFamily? = when {
    f.faces.isNotEmpty() -> runCatching {
        androidx.compose.ui.text.font.FontFamily(androidx.compose.ui.text.font.Font(java.io.File(f.faces.first()!!)))
    }.getOrNull()
    f.cssFamily == "serif" -> androidx.compose.ui.text.font.FontFamily.Serif
    f.cssFamily == "sans-serif" -> androidx.compose.ui.text.font.FontFamily.SansSerif
    f.cssFamily == "monospace" -> androidx.compose.ui.text.font.FontFamily.Monospace
    else -> null
}

/** Copies the font files among [uris] into the app; returns the ids of the families added. */
private fun importFonts(context: Context, fonts: com.inkreader.engine.BookFonts, uris: List<Uri>): List<String> {
    val dir = fonts.userDir.apply { mkdirs() }
    val families = mutableSetOf<String>()
    for (uri in uris) {
        val name = com.inkreader.engine.DocumentOpener.displayName(context, uri)
        val ext = name.substringAfterLast('.', "").lowercase()
        if (ext !in com.inkreader.engine.BookFonts.EXTENSIONS) continue
        val safe = name.replace(Regex("[^\\p{L}\\p{N} ._-]"), "_")
        val target = java.io.File(dir, safe)
        val ok = runCatching {
            context.contentResolver.openInputStream(uri)!!.use { input -> target.outputStream().use { input.copyTo(it) } }
            // A font file starts with a known signature; anything else is thrown away.
            val head = target.inputStream().use { s -> ByteArray(4).also { s.read(it) } }
            val sig = String(head, Charsets.ISO_8859_1)
            sig == "OTTO" || sig == "true" || sig == "ttcf" || head.contentEquals(byteArrayOf(0, 1, 0, 0))
        }.getOrDefault(false)
        if (ok) families += "user:" + com.inkreader.engine.BookFonts.familyOf(target.nameWithoutExtension) else target.delete()
    }
    return families.toList()
}

/** Go to a page number or a percentage ("120" or "45%"). */
@Composable
fun GoToDialog(page: Int, count: Int, onDismiss: () -> Unit, onGo: (Int) -> Unit) {
    var input by remember { mutableStateOf("") }
    val target = parseGoTo(input, count)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Перейти") },
        text = {
            Column {
                Text("Сейчас страница ${page + 1} из $count. Номер страницы или процент, например 120 или 45%.",
                    style = MaterialTheme.typography.bodySmall)
                androidx.compose.material3.OutlinedTextField(
                    input, { input = it }, singleLine = true, modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Text),
                    keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { target?.let(onGo) }),
                )
            }
        },
        confirmButton = { TextButton(onClick = { target?.let(onGo) }, enabled = target != null) { Text("Перейти") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена") } },
    )
}

/** "120" -> page index 119; "45%" or "45 %" -> that share of the book. Null if not a number. */
fun parseGoTo(input: String, count: Int): Int? {
    val t = input.trim().replace(',', '.')
    if (t.isEmpty() || count <= 0) return null
    return if (t.endsWith("%")) {
        val p = t.dropLast(1).trim().toFloatOrNull() ?: return null
        ((p.coerceIn(0f, 100f) / 100f) * (count - 1)).let { kotlin.math.round(it).toInt() }
    } else {
        val n = t.toIntOrNull() ?: return null
        (n - 1).coerceIn(0, count - 1)
    }
}

/** While reading aloud: speed and stop. */
@Composable
fun ReadAloudBar(modifier: Modifier, rate: Float, onRate: (Float) -> Unit, onStop: () -> Unit) {
    Surface(modifier, color = MaterialTheme.colorScheme.surface) {
        Column {
            androidx.compose.foundation.layout.Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 8.dp)) {
                Text("Читаю вслух", modifier = Modifier.weight(1f))
                TextButton(onClick = { onRate((rate - 0.25f).coerceAtLeast(0.5f)) }) { Text("−") }
                Text("×" + "%.2f".format(rate).trimEnd('0').trimEnd('.', ','))
                TextButton(onClick = { onRate((rate + 0.25f).coerceAtMost(2.5f)) }) { Text("+") }
                TextButton(onClick = onStop) { Text("Стоп") }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outline)
        }
    }
}

/** Stars (tap the same star again to clear) and a few words about the book. */
@Composable
fun ReviewDialog(title: String, rating: Int, review: String, onDismiss: () -> Unit, onSave: (Int, String) -> Unit) {
    var stars by remember { mutableStateOf(rating) }
    var text by remember { mutableStateOf(review) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        text = {
            Column {
                androidx.compose.foundation.layout.Row {
                    for (i in 1..5) TextButton(onClick = { stars = if (stars == i) 0 else i }) {
                        Text(if (i <= stars) "★" else "☆", style = MaterialTheme.typography.headlineSmall)
                    }
                }
                androidx.compose.material3.OutlinedTextField(
                    text, { text = it }, placeholder = { Text("Отзыв: что запомнилось") },
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp), minLines = 3, maxLines = 8,
                )
            }
        },
        confirmButton = { TextButton(onClick = { onSave(stars, text) }) { Text("Сохранить") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена") } },
    )
}

/** On the last page of a book that has no rating yet. */
@Composable
fun BookEndBar(modifier: Modifier, onRate: () -> Unit, onClose: () -> Unit) {
    Surface(modifier, color = MaterialTheme.colorScheme.surface) {
        Column {
            HorizontalDivider(color = MaterialTheme.colorScheme.outline)
            androidx.compose.foundation.layout.Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 4.dp)) {
                TextButton(onClick = onRate, modifier = Modifier.weight(1f)) { Text("Конец книги · оценить") }
                IconButton(onClick = onClose) { Icon(Icons.Filled.Close, "Скрыть") }
            }
        }
    }
}

/**
 * Claude's answers about a selected passage. Opens with an explanation; follow-up questions keep
 * the conversation. [live]: the answer is shown as it streams in (colour screens); on e-ink it
 * appears once, whole, so the screen is not redrawn for every word.
 */
@Composable
fun AskCard(
    modifier: Modifier,
    book: com.inkreader.ai.ClaudeAssistant.Book,
    apiKey: String?,
    live: Boolean,
    onCopy: (String) -> Unit,
    onClose: () -> Unit,
) {
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var turns by remember(book) { mutableStateOf(listOf<com.inkreader.ai.ClaudeAssistant.Turn>()) }
    var pending by remember(book) { mutableStateOf<String?>(null) }   // question being answered
    var partial by remember(book) { mutableStateOf("") }
    var error by remember(book) { mutableStateOf<String?>(null) }
    var draft by remember(book) { mutableStateOf("") }
    var job by remember(book) { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    val scroll = rememberScrollState()

    fun ask(question: String) {
        val key = apiKey ?: return
        if (pending != null || question.isBlank()) return
        val history = turns
        pending = question; partial = ""; error = null
        job = scope.launch {
            try {
                val answer = com.inkreader.ai.ClaudeAssistant.ask(key, book, history, question) { text ->
                    if (live) scope.launch { partial = text }
                }
                turns = history + com.inkreader.ai.ClaudeAssistant.Turn(question, answer)
            } catch (e: com.inkreader.ai.ClaudeAssistant.Failure) {
                error = e.message
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                error = "Не удалось получить ответ: ${e.message?.take(160)}"
            } finally {
                pending = null; partial = ""
            }
        }
    }
    androidx.compose.runtime.LaunchedEffect(book, apiKey) { if (apiKey != null && turns.isEmpty()) ask(EXPLAIN) }
    androidx.compose.runtime.DisposableEffect(book) { onDispose { job?.cancel() } }
    androidx.compose.runtime.LaunchedEffect(turns.size, partial.length / 200) { scroll.scrollTo(scroll.maxValue) }

    CardSurface(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("ИИ-помощник", style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
            IconButton(onClick = onClose) { Icon(Icons.Filled.Close, "Закрыть") }
        }
        Column(Modifier.heightIn(max = 360.dp).verticalScroll(scroll)) {
            Text("«${book.passage}»", fontStyle = FontStyle.Italic, maxLines = 3, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodySmall)
            if (apiKey == null) {
                Text("Добавьте свой ключ API Claude: Настройки (шестерёнка в библиотеке) → ИИ-помощник.",
                    Modifier.padding(vertical = 12.dp))
            }
            turns.forEachIndexed { i, t ->
                if (i > 0 || t.question != EXPLAIN) Text(t.question, style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.padding(top = 12.dp))
                Text(t.answer, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(top = 6.dp))
            }
            pending?.let { q ->
                if (q != EXPLAIN || turns.isNotEmpty()) Text(q, style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.padding(top = 12.dp))
                Text(partial.ifEmpty { "Думаю…" }, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(top = 6.dp))
            }
            error?.let { Text(it, Modifier.padding(vertical = 12.dp)) }
        }
        if (apiKey != null) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
                androidx.compose.material3.OutlinedTextField(
                    value = draft, onValueChange = { draft = it }, singleLine = true,
                    placeholder = { Text("Свой вопрос…") }, modifier = Modifier.weight(1f),
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Send),
                    keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSend = { ask(draft.trim()); draft = "" }),
                )
                TextButton(enabled = pending == null && draft.isNotBlank(), onClick = { ask(draft.trim()); draft = "" }) { Text("Спросить") }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                if (turns.isEmpty() && error != null) TextButton(onClick = { ask(EXPLAIN) }) { Text("Ещё раз") }
                if (turns.isNotEmpty()) {
                    TextButton(enabled = pending == null, onClick = { ask("Расскажи подробнее.") }) { Text("Подробнее") }
                    TextButton(onClick = { onCopy(turns.last().answer) }) { Text("Копировать") }
                }
            }
        }
    }
}

private const val EXPLAIN = "Объясни этот фрагмент."
