package app.religionreader.data

import app.religionreader.platform.Platform
import app.religionreader.platform.SqlDb
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** A bookmarked passage, keyed (like everything saved) by work key + book ref + passage ref. */
data class Bookmark(
    val workKey: String,
    val bookRef: String?,
    val ref: String,
    val workTitle: String,
    val bookLabel: String,
    val snippet: String,
    val note: String,
    val createdAt: Long,
)

/** Your bookmarks, in their own database (bookmarks.db) so they survive library updates. */
class BookmarkStore {
    private val db: SqlDb by lazy {
        Platform.openDb(Platform.databaseFile("bookmarks.db"), readOnly = false).also {
            it.exec(
                """CREATE TABLE IF NOT EXISTS bookmarks (
                    work_key TEXT NOT NULL, book_ref TEXT NOT NULL, ref TEXT NOT NULL,
                    work_title TEXT NOT NULL, book_label TEXT NOT NULL, snippet TEXT NOT NULL,
                    note TEXT NOT NULL DEFAULT '', created_at INTEGER NOT NULL,
                    PRIMARY KEY (work_key, book_ref, ref))""",
            )
        }
    }

    /** Changes on every write, so screens can recompose. */
    var revision by mutableIntStateOf(0)
        private set

    private val columns = "work_key, book_ref, ref, work_title, book_label, snippet, note, created_at"

    private fun rows(sql: String, args: Array<String>): List<Bookmark> =
        db.query(sql, args) { c ->
            Bookmark(
                workKey = c.getString(0), bookRef = c.getString(1).ifEmpty { null }, ref = c.getString(2),
                workTitle = c.getString(3), bookLabel = c.getString(4), snippet = c.getString(5),
                note = c.getString(6), createdAt = c.getLong(7),
            )
        }

    /** All bookmarks, newest first. */
    suspend fun all(): List<Bookmark> = withContext(Dispatchers.IO) {
        rows("SELECT $columns FROM bookmarks ORDER BY created_at DESC", arrayOf())
    }

    /** The bookmarked passage refs of one book. */
    suspend fun refs(workKey: String, bookRef: String?): Set<String> = withContext(Dispatchers.IO) {
        db.query("SELECT ref FROM bookmarks WHERE work_key = ? AND book_ref = ?", arrayOf(workKey, bookRef ?: "")) { c ->
            c.getString(0)
        }.toSet()
    }

    suspend fun add(b: Bookmark) {
        withContext(Dispatchers.IO) {
            db.exec(
                "INSERT OR REPLACE INTO bookmarks ($columns) VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
                arrayOf(b.workKey, b.bookRef ?: "", b.ref, b.workTitle, b.bookLabel, b.snippet.take(240), b.note, b.createdAt),
            )
        }
        revision++
    }

    suspend fun setNote(b: Bookmark, note: String) {
        withContext(Dispatchers.IO) {
            db.exec("UPDATE bookmarks SET note = ? WHERE work_key = ? AND book_ref = ? AND ref = ?",
                arrayOf(note, b.workKey, b.bookRef ?: "", b.ref))
        }
        revision++
    }

    suspend fun remove(workKey: String, bookRef: String?, ref: String) {
        withContext(Dispatchers.IO) {
            db.exec("DELETE FROM bookmarks WHERE work_key = ? AND book_ref = ? AND ref = ?", arrayOf(workKey, bookRef ?: "", ref))
        }
        revision++
    }

    /** Everything, as JSON, for backup or moving to another device. */
    suspend fun exportJson(): String = withContext(Dispatchers.IO) {
        val arr = JSONArray()
        rows("SELECT $columns FROM bookmarks ORDER BY created_at", arrayOf()).forEach { b ->
            arr.put(JSONObject()
                .put("work", b.workKey).put("book", b.bookRef ?: JSONObject.NULL).put("ref", b.ref)
                .put("work_title", b.workTitle).put("book_label", b.bookLabel).put("snippet", b.snippet)
                .put("note", b.note).put("created_at", b.createdAt))
        }
        JSONObject().put("format", "world-religion-reader-bookmarks").put("version", 1).put("bookmarks", arr).toString(1)
    }

    /** Merge an export (existing bookmarks keep their notes unless the import has one). Returns how many were added. */
    suspend fun importJson(json: String): Int {
        val arr = JSONObject(json).getJSONArray("bookmarks")
        val have = all().associateBy { Triple(it.workKey, it.bookRef, it.ref) }
        var n = 0
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val book = if (o.isNull("book")) null else o.getString("book")
            val key = Triple(o.getString("work"), book, o.getString("ref"))
            val old = have[key]
            val note = o.optString("note").ifEmpty { old?.note.orEmpty() }
            add(Bookmark(key.first, key.second, key.third, o.optString("work_title"), o.optString("book_label"),
                o.optString("snippet"), note, old?.createdAt ?: o.optLong("created_at", System.currentTimeMillis())))
            if (old == null) n++
        }
        return n
    }
}
