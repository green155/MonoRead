package com.inkreader.ui.reader

import android.graphics.Bitmap
import android.net.Uri
import android.util.LruCache
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.inkreader.display.DisplayProfile
import com.inkreader.engine.Document
import com.inkreader.engine.DocumentOpener
import com.inkreader.engine.TocItem
import com.inkreader.settings.RecentBook
import com.inkreader.settings.Settings
import com.inkreader.settings.SettingsRepository
import com.inkreader.settings.TextSettings
import com.inkreader.ui.theme.LocalDisplayProfile
import com.inkreader.ui.theme.LocalEink
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
fun ReaderScreen(
    uri: Uri,
    settings: Settings,
    repo: SettingsRepository,
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    val doc by produceState<Result<Document>?>(null, uri) {
        val opened = withContext(Dispatchers.IO) { runCatching { DocumentOpener.open(context, uri) } }
        value = opened
        awaitDispose { opened.getOrNull()?.let { d -> Thread { d.close() }.start() } }
    }

    DisposableEffect(Unit) {
        PageKeys.readerActive = true
        onDispose { PageKeys.readerActive = false }
    }

    // Saved position is read once, when the book is opened.
    val saved = remember(uri) { settings.recentBooks.firstOrNull { it.uri == uri.toString() } }

    Surface(Modifier.fillMaxSize(), color = Color.White) {
        when (val r = doc) {
            null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("Открываю…", color = Color.Black) }
            else -> r.fold(
                onSuccess = { Reader(it, uri, saved, settings, repo, onClose) },
                onFailure = { e ->
                    Column(Modifier.safeDrawingPadding().padding(24.dp)) {
                        Text("Не удалось открыть файл", style = MaterialTheme.typography.titleLarge, color = Color.Black)
                        Spacer(Modifier.padding(4.dp))
                        Text(e.message ?: e.javaClass.simpleName, color = Color.Black)
                        Spacer(Modifier.padding(8.dp))
                        OutlinedButton(onClick = onClose) { Text("В библиотеку") }
                    }
                },
            )
        }
    }
}

