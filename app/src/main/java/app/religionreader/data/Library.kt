package app.religionreader.data

import app.religionreader.platform.Platform
import app.religionreader.platform.SqlDb
import app.religionreader.platform.SqlRow
import java.io.File

data class Group(
    val id: Long,
    val parentId: Long?,
    val name: String,
    val nameNative: String?,
    val info: String?,
    val workCount: Int,
)

data class Work(
    val id: Long,
    val groupId: Long,
    val key: String,
    val title: String,
    val titleNative: String?,
    val info: String?,
    val citation: String,
    val bookCount: Int,
    val firstBookId: Long,
)

data class Version(
    val id: Long,
    val key: String,
    val label: String,
    val language: String,
    val kind: String,        // original | ancient | english | modern
    val rtl: Boolean,
    val license: String?,
    val source: String?,
) {
    val isEnglish: Boolean get() = language == "en"
    /** "Greek · Septuagint (Rahlfs 1935)" -> "Septuagint (Rahlfs 1935)" */
    val shortLabel: String get() = label.substringAfter(" · ")
    val languageName: String get() = LANGUAGES[language] ?: label.substringBefore(" · ")
}

data class Book(
    val id: Long,
    val workId: Long,
    val ref: String?,        // null when the work is a single book
    val label: String,
    val ord: Int,
)

data class Passage(
    val id: Long,
    val versionId: Long,
    val ref: String,
    val text: String,
)

/** A link from one passage to another (see Library.crossRefs). */
/** A passage found by [Library.searchText]; [snippet] marks the matched words with [brackets]. */
data class TextHit(
    val passageId: Long,
    val workKey: String,
    val workTitle: String,
    val bookRef: String?,
    val bookLabel: String,
    val ref: String,
    val versionKey: String,
    val versionLabel: String,
    val snippet: String,
)

data class CrossRef(
    val workKey: String,
    val workTitle: String,
    val bookRef: String?,
    val bookLabel: String,
    val ref: String?,
    val end: String?,
    val votes: Int,
    val source: String,     // openbible | sefaria
    val bookCount: Int,
) {
    val label: String
        get() {
            val isBible = workKey.startsWith("bible.") || workKey.startsWith("coptic.nt.")
            val loc = when {
                isBible || workKey.startsWith("sefaria.") -> listOfNotNull(bookRef?.takeIf { it.isNotEmpty() }, ref).joinToString(":")
                bookCount > 1 -> listOfNotNull(bookLabel, ref).joinToString(", ")
                else -> ref.orEmpty()
            }
            val span = end?.let { "–$it" }.orEmpty()
            return "$workTitle $loc$span".trim()
        }
}

/** A book plus what the reader screen needs around it. */
data class BookContext(
    val book: Book,
    val work: Work,
    val groupName: String,
    val versions: List<Version>,
    val prevBookId: Long?,
    val nextBookId: Long?,
)

val LANGUAGES = mapOf(
    "ar" to "Arabic", "fa" to "Persian", "ur" to "Urdu", "ae" to "Avestan", "pal" to "Middle Persian",
    "sa" to "Sanskrit", "pi" to "Pali", "lzh" to "Classical Chinese", "zh" to "Chinese", "pa" to "Punjabi",
    "awa" to "Awadhi", "bo" to "Tibetan", "ja" to "Japanese", "pra" to "Prakrit", "en" to "English",
    "de" to "German", "grc" to "Greek", "lat" to "Latin", "he" to "Hebrew",
)

/**
 * Read-only access to wrr.db (built by pipeline/build_db.py).
 * Row ids change on every rebuild, so anything saved across launches
 * (reading position, saved translations) is keyed by work key + refs instead.
 */
class Library private constructor(private val db: SqlDb) {

    fun close() = db.close()

    fun meta(key: String): String? =
        query("SELECT value FROM meta WHERE key = ?", arrayOf(key)) { it.getString(0) }.firstOrNull()

    fun groups(parentId: Long?): List<Group> = query(
        "$GROUP_SELECT WHERE parent_id ${if (parentId == null) "IS NULL" else "= ?"} ORDER BY sort_key",
        parentId?.let { arrayOf(it.toString()) },
        ::readGroup,
    )

    fun group(id: Long): Group? =
        query("$GROUP_SELECT WHERE id = ?", arrayOf(id.toString()), ::readGroup).firstOrNull()

    /** Ancestors from the top down, ending with the group itself. */
    fun groupPath(id: Long): List<Group> {
        val out = ArrayDeque<Group>()
        var g = group(id)
        while (g != null) {
            out.addFirst(g)
            g = g.parentId?.let { group(it) }
        }
        return out.toList()
    }

