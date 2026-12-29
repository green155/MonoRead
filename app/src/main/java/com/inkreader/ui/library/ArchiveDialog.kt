package com.inkreader.ui.library

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

/** A ZIP with several books was opened: [books] are address and file name. */
data class Archive(val name: String, val books: List<Pair<String, String>>)

/** Which book of the archive to read, or all of them into the library. */
@Composable
fun ArchiveDialog(archive: Archive, onOpen: (Pair<String, String>) -> Unit, onAddAll: () -> Unit, onCancel: () -> Unit) {
    Dialog(onDismissRequest = onCancel, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        DialogBars()
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.safeDrawingPadding().padding(horizontal = 16.dp, vertical = 8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("В архиве ${booksCount(archive.books.size)}", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                    Button(onClick = onCancel) { Text("Отмена") }
                }
                Text(archive.name, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                OutlinedButton(onClick = onAddAll, modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)) { Text("Добавить все в библиотеку") }
                PagedList(0.dp, Modifier.padding(top = 4.dp)) {
                    items(archive.books, key = { it.first }) { b ->
                        Text(b.second, maxLines = 2, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.fillMaxWidth().clickable { onOpen(b) }.padding(vertical = 12.dp))
                        HorizontalDivider()
                    }
                }
            }
        }
    }
}
