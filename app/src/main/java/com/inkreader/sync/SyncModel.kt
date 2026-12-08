package com.inkreader.sync

import com.inkreader.settings.Annotations

/**
 * What devices share about one book, keyed by the book's content fingerprint (the same file
 * on the phone and on the Palma has different paths but the same fingerprint).
 * Position: the newest one wins ([posAt]). Notes: merged one by one.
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
)

data class SyncState(val books: Map<String, SyncBook> = emptyMap())

object SyncMerge {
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

    fun mergeBook(a: SyncBook, b: SyncBook): SyncBook {
        val pos = if (b.posAt > a.posAt) b else a
        return pos.copy(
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
