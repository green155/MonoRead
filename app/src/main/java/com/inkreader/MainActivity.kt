package com.inkreader

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import com.inkreader.display.DisplayDetector
import com.inkreader.display.EinkController
import com.inkreader.ui.library.LibraryScreen
import com.inkreader.ui.reader.PageCommand
import com.inkreader.ui.reader.PageKeys
import com.inkreader.ui.reader.ReaderScreen
import com.inkreader.ui.theme.AppTheme

class MainActivity : ComponentActivity() {

    private val openedFromIntent = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Draw behind the system bars: the window keeps its size when the reader hides or shows them.
        enableEdgeToEdge()
        handleIntent(intent)
        val repo = (application as InkReaderApp).settings

        setContent {
            val settings by repo.settings.collectAsState(initial = null)
            val s = settings ?: return@setContent   // wait for first DataStore read
            val profile = DisplayDetector.resolve(s.displayMode)
            val eink = remember(profile) { EinkController.create(profile) }
            var openBook by rememberSaveable { mutableStateOf<String?>(null) }
            openedFromIntent.value?.let { openBook = it; openedFromIntent.value = null }

            AppTheme(profile, eink) {
                val book = openBook
                if (book == null) {
                    LibraryScreen(settings = s, repo = repo, onOpen = { openBook = it })
                } else {
                    BackHandler { openBook = null }
                    ReaderScreen(
                        uri = Uri.parse(book),
                        settings = s,
                        repo = repo,
                        onClose = { openBook = null },
                    )
                }
            }
        }
    }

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
        runCatching { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        val title = com.inkreader.engine.DocumentOpener.displayName(this, uri)
        lifecycleScope.launch { (application as InkReaderApp).settings.touchBookIfNew(uri.toString(), title) }
        openedFromIntent.value = uri.toString()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (!PageKeys.readerActive) return super.dispatchKeyEvent(event)
        val cmd = when (event.keyCode) {
            KeyEvent.KEYCODE_VOLUME_DOWN, KeyEvent.KEYCODE_PAGE_DOWN,
            KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_DOWN,
            KeyEvent.KEYCODE_SPACE -> PageCommand.NEXT
            KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_PAGE_UP,
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_UP -> PageCommand.PREV
            else -> return super.dispatchKeyEvent(event)
        }
        // Consume both down and up so the system volume panel never appears.
        if (event.action == KeyEvent.ACTION_DOWN) PageKeys.emit(cmd)
        return true
    }
}
