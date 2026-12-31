package com.inkreader.ui.reader

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import com.inkreader.engine.TextRect
import com.inkreader.engine.PageLink
import com.inkreader.InkReaderApp
import com.inkreader.sync.BookId
import com.inkreader.sync.Device
import androidx.compose.runtime.collectAsState
import com.inkreader.engine.TextSelection
import com.inkreader.settings.AnnotationStore
import com.inkreader.settings.Annotations
import com.inkreader.settings.Bookmark
import com.inkreader.settings.Highlight
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlin.math.min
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
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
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
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.material3.FilterChip
import androidx.compose.foundation.layout.height
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.inkreader.settings.NightTone
import com.inkreader.settings.PageTheme
import com.inkreader.ui.library.Covers
import java.text.DateFormat
import java.util.Date
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.inkreader.display.DisplayProfile
import com.inkreader.engine.Document
import com.inkreader.engine.BookFonts
import com.inkreader.engine.Darken
import com.inkreader.settings.TapZones
import com.inkreader.engine.DocumentOpener
import com.inkreader.engine.MuPdfDocument
import com.inkreader.engine.TocItem
import com.inkreader.settings.RecentBook
import com.inkreader.settings.Settings
import com.inkreader.settings.SettingsRepository
import com.inkreader.settings.TextSettings
import com.inkreader.ui.theme.LocalDisplayProfile
import com.inkreader.ui.theme.LocalEink
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlin.coroutines.coroutineContext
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
    onReopen: (String) -> Unit = {},
) {
    val context = LocalContext.current
    val app = context.applicationContext as InkReaderApp
    val styleProfile = LocalDisplayProfile.current
    val style = settings.text[styleProfile] ?: TextSettings.default(styleProfile)
    var fontsVersion by remember { mutableIntStateOf(0) }
    // MuPDF reads line spacing and fonts (user CSS) when it opens a book: a change opens it again.
    val css = remember(style.lineSpacing, style.font, style.justify, style.indent, style.hyphens, fontsVersion) {
        BookFonts.css(style.lineSpacing, app.fonts.find(style.font), style.justify, style.indent, style.hyphens)
    }
    var doc by remember(uri) { mutableStateOf<Result<Document>?>(null) }
    LaunchedEffect(uri, css) {
        val current = doc?.getOrNull()
        if (current != null && !current.isReflowable) return@LaunchedEffect
        val opened = withContext(Dispatchers.IO) { runCatching { MuPdfDocument.setStyle(css); DocumentOpener.open(context, uri) } }
        doc = opened
        // The old copy may still be drawing a page: close it once the new one has taken over.
        current?.let { d -> Thread { Thread.sleep(3000); d.close() }.start() }
    }
    DisposableEffect(uri) { onDispose { doc?.getOrNull()?.let { d -> Thread { d.close() }.start() } } }

    DisposableEffect(Unit) {
        PageKeys.readerActive = true
        onDispose { PageKeys.readerActive = false }
    }

    // Saved position is read once, when the book is opened.
    val saved = remember(uri) { settings.library.firstOrNull { it.uri == uri.toString() } }
    val profile = LocalDisplayProfile.current
    val colors = (settings.text[profile] ?: TextSettings.default(profile)).let { PageColors.of(it.theme, profile, it.nightTone) }

    Surface(Modifier.fillMaxSize(), color = colors.background, contentColor = colors.ink) {
        when (val r = doc) {
            null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("Открываю…") }
            else -> r.fold(
                onSuccess = { Reader(it, uri, saved, settings, repo, colors, onClose, onFontsChanged = { fontsVersion++ }) },
                onFailure = { e -> OpenFailure(e, uri, settings, repo, onClose, onReopen) },
            )
        }
    }
}

/**
 * A book that would not open. Lost read permission (Android drops a file manager's temporary
 * one when the app restarts) is mended through a library folder holding the file, or by
 * finding the file again; place and notes move to the new address.
 */