    fun works(groupId: Long, limit: Int = 5000, offset: Int = 0): List<Work> = query(
        "$WORK_SELECT WHERE w.group_id = ? ORDER BY w.sort_key LIMIT $limit OFFSET $offset",
        arrayOf(groupId.toString()),
        ::readWork,
    )

    fun work(id: Long): Work? =
        query("$WORK_SELECT WHERE w.id = ?", arrayOf(id.toString()), ::readWork).firstOrNull()

    fun workByKey(key: String): Work? =
        query("$WORK_SELECT WHERE w.key = ?", arrayOf(key), ::readWork).firstOrNull()

    /** Title search across the whole library, or within one group's subtree. */
    fun searchWorks(folded: String, limit: Int = 200): List<Work> = query(
        "$WORK_SELECT WHERE w.search LIKE ? ORDER BY length(w.title), w.title LIMIT $limit",
        arrayOf("%${folded.replace("%", "").replace("_", "")}%"),
        ::readWork,
    )

    fun books(workId: Long): List<Book> = query(
        "SELECT id, work_id, ref, label, ord FROM books WHERE work_id = ? ORDER BY ord",
        arrayOf(workId.toString()),
    ) { Book(it.getLong(0), it.getLong(1), it.getStringOrNull(2), it.getString(3), it.getInt(4)) }

    fun versions(workId: Long): List<Version> = withGenerated(storedVersions(workId))

    private fun storedVersions(workId: Long): List<Version> = query(
        "SELECT id, key, label, language, kind, rtl, license, source FROM versions WHERE work_id = ? ORDER BY ord",
        arrayOf(workId.toString()),
    ) {
        Version(it.getLong(0), it.getString(1), it.getString(2), it.getString(3), it.getString(4),
            it.getInt(5) != 0, it.getStringOrNull(6), it.getStringOrNull(7))
    }

    // ---- generated script versions (data/Scripts.kt): id = -(source id * 8 + n) ----

    private val generated = HashMap<Long, Pair<Long, Scripts.Generated>>()

    private fun withGenerated(vs: List<Version>): List<Version> {
        val out = ArrayList<Version>()
        for (v in vs) {
            out.add(v)
            Scripts.forSource(v).filter { g -> vs.none { it.key == g.key } }.forEachIndexed { n, g ->
                val id = -(v.id * 8 + n + 1)
                synchronized(generated) { generated[id] = v.id to g }
                out.add(Version(id, g.key, g.label, g.language, v.kind, g.rtl, v.license, v.source))
            }
        }
        // The Avestan script is the original: it comes first (the reader's default); Pali scripts follow the roman.
        return out.sortedBy { if (it.key == "avs") 0 else 1 }
    }

    fun bookContext(bookId: Long): BookContext? {
        val book = query(
            "SELECT id, work_id, ref, label, ord FROM books WHERE id = ?",
            arrayOf(bookId.toString()),
        ) { Book(it.getLong(0), it.getLong(1), it.getStringOrNull(2), it.getString(3), it.getInt(4)) }
            .firstOrNull() ?: return null
        val work = work(book.workId) ?: return null
        fun sibling(ord: Int): Long? = query(
            "SELECT id FROM books WHERE work_id = ? AND ord = ?",
            arrayOf(book.workId.toString(), ord.toString()),
        ) { it.getLong(0) }.firstOrNull()
        return BookContext(
            book = book,
            work = work,
            groupName = group(work.groupId)?.name ?: "",
            versions = versions(work.id),
            prevBookId = sibling(book.ord - 1),
            nextBookId = sibling(book.ord + 1),
        )
    }

    /** Passages of one book in the given versions, each version in its own order. */
    fun passages(bookId: Long, versionIds: Collection<Long>): Map<Long, List<Passage>> {
        if (versionIds.isEmpty()) return emptyMap()
        val gens = versionIds.filter { it < 0 }.mapNotNull { id -> synchronized(generated) { generated[id] }?.let { id to it } }
        val stored = (versionIds.filter { it >= 0 } + gens.map { it.second.first }).distinct()
        val base = storedPassages(bookId, stored)
        if (gens.isEmpty()) return base
        val out = HashMap(base.filterKeys { it in versionIds })
        for ((id, src) in gens) {
            val n = -id - src.first * 8
            out[id] = base[src.first].orEmpty().map { p -> Passage(-(p.id * 8 + n), id, p.ref, src.second.convert(p.text)) }
        }
        return out
    }

