package com.inkreader.engine

import android.os.ParcelFileDescriptor
import com.artifex.mupdf.fitz.SeekableInputStream
import com.artifex.mupdf.fitz.SeekableStream
import java.io.FileInputStream

/** MuPDF stream over a content:// file descriptor: no copy of the book is made. */
class SeekableFd(private val pfd: ParcelFileDescriptor) : SeekableInputStream, AutoCloseable {
    private val channel = FileInputStream(pfd.fileDescriptor).channel

    override fun read(buf: ByteArray): Int {
        val n = channel.read(java.nio.ByteBuffer.wrap(buf))
        return if (n < 0) -1 else n
    }

    override fun seek(offset: Long, whence: Int): Long {
        val pos = when (whence) {
            SeekableStream.SEEK_CUR -> channel.position() + offset
            SeekableStream.SEEK_END -> channel.size() + offset
            else -> offset
        }
        channel.position(pos)
        return pos
    }

    override fun position(): Long = channel.position()

    override fun close() {
        channel.close()
        pfd.close()
    }
}
