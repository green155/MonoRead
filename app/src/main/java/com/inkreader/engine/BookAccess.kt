package com.inkreader.engine

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import java.io.File

/**
 * Keeps books openable after the app restarts. A file manager that opens a book in this app
 * (the Boox library, "Open with") often grants only a temporary read permission, which Android
 * drops when the app's process ends. Such a book is reached through a library folder that holds
 * it, or else copied into the app's own storage.
 */
object BookAccess {
    /** A URI for [uri] that still opens later: [uri] itself when its permission can be kept. */
    fun keep(context: Context, uri: Uri, folders: List<String>): Uri {
        if (uri.scheme == "file") return uri
        val persisted = runCatching {
            context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }.isSuccess
        if (persisted) return uri
        viaFolder(context, uri, folders)?.let { return it }
        return runCatching { copyIn(context, uri) }.getOrNull() ?: uri
    }

    /** The same document reached through a library folder (whose permission is kept), or null. */
    fun viaFolder(context: Context, uri: Uri, folders: List<String>): Uri? {
        if (ZipBooks.isEntry(uri)) return viaFolder(context, ZipBooks.archiveOf(uri), folders)?.let { ZipBooks.entryUri(it, ZipBooks.entryName(uri)) }
        if (uri.scheme != "content" || !DocumentsContract.isDocumentUri(context, uri)) return null
        val docId = runCatching { DocumentsContract.getDocumentId(uri) }.getOrNull() ?: return null
        for (tree in folders.map(Uri::parse)) {
            if (tree.authority != uri.authority) continue
            val treeId = runCatching { DocumentsContract.getTreeDocumentId(tree) }.getOrNull() ?: continue
            if (docId == treeId || docId.startsWith("$treeId/") || (treeId.endsWith(":") && docId.startsWith(treeId))) {
                val inTree = DocumentsContract.buildDocumentUriUsingTree(tree, docId)
                if (uri.toString() != inTree.toString() && canRead(context, inTree)) return inTree
            }
        }
        return null
    }

    fun canRead(context: Context, uri: Uri) = runCatching {
        context.contentResolver.openInputStream(uri)?.use { it.read() }; true
    }.getOrDefault(false)

    /** Copies the book into the app's storage (an equal copy already there is reused). */
    private fun copyIn(context: Context, uri: Uri): Uri {
        val dir = File(context.filesDir, "books").apply { mkdirs() }
        val name = DocumentOpener.displayName(context, uri).replace(Regex("[/\\\\:*?\"<>|]"), "_").ifBlank { "book" }
        val tmp = File(dir, ".incoming")
        context.contentResolver.openInputStream(uri)!!.use { input -> tmp.outputStream().use { input.copyTo(it) } }
        var target = File(dir, name)
        var n = 1
        while (target.exists() && !sameFile(target, tmp)) {
            target = File(dir, name.substringBeforeLast('.') + " ($n)" + (name.substringAfterLast('.', "").let { if (it.isEmpty()) "" else ".$it" }))
            n++
        }
        if (target.exists()) tmp.delete() else tmp.renameTo(target)
        return Uri.fromFile(target)
    }

    private fun sameFile(a: File, b: File) = a.length() == b.length() && a.readBytes().contentEquals(b.readBytes())

    /** A copy made by [keep], which belongs to the app. */
    fun isOwnCopy(context: Context, uri: Uri) =
        uri.scheme == "file" && uri.path?.startsWith(File(context.filesDir, "books").path) == true

    /** The open failed because the app may no longer read the file. */
    fun isDenied(e: Throwable) = generateSequence(e) { it.cause }.any { it is SecurityException }
}
