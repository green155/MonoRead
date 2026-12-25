package com.inkreader.engine

import android.graphics.Bitmap
import java.io.Closeable

data class TocItem(val title: String, val page: Int, val level: Int)

/** Axis-aligned rectangle in render pixels of a page rendered with the same width/height. */
data class TextRect(val left: Float, val top: Float, val right: Float, val bottom: Float)

/** A link on a page, in render pixels. */
data class PageLink(val rect: TextRect, val uri: String, val external: Boolean, val label: String = "")

/** Where an internal link leads: the page and the text that starts there (e.g. a footnote). */
data class LinkTarget(val page: Int, val text: String)

/** Selected text and its line rectangles, in render pixels. */
data class TextSelection(val text: String, val rects: List<TextRect>)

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

    /** Fixed-layout pages drawn without their white margins (PDF, XPS); others ignore it. */
    var cropMargins: Boolean
        get() = false
        set(_) {}

    fun toc(): List<TocItem> = emptyList()

    /** Whether the page has a text layer (search, selection). */
    val hasText: Boolean get() = false

    /** Plain text of page [index] (empty for scans and images). */
    fun pageText(index: Int): String = ""

    /** Rectangles of every hit of [needle] on page [index] rendered at [width] x [height]. */
    fun find(index: Int, width: Int, height: Int, needle: String): List<List<TextRect>> = emptyList()

    /**
     * Selects the text between two points of page [index] rendered at [width] x [height].
     * The ends snap to whole words. Equal points select one word. Null if there is no text there.
     */
    fun select(index: Int, width: Int, height: Int, x0: Float, y0: Float, x1: Float, y1: Float): TextSelection? = null

    /** Pages are pictures themselves (comics, photos): never recoloured for the night. */
    val isPictures: Boolean get() = false

    /** Where pictures are on page [index] rendered at [width] x [height]. */
    fun pictures(index: Int, width: Int, height: Int): List<TextRect> = emptyList()

    /** Links of page [index] rendered at [width] x [height]. */
    fun links(index: Int, width: Int, height: Int): List<PageLink> = emptyList()

    /**
     * Resolves an internal link to its page and the footnote-sized text found there.
     * [label] is the link's own text ("[2]"): it finds the note when the target position is imprecise.
     */
    fun resolveLink(uri: String, label: String = ""): LinkTarget? = null
}
