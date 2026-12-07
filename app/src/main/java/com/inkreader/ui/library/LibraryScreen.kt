package com.inkreader.ui.library

import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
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
import com.inkreader.settings.RecentBook
import com.inkreader.settings.Settings
import com.inkreader.settings.SettingsRepository
import com.inkreader.ui.theme.LocalDisplayProfile
import kotlinx.coroutines.launch

private val SUPPORTED_MIME = arrayOf("application/pdf")

@Composable
fun LibraryScreen(settings: Settings, repo: SettingsRepository, onOpen: (String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var showSettings by remember { mutableStateOf(false) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        uri ?: return@rememberLauncherForActivityResult
        runCatching {
            context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val title = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { c -> if (c.moveToFirst()) c.getString(0) else null } ?: uri.lastPathSegment ?: "Книга"
        scope.launch { repo.touchBook(RecentBook(uri.toString(), title, 0)) }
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
                Text("Пока пусто. Откройте PDF; остальные форматы появятся с движком MuPDF.")
            } else {
                Text("Недавние", style = MaterialTheme.typography.titleMedium)
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
                    items(settings.recentBooks, key = { it.uri }) { book -> BookRow(book) { onOpen(book.uri) } }
                }
            }
        }
    }

    if (showSettings) SettingsDialog(settings, repo) { showSettings = false }
}

@Composable
private fun BookRow(book: RecentBook, onClick: () -> Unit) {
    val eink = LocalDisplayProfile.current == DisplayProfile.EINK
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        // E-ink: thin black frame instead of elevation shadow.
        border = if (eink) BorderStroke(1.dp, MaterialTheme.colorScheme.outline) else null,
        elevation = if (eink) CardDefaults.cardElevation(0.dp) else CardDefaults.cardElevation(),
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(book.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text("Стр. ${book.page + 1}", style = MaterialTheme.typography.bodySmall)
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
            Column {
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
