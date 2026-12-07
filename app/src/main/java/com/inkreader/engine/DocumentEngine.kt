package com.inkreader.engine

import android.graphics.Bitmap
import java.io.Closeable

/**
 * A document open for reading. Implementations: Android PdfRenderer (now),
 * MuPDF / DjVuLibre / crengine (planned).
 */
interface Document : Closeable {
    val pageCount: Int
    /** Page size in points, for layout. */
    fun pageSize(index: Int): Pair<Int, Int>
    /** Renders page [index] scaled to fit [width] x [height]. Must be called off the main thread. */
    fun render(index: Int, width: Int, height: Int): Bitmap
}
