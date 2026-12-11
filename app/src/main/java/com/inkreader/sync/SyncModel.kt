package com.inkreader.sync

import com.inkreader.settings.Annotations

/**
 * What devices share about one book, keyed by the book's content fingerprint (the same file
 * on the phone and on the Palma has different paths but the same fingerprint).
 * Position: the furthest one wins ([progress]). Notes: merged one by one.
 */
data class SyncBook(
    val fp: String,
    val title: String,
    val author: String?,
    val progress: Float,
    val page: Int,
    val posAt: Long,
    val posDevice: String,
    val posDeviceName: String,
    val notes: Annotations,
    val shelf: String = "",
    val collections: List<String> = emptyList(),
    val rating: Int = 0,
    val review: String = "",
    /** When shelf, collections, rating and review were last set: the later one wins. */
    val metaAt: Long = 0,
)

data class SyncState(val books: Map<String, SyncBook> = emptyMap())

object SyncMerge {
    /**
     * Whether a shared entry is this device's book: the same file, or a different file of
     * the same book (same title, and the same author when both are known). Positions of a
     * different file are taken by percent, which is what the reader uses for reflowable books.
     */
    fun sameBook(s: SyncBook, fp: String?, title: String, author: String?): Boolean {
        if (fp != null && s.fp == fp) return true
        val t = norm(title)
        if (t.length < 3 || t != norm(s.title)) return false
        val a = author?.let(::norm).orEmpty()
        val b = s.author?.let(::norm).orEmpty()
        return a.isEmpty() || b.isEmpty() || a == b
    }

    private fun norm(s: String) = s.lowercase().filter { it.isLetterOrDigit() }

    fun merge(a: SyncState, b: SyncState): SyncState {
        val keys = a.books.keys + b.books.keys
        return SyncState(keys.associateWith { k ->
            val x = a.books[k]
            val y = b.books[k]
            when {
                x == null -> y!!
                y == null -> x
                else -> mergeBook(x, y)
            }
        })
    }

    /** Of two positions the further one wins; at the same place, the later one. */
    fun further(a: SyncBook, b: SyncBook) =
        if (b.progress > a.progress || (b.progress == a.progress && b.posAt > a.posAt)) b else a

    fun mergeBook(a: SyncBook, b: SyncBook): SyncBook {
        val pos = further(a, b)
        val meta = if (b.metaAt > a.metaAt) b else a
        return pos.copy(
            shelf = meta.shelf, collections = meta.collections, rating = meta.rating, review = meta.review, metaAt = meta.metaAt,
            title = pos.title.ifBlank { a.title.ifBlank { b.title } },
            author = pos.author ?: a.author ?: b.author,
            notes = mergeNotes(a.notes, b.notes),
        )
    }

    /**
     * Union by id; of two versions of one item the later edit wins; an item deleted on either
     * device stays deleted unless it was edited after the deletion.
     */
    fun mergeNotes(a: Annotations, b: Annotations): Annotations {
        val deleted = (a.deleted.keys + b.deleted.keys).associateWith { maxOf(a.deleted[it] ?: 0, b.deleted[it] ?: 0) }
        val bookmarks = (a.bookmarks + b.bookmarks).groupBy { it.id }.values
            .map { v -> v.maxBy { it.updated } }
            .filter { (deleted[it.id] ?: -1) < it.updated }
            .sortedBy { it.created }
        val highlights = (a.highlights + b.highlights).groupBy { it.id }.values
            .map { v -> v.maxBy { it.updated } }
            .filter { (deleted[it.id] ?: -1) < it.updated }
            .sortedBy { it.created }
        // Tombstones older than half a year are dropped: both devices have long seen them.
        val horizon = System.currentTimeMillis() - 183L * 24 * 3600 * 1000
        return Annotations(bookmarks, highlights, deleted.filterValues { it > horizon })
    }
}
