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
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.runtime.saveable.rememberSaveable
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.inkreader.display.DisplayProfile
import com.inkreader.engine.AndroidPdfDocument
import com.inkreader.engine.Document
import com.inkreader.settings.RecentBook
import com.inkreader.settings.Settings
import com.inkreader.settings.SettingsRepository
import com.inkreader.ui.theme.LocalDisplayProfile
import com.inkreader.ui.theme.LocalEink
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs

@Composable
fun ReaderScreen(
    uri: Uri,
    startPage: Int,
    settings: Settings,
    repo: SettingsRepository,
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    val doc by produceState<Result<Document>?>(null, uri) {
        val opened = withContext(Dispatchers.IO) { runCatching { AndroidPdfDocument.open(context, uri) } }
        value = opened
        awaitDispose { opened.getOrNull()?.close() }
    }

    DisposableEffect(Unit) {
        PageKeys.readerActive = true
        onDispose { PageKeys.readerActive = false }
    }

    Surface(Modifier.fillMaxSize(), color = Color.White) {
        when (val r = doc) {
            null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("Открываю…") }
            else -> r.fold(
                onSuccess = { Reader(it, uri, startPage, settings, repo, onClose) },
                onFailure = { e ->
                    Column(Modifier.safeDrawingPadding().padding(24.dp)) {
                        Text("Не удалось открыть файл", style = MaterialTheme.typography.titleLarge)
                        Text(e.message ?: e.javaClass.simpleName)
                        IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Назад") }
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
    startPage: Int,
    settings: Settings,
    repo: SettingsRepository,
    onClose: () -> Unit,
) {
    val profile = LocalDisplayProfile.current
    val eink = LocalEink.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val title = remember(uri) { settings.recentBooks.firstOrNull { it.uri == uri.toString() }?.title ?: "" }

    var page by rememberSaveable(uri) { mutableIntStateOf(startPage.coerceIn(0, doc.pageCount - 1)) }
    var direction by remember { mutableIntStateOf(1) }
    var menuVisible by remember { mutableStateOf(false) }
    var flashBlack by remember { mutableStateOf(false) }
    var turnsSinceFull by remember { mutableIntStateOf(0) }

    fun goTo(target: Int) {
        val t = target.coerceIn(0, doc.pageCount - 1)
        if (t == page) return
        direction = if (t > page) 1 else -1
        page = t
    }

    // Hardware keys.
    LaunchedEffect(doc) {
        PageKeys.commands.collect { cmd -> if (cmd == PageCommand.NEXT) goTo(page + 1) else goTo(page - 1) }
    }

    // Remember position + e-ink refresh policy on every page change.
    LaunchedEffect(page) {
        repo.touchBook(RecentBook(uri.toString(), title, page))
        if (profile == DisplayProfile.EINK && settings.fullRefreshEvery > 0) {
            turnsSinceFull++
            if (turnsSinceFull >= settings.fullRefreshEvery) {
                turnsSinceFull = 0
                if (eink.handlesFullRefresh) {
                    delay(50) // let the new page draw first
                    eink.fullRefresh(view)
                } else {
                    flashBlack = true; delay(80); flashBlack = false
                }
            } else eink.pageUpdate(view)
        }
    }

    // Menus redraw a lot: fast waveform while the menu is open.
    LaunchedEffect(menuVisible) {
        if (profile == DisplayProfile.EINK) eink.fastMode(view, menuVisible)
    }

    BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding()) {
        val density = LocalDensity.current
        val wPx = with(density) { maxWidth.roundToPx() }
        val hPx = with(density) { maxHeight.roundToPx() }
        val cache = remember(doc, wPx, hPx) { LruCache<Int, Bitmap>(3) }

        suspend fun bitmapFor(i: Int): Bitmap =
            cache.get(i) ?: withContext(Dispatchers.Default) { doc.render(i, wPx, hPx) }.also { cache.put(i, it) }

        // Pre-render neighbours so the next turn is instant.
        LaunchedEffect(page, wPx, hPx) {
            for (n in listOf(page + 1, page - 1)) if (n in 0 until doc.pageCount && cache.get(n) == null) bitmapFor(n)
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

        Box(Modifier.fillMaxSize().then(gestures), contentAlignment = Alignment.Center) {
            if (profile == DisplayProfile.COLOR) {
                AnimatedContent(
                    targetState = page,
                    transitionSpec = {
                        slideInHorizontally { w -> w * direction } togetherWith slideOutHorizontally { w -> -w * direction }
                    },
                    label = "page",
                ) { p -> PageImage(p, ::bitmapFor) }
            } else {
                PageImage(page, ::bitmapFor) // instant swap, no animation
            }
        }

        if (menuVisible) ReaderMenu(title, page, doc.pageCount, onClose, ::goTo)
        if (flashBlack) Box(Modifier.fillMaxSize().background(Color.Black))
    }
}

@Composable
private fun PageImage(index: Int, load: suspend (Int) -> Bitmap) {
    val bmp by produceState<Bitmap?>(null, index) { value = load(index) }
    bmp?.let {
        Image(it.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
    }
}

@Composable
private fun ReaderMenu(title: String, page: Int, count: Int, onClose: () -> Unit, goTo: (Int) -> Unit) {
    Column(Modifier.fillMaxSize()) {
        Surface(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surface) {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Библиотека") }
                    Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outline)
            }
        }
        Box(Modifier.weight(1f))
        Surface(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.padding(16.dp)) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                var slider by remember(page) { mutableFloatStateOf(page.toFloat()) }
                Text("Страница ${slider.toInt() + 1} из $count")
                if (count > 1) Slider(
                    value = slider,
                    onValueChange = { slider = it },
                    onValueChangeFinished = { goTo(slider.toInt()) },
                    valueRange = 0f..(count - 1).toFloat(),
                )
            }
        }
    }
}