@Composable
private fun OpenFailure(e: Throwable, uri: Uri, settings: Settings, repo: SettingsRepository, onClose: () -> Unit, onReopen: (String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val denied = remember(e) { com.inkreader.engine.BookAccess.isDenied(e) }
    fun reopenAt(to: Uri) = scope.launch { repo.moveBook(uri.toString(), to.toString()); onReopen(to.toString()) }
    LaunchedEffect(e) {
        if (!denied) return@LaunchedEffect
        val viaFolder = withContext(Dispatchers.IO) { com.inkreader.engine.BookAccess.viaFolder(context, uri, settings.folders) }
        if (viaFolder != null) reopenAt(viaFolder)
    }
    val find = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocument(),
    ) { picked: Uri? ->
        if (picked != null) {
            runCatching { context.contentResolver.takePersistableUriPermission(picked, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            // The book was in a ZIP: the archive was picked, the book is still inside it.
            val zip = com.inkreader.engine.ZipBooks
            val inZip = zip.isEntry(uri) && zip.isZip(DocumentOpener.displayName(context, picked))
            reopenAt(if (inZip) zip.entryUri(picked, zip.entryName(uri)) else picked)
        }
    }
    Column(Modifier.safeDrawingPadding().padding(24.dp)) {
        Text(if (denied) "Нет доступа к файлу" else "Не удалось открыть файл", style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.padding(4.dp))
        Text(
            if (denied) "Книгу открывали из другого приложения, и Android отозвал временный доступ к файлу. " +
                "Найдите её ещё раз — место чтения и заметки сохранятся. Чтобы такого не было, добавьте папку с книгами в библиотеку."
            else e.message ?: e.javaClass.simpleName,
        )
        Spacer(Modifier.padding(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (denied) OutlinedButton(onClick = { find.launch(arrayOf("*/*")) }) { Text("Найти файл") }
            OutlinedButton(onClick = onClose) { Text("В библиотеку") }
        }
    }
}

private enum class Mark { HIGHLIGHT, NOTE, SEARCH }

/** Rectangles drawn over a page, in render pixels. [id] is the highlight's id. */
private data class Overlay(val rects: List<TextRect>, val mark: Mark, val id: String? = null, val style: Int = 0)

/** Saves are queued on one thread so they land in order. */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
private val saveDispatcher = Dispatchers.IO.limitedParallelism(1)

@Composable
private fun Reader(
    doc: Document,
    uri: Uri,
    saved: RecentBook?,
    settings: Settings,
    repo: SettingsRepository,
    colors: PageColors,
    onClose: () -> Unit,
    onFontsChanged: () -> Unit,
) {
    val context = LocalContext.current
    val profile = LocalDisplayProfile.current
    val eink = LocalEink.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val app = context.applicationContext as InkReaderApp
    val sync = remember { app.sync }
    val text = settings.text[profile] ?: TextSettings.default(profile)
    var fontDialog by remember { mutableStateOf(false) }
    var goToDialog by remember { mutableStateOf(false) }
    // Metadata title beats the file name ("Junkie" instead of "burroughs_junkie_1953.epub").
    val title = remember(uri) { doc.title ?: saved?.title ?: "" }

    var page by remember(uri) { mutableIntStateOf(0) }
    var pageCount by remember(uri) { mutableIntStateOf(doc.pageCount) }
    var ready by remember(uri) { mutableStateOf(false) }
    var layoutVersion by remember(uri) { mutableIntStateOf(0) }
    // Chapter pages change with the layout (page size, font): read the contents again after each.
    val toc by produceState<List<TocItem>?>(null, doc, layoutVersion) {
        if (layoutVersion > 0) value = withContext(Dispatchers.Default) { doc.toc() }
    }
    var direction by remember { mutableIntStateOf(1) }
    var menuVisible by remember { mutableStateOf(false) }
    var bookTab by remember { mutableStateOf<Int?>(null) }   // open contents/bookmarks/notes dialog on this tab
    var flashBlack by remember { mutableStateOf(false) }
    /** The page on screen: follows [page] once the new one is drawn, so a blank page is never shown. */
    var shown by remember(uri) { mutableStateOf<ShownPage?>(null) }
    var turnsSinceFull by remember { mutableIntStateOf(0) }
    var firstLayout by remember(uri) { mutableStateOf(true) }

    // Bookmarks and highlights.
    val store = remember(uri) { AnnotationStore(context, uri.toString()) }
    var notes by remember(uri) { mutableStateOf(Annotations()) }
    // Reloaded after every sync: the other device may have added or removed notes.
    val syncVersion by sync.version.collectAsState()
    LaunchedEffect(uri, syncVersion) { notes = withContext(Dispatchers.IO) { store.load() } }
    fun updateNotes(change: (Annotations) -> Annotations) {
        notes = change(notes)
        // Applied to the file's current content, so a sync that ran in between is kept.
        scope.launch(saveDispatcher) {
            val n = change(store.load())
            store.save(n)
            withContext(Dispatchers.Main) { notes = n }
        }
    }

    // Selection.
    var selection by remember { mutableStateOf<TextSelection?>(null) }
    var selecting by remember { mutableStateOf(false) }
    var anchor by remember { mutableStateOf<Offset?>(null) }
    var activeHighlight by remember { mutableStateOf<Highlight?>(null) }
    var lastStyle by remember { mutableIntStateOf(0) }   // new highlights take the style picked last
    var noteFor by remember { mutableStateOf<Pair<Highlight, Boolean>?>(null) } // highlight, isNew
    val selRequests = remember(doc) { MutableStateFlow<Pair<Offset, Offset>?>(null) }

    // Translation card, footnote/link popup, "back to page" after following a link.
    var translating by remember { mutableStateOf<String?>(null) }
    var linkPopup by remember { mutableStateOf<LinkPopup?>(null) }
    // Places to go back to after a jump (link, contents, search, slider): progress, not page,
    // so they survive a re-layout.
    val backStack = remember(uri) { mutableStateListOf<Float>() }

    // Search.
    var searchOpen by remember { mutableStateOf(false) }
    var query by remember(uri) { mutableStateOf("") }
    val results = remember(uri) { mutableStateListOf<SearchResult>() }
    var searchRunning by remember { mutableStateOf(false) }
    var scanned by remember { mutableIntStateOf(0) }
    var hitIndex by remember(uri) { mutableIntStateOf(-1) }   // >= 0: search bar shown, hits drawn
    var searchJob by remember { mutableStateOf<Job?>(null) }

    fun progressOf(p: Int, count: Int) = if (count <= 1) 0f else p.toFloat() / (count - 1)
    fun pageOf(p: Int, progress: Float) =
        (if (doc.isReflowable) (progress * (pageCount - 1)).roundToInt() else p).coerceIn(0, (pageCount - 1).coerceAtLeast(0))

    fun clearSelection() { selection = null; activeHighlight = null; anchor = null; selecting = false; translating = null }

    fun goTo(target: Int) {
        val t = target.coerceIn(0, pageCount - 1)
        if (t == page) return
        direction = if (t > page) 1 else -1
        clearSelection()
        page = t
    }

    /** A jump away from the reading place: remembered for "back". */
    fun jump(target: Int) {
        val t = target.coerceIn(0, pageCount - 1)
        if (abs(t - page) > 1) {
            backStack.add(progressOf(page, pageCount))
            if (backStack.size > BACK_LIMIT) backStack.removeAt(0)
        }
        goTo(t)
    }

    fun runSearch(q: String) {
        searchJob?.cancel()
        query = q.trim()
        results.clear(); hitIndex = -1; scanned = 0
        if (query.isEmpty()) return
        val needle = query.lowercase()
        val total = pageCount
        searchJob = scope.launch {
            searchRunning = true
            try {
                for (i in 0 until total) {
                    val pageText = withContext(Dispatchers.Default) { doc.pageText(i) }.replace(WS, " ")
                    val lower = pageText.lowercase()
                    var at = lower.indexOf(needle)
                    while (at >= 0 && results.size < SEARCH_LIMIT) {
                        val from = (at - 40).coerceIn(0, pageText.length)
                        val to = (at + needle.length + 60).coerceIn(from, pageText.length)
                        results += SearchResult(i, (if (from > 0) "…" else "") + pageText.substring(from, to) + (if (to < pageText.length) "…" else ""))
                        at = lower.indexOf(needle, at + needle.length)
                    }
                    scanned = i + 1
                    if (results.size >= SEARCH_LIMIT) break
                }
            } finally { searchRunning = false }
        }
    }

    val bookmarkHere = notes.bookmarks.firstOrNull { pageOf(it.page, it.progress) == page }
    fun toggleBookmark() {
        if (bookmarkHere != null) { updateNotes { it.removeBookmark(bookmarkHere.id) }; return }
        val p = page
        scope.launch {
            val snippet = withContext(Dispatchers.Default) { runCatching { doc.pageText(p) }.getOrDefault("") }
                .replace(WS, " ").trim().take(120)
            updateNotes { it.copy(bookmarks = it.bookmarks + Bookmark(page = p, progress = progressOf(p, pageCount), snippet = snippet)) }
        }
    }

    // Sync: this book's fingerprint links it to the same file on the other device; closing
    // the book hands the position over at once.
    LaunchedEffect(uri) {
        if (settings.library.firstOrNull { it.uri == uri.toString() }?.fp == null) {
            withContext(Dispatchers.IO) { BookId.of(context, uri) }?.let { repo.setFingerprint(uri.toString(), it) }
        }
        // The other device may have read further since the app last synced.
        sync.syncSoon()
    }
    DisposableEffect(uri) { onDispose { sync.syncSoon() } }
    var remoteDismissed by remember(uri) { mutableStateOf(0L) }
    val entry = settings.library.firstOrNull { it.uri == uri.toString() }
    val thisDevice = remember { Device.id(context) }

    LaunchedEffect(doc) {
        PageKeys.commands.collect { cmd -> if (cmd == PageCommand.NEXT) goTo(page + 1) else goTo(page - 1) }
    }

    BackHandler(enabled = selection != null || activeHighlight != null || menuVisible || hitIndex >= 0 || linkPopup != null) {
        when {
            linkPopup != null -> linkPopup = null
            selection != null || activeHighlight != null -> clearSelection()
            menuVisible -> menuVisible = false
            else -> hitIndex = -1
        }
    }

    // Reading aloud: page by page, turning the page when it has been read.
    var speaking by remember { mutableStateOf(false) }
    var speechRate by remember { mutableFloatStateOf(1.0f) }
    val aloud = remember { lazy { ReadAloud(context) } }
    DisposableEffect(Unit) { onDispose { if (aloud.isInitialized()) aloud.value.shutdown() } }
    LaunchedEffect(speaking, page, ready, speechRate) {
        if (!speaking || !ready) { if (aloud.isInitialized()) aloud.value.stop(); return@LaunchedEffect }
        val r = aloud.value
        if (!r.available()) {
            speaking = false
            android.widget.Toast.makeText(context, "Нет синтеза речи: установи Google Speech Services или другой движок", android.widget.Toast.LENGTH_LONG).show()
            return@LaunchedEffect
        }
        r.rate = speechRate
        val p = page
        val pageText = withContext(Dispatchers.Default) { runCatching { doc.pageText(p) }.getOrDefault("") }
        if (r.speakPage(pageText)) { if (p < pageCount - 1) goTo(p + 1) else speaking = false } else speaking = false
    }

    // A full e-ink refresh on request: long press on the footer, closing the menu.
    var refreshRequests by remember { mutableIntStateOf(0) }
    /** A black frame, then the page: at night too, a white one would light up a dark room. Always taken away again, also when a page turn cuts it short. */
    suspend fun flash() {
        try { flashBlack = true; delay(80) } finally { flashBlack = false }
    }
    suspend fun fullRefresh() {
        if (profile != DisplayProfile.EINK) return
        turnsSinceFull = 0
        if (eink.handlesFullRefresh) { delay(50); eink.fullRefresh(view) }
        else flash()
    }
    LaunchedEffect(refreshRequests) { if (refreshRequests > 0) fullRefresh() }
    // The menu leaves ghosts of its buttons on e-ink: one full refresh once it closes.
    var menuWasOpen by remember { mutableStateOf(false) }
    LaunchedEffect(menuVisible, bookTab, searchOpen) {
        val open = menuVisible || bookTab != null || searchOpen
        if (menuWasOpen && !open) { delay(150); fullRefresh() }
        menuWasOpen = open
    }

    // Remember the position on every page change.
    LaunchedEffect(page, ready) {
        if (!ready) return@LaunchedEffect
        repo.touchBook(RecentBook(uri.toString(), title, page, progressOf(page, pageCount), doc.author))
    }
    // E-ink refresh policy, once the new page is on screen.
    LaunchedEffect(shown?.page) {
        if (shown == null) return@LaunchedEffect
        if (profile == DisplayProfile.EINK && settings.fullRefreshEvery > 0) {
            turnsSinceFull++
            if (turnsSinceFull >= settings.fullRefreshEvery) {
                turnsSinceFull = 0
                if (eink.handlesFullRefresh) {
                    delay(50); eink.fullRefresh(view)
                } else flash()
            } else eink.pageUpdate(view)
        }
    }

    val window = (context as? android.app.Activity)?.window
    DisposableEffect(window, menuVisible, colors.dark) {
        if (window != null) {
            val ctl = WindowCompat.getInsetsController(window, view)
            ctl.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            ctl.isAppearanceLightStatusBars = !colors.dark
            if (menuVisible) ctl.show(WindowInsetsCompat.Type.systemBars()) else ctl.hide(WindowInsetsCompat.Type.systemBars())
        }
        onDispose {
            window?.let { WindowCompat.getInsetsController(it, view).show(WindowInsetsCompat.Type.systemBars()) }
        }
    }

    // Fast e-ink mode for menus and while dragging a selection.
    val fast = menuVisible || bookTab != null || searchOpen || selecting
    LaunchedEffect(fast) {
        if (profile == DisplayProfile.EINK) eink.fastMode(view, fast)
    }

    val margin = if (doc.isReflowable) text.marginDp.dp else 0.dp
    val footer = 22.dp
    // Only the display cutout is padded: system bars come and go with the menu, and padding
    // for them would change the page size and re-paginate the book every time the menu opens.
    BoxWithConstraints(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.displayCutout)) {
        val density = LocalDensity.current
        val wPx = with(density) { (maxWidth - margin * 2).roundToPx() }.coerceAtLeast(100)
        val hPx = with(density) { (maxHeight - margin * 2 - footer).roundToPx() }.coerceAtLeast(100)

        // Re-paginate reflowable books when the page size or font changes, keeping the reading position.
        LaunchedEffect(doc, wPx, hPx, text.fontSizePt, text.crop) {
            doc.cropMargins = text.crop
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
            // Opened from the notes list: go to the note, with "back" to where the reading was.
            com.inkreader.notes.PendingJump.target?.takeIf { it.first == uri.toString() }?.let { (_, h) ->
                com.inkreader.notes.PendingJump.target = null
                val t = (if (doc.isReflowable) (h.progress * (count - 1)).roundToInt() else h.page).coerceIn(0, count - 1)
                if (abs(t - page) > 1) backStack.add(progressOf(page, count))
                page = t
            }
            val relayout = !firstLayout
            firstLayout = false
            clearSelection()
            layoutVersion++
            ready = true
            // Page numbers moved: search again so results point at the right pages.
            if (relayout && doc.isReflowable && query.isNotEmpty()) runSearch(query)
            if (!Covers.exists(context, uri.toString())) withContext(Dispatchers.Default) { Covers.save(context, uri.toString(), doc) }
        }

        // Pages are drawn again when the text darkness changes.
        val darkness = text.darkness
        val renderVersion = layoutVersion * (TextSettings.MAX_DARKNESS + 1) + darkness
        val cache = remember(doc, wPx, hPx, renderVersion) { LruCache<Int, Bitmap>(4) }   // the page, its neighbours and the one just left
        suspend fun bitmapFor(i: Int): Bitmap =
            // Stored inside: a page drawn while the reader turned on is not thrown away.
            cache.get(i) ?: withContext(Dispatchers.Default) { Darken.apply(doc.render(i, wPx, hPx), darkness).also { cache.put(i, it) } }

        // Night: photos and covers keep their colours, drawings on white turn black with the page.
        val pictures = remember(cache) { java.util.concurrent.ConcurrentHashMap<Int, List<TextRect>>() }
        suspend fun picturesFor(i: Int, bmp: Bitmap): List<TextRect> = pictures[i] ?: withContext(Dispatchers.Default) {
            if (doc.isPictures) listOf(TextRect(0f, 0f, bmp.width.toFloat(), bmp.height.toFloat()))
            else runCatching { com.inkreader.engine.NightPictures.keep(bmp, doc.pictures(i, wPx, hPx), !doc.isReflowable) }.getOrDefault(emptyList())
        }.also { pictures[i] = it }
        suspend fun pageFor(i: Int, night: Boolean): Pair<Bitmap, List<TextRect>> {
            val bmp = bitmapFor(i)
            return bmp to if (night) picturesFor(i, bmp) else emptyList()
        }
        val keepPictures = colors.dark

        // Screen kept on for a while after each page turn (the phone's own timeout is often too short to read a page).
        val awake = settings.awake[profile] ?: Settings.defaultAwake(profile)
        val window = (context as? android.app.Activity)?.window
        LaunchedEffect(page, awake, window) {
            if (window == null) return@LaunchedEffect
            if (awake == 0) { window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON); return@LaunchedEffect }
            window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            if (awake > 0) {
                kotlinx.coroutines.delay(awake * 60_000L)
                window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
        }
        DisposableEffect(window) { onDispose { window?.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) } }
        LaunchedEffect(page, renderVersion, ready, keepPictures) {
            if (!ready) return@LaunchedEffect
            val content = runCatching { pageFor(page, keepPictures) }
            coroutineContext.ensureActive()
            shown = ShownPage(page, renderVersion, content)
            // Only now the neighbours: the page being waited for goes first.
            for (n in listOf(page + 1, page - 1)) if (n in 0 until pageCount && cache.get(n) == null) runCatching { pageFor(n, keepPictures) }
        }

        // Highlights and search hits of the current page. Highlights are found by their text.
        var overlays by remember { mutableStateOf(-1 to emptyList<Overlay>()) }
        val showHits = hitIndex >= 0
        LaunchedEffect(page, layoutVersion, ready, notes.highlights, showHits, query) {
            if (!ready || !doc.hasText) { overlays = page to emptyList(); return@LaunchedEffect }
            val p = page
            val near = notes.highlights.filter { h ->
                val hp = pageOf(h.page, h.progress)
                // Neighbour pages only for passages long enough to run over a page edge:
                // a short one ("Глава") would match the same word elsewhere.
                hp == p || (doc.isReflowable && abs(hp - p) <= 2 && h.text.length >= 40)
            }
            val list = withContext(Dispatchers.Default) {
                buildList {
                    for (h in near) {
                        val r = runCatching { locate(doc, p, wPx, hPx, h.text) }.getOrDefault(emptyList())
                        if (r.isNotEmpty()) add(Overlay(r, if (h.note.isBlank()) Mark.HIGHLIGHT else Mark.NOTE, h.id, h.style))
                    }
                    if (showHits) runCatching { doc.find(p, wPx, hPx, query) }.getOrDefault(emptyList())
                        .forEach { add(Overlay(it, Mark.SEARCH)) }
                }
            }
            overlays = p to list
        }
        val pageOverlays = if (overlays.first == page) overlays.second else emptyList()

        var links by remember { mutableStateOf(-1 to emptyList<PageLink>()) }
        LaunchedEffect(page, layoutVersion, ready) {
            if (!ready) return@LaunchedEffect
            val p = page
            links = p to withContext(Dispatchers.Default) { runCatching { doc.links(p, wPx, hPx) }.getOrDefault(emptyList()) }
        }
        val linksRef = rememberUpdatedState(if (links.first == page) links.second else emptyList())

        fun openLink(l: PageLink) {
            clearSelection(); menuVisible = false
            if (l.external) { linkPopup = LinkPopup(l.uri, true, null); return }
            scope.launch {
                val t = withContext(Dispatchers.Default) { runCatching { doc.resolveLink(l.uri, l.label) }.getOrNull() } ?: return@launch
                if (t.text.isBlank()) jump(t.page)
                else linkPopup = LinkPopup(l.uri, false, t)
            }
        }

        // Selection requests are conflated: while the finger moves only the latest one is computed.
        LaunchedEffect(doc, page, layoutVersion) {
            selRequests.value = null
            selRequests.filterNotNull().collect { (a, b) ->
                val r = withContext(Dispatchers.Default) { runCatching { doc.select(page, wPx, hPx, a.x, a.y, b.x, b.y) }.getOrNull() }
                if (r != null && anchor != null) selection = r
            }
        }

        var boxSize by remember { mutableStateOf(IntSize.Zero) }
        fun toBitmap(p: Offset): Offset? {
            val bmp = cache.get(page) ?: return null
            if (boxSize.width == 0 || boxSize.height == 0) return null
            val s = min(boxSize.width / bmp.width.toFloat(), boxSize.height / bmp.height.toFloat())
            val ox = (boxSize.width - bmp.width * s) / 2
            val oy = (boxSize.height - bmp.height * s) / 2
            return Offset((p.x - ox) / s, (p.y - oy) / s)
        }

        val zonesRef = rememberUpdatedState(settings.tapZones to settings.leftHanded)
        val gestures = Modifier
            // Restarted on relayout: toBitmap() reads that layout's page cache.
            // Restarted with every new page cache (re-layout, darkness): toBitmap() reads it.
            .pointerInput(doc, renderVersion, margin) {
                detectTapGestures(
                    // Long press belongs to text selection, never a page turn. On the footer line
                    // (no text there) it clears e-ink ghosting.
                    onLongPress = { pos -> if (pos.y > size.height - (footer + 8.dp).toPx()) refreshRequests++ },
                ) { pos ->
                    val col = (pos.x / (size.width / 3f)).toInt().coerceIn(0, 2)
                    val row = (pos.y / (size.height / 3f)).toInt().coerceIn(0, 2)
                    // Links (footnotes) win over page-turn zones; small marks get a finger-sized margin.
                    val m = margin.toPx()
                    val b = toBitmap(pos - Offset(m, m))
                    val slop = 14.dp.toPx()
                    val link = if (b == null || selection != null || linkPopup != null || menuVisible) null
                    else linksRef.value.firstOrNull { l ->
                        b.x in (l.rect.left - slop)..(l.rect.right + slop) && b.y in (l.rect.top - slop)..(l.rect.bottom + slop)
                    }
                    when {
                        link != null -> openLink(link)
                        linkPopup != null -> linkPopup = null
                        selection != null || activeHighlight != null -> clearSelection()
                        menuVisible -> menuVisible = false
                        else -> when (TapZones.action(zonesRef.value.first, col, row, zonesRef.value.second)) {
                            TapZones.Action.PREV -> goTo(page - 1)
                            TapZones.Action.NEXT -> goTo(page + 1)
                            TapZones.Action.MENU -> menuVisible = true
                        }
                    }
                }
            }
            .then(
                if (profile == DisplayProfile.COLOR) Modifier.pointerInput(doc) {
                    var dx = 0f
                    detectHorizontalDragGestures(
                        onDragStart = { dx = 0f },
                        onDragEnd = { if (abs(dx) > 80 && !selecting && selection == null) goTo(if (dx < 0) page + 1 else page - 1) },
                    ) { _, d -> dx += d }
                } else Modifier
            )

        val pageOverlaysRef = rememberUpdatedState(pageOverlays)
        val selectGestures = if (!doc.hasText) Modifier else Modifier.pointerInput(doc, renderVersion) {
            detectDragGesturesAfterLongPress(
                onDragStart = start@{ pos ->
                    val b = toBitmap(pos) ?: return@start
                    menuVisible = false
                    val hitId = pageOverlaysRef.value.firstOrNull { o ->
                        o.id != null && o.rects.any { r -> b.x in r.left..r.right && b.y in r.top..r.bottom }
                    }?.id
                    val hit = hitId?.let { id -> notes.highlights.firstOrNull { it.id == id } }
                    if (hit != null) {
                        clearSelection(); activeHighlight = hit
                        return@start
                    }
                    clearSelection()
                    anchor = b; selecting = true
                    selRequests.value = b to b
                },
                onDrag = drag@{ change, _ ->
                    val a = anchor ?: return@drag
                    toBitmap(change.position)?.let { selRequests.value = a to it }
                    change.consume()
                },
                onDragEnd = { selecting = false },
                onDragCancel = { selecting = false },
            )
        }

        Column(Modifier.fillMaxSize().then(gestures)) {
            Box(
                Modifier.weight(1f).fillMaxWidth().padding(margin)
                    .onSizeChanged { boxSize = it }
                    .then(selectGestures),
                contentAlignment = Alignment.Center,
            ) {
                val current = shown
                if (ready && current != null) {
                    if (profile == DisplayProfile.COLOR) {
                        AnimatedContent(
                            targetState = current,
                            transitionSpec = {
                                slideInHorizontally { w -> w * direction } togetherWith slideOutHorizontally { w -> -w * direction }
                            },
                            contentKey = { it.page to it.version },
                            label = "page",
                        ) { p ->
                            Box(Modifier.fillMaxSize().background(colors.background)) {
                                PageImage(p, colors, profile,
                                    if (p.page == page) pageOverlays else emptyList(), if (p.page == page) selection else null)
                            }
                        }
                    } else {
                        PageImage(current, colors, profile,
                            if (current.page == page) pageOverlays else emptyList(), if (current.page == page) selection else null)
                    }
                    if (bookmarkHere != null) Icon(
                        BookIcons.Bookmark, "Закладка",
                        tint = if (profile == DisplayProfile.COLOR) Color(0xFFD32F2F) else colors.ink,
                        modifier = Modifier.align(Alignment.TopEnd).offset(y = (-4).dp).size(28.dp),
                    )
                }
            }
            if (ready) Footer(
                chapter = toc?.lastOrNull { it.page in 0..page }?.title ?: title,
                chapterLeft = toc?.map { it.page }?.filter { it > page }?.minOrNull()?.let { it - page },
                page = page, count = pageCount, colors = colors, ticking = profile == DisplayProfile.COLOR,
                modifier = Modifier.height(footer).padding(horizontal = margin.coerceAtLeast(12.dp)),
            )
        }

        if (hitIndex >= 0 && !menuVisible) SearchBar(
            Modifier.align(Alignment.TopCenter).fillMaxWidth(),
            query, hitIndex, results.size,
            onPrev = { hitIndex = (hitIndex - 1).coerceAtLeast(0); goTo(results[hitIndex].page) },
            onNext = { hitIndex = (hitIndex + 1).coerceAtMost(results.size - 1); goTo(results[hitIndex].page) },
            onList = { searchOpen = true },
            onClose = { hitIndex = -1 },
        )

        // Action bar: at the bottom, or at the top when the selection is in the lower half.
        val sel = selection
        val barAtTop = sel != null && (sel.rects.lastOrNull()?.bottom ?: 0f) > hPx * 0.6f
        val barModifier = Modifier.align(if (barAtTop) Alignment.TopCenter else Alignment.BottomCenter).fillMaxWidth()
        if (sel != null && !selecting && translating == null) SelectionBar(
            barModifier,
            onCopy = { TextActions.copy(context, sel.text); clearSelection() },
            onHighlight = {
                updateNotes { it.copy(highlights = it.highlights + Highlight(text = sel.text, page = page, progress = progressOf(page, pageCount), style = lastStyle)) }
                clearSelection()
            },
            onNote = {
                noteFor = Highlight(text = sel.text, page = page, progress = progressOf(page, pageCount), style = lastStyle) to true
                clearSelection()
            },
            onTranslate = { translating = sel.text },
            onDefine = { TextActions.define(context, sel.text); clearSelection() },
            onShare = { TextActions.share(context, "«${sel.text}»\n— $title"); clearSelection() },
            onAsk = {
                val prompt = TextActions.askPrompt(
                    title, doc.author, (progressOf(page, pageCount) * 100).roundToInt(),
                    runCatching { doc.pageText(page) }.getOrDefault(""), sel.text,
                )
                TextActions.askAssistant(context, prompt); clearSelection()
            },
        )
        translating?.let { t ->
            TranslateCard(
                Modifier.align(if (barAtTop) Alignment.TopCenter else Alignment.BottomCenter).fillMaxWidth(),
                text = t, to = settings.translateTo,
                onCopy = { TextActions.copy(context, it) },
                onOpenApp = { TextActions.openTranslateApp(context, t) },
                onClose = { clearSelection() },
            )
        }
        linkPopup?.let { lp ->
            FootnoteCard(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth(), lp,
                onGo = { lp.target?.let { jump(it.page) }; linkPopup = null },
                onOpenUrl = { TextActions.openUrl(context, lp.uri); linkPopup = null },
                onClose = { linkPopup = null },
            )
        }
        // The other device read further while this book was open here.
        entry?.takeIf { e ->
            ready && e.posDevice != thisDevice && e.posAt > remoteDismissed &&
                abs(pageOf(e.page, e.progress) - page) > 1 && hitIndex < 0 && !menuVisible
        }?.let { e ->
            val target = pageOf(e.page, e.progress)
            RemotePositionBar(
                Modifier.align(Alignment.TopCenter).fillMaxWidth(),
                device = e.posDeviceName.ifBlank { "другом устройстве" }, page = target, percent = (e.progress * 100).roundToInt(),
                onGo = { remoteDismissed = e.posAt; jump(target) },
                onClose = { remoteDismissed = e.posAt },
            )
        }
        var endDismissed by remember(uri) { mutableStateOf(false) }
        var reviewing by remember(uri) { mutableStateOf(false) }
        if (ready && page == pageCount - 1 && pageCount > 1 && (entry?.rating ?: 0) == 0 && !endDismissed && !menuVisible &&
            selection == null && activeHighlight == null && linkPopup == null && translating == null) BookEndBar(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth(),
            onRate = { reviewing = true }, onClose = { endDismissed = true },
        )
        if (reviewing) ReviewDialog(title, entry?.rating ?: 0, entry?.review.orEmpty(), onDismiss = { reviewing = false }) { stars, words ->
            reviewing = false; endDismissed = true
            scope.launch { repo.setReview(uri.toString(), stars, words) }
        }
        if (speaking && !menuVisible) ReadAloudBar(
            Modifier.align(Alignment.TopCenter).fillMaxWidth(), speechRate,
            onRate = { speechRate = it },
            onStop = { speaking = false },
        )
        backStack.lastOrNull()?.let { p ->
            val back = pageOf(0, p)
            if (hitIndex < 0 && !menuVisible && back != page) ReturnBar(
                Modifier.align(Alignment.TopCenter).fillMaxWidth(), back,
                onReturn = { backStack.removeAt(backStack.lastIndex); goTo(back) },
                onClose = { backStack.clear() },
            )
        }
        activeHighlight?.let { h ->
            HighlightBar(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth(), h.note.isNotBlank(),
                onNote = { noteFor = h to false; clearSelection() },
                onCopy = { TextActions.copy(context, h.text); clearSelection() },
                onTranslate = { val t = h.text; clearSelection(); translating = t },
                onDelete = { updateNotes { a -> a.removeHighlight(h.id) }; clearSelection() },
            onStyle = {
                val next = (h.style + 1) % Highlight.STYLES
                lastStyle = next
                updateNotes { a -> a.setStyle(h.id, next) }
                activeHighlight = h.copy(style = next)
            },
            )
        }

        if (menuVisible) ReaderMenu(
            title = title,
            page = page,
            count = pageCount,
            reflowable = doc.isReflowable,
            text = text,
            profile = profile,
            onText = { t -> scope.launch { repo.setText(profile, t) } },
            presets = settings.presets[profile].orEmpty(),
            onSavePreset = { name -> scope.launch { repo.savePreset(profile, name, text) } },
            onDeletePreset = { name -> scope.launch { repo.deletePreset(profile, name) } },
            fontName = remember(text.font, fontDialog) { app.fonts.find(text.font).name },
            onFont = { fontDialog = true },
            hasText = doc.hasText,
            bookmarked = bookmarkHere != null,
            onToc = { menuVisible = false; bookTab = 0 },
            onSearch = { menuVisible = false; searchOpen = true },
            onReadAloud = { menuVisible = false; speaking = true },
            onBookmark = ::toggleBookmark,
            onClose = onClose,
            goTo = ::jump,
            onGoToDialog = { goToDialog = true },
        )
        if (goToDialog) GoToDialog(page, pageCount, onDismiss = { goToDialog = false }) { t ->
            goToDialog = false; menuVisible = false; jump(t)
        }
        if (fontDialog) FontDialog(
            fonts = app.fonts,
            current = text.font,
            onPick = { id -> scope.launch { repo.setText(profile, text.copy(font = id)) } },
            onChanged = onFontsChanged,
            onClose = { fontDialog = false },
        )
        bookTab?.let { tab ->
            BookDialog(
                toc = toc, bookmarks = notes.bookmarks, highlights = notes.highlights,
                currentPage = page, pageOf = ::pageOf, initialTab = tab,
                onPick = { jump(it); bookTab = null },
                onDeleteBookmark = { b -> updateNotes { a -> a.removeBookmark(b.id) } },
                onDeleteHighlight = { h -> updateNotes { a -> a.removeHighlight(h.id) } },
                onEditNote = { h -> noteFor = h to false },
                onDismiss = { bookTab = null },
            )
        }
        if (searchOpen) SearchDialog(
            query = query, results = results, running = searchRunning, scanned = scanned, total = pageCount,
            onQuery = ::runSearch,
            onPick = { p ->
                hitIndex = results.indexOfFirst { it.page == p }.coerceAtLeast(0)
                searchOpen = false; menuVisible = false
                jump(p)
            },
            onDismiss = { searchOpen = false },
        )
        noteFor?.let { (h, isNew) ->
            NoteDialog(h.text, h.note, onDismiss = { noteFor = null }) { note ->
                updateNotes { a ->
                    if (isNew) a.copy(highlights = a.highlights + h.copy(note = note))
                    else a.setNote(h.id, note)
                }
                noteFor = null
            }
        }
        if (flashBlack) Box(Modifier.fillMaxSize().background(Color.Black))
    }
}

private val WS = Regex("\\s+")
private const val BACK_LIMIT = 20

/** Highlight colours on colour screens, by style; e-ink draws lines instead (see PageImage). */
private val HIGHLIGHT_COLORS = listOf(Color(0xFFFFD54F), Color(0xFF81C784), Color(0xFF64B5F6), Color(0xFFF48FB1))

/**
 * Finds a stored highlight on a page by its text. A passage that runs over the page edge
 * is matched by its first or last words and selected to the page end or from the page start.
 */
private fun locate(doc: Document, page: Int, w: Int, h: Int, text: String): List<TextRect> {
    doc.find(page, w, h, text).firstOrNull()?.let { return it }
    val words = text.split(' ').filter { it.isNotBlank() }
    if (words.size < 4) return emptyList()
    val n = min(4, words.size / 2)
    doc.find(page, w, h, words.take(n).joinToString(" ")).lastOrNull()?.firstOrNull()?.let { b ->
        return doc.select(page, w, h, b.left + 1, (b.top + b.bottom) / 2, w.toFloat(), h.toFloat())?.rects ?: emptyList()
    }
    doc.find(page, w, h, words.takeLast(n).joinToString(" ")).firstOrNull()?.lastOrNull()?.let { b ->
        return doc.select(page, w, h, 0f, 0f, b.right - 1, (b.top + b.bottom) / 2)?.rects ?: emptyList()
    }
    return emptyList()
}

/** A drawn page: its picture and the pictures on it that are not recoloured, or why it failed. */
private class ShownPage(val page: Int, val version: Int, val content: Result<Pair<Bitmap, List<TextRect>>>)

@Composable
private fun PageImage(
    shown: ShownPage,
    colors: PageColors,
    profile: DisplayProfile,
    overlays: List<Overlay>,
    selection: TextSelection?,
) {
    shown.content.fold(
            onSuccess = { (bitmap, pictures) ->
                Box(Modifier.fillMaxSize()) {
                    Image(bitmap.asImageBitmap(), null, contentScale = ContentScale.Fit, colorFilter = colors.filter, modifier = Modifier.fillMaxSize())
                    if (colors.dark && pictures.isNotEmpty()) Canvas(Modifier.fillMaxSize()) {
                        val s = min(size.width / bitmap.width, size.height / bitmap.height)
                        val ox = (size.width - bitmap.width * s) / 2
                        val oy = (size.height - bitmap.height * s) / 2
                        val image = bitmap.asImageBitmap()
                        for (r in pictures) drawImage(
                            image,
                            srcOffset = androidx.compose.ui.unit.IntOffset(r.left.toInt(), r.top.toInt()),
                            srcSize = IntSize((r.right - r.left).toInt(), (r.bottom - r.top).toInt()),
                            dstOffset = androidx.compose.ui.unit.IntOffset((ox + r.left * s).roundToInt(), (oy + r.top * s).roundToInt()),
                            dstSize = IntSize(((r.right - r.left) * s).roundToInt(), ((r.bottom - r.top) * s).roundToInt()),
                            colorFilter = colors.pictureFilter,
                        )
                    }
                    if (overlays.isNotEmpty() || selection != null) Canvas(Modifier.fillMaxSize()) {
                        val s = min(size.width / bitmap.width, size.height / bitmap.height)
                        val ox = (size.width - bitmap.width * s) / 2
                        val oy = (size.height - bitmap.height * s) / 2
                        val line = 2.dp.toPx()
                        fun TextRect.topLeft() = Offset(ox + left * s, oy + top * s)
                        fun TextRect.size() = Size((right - left) * s, (bottom - top) * s)
                        fun TextRect.underline(color: Color, y: Float = 0f) = drawLine(
                            color, Offset(ox + left * s, oy + bottom * s - y), Offset(ox + right * s, oy + bottom * s - y), line)
                        val color = profile == DisplayProfile.COLOR
                        val dashes = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(line * 3, line * 2))
                        for (o in overlays) for (b in o.rects) when (o.mark) {
                            Mark.HIGHLIGHT, Mark.NOTE -> if (color) {
                                val fill = HIGHLIGHT_COLORS[o.style.coerceIn(0, HIGHLIGHT_COLORS.size - 1)]
                                drawRect(fill.copy(alpha = if (colors.dark) 0.35f else 0.45f), b.topLeft(), b.size())
                                if (o.mark == Mark.NOTE) b.underline(Color(0xFFFF8F00))
                            } else {
                                // E-ink: no grey fills, a kind of line per style; notes get a second line.
                                when (o.style) {
                                    1 -> drawLine(colors.ink, Offset(ox + b.left * s, oy + b.bottom * s), Offset(ox + b.right * s, oy + b.bottom * s), line, pathEffect = dashes)
                                    2 -> drawLine(colors.ink, Offset(ox + b.left * s, oy + b.bottom * s - line), Offset(ox + b.right * s, oy + b.bottom * s - line), line * 2.5f)
                                    3 -> drawRect(colors.ink, b.topLeft(), b.size(), style = Stroke(line * 0.75f))
                                    else -> b.underline(colors.ink)
                                }
                                if (o.mark == Mark.NOTE) b.underline(colors.ink, line * (if (o.style == 2) 3.5f else 2f))
                            }
                            Mark.SEARCH -> if (color) {
                                drawRect(Color(0xFF4FC3F7).copy(alpha = 0.4f), b.topLeft(), b.size())
                            } else drawRect(colors.ink, b.topLeft(), b.size(), style = Stroke(line))
                        }
                        // Selection: translucent blue on colour screens, inverted text on e-ink.
                        selection?.rects?.forEach { b ->
                            if (color) drawRect(Color(0xFF2196F3).copy(alpha = 0.3f), b.topLeft(), b.size())
                            else drawRect(Color.White, b.topLeft(), b.size(), blendMode = BlendMode.Difference)
                        }
                    }
                }
            },
            onFailure = { Text("Ошибка страницы ${shown.page + 1}: ${it.message}") },
    )
}


