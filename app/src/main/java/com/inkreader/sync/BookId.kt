package com.inkreader.sync

import android.content.Context
import android.net.Uri
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.security.MessageDigest

/**
 * Content fingerprint of a book file: SHA-1 over its size and three 64 KB samples (start,
 * middle, end). The same file has the same fingerprint on every device, wherever it lies and
 * whatever it is called; reading it takes milliseconds even for big PDFs.
 */
object BookId {
    private const val CHUNK = 64 * 1024

    fun of(context: Context, uri: Uri): String? = runCatching {
        context.contentResolver.openFileDescriptor(com.inkreader.engine.DocumentOpener.plain(context, uri), "r")!!.use { pfd ->
            FileInputStream(pfd.fileDescriptor).use { input ->
                val ch = input.channel
                val size = pfd.statSize
                if (size > 0 && runCatching { ch.position(0) }.isSuccess) {
                    digest(size) { offset, len ->
                        val buf = ByteBuffer.allocate(len)
                        ch.position(offset)
                        while (buf.hasRemaining() && ch.read(buf) > 0) {}
                        buf.array().copyOf(buf.position())
                    }
                } else {
                    // Not seekable (a pipe from a cloud app): read it whole, same samples.
                    val bytes = input.readBytes()
                    digest(bytes.size.toLong()) { offset, len -> bytes.copyOfRange(offset.toInt(), offset.toInt() + len) }
                }
            }
        }
    }.getOrNull()

    private fun digest(size: Long, read: (offset: Long, len: Int) -> ByteArray): String {
        val md = MessageDigest.getInstance("SHA-1")
        md.update(size.toString().toByteArray())
        val len = minOf(CHUNK.toLong(), size).toInt()
        for (offset in listOf(0L, (size / 2 - CHUNK / 2).coerceAtLeast(0), (size - CHUNK).coerceAtLeast(0))) {
            md.update(read(offset.coerceAtMost(size - len), len))
        }
        return md.digest().joinToString("") { "%02x".format(it) }.take(24)
    }
}
