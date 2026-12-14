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

/** One saved AI translation of one passage. Keyed by work key + book ref + passage ref + target. */
data class SavedTranslation(
    val workKey: String,
    val bookRef: String?,
    val ref: String,
    val target: Target,
    val text: String,
    val sourceVersion: String,
    val model: String,
    val createdAt: Long,
    val workTitle: String,
    val bookLabel: String,
)

/** Saved translations of one book in one target language, for the Saved translations screen. */
data class SavedBook(
    val workKey: String,
    val workTitle: String,
    val bookRef: String?,
    val bookLabel: String,
    val target: Target,
    val count: Int,
    val updatedAt: Long,
)

/**
 * Your AI translations, kept in their own database (translations.db) so they survive
 * library updates. [revision] changes on every write so screens can recompose.
 */
class TranslationStore {
    private val db: SqlDb by lazy {
        Platform.openDb(Platform.databaseFile("translations.db"), readOnly = false).also {
            it.exec(
                """CREATE TABLE IF NOT EXISTS translations (
                    work_key TEXT NOT NULL, book_ref TEXT NOT NULL, ref TEXT NOT NULL, target TEXT NOT NULL,
                    text TEXT NOT NULL, source_version TEXT NOT NULL, model TEXT NOT NULL, created_at INTEGER NOT NULL,
                    work_title TEXT NOT NULL, book_label TEXT NOT NULL,
                    PRIMARY KEY (work_key, book_ref, ref, target))""",
            )
        }
    }

    var revision by mutableIntStateOf(0)
        private set

    private fun rows(sql: String, args: Array<String>): List<SavedTranslation> =
        db.query(sql, args) { c ->
            Target.of(c.getString(3))?.let { target ->
                SavedTranslation(
                    workKey = c.getString(0), bookRef = c.getString(1).ifEmpty { null }, ref = c.getString(2),
                    target = target, text = c.getString(4), sourceVersion = c.getString(5),
                    model = c.getString(6), createdAt = c.getLong(7), workTitle = c.getString(8),
                    bookLabel = c.getString(9),
                )
            }
        }.filterNotNull()

    private val columns = "work_key, book_ref, ref, target, text, source_version, model, created_at, work_title, book_label"

    suspend fun forBook(workKey: String, bookRef: String?): List<SavedTranslation> = withContext(Dispatchers.IO) {
        rows("SELECT $columns FROM translations WHERE work_key = ? AND book_ref = ?", arrayOf(workKey, bookRef ?: ""))
    }

    suspend fun books(): List<SavedBook> = withContext(Dispatchers.IO) {
        db.query(
            """SELECT work_key, MAX(work_title), book_ref, MAX(book_label), target, COUNT(*), MAX(created_at)
               FROM translations GROUP BY work_key, book_ref, target ORDER BY MAX(created_at) DESC""",
        ) { c ->
            Target.of(c.getString(4))?.let { target ->
                SavedBook(c.getString(0), c.getString(1), c.getString(2).ifEmpty { null }, c.getString(3),
                    target, c.getInt(5), c.getLong(6))
            }
        }.filterNotNull()
    }

    suspend fun save(items: List<SavedTranslation>) {
        if (items.isEmpty()) return
        withContext(Dispatchers.IO) {
            db.transaction {
                items.forEach { t ->
                    db.exec(
                        "INSERT OR REPLACE INTO translations ($columns) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                        arrayOf(t.workKey, t.bookRef ?: "", t.ref, t.target.code, t.text, t.sourceVersion,
                            t.model, t.createdAt, t.workTitle, t.bookLabel),
                    )
                }
            }
        }
        revision++
    }

    suspend fun delete(workKey: String, bookRef: String?, target: Target, ref: String? = null) {
        withContext(Dispatchers.IO) {
            if (ref == null) {
                db.exec("DELETE FROM translations WHERE work_key = ? AND book_ref = ? AND target = ?",
                    arrayOf(workKey, bookRef ?: "", target.code))
            } else {
                db.exec("DELETE FROM translations WHERE work_key = ? AND book_ref = ? AND target = ? AND ref = ?",
                    arrayOf(workKey, bookRef ?: "", target.code, ref))
            }
        }
        revision++
    }

    /** Everything, as JSON, for backup or moving to another device. */
    suspend fun exportJson(): String = withContext(Dispatchers.IO) {
        val all = rows("SELECT $columns FROM translations ORDER BY work_key, book_ref, ref", arrayOf())
        val arr = JSONArray()
        all.forEach { t ->
            arr.put(JSONObject()
                .put("work", t.workKey).put("book", t.bookRef ?: JSONObject.NULL).put("ref", t.ref)
                .put("target", t.target.code).put("text", t.text).put("source_version", t.sourceVersion)
                .put("model", t.model).put("created_at", t.createdAt).put("work_title", t.workTitle)
                .put("book_label", t.bookLabel))
        }
        JSONObject().put("format", "world-religion-reader-translations").put("version", 1).put("translations", arr).toString(1)
    }

    /** Merge an export; newer entries win. Returns how many were added or replaced. */
    suspend fun importJson(json: String): Int {
        val arr = JSONObject(json).getJSONArray("translations")
        val existing = withContext(Dispatchers.IO) {
            rows("SELECT $columns FROM translations", arrayOf())
                .associateBy { listOf(it.workKey, it.bookRef ?: "", it.ref, it.target.code) }
        }
        val items = (0 until arr.length()).mapNotNull { i ->
            val o = arr.getJSONObject(i)
            val target = Target.of(o.optString("target")) ?: return@mapNotNull null
            val t = SavedTranslation(
                workKey = o.getString("work"), bookRef = if (o.isNull("book")) null else o.getString("book"),
                ref = o.getString("ref"), target = target, text = o.getString("text"),
                sourceVersion = o.optString("source_version"), model = o.optString("model"),
                createdAt = o.optLong("created_at"), workTitle = o.optString("work_title"),
                bookLabel = o.optString("book_label"),
            )
            val old = existing[listOf(t.workKey, t.bookRef ?: "", t.ref, t.target.code)]
            t.takeIf { old == null || old.createdAt < it.createdAt }
        }
        save(items)
        return items.size
    }
}