@Composable
private fun Footer(chapter: String, chapterLeft: Int?, page: Int, count: Int, colors: PageColors, ticking: Boolean, modifier: Modifier) {
    val percent = if (count <= 1) 100 else (page * 100) / (count - 1)
    // On a color screen the clock ticks every minute. On e-ink it is set when the page turns:
    // a still page then costs no power at all, while a ticking clock would update the panel.
    val time by produceState(DateFormat.getTimeInstance(DateFormat.SHORT).format(Date()), page, ticking) {
        value = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date())
        while (ticking) {
            delay(60_000L - System.currentTimeMillis() % 60_000L)
            value = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date())
        }
    }
    val style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp, color = colors.ink.copy(alpha = 0.75f))
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(chapter, style = style, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        val left = chapterLeft?.takeIf { it > 1 }?.let { "ещё ${it - 1} в главе  ·  " } ?: ""
        Text("  $left$time  ·  ${page + 1}/$count  ·  $percent%", style = style, maxLines = 1)
    }
}

@Composable
private fun ReaderMenu(
    title: String,
    page: Int,
    count: Int,
    reflowable: Boolean,
    text: TextSettings,
    profile: DisplayProfile,
    onText: (TextSettings) -> Unit,
    presets: List<com.inkreader.settings.Preset>,
    onSavePreset: (String) -> Unit,
    onDeletePreset: (String) -> Unit,
    fontName: String,
    onFont: () -> Unit,
    hasText: Boolean,
    bookmarked: Boolean,
    onToc: () -> Unit,
    onSearch: () -> Unit,
    onReadAloud: () -> Unit,
    onBookmark: () -> Unit,
    onClose: () -> Unit,
    goTo: (Int) -> Unit,
    onGoToDialog: () -> Unit,
) {
    // Surfaces run under the system bars shown with the menu; their contents stay clear of them.
    Column(Modifier.fillMaxSize()) {
        Surface(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.windowInsetsPadding(WindowInsets.statusBars)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Библиотека") }
                    Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    if (hasText) IconButton(onClick = onSearch) { Icon(Icons.Filled.Search, "Поиск") }
                    if (hasText) IconButton(onClick = onReadAloud) { Icon(Icons.Filled.PlayArrow, "Читать вслух") }
                    IconButton(onClick = onBookmark) {
                        Icon(if (bookmarked) BookIcons.Bookmark else BookIcons.BookmarkBorder,
                            if (bookmarked) "Убрать закладку" else "Добавить закладку")
                    }
                    IconButton(onClick = onToc) { Icon(Icons.AutoMirrored.Filled.List, "Оглавление, закладки, заметки") }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outline)
            }
        }
        Box(Modifier.weight(1f))
        Surface(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surface) {
            // Scrolls when the settings don't fit (small screens such as the Palma).
            Column(
                Modifier.windowInsetsPadding(WindowInsets.navigationBars)
                    .verticalScroll(androidx.compose.foundation.rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 8.dp),
            ) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                var slider by remember(page, count) { mutableFloatStateOf(page.toFloat()) }
                TextButton(onClick = onGoToDialog, modifier = Modifier.padding(top = 4.dp)) {
                    Text("Страница ${slider.roundToInt() + 1} из $count · перейти…")
                }
                if (count > 1) Slider(
                    value = slider,
                    onValueChange = { slider = it },
                    onValueChangeFinished = { goTo(slider.roundToInt()) },
                    valueRange = 0f..(count - 1).toFloat(),
                )
                ThemeRow(text, profile, onText = onText)
                Stepper("Чёткость", if (text.darkness == 0) "обычная" else "+${text.darkness}",
                    onMinus = { onText(text.copy(darkness = (text.darkness - 1).coerceAtLeast(0))) },
                    onPlus = { onText(text.copy(darkness = (text.darkness + 1).coerceAtMost(TextSettings.MAX_DARKNESS))) })
                if (!reflowable) FilterChip(
                    selected = text.crop, onClick = { onText(text.copy(crop = !text.crop)) },
                    label = { Text("Обрезать поля", maxLines = 1) },
                )
                if (reflowable) {
                    PresetRow(presets, text, onApply = onText, onSave = onSavePreset, onDelete = onDeletePreset)
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 2.dp)) {
                        Text("Шрифт", modifier = Modifier.width(96.dp), maxLines = 1)
                        OutlinedButton(onClick = onFont, modifier = Modifier.weight(1f)) {
                            Text(fontName, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    Stepper("Размер", "%.1f pt".format(text.fontSizePt),
                        onMinus = { onText(text.copy(fontSizePt = text.fontSizePt - 0.5f)) },
                        onPlus = { onText(text.copy(fontSizePt = text.fontSizePt + 0.5f)) })
                    Stepper("Интервал", "%.1f".format(text.lineSpacing),
                        onMinus = { onText(text.copy(lineSpacing = (text.lineSpacing - 0.1f).coerceAtLeast(1.0f))) },
                        onPlus = { onText(text.copy(lineSpacing = (text.lineSpacing + 0.1f).coerceAtMost(2.5f))) })
                    Stepper("Поля", "${text.marginDp} dp",
                        onMinus = { onText(text.copy(marginDp = text.marginDp - 4)) },
                        onPlus = { onText(text.copy(marginDp = text.marginDp + 4)) })
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(
                            selected = text.hyphens, onClick = { onText(text.copy(hyphens = !text.hyphens)) },
                            label = { Text("Переносы", maxLines = 1) },
                        )
                        FilterChip(
                            selected = text.indent, onClick = { onText(text.copy(indent = !text.indent)) },
                            label = { Text("Отступ абзаца", maxLines = 1) },
                        )
                    }
                    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(true to "По ширине", false to "По левому краю").forEach { (j, label) ->
                            FilterChip(
                                selected = text.justify == j, onClick = { onText(text.copy(justify = j)) },
                                label = { Text(label, maxLines = 1, softWrap = false, modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }
        }
    }
}

/** Saved looks: tap to apply, long press to delete, "+" saves the current one. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun PresetRow(
    presets: List<com.inkreader.settings.Preset>,
    text: TextSettings,
    onApply: (TextSettings) -> Unit,
    onSave: (String) -> Unit,
    onDelete: (String) -> Unit,
) {
    var naming by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<String?>(null) }
    androidx.compose.foundation.layout.FlowRow(
        Modifier.fillMaxWidth().padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Text("Наборы", modifier = Modifier.padding(top = 14.dp, end = 4.dp))
        presets.forEach { p ->
            val active = p.applyTo(text) == text
            Box(Modifier.padding(vertical = 4.dp)) {
                Surface(
                    shape = MaterialTheme.shapes.small,
                    border = androidx.compose.foundation.BorderStroke(if (active) 2.dp else 1.dp, MaterialTheme.colorScheme.outline),
                    modifier = Modifier.combinedClickable(onClick = { onApply(p.applyTo(text)) }, onLongClick = { deleting = p.name }),
                ) { Text(p.name, maxLines = 1, modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) }
            }
        }
        TextButton(onClick = { naming = true }) { Text("+ Сохранить") }
    }
    if (naming) {
        var name by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { naming = false },
            title = { Text("Сохранить набор") },
            text = {
                Column {
                    Text("Шрифт, размер, интервал, поля, чёткость, выравнивание, отступ и переносы.", style = MaterialTheme.typography.bodySmall)
                    androidx.compose.material3.OutlinedTextField(name, { name = it }, singleLine = true,
                        placeholder = { Text("Например: Ночное чтение") }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
                }
            },
            confirmButton = { TextButton(onClick = { onSave(name); naming = false }, enabled = name.isNotBlank()) { Text("Сохранить") } },
            dismissButton = { TextButton(onClick = { naming = false }) { Text("Отмена") } },
        )
    }
    deleting?.let { n ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Удалить набор «$n»?") },
            confirmButton = { TextButton(onClick = { onDelete(n); deleting = null }) { Text("Удалить") } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Отмена") } },
        )
    }
}

@Composable
internal fun ThemeRow(text: TextSettings, profile: DisplayProfile, compact: Boolean = false, onText: (TextSettings) -> Unit) {
    val current = text.theme
    val onPick = { t: PageTheme -> onText(text.copy(theme = t)) }
    val options = buildList {
        add(PageTheme.AUTO to "Авто"); add(PageTheme.DAY to "День"); add(PageTheme.NIGHT to "Ночь")
        if (profile == DisplayProfile.COLOR) add(PageTheme.SEPIA to "Сепия")
    }
    // Label on its own line, then equal-width chips: four Russian labels don't fit next to a label on a phone.
    Column(Modifier.padding(vertical = 2.dp)) {
        Text("Тема")
        androidx.compose.foundation.layout.FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            options.forEach { (t, label) ->
                FilterChip(
                    selected = current == t, onClick = { onPick(t) },
                    label = { Text(label, maxLines = 1, softWrap = false, modifier = if (compact) Modifier else Modifier.fillMaxWidth(), textAlign = TextAlign.Center) },
                    modifier = if (compact) Modifier else Modifier.weight(1f),
                )
            }
        }
        // Night: the colour of the text on black, or how bright it is on e-ink.
        if (PageColors.isNight(current)) {
            androidx.compose.foundation.layout.FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                val eink = profile == DisplayProfile.EINK
                listOf(
                    NightTone.GREY to if (eink) "Белый" else "Серый",
                    NightTone.WARM to if (eink) "Серый" else "Тёплый",
                    NightTone.AMBER to if (eink) "Тусклый" else "Янтарный",
                ).forEach { (t, label) ->
                    FilterChip(
                        selected = text.nightTone == t, onClick = { onText(text.copy(nightTone = t)) },
                        label = {
                            Text(label, maxLines = 1, softWrap = false, color = PageColors.inkOf(t, profile),
                                modifier = if (compact) Modifier else Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
                        },
                        modifier = if (compact) Modifier else Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

@Composable
private fun Stepper(label: String, value: String, onMinus: () -> Unit, onPlus: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 2.dp)) {
        Text(label, modifier = Modifier.width(96.dp), maxLines = 1)
        OutlinedButton(onClick = onMinus) { Text("−") }
        Text(value, modifier = Modifier.weight(1f).padding(horizontal = 8.dp))
        OutlinedButton(onClick = onPlus) { Text("+") }
    }
}
