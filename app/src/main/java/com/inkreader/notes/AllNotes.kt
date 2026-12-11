package com.inkreader.notes

import android.content.Context
import com.inkreader.settings.AnnotationStore
import com.inkreader.settings.Highlight
import com.inkreader.settings.RecentBook
import java.text.DateFormat
import java.util.Date

/** A highlight or note with the book it is from. */
data class Quote(val book: RecentBook, val h: Highlight)

object AllNotes {
    /** Highlights and notes of every book in the library, newest first. */
    fun load(context: Context, library: List<RecentBook>): List<Quote> =
        library.flatMap { b -> AnnotationStore(context, b.uri).load().highlights.map { Quote(b, it) } }
            .sortedByDescending { it.h.updated }

    /** [query] matched against the passage, the note, the title and the author, ignoring case. */
    fun filter(all: List<Quote>, query: String, bookUri: String?): List<Quote> {
        val q = query.trim().lowercase()
        return all.filter { x ->
            (bookUri == null || x.book.uri == bookUri) &&
                (q.isEmpty() || x.h.text.lowercase().contains(q) || x.h.note.lowercase().contains(q) ||
                    x.book.title.lowercase().contains(q) || x.book.author.orEmpty().lowercase().contains(q))
        }
    }

    /**
     * Markdown: one section per book, quotes in book order, notes under their quote.
     * [date] formats a time (injected for tests).
     */
    fun markdown(quotes: List<Quote>, date: (Long) -> String = { DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(it)) }): String =
        buildString {
            quotes.groupBy { it.book.uri }.values.forEachIndexed { i, group ->
                val b = group.first().book
                if (i > 0) append("\n")
                append("# ").append(b.title).append("\n")
                b.author?.let { append("\n*").append(it).append("*\n") }
                group.sortedBy { it.h.progress }.forEach { x ->
                    append("\n")
                    x.h.text.trim().lines().forEach { append("> ").append(it).append("\n") }
                    if (x.h.note.isNotBlank()) append("\n").append(x.h.note.trim()).append("\n")
                    append("\n— ").append((x.h.progress * 100).toInt()).append("%, ").append(date(x.h.updated)).append("\n")
                }
            }
        }

    /** A file name for the export: "Заметки — Title.md". */
    fun fileName(quotes: List<Quote>): String {
        val books = quotes.map { it.book.title }.distinct()
        val base = if (books.size == 1) "Заметки — ${books.first()}" else "Заметки MonoRead"
        return base.replace(Regex("[\\\\/:*?\"<>|]"), " ").take(80).trim() + ".md"
    }
}

/** A position to open a book at, handed from the notes screen to the reader. */
object PendingJump {
    @Volatile var target: Pair<String, Highlight>? = null
}
