package com.inkreader.ui.library

import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.provider.Settings as AndroidSettings
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.inkreader.engine.BookFormat
import java.io.File

/** What the browser is for: open one book, or add books (several files or a whole folder). */
enum class BrowseMode { OPEN, ADD }

/**
 * The app's own file browser. The system picker has no way out on some e-readers (Boox: no
 * back button on screen), this one has "Отмена" always in view. Needs "all files" access;
 * without it, it explains and offers the system picker instead.
 */
@Composable
fun FileBrowser(
    mode: BrowseMode,
    onCancel: () -> Unit,
    onSystemPicker: () -> Unit,
    onOpen: (File) -> Unit = {},
    onAdd: (files: List<File>, folder: File?) -> Unit = { _, _ -> },
) {
    val context = LocalContext.current
    var allowed by remember { mutableStateOf(Environment.isExternalStorageManager()) }
    // Back from the system settings screen: check again.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val obs = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) allowed = Environment.isExternalStorageManager() }
        lifecycle.addObserver(obs)
        onDispose { lifecycle.removeObserver(obs) }
    }
    val root = remember { Environment.getExternalStorageDirectory() }
    var dir by remember { mutableStateOf(BrowserMemory.last ?: root) }
    val picked = remember { mutableStateOf(setOf<File>()) }
    var version by remember { mutableIntStateOf(0) }

    fun up() { dir.parentFile?.takeIf { dir != root }?.let { dir = it; BrowserMemory.last = it } }
    BackHandler { if (allowed && dir != root) up() else onCancel() }

    Dialog(onDismissRequest = onCancel, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        DialogBars()
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.safeDrawingPadding().padding(horizontal = 16.dp, vertical = 8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(if (mode == BrowseMode.OPEN) "Открыть книгу" else "Добавить книги",
                        style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                    Button(onClick = onCancel) { Text("Отмена") }
                }
                if (!allowed) {
                    Text(
                        "Чтобы показывать файлы прямо здесь, приложению нужен доступ ко всем файлам. " +
                            "Он нужен только для чтения книг; приложение ничего не отправляет и не меняет.",
                        modifier = Modifier.padding(vertical = 12.dp),
                    )
                    Button(onClick = {
                        val i = Intent(AndroidSettings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:${context.packageName}"))
                        runCatching { context.startActivity(i) }.onFailure {
                            runCatching { context.startActivity(Intent(AndroidSettings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)) }
                        }
                    }, modifier = Modifier.fillMaxWidth()) { Text("Разрешить доступ") }
                    OutlinedButton(onClick = onSystemPicker, modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
                        Text("Системный выбор файлов")
                    }
                    return@Column
                }
                // Read off the main thread: storage can be slow (and an SD card slower still).
                val entries by androidx.compose.runtime.produceState<List<Entry>?>(null, dir, version) {
                    value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { listEntries(dir) }
                }
                Text(if (dir == root) "Память устройства" else dir.path.removePrefix(root.path + "/"),
                    style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 4.dp))
                Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { up() }, enabled = dir != root, modifier = Modifier.weight(1f)) { Text("▲ Вверх", maxLines = 1) }
                    if (mode == BrowseMode.ADD) {
                        OutlinedButton(onClick = { onAdd(emptyList(), dir) }, modifier = Modifier.weight(1f)) {
                            Text("Вся папка", maxLines = 1)
                        }
                    }
                }
                if (mode == BrowseMode.ADD && picked.value.isNotEmpty()) {
                    Button(onClick = { onAdd(picked.value.toList(), null) }, modifier = Modifier.fillMaxWidth()) {
                        Text("Добавить: ${picked.value.size}")
                    }
                }
                val list = entries
                if (list == null) Text("Загрузка…", Modifier.padding(top = 12.dp))
                else if (list.isEmpty()) Text("Здесь нет папок и книг", Modifier.padding(top = 12.dp))
                PagedList(0.dp, Modifier.padding(top = 4.dp)) {
                    items(list.orEmpty(), key = { it.file.path }) { e ->
                        val f = e.file
                        Row(
                            Modifier.fillMaxWidth().clickable {
                                when {
                                    e.dir -> { dir = f; BrowserMemory.last = f }
                                    mode == BrowseMode.OPEN -> onOpen(f)
                                    else -> picked.value = if (f in picked.value) picked.value - f else picked.value + f
                                }
                            }.padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (mode == BrowseMode.ADD && !e.dir) {
                                Checkbox(checked = f in picked.value, onCheckedChange = null)
                                Spacer(Modifier.width(8.dp))
                            }
                            Text(if (e.dir) "▸  ${f.name}" else f.name, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                        HorizontalDivider()
                    }
                }
            }
        }
    }
}

/** A full-screen dialog is a window of its own: its status bar icons follow the app's theme too. */
@Composable
internal fun DialogBars() {
    val view = androidx.compose.ui.platform.LocalView.current
    val night = com.inkreader.ui.theme.LocalNight.current
    androidx.compose.runtime.SideEffect {
        (view.parent as? androidx.compose.ui.window.DialogWindowProvider)?.window?.let { w ->
            val bars = androidx.core.view.WindowCompat.getInsetsController(w, view)
            bars.isAppearanceLightStatusBars = !night
            bars.isAppearanceLightNavigationBars = !night
        }
    }
}

/** The folder the browser was last in, for the next time (this run of the app). */
private object BrowserMemory { var last: File? = null }

private val NOT_BOOKS = setOf(BookFormat.IMAGE, BookFormat.SVG)

private class Entry(val file: File, val dir: Boolean)

/** Folders first, then books, by name; hidden files left out. */
private fun listEntries(dir: File): List<Entry> {
    val all = dir.listFiles().orEmpty().filter { !it.name.startsWith(".") }.map { Entry(it, it.isDirectory) }
    val dirs = all.filter { it.dir }.sortedBy { it.file.name.lowercase() }
    val books = all.filter { !it.dir && BookFormat.fromName(it.file.name)?.let { f -> f !in NOT_BOOKS } == true }
        .sortedBy { it.file.name.lowercase() }
    return dirs + books
}