@Composable
private fun Reader(
    doc: Document,
    uri: Uri,
    saved: RecentBook?,
    settings: Settings,
    repo: SettingsRepository,
    onClose: () -> Unit,
) {
    val profile = LocalDisplayProfile.current
    val eink = LocalEink.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val text = settings.text[profile] ?: TextSettings.default(profile)
    val title = remember(uri) { saved?.title ?: doc.title ?: "" }

    var page by remember(uri) { mutableIntStateOf(0) }
    var pageCount by remember(uri) { mutableIntStateOf(doc.pageCount) }
    var ready by remember(uri) { mutableStateOf(false) }
    var layoutVersion by remember(uri) { mutableIntStateOf(0) }
    var direction by remember { mutableIntStateOf(1) }
    var menuVisible by remember { mutableStateOf(false) }
    var tocVisible by remember { mutableStateOf(false) }
    var flashBlack by remember { mutableStateOf(false) }
    var turnsSinceFull by remember { mutableIntStateOf(0) }
    var firstLayout by remember(uri) { mutableStateOf(true) }

    fun progressOf(p: Int, count: Int) = if (count <= 1) 0f else p.toFloat() / (count - 1)

    fun goTo(target: Int) {
        val t = target.coerceIn(0, pageCount - 1)
        if (t == page) return
        direction = if (t > page) 1 else -1
        page = t
    }

    LaunchedEffect(doc) {
        PageKeys.commands.collect { cmd -> if (cmd == PageCommand.NEXT) goTo(page + 1) else goTo(page - 1) }
    }

    // Remember position + e-ink refresh policy on every page change.
    LaunchedEffect(page, ready) {
        if (!ready) return@LaunchedEffect
        repo.touchBook(RecentBook(uri.toString(), title, page, progressOf(page, pageCount)))
        if (profile == DisplayProfile.EINK && settings.fullRefreshEvery > 0) {
            turnsSinceFull++
            if (turnsSinceFull >= settings.fullRefreshEvery) {
                turnsSinceFull = 0
                if (eink.handlesFullRefresh) {
                    delay(50); eink.fullRefresh(view)
                } else {
                    flashBlack = true; delay(80); flashBlack = false
                }
            } else eink.pageUpdate(view)
        }
    }

    LaunchedEffect(menuVisible || tocVisible) {
        if (profile == DisplayProfile.EINK) eink.fastMode(view, menuVisible || tocVisible)
    }

    val margin = if (doc.isReflowable) text.marginDp.dp else 0.dp
    BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding()) {
        val density = LocalDensity.current
        val wPx = with(density) { (maxWidth - margin * 2).roundToPx() }.coerceAtLeast(100)
        val hPx = with(density) { (maxHeight - margin * 2).roundToPx() }.coerceAtLeast(100)

        // Re-paginate reflowable books when the page size or font changes, keeping the reading position.
        LaunchedEffect(wPx, hPx, text.fontSizePt) {
            val keep = if (firstLayout) null else progressOf(page, pageCount)
            if (doc.isReflowable) {
                val pxPerPt = density.density * 160f / 72f
                withContext(Dispatchers.Default) { doc.layout(wPx / pxPerPt, hPx / pxPerPt, text.fontSizePt) }
            }
            val count = doc.pageCount.coerceAtLeast(1)
            pageCount = count
            page = when {
                keep != null -> (keep * (count - 1)).roundToInt()
                saved == null -> 0
                doc.isReflowable -> (saved.progress * (count - 1)).roundToInt()
                else -> saved.page
            }.coerceIn(0, count - 1)
            firstLayout = false
            layoutVersion++
            ready = true
        }

        val cache = remember(doc, wPx, hPx, layoutVersion) { LruCache<Int, Bitmap>(3) }
        suspend fun bitmapFor(i: Int): Bitmap =
            cache.get(i) ?: withContext(Dispatchers.Default) { doc.render(i, wPx, hPx) }.also { cache.put(i, it) }

        LaunchedEffect(page, layoutVersion) {
            if (!ready) return@LaunchedEffect
            for (n in listOf(page + 1, page - 1)) if (n in 0 until pageCount && cache.get(n) == null) runCatching { bitmapFor(n) }
        }

        val gestures = Modifier
            .pointerInput(doc) {
                detectTapGestures { pos ->
                    val third = size.width / 3f
                    when {
                        menuVisible -> menuVisible = false
                        pos.x < third -> goTo(page - 1)
                        pos.x > 2 * third -> goTo(page + 1)
                        else -> menuVisible = true
                    }
                }
            }
            .then(
                if (profile == DisplayProfile.COLOR) Modifier.pointerInput(doc) {
                    var dx = 0f
                    detectHorizontalDragGestures(
                        onDragStart = { dx = 0f },
                        onDragEnd = { if (abs(dx) > 80) goTo(if (dx < 0) page + 1 else page - 1) },
                    ) { _, d -> dx += d }
                } else Modifier
            )

        Box(Modifier.fillMaxSize().then(gestures).padding(margin), contentAlignment = Alignment.Center) {
            if (ready) {
                if (profile == DisplayProfile.COLOR) {
                    AnimatedContent(
                        targetState = page to layoutVersion,
                        transitionSpec = {
                            slideInHorizontally { w -> w * direction } togetherWith slideOutHorizontally { w -> -w * direction }
                        },
                        label = "page",
                    ) { (p, _) -> PageImage(p, layoutVersion, ::bitmapFor) }
                } else {
                    PageImage(page, layoutVersion, ::bitmapFor)
                }
            }
        }

        if (menuVisible) ReaderMenu(
            title = title,
            page = page,
            count = pageCount,
            reflowable = doc.isReflowable,
            text = text,
            onText = { t -> scope.launch { repo.setText(profile, t) } },
            onToc = { menuVisible = false; tocVisible = true },
            onClose = onClose,
            goTo = ::goTo,
        )
        if (tocVisible) TocDialog(doc, page, onDismiss = { tocVisible = false }) { goTo(it); tocVisible = false }
        if (flashBlack) Box(Modifier.fillMaxSize().background(Color.Black))
    }
}

