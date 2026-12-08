package com.inkreader.sync

import android.content.Context
import android.net.Uri
import java.io.IOException

/** Where the shared sync file lives. [read] returns "" when there is no file yet. */
interface SyncStore {
    suspend fun read(): String
    suspend fun write(text: String)
}

/** A document picked with the system file picker (any cloud app, Syncthing folder, ...). */
class FileStore(private val context: Context, private val file: Uri) : SyncStore {
    override suspend fun read(): String {
        // Ask the provider (Google Drive app...) for its latest copy, not a cached one.
        runCatching { context.contentResolver.refresh(file, null, null) }
        return context.contentResolver.openInputStream(file)?.use { it.bufferedReader().readText() }
            ?: throw IOException("нет доступа к файлу синхронизации")
    }

    override suspend fun write(text: String) {
        // "wt" truncates; some cloud providers only know "w" (and truncate anyway).
        val out = runCatching { context.contentResolver.openOutputStream(file, "wt") }.getOrNull()
            ?: context.contentResolver.openOutputStream(file, "w")
            ?: throw IOException("нет доступа к файлу синхронизации")
        out.use { it.write(text.toByteArray()) }
    }
}