    private fun storedPassages(bookId: Long, versionIds: Collection<Long>): Map<Long, List<Passage>> {
        if (versionIds.isEmpty()) return emptyMap()
        val ids = versionIds.joinToString(",")
        return query(
            "SELECT id, version_id, ref, text FROM passages WHERE book_id = ? AND version_id IN ($ids) ORDER BY version_id, ord",
            arrayOf(bookId.toString()),
        ) { Passage(it.getLong(0), it.getLong(1), it.getString(2), it.getString(3)) }
            .groupBy { it.versionId }
    }

    /** The versions that have passage [ref] in a book, with their text. */
    fun versionsAt(bookId: Long, ref: String): List<Pair<Version, String>> {
        val book = bookContext(bookId) ?: return emptyList()
        val byId = book.versions.associateBy { it.id }
        return query(
            "SELECT version_id, text FROM passages WHERE book_id = ? AND ref = ?",
            arrayOf(bookId.toString(), ref),
        ) { (byId[it.getLong(0)]) to it.getString(1) }
            .mapNotNull { (v, t) -> v?.let { it to t } }
            .distinctBy { it.first.id }
            .let { found ->
                found + book.versions.filter { it.id < 0 }.mapNotNull { g ->
                    val (src, gen) = synchronized(generated) { generated[g.id] } ?: return@mapNotNull null
                    found.firstOrNull { it.first.id == src }?.let { g to gen.convert(it.second) }
                }
            }
            .sortedBy { book.versions.indexOf(it.first) }
    }

    /** The passage refs of a book, in reading order (any version). */
    fun passageRefs(bookId: Long): List<String> = query(
        "SELECT ref FROM passages WHERE book_id = ? GROUP BY ref ORDER BY MIN(ord)",
        arrayOf(bookId.toString()),
    ) { it.getString(0) }

    /** Works whose key starts with [prefix], e.g. "sefaria.". */
    fun worksWithKeyPrefix(prefix: String, limit: Int = 2000): List<Work> = query(
        "$WORK_SELECT WHERE w.key >= ? AND w.key < ? ORDER BY w.key LIMIT $limit",
        arrayOf(prefix, prefix + "\uffff"),
        ::readWork,
    )

    private val tables: Set<String> by lazy {
        query("SELECT name FROM sqlite_master WHERE type = 'table'") { it.getString(0) }.toSet()
    }

    /**
     * A verse number in another numbering ([scheme]: eng = English/KJV, lxx = Septuagint, vul = Vulgate)
     * converted to the Hebrew (Masoretic) numbering the library uses; null when they agree or the map is missing.
     */
    fun mapVerse(scheme: String, book: String, ch: Int, v: Int): Pair<Int, Int>? {
        if ("versemap" !in tables) return null
        return query(
            "SELECT to_ch, to_v FROM versemap WHERE scheme = ? AND book = ? AND ch = ? AND v = ?",
            arrayOf(scheme, book, ch.toString(), v.toString()),
        ) { it.getInt(0) to it.getInt(1) }.firstOrNull()
    }

    /** The reverse of [mapVerse]: a Hebrew-numbered verse in another numbering (e.g. "eng"); null when they agree. */
    fun unmapVerse(scheme: String, book: String, ch: Int, v: Int): Pair<Int, Int>? {
        if ("versemap" !in tables) return null
        return query(
            "SELECT ch, v FROM versemap WHERE scheme = ? AND book = ? AND to_ch = ? AND to_v = ? ORDER BY v = 0, ch, v LIMIT 1",
            arrayOf(scheme, book, ch.toString(), v.toString()),
        ) { it.getInt(0) to it.getInt(1) }.firstOrNull()
    }

    val hasCrossRefs: Boolean get() = "xrefs" in tables

    /** Cross-references from passage [ref] of a book: OpenBible.info first (by votes), then Sefaria's links. */
    fun crossRefs(bookId: Long, ref: String, limit: Int = 200): List<CrossRef> {
        if ("xrefs" !in tables) return emptyList()
        return query(
            """SELECT w.key, w.title, b.ref, b.label, x.to_ref, x.to_end, x.votes, x.source,
                      (SELECT COUNT(*) FROM books b2 WHERE b2.work_id = w.id)
               FROM xrefs x JOIN books b ON b.id = x.to_book JOIN works w ON w.id = b.work_id
               WHERE x.book_id = ? AND x.ref = ?
               ORDER BY x.source, x.votes DESC, w.sort_key, b.ord LIMIT $limit""",
            arrayOf(bookId.toString(), ref),
        ) {
            CrossRef(it.getString(0), it.getString(1), it.getStringOrNull(2), it.getString(3), it.getStringOrNull(4),
                it.getStringOrNull(5), it.getInt(6), it.getString(7), it.getInt(8))
        }
    }