@Composable
private fun PageImage(index: Int, version: Int, load: suspend (Int) -> Bitmap) {
    val bmp by produceState<Result<Bitmap>?>(null, index, version) { value = runCatching { load(index) } }
    when (val r = bmp) {
        null -> {}
        else -> r.fold(
            onSuccess = { Image(it.asImageBitmap(), null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize()) },
            onFailure = { Text("Ошибка страницы ${index + 1}: ${it.message}", color = Color.Black) },
        )
    }
}

@Composable
private fun ReaderMenu(
    title: String,
    page: Int,
    count: Int,
    reflowable: Boolean,
    text: TextSettings,
    onText: (TextSettings) -> Unit,
    onToc: () -> Unit,
    onClose: () -> Unit,
    goTo: (Int) -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        Surface(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surface) {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Библиотека") }
                    Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    IconButton(onClick = onToc) { Icon(Icons.AutoMirrored.Filled.List, "Оглавление") }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outline)
            }
        }
        Box(Modifier.weight(1f))
        Surface(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                var slider by remember(page, count) { mutableFloatStateOf(page.toFloat()) }
                Text("Страница ${slider.roundToInt() + 1} из $count", modifier = Modifier.padding(top = 8.dp))
                if (count > 1) Slider(
                    value = slider,
                    onValueChange = { slider = it },
                    onValueChangeFinished = { goTo(slider.roundToInt()) },
                    valueRange = 0f..(count - 1).toFloat(),
                )
                if (reflowable) {
                    Stepper("Шрифт", "%.1f pt".format(text.fontSizePt),
                        onMinus = { onText(text.copy(fontSizePt = text.fontSizePt - 0.5f)) },
                        onPlus = { onText(text.copy(fontSizePt = text.fontSizePt + 0.5f)) })
                    Stepper("Поля", "${text.marginDp} dp",
                        onMinus = { onText(text.copy(marginDp = text.marginDp - 4)) },
                        onPlus = { onText(text.copy(marginDp = text.marginDp + 4)) })
                }
            }
        }
    }
}

@Composable
private fun Stepper(label: String, value: String, onMinus: () -> Unit, onPlus: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 2.dp)) {
        Text(label, modifier = Modifier.width(72.dp))
        OutlinedButton(onClick = onMinus) { Text("−") }
        Text(value, modifier = Modifier.weight(1f).padding(horizontal = 8.dp))
        OutlinedButton(onClick = onPlus) { Text("+") }
    }
}

@Composable
private fun TocDialog(doc: Document, current: Int, onDismiss: () -> Unit, onPick: (Int) -> Unit) {
    val items by produceState<List<TocItem>?>(null, doc) { value = withContext(Dispatchers.Default) { doc.toc() } }
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text("Закрыть") } },
        title = { Text("Оглавление") },
        text = {
            val list = items
            when {
                list == null -> Text("Загрузка…")
                list.isEmpty() -> Text("В книге нет оглавления")
                else -> {
                    // Highlight the chapter we are in and start scrolled to it.
                    val currentIdx = list.indexOfLast { it.page in 0..current }.coerceAtLeast(0)
                    val state = rememberLazyListState(initialFirstVisibleItemIndex = (currentIdx - 3).coerceAtLeast(0))
                    LazyColumn(state = state, modifier = Modifier.heightIn(max = 480.dp)) {
                        itemsIndexed(list) { i, item ->
                            Row(
                                Modifier.fillMaxWidth()
                                    .clickable(enabled = item.page >= 0) { onPick(item.page) }
                                    .padding(start = (item.level * 16).dp, top = 10.dp, bottom = 10.dp),
                            ) {
                                Text(
                                    item.title, modifier = Modifier.weight(1f),
                                    fontWeight = if (i == currentIdx) FontWeight.Bold else FontWeight.Normal,
                                )
                                if (item.page >= 0) Text("${item.page + 1}", modifier = Modifier.padding(start = 8.dp))
                            }
                        }
                    }
                }
            }
        },
    )
}
