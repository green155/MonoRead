package com.inkreader.ui.library

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.inkreader.engine.Document
import java.io.File
import java.security.MessageDigest

/** Small first-page thumbnails used as covers in the library, made when a book is first opened. */
object Covers {
    private const val W = 240
    private const val H = 360

    private fun file(context: Context, uri: String): File {
        val key = MessageDigest.getInstance("SHA-1").digest(uri.toByteArray()).joinToString("") { "%02x".format(it) }
        return File(File(context.filesDir, "covers").apply { mkdirs() }, "$key.png")
    }

    fun delete(context: Context, uri: String) { file(context, uri).delete() }

    fun exists(context: Context, uri: String) = file(context, uri).exists()

    fun load(context: Context, uri: String): Bitmap? =
        file(context, uri).takeIf { it.exists() }?.let { BitmapFactory.decodeFile(it.absolutePath) }

    /** Renders page 0 of an already laid-out document. Call off the main thread. */
    fun save(context: Context, uri: String, doc: Document) {
        runCatching {
            val bmp = doc.render(0, W, H)
            file(context, uri).outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 90, it) }
        }
    }
}