    /** Whether this library has the full-text index (libraries built before it was added don't). */
    val hasTextIndex: Boolean by lazy {
        query("SELECT 1 FROM sqlite_master WHERE name = 'passage_fts'") { 1 }.isNotEmpty()
    }

    /**
     * Word search in the English versions. [q] uses SQLite FTS syntax: words (all must occur), OR, "a phrase",
     * prefix*, NEAR/5, -exclude. [workPrefix] limits it to works whose key starts with it (e.g. "quran", "pali.").
     * Without the index (an older library) it falls back to a plain substring search for the longest word.
     */
    fun searchText(q: String, workPrefix: String? = null, limit: Int = 50): List<TextHit> {
        val select = "SELECT p.id, w.key, w.title, b.ref, b.label, p.ref, v.key, v.label, %s " +
            "FROM %s JOIN books b ON b.id = p.book_id JOIN works w ON w.id = b.work_id " +
            "JOIN versions v ON v.id = p.version_id WHERE %s" +
            (if (workPrefix.isNullOrBlank()) "" else " AND w.key LIKE ?") + " LIMIT $limit"
        val prefixArg = workPrefix?.takeIf { it.isNotBlank() }?.let { it.replace("%", "") + "%" }
        fun read(c: SqlRow) = TextHit(c.getLong(0), c.getString(1), c.getString(2), c.getStringOrNull(3), c.getString(4),
            c.getString(5), c.getString(6), c.getString(7), c.getString(8))
        if (hasTextIndex) {
            return query(
                select.format("snippet(passage_fts, '[', ']', '…', -1, 40)",
                    "passage_fts f JOIN passages p ON p.id = f.docid", "passage_fts MATCH ?"),
                listOfNotNull(q, prefixArg).toTypedArray(), ::read,
            )
        }
        val word = q.split(Regex("[^\\p{L}\\p{N}']+")).filter { it.uppercase() != "OR" && it.uppercase() != "NEAR" }
            .maxByOrNull { it.length } ?: return emptyList()
        return query(
            select.format("substr(p.text, 1, 300)", "passages p",
                "p.text LIKE ? AND p.version_id IN (SELECT id FROM versions WHERE kind IN ('english', 'modern') OR language = 'en')"),
            listOfNotNull("%$word%", prefixArg).toTypedArray(), ::read,
        )
    }

    /** Find a book by its stable identity (work key + book ref). */
    fun findBook(workKey: String, bookRef: String?): Long? {
        val sql = "SELECT b.id FROM books b JOIN works w ON w.id = b.work_id WHERE w.key = ? AND " +
            if (bookRef == null) "b.ref IS NULL" else "b.ref = ?"
        val args = if (bookRef == null) arrayOf(workKey) else arrayOf(workKey, bookRef)
        return query(sql, args) { it.getLong(0) }.firstOrNull()
    }

    private fun <T> query(sql: String, args: Array<String>? = null, map: (SqlRow) -> T): List<T> =
        db.query(sql, args, map)

    private fun readGroup(c: SqlRow) = Group(
        id = c.getLong(0), parentId = if (c.isNull(1)) null else c.getLong(1), name = c.getString(2),
        nameNative = c.getStringOrNull(3), info = c.getStringOrNull(4), workCount = c.getInt(5),
    )

    private fun readWork(c: SqlRow) = Work(
        id = c.getLong(0), groupId = c.getLong(1), key = c.getString(2), title = c.getString(3),
        titleNative = c.getStringOrNull(4), info = c.getStringOrNull(5), citation = c.getString(6),
        bookCount = c.getInt(7), firstBookId = c.getLong(8),
    )

    companion object {
        private const val GROUP_SELECT =
            "SELECT id, parent_id, name, name_native, info, work_count FROM groups"
        private const val WORK_SELECT = """
            SELECT w.id, w.group_id, w.key, w.title, w.title_native, w.info, w.citation,
                   (SELECT COUNT(*) FROM books b WHERE b.work_id = w.id),
                   (SELECT b.id FROM books b WHERE b.work_id = w.id ORDER BY b.ord LIMIT 1)
            FROM works w"""

        fun open(file: File): Library = Library(Platform.openDb(file, readOnly = true))
    }
}
