package com.inkreader.engine

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.github.junrar.Archive as RarArchive
import com.github.junrar.exception.UnsupportedRarV5Exception
import org.apache.commons.compress.archivers.sevenz.SevenZFile
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.File
import java.util.zip.ZipFile

/** Source of page images: entries of an archive, or a single image. */
interface ImageSource : Closeable {
    val names: List<String>
    fun read(index: Int): ByteArray
}

/** Comics (CBR, CB7, ZIP of images) and single images decoded with Android's own codecs (incl. WEBP/GIF). */
class ImageArchiveDocument(
    private val source: ImageSource,
    override val format: BookFormat,
    override val title: String? = null,
) : Document {
    init {
        if (source.names.isEmpty()) {
            source.close()
            throw IllegalArgumentException("В архиве нет изображений")
        }
    }

    override val isReflowable = false
    override val isPictures = true
    override val pageCount: Int get() = source.names.size

    @Synchronized
    override fun render(index: Int, width: Int, height: Int): Bitmap {
        val bytes = source.read(index)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= width && bounds.outHeight / (sample * 2) >= height) sample *= 2
        val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
            ?: error("Не удалось декодировать ${source.names[index]}")
        val scale = minOf(width.toFloat() / bmp.width, height.toFloat() / bmp.height)
        if (scale >= 1f && sample == 1) return bmp
        val w = (bmp.width * scale).toInt().coerceAtLeast(1)
        val h = (bmp.height * scale).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(bmp, w, h, true).also { if (it !== bmp) bmp.recycle() }
    }

    override fun toc(): List<TocItem> = emptyList()

    @Synchronized
    override fun close() = source.close()

    companion object {
        private val IMAGE_EXT = setOf("jpg", "jpeg", "png", "gif", "webp", "bmp", "heic", "heif", "avif")

        fun isImage(name: String) = name.substringAfterLast('.', "").lowercase() in IMAGE_EXT

        /** "page 2" before "page 10". */
        val naturalOrder = Comparator<String> { a, b ->
            val re = Regex("\\d+|\\D+")
            val pa = re.findAll(a.lowercase()).map { it.value }.toList()
            val pb = re.findAll(b.lowercase()).map { it.value }.toList()
            for (i in 0 until minOf(pa.size, pb.size)) {
                val x = pa[i]; val y = pb[i]
                val c = if (x[0].isDigit() && y[0].isDigit()) {
                    val tx = x.trimStart('0'); val ty = y.trimStart('0')
                    tx.length.compareTo(ty.length).takeIf { it != 0 } ?: tx.compareTo(ty)
                } else x.compareTo(y)
                if (c != 0) return@Comparator c
            }
            pa.size.compareTo(pb.size)
        }
    }
}

class ZipImageSource(file: File) : ImageSource {
    private val zip = ZipFile(file, Charsets.ISO_8859_1)   // names in any encoding
    private val entries = zip.entries().toList()
        .filter { !it.isDirectory && ImageArchiveDocument.isImage(it.name) && !it.name.startsWith("__MACOSX") }
        .sortedWith(compareBy(ImageArchiveDocument.naturalOrder) { it.name })
    override val names = entries.map { it.name }
    override fun read(index: Int): ByteArray = zip.getInputStream(entries[index]).use { it.readBytes() }
    override fun close() = zip.close()
}

class RarImageSource(file: File) : ImageSource {
    private val rar = try {
        RarArchive(file)
    } catch (e: UnsupportedRarV5Exception) {
        throw IllegalArgumentException("Формат RAR5 пока не поддерживается. Перепакуйте архив в CBZ.", e)
    }
    private val headers = rar.fileHeaders
        .filter { !it.isDirectory && ImageArchiveDocument.isImage(it.fileName) }
        .sortedWith(compareBy(ImageArchiveDocument.naturalOrder) { it.fileName })
    override val names: List<String> = headers.map { it.fileName }
    override fun read(index: Int): ByteArray =
        ByteArrayOutputStream().also { rar.extractFile(headers[index], it) }.toByteArray()
    override fun close() = rar.close()
}

class SevenZImageSource(file: File) : ImageSource {
    private val sz = SevenZFile.builder().setFile(file).get()
    private val entries = sz.entries
        .filter { !it.isDirectory && ImageArchiveDocument.isImage(it.name) }
        .sortedWith(compareBy(ImageArchiveDocument.naturalOrder) { it.name })
    override val names: List<String> = entries.map { it.name }
    override fun read(index: Int): ByteArray = sz.getInputStream(entries[index]).use { it.readBytes() }
    override fun close() = sz.close()
}

class SingleImageSource(private val bytes: ByteArray, name: String) : ImageSource {
    override val names = listOf(name)
    override fun read(index: Int) = bytes
    override fun close() {}
}
