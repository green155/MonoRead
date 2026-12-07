package com.inkreader.engine

import android.graphics.Bitmap
import java.io.Closeable

data class TocItem(val title: String, val page: Int, val level: Int)

/**
 * A document open for reading. Implementations are NOT required to be thread-safe
 * by callers: they synchronize internally.
 */
interface Document : Closeable {
    val format: BookFormat
    /** Title from metadata, if any. */
    val title: String?
    val author: String? get() = null
    /** Reflowable documents (EPUB, FB2, TXT, ...) re-paginate on [layout]. */
    val isReflowable: Boolean
    /** Current page count (changes after [layout] for reflowable documents). */
    val pageCount: Int

    /** Re-paginates a reflowable document to a page of [widthPt] x [heightPt] with font size [emPt]. */
    fun layout(widthPt: Float, heightPt: Float, emPt: Float) {}

    /** Renders page [index] scaled to fit [width] x [height] pixels. Call off the main thread. */
    fun render(index: Int, width: Int, height: Int): Bitmap

    fun toc(): List<TocItem> = emptyList()
}
