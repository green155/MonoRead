package com.inkreader

import android.app.UiModeManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import com.inkreader.display.DisplayDetector
import com.inkreader.display.DisplayProfile
import com.inkreader.display.EinkController
import com.inkreader.settings.PageTheme
import com.inkreader.settings.TextSettings
import com.inkreader.ui.reader.PageColors
import com.inkreader.engine.ZipBooks
import com.inkreader.ui.library.Archive
import com.inkreader.ui.library.ArchiveDialog
import com.inkreader.ui.library.LibraryScreen
import com.inkreader.ui.reader.PageCommand
import com.inkreader.ui.reader.PageKeys
import com.inkreader.ui.reader.ReaderScreen
import com.inkreader.ui.theme.AppTheme

class MainActivity : ComponentActivity() {

    private val openedFromIntent = mutableStateOf<String?>(null)
    /** A ZIP with several books, waiting for the reader to choose one. */
    private val archive = mutableStateOf<Archive?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Draw behind the system bars: the window keeps its size when the reader hides or shows them.
        enableEdgeToEdge()
        // The settings are read a moment later: until then the window is as dark as last time.
        if (getPreferences(MODE_PRIVATE).getBoolean(LAST_NIGHT, false))
            window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(android.graphics.Color.BLACK))
        handleIntent(intent)
        val repo = (application as InkReaderApp).settings

        setContent {
            val settings by repo.settings.collectAsState(initial = null)
            val s = settings ?: return@setContent   // wait for first DataStore read
            PageKeys.invertVolume = s.invertVolume
            val profile = DisplayDetector.resolve(s.displayMode)
            val eink = remember(profile) { EinkController.create(profile) }
            var openBook by rememberSaveable { mutableStateOf<String?>(null) }
            openedFromIntent.value?.let { openBook = it; openedFromIntent.value = null }

            // One theme for the whole app: the page's night choice also covers menus and the library.
            val text = s.text[profile] ?: TextSettings.default(profile)
            val night = PageColors.isNight(text.theme)
            LaunchedEffect(night, text.theme) { applyNight(night, text.theme) }

            AppTheme(profile, eink, if (night) PageColors.inkOf(text.nightTone, profile) else null) {
                val book = openBook
                if (book == null) {
                    LibraryScreen(settings = s, repo = repo, onOpenFile = ::openFile, onOpen = { openBook = it })
                } else {
                    BackHandler { openBook = null }
                    ReaderScreen(
                        uri = Uri.parse(book),
                        settings = s,
                        repo = repo,
                        onClose = { openBook = null },
                        onReopen = { openBook = it },
                    )
                }
                archive.value?.let { a ->
                    ArchiveDialog(
                        a,
                        onOpen = { b -> archive.value = null; lifecycleScope.launch { show(b.first, b.second) } },
                        onAddAll = {
                            archive.value = null
                            lifecycleScope.launch { repo.addBooks(a.books); (application as InkReaderApp).scanner.refresh() }
                        },
                        onCancel = { archive.value = null },
                    )
                }
            }
        }
    }

    /** System bars and the window itself follow the app's theme, not the phone's. */
    private fun applyNight(night: Boolean, theme: PageTheme) {
        val clear = android.graphics.Color.TRANSPARENT
        val style = if (night) SystemBarStyle.dark(clear) else SystemBarStyle.light(clear, clear)
        enableEdgeToEdge(style, style)
        window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(
            if (night) android.graphics.Color.BLACK else android.graphics.Color.WHITE))
        getPreferences(MODE_PRIVATE).edit().putBoolean(LAST_NIGHT, night).apply()
        // Remembered by Android for the next start, so the launch screen is black too.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) getSystemService(UiModeManager::class.java)
            ?.setApplicationNightMode(when (theme) {
                PageTheme.AUTO -> UiModeManager.MODE_NIGHT_AUTO
                PageTheme.NIGHT -> UiModeManager.MODE_NIGHT_YES
                else -> UiModeManager.MODE_NIGHT_NO
            })
    }

    private companion object { const val LAST_NIGHT = "last_night" }

    // Sync when the app comes up (take the other device's progress) and when it goes away
    // (screen off on the Palma, switching apps on the phone: hand over this device's progress).
    override fun onStart() {
        super.onStart()
        (application as InkReaderApp).sync.syncSoon()
    }

    override fun onStop() {
        super.onStop()
        (application as InkReaderApp).sync.syncSoon()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        if (intent?.action != Intent.ACTION_VIEW) return
        val uri = intent.data ?: return
        val repo = (application as InkReaderApp).settings
        val title = com.inkreader.engine.DocumentOpener.displayName(this, uri)
        lifecycleScope.launch {
            // Read now, while the opening app's permission lasts: kept, or reached another way.
            val folders = repo.settings.first().folders
            val kept = withContext(kotlinx.coroutines.Dispatchers.IO) {
                com.inkreader.engine.BookAccess.keep(this@MainActivity, uri, folders)
            }.toString()
            repo.moveBook(uri.toString(), kept)
            openFile(Uri.parse(kept), title)
        }
    }

    /** Opens a file; for a ZIP the book inside it, or a choice when there are several. */
    private fun openFile(uri: Uri, name: String) {
        lifecycleScope.launch {
            val books = if (!ZipBooks.isZip(name)) emptyList() else withContext(kotlinx.coroutines.Dispatchers.IO) {
                // Damaged or unreadable: the reader shows the error.
                runCatching { ZipBooks.contents(this@MainActivity, uri).books }.getOrDefault(emptyList())
            }
            when (books.size) {
                0 -> show(uri.toString(), name)
                1 -> {
                    // Read as a whole by an older version: its place moves along.
                    (application as InkReaderApp).settings.moveBook(uri.toString(), books[0].first)
                    show(books[0].first, books[0].second)
                }
                else -> archive.value = Archive(name, books)
            }
        }
    }

    private suspend fun show(uri: String, name: String) {
        val app = application as InkReaderApp
        app.settings.touchBookIfNew(uri, name)
        openedFromIntent.value = uri
        app.scanner.refresh()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (!PageKeys.readerActive) return super.dispatchKeyEvent(event)
        val cmd = when (event.keyCode) {
            KeyEvent.KEYCODE_VOLUME_DOWN -> if (PageKeys.invertVolume) PageCommand.PREV else PageCommand.NEXT
            KeyEvent.KEYCODE_VOLUME_UP -> if (PageKeys.invertVolume) PageCommand.NEXT else PageCommand.PREV
            // Page buttons, keyboards, and Bluetooth remotes and pedals (they send these keys).
            KeyEvent.KEYCODE_PAGE_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_DOWN,
            KeyEvent.KEYCODE_SPACE, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_MEDIA_NEXT,
            KeyEvent.KEYCODE_MEDIA_FAST_FORWARD, KeyEvent.KEYCODE_NAVIGATE_NEXT -> PageCommand.NEXT
            KeyEvent.KEYCODE_PAGE_UP, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_UP,
            KeyEvent.KEYCODE_MEDIA_PREVIOUS, KeyEvent.KEYCODE_MEDIA_REWIND,
            KeyEvent.KEYCODE_NAVIGATE_PREVIOUS -> PageCommand.PREV
            else -> return super.dispatchKeyEvent(event)
        }
        // Consume both down and up so the system volume panel never appears.
        if (event.action == KeyEvent.ACTION_DOWN) PageKeys.emit(cmd)
        return true
    }
}
