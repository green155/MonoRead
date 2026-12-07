package com.inkreader.settings

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.util.UUID

/**
 * A bookmark. [progress] (0..1) finds the place again after the book is re-paginated;
 * [page] is exact for fixed-layout books (PDF, DjVu, comics).
 */
data class Bookmark(
    val id: String = UUID.randomUUID().toString(),
    val page: Int,
    val progress: Float,
    val snippet: String,
    val created: Long = System.currentTimeMillis(),
)

/**
 * A highlighted passage, optionally with a note. Highlights are stored as text, not as
 * coordinates, and found again on the page when it is drawn, so they survive a font change.
 */
data class Highlight(
    val id: String = UUID.randomUUID().toString(),
    val text: String,
    val page: Int,
    val progress: Float,
    val note: String = "",
    val created: Long = System.currentTimeMillis(),
)

data class Annotations(
    val bookmarks: List<Bookmark> = emptyList(),
    val highlights: List<Highlight> = emptyList(),
)

/** One JSON file per book in filesDir/annotations. Small, so read and written whole. */
class AnnotationStore(context: Context, uri: String) {
    private val file = File(File(context.filesDir, "annotations").apply { mkdirs() }, "${key(uri)}.json")

    fun load(): Annotations = runCatching { decode(file.readText()) }.getOrDefault(Annotations())

    fun save(a: Annotations) {
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(encode(a))
        tmp.renameTo(file)
    }

    fun delete() { file.delete() }

    companion object {
        fun key(uri: String) =
            MessageDigest.getInstance("SHA-1").digest(uri.toByteArray()).joinToString("") { "%02x".format(it) }

        fun encode(a: Annotations): String = JSONObject().apply {
            put("bookmarks", JSONArray().apply {
                a.bookmarks.forEach { b ->
                    put(JSONObject().put("id", b.id).put("page", b.page).put("progress", b.progress.toDouble())
                        .put("snippet", b.snippet).put("created", b.created))
                }
            })
            put("highlights", JSONArray().apply {
                a.highlights.forEach { h ->
                    put(JSONObject().put("id", h.id).put("text", h.text).put("page", h.page)
                        .put("progress", h.progress.toDouble()).put("note", h.note).put("created", h.created))
                }
            })
        }.toString()

        fun decode(s: String): Annotations {
            val o = JSONObject(s)
            fun arr(name: String) = o.optJSONArray(name) ?: JSONArray()
            val bm = arr("bookmarks").let { a ->
                (0 until a.length()).map { i ->
                    val b = a.getJSONObject(i)
                    Bookmark(b.getString("id"), b.optInt("page"), b.optDouble("progress", 0.0).toFloat(),
                        b.optString("snippet"), b.optLong("created"))
                }
            }
            val hl = arr("highlights").let { a ->
                (0 until a.length()).map { i ->
                    val h = a.getJSONObject(i)
                    Highlight(h.getString("id"), h.getString("text"), h.optInt("page"),
                        h.optDouble("progress", 0.0).toFloat(), h.optString("note"), h.optLong("created"))
                }
            }
            return Annotations(bm, hl)
        }
    }
}
