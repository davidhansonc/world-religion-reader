package app.religionreader.data

import app.religionreader.platform.Platform
import app.religionreader.platform.SqlDb
import java.io.File
import java.text.Normalizer

/** One of the lexicons in lexicon.db (built by pipeline/build_lexicon.py). */
data class LexiconInfo(
    val id: Long,
    val key: String,
    val name: String,
    val languages: List<String>,   // language codes, as in wrr.db
    val license: String,
    val source: String?,
    val info: String?,
    val entries: Int,
)

data class LexEntry(
    val id: Long,
    val lexicon: LexiconInfo,
    val headword: String,
    val gloss: String?,
    val body: String,              // light HTML: <b>, <i>, <br>
) {
    /** The body as plain text, for the AI and for copying. */
    val plainBody: String
        get() = body.replace("<br>", "\n").replace(Regex("<[^>]+>"), "")
            .replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&")
}

/** Read-only access to lexicon.db. */
class Lexicon private constructor(private val db: SqlDb) {

    val lexicons: List<LexiconInfo> = db.query(
        "SELECT id, key, name, languages, license, source, info, entries FROM lexicons ORDER BY ord",
    ) { c ->
        LexiconInfo(
            c.getLong(0), c.getString(1), c.getString(2), c.getString(3).split(' ').filter { it.isNotBlank() },
            c.getString(4), c.getStringOrNull(5), c.getStringOrNull(6), c.getInt(7),
        )
    }
    private val byId = lexicons.associateBy { it.id }

    fun close() = db.close()

    /**
     * Entries whose headword or a listed form folds to the same key as one of [words]; then, if
     * nothing matched, entries whose key starts with it. Semitic words are also tried without their
     * prefixed particles (ו ה ב כ ל מ ש, ܘ ܕ ܒ ܠ). [languages] (codes) limits the lexicons, empty = all.
     */
    fun lookup(words: List<String>, languages: Set<String> = emptySet(), limit: Int = 60): List<LexEntry> {
        val lex = lexicons.filter { languages.isEmpty() || it.languages.any { l -> l in languages } }
        if (lex.isEmpty()) return emptyList()
        val lexIds = lex.joinToString(",") { it.id.toString() }
        val out = LinkedHashMap<Long, LexEntry>()
        fun exact(key: String) {
            if (key.isEmpty()) return
            query("SELECT e.id, e.lexicon_id, e.headword, e.gloss, e.body FROM forms f JOIN entries e ON e.id = f.entry_id " +
                "WHERE f.key = ? AND e.lexicon_id IN ($lexIds) LIMIT ?", arrayOf(key, limit.toString())).forEach { out.putIfAbsent(it.id, it) }
        }
        val keys = words.map { fold(it) }.filter { it.isNotEmpty() }.distinct()
        keys.forEach { exact(it) }
        if (out.isEmpty()) {
            keys.forEach { k -> withoutPrefixes(k).forEach { exact(it) } }
        }
        // Arabic: strip clitics, inflectional prefixes and suffixes, then try the bare root (e.g. يطمثهن -> طمث).
        if (out.isEmpty()) {
            for (k in keys.filter { isArabic(it) }) {
                for (c in arabicCandidates(k)) {
                    exact(c)
                    if (out.size >= 6) break
                }
            }
        }
        if (out.isEmpty()) {
            keys.filter { it.length >= 2 }.forEach { k ->
                query("SELECT e.id, e.lexicon_id, e.headword, e.gloss, e.body FROM forms f JOIN entries e ON e.id = f.entry_id " +
                    "WHERE f.key >= ? AND f.key < ? AND e.lexicon_id IN ($lexIds) LIMIT ?",
                    arrayOf(k, k + "￿", limit.toString())).forEach { out.putIfAbsent(it.id, it) }
            }
        }
        return out.values.sortedBy { e -> lexicons.indexOf(e.lexicon) }.take(limit)
    }

    /** Entries whose short gloss contains an English word or phrase. */
    fun searchEnglish(q: String, languages: Set<String> = emptySet(), limit: Int = 80): List<LexEntry> {
        val t = q.trim().lowercase()
        if (t.length < 2) return emptyList()
        val lex = lexicons.filter { languages.isEmpty() || it.languages.any { l -> l in languages } }
        if (lex.isEmpty()) return emptyList()
        val like = "%" + t.replace("%", "").replace("_", "") + "%"
        return query("SELECT id, lexicon_id, headword, gloss, body FROM entries WHERE lexicon_id IN (${lex.joinToString(",") { it.id.toString() }}) " +
            "AND lower(gloss) LIKE ? ORDER BY length(gloss) LIMIT ?", arrayOf(like, limit.toString()))
            .sortedBy { e -> lexicons.indexOf(e.lexicon) }
    }

    private fun query(sql: String, args: Array<String>): List<LexEntry> = db.query(sql, args) { c ->
        byId[c.getLong(1)]?.let { lex -> LexEntry(c.getLong(0), lex, c.getString(2), c.getStringOrNull(3), c.getString(4)) }
    }.filterNotNull()

    companion object {
        const val DB_NAME = "lexicon.db"

        fun open(file: File): Lexicon =
            Lexicon(Platform.openDb(file, readOnly = true))

        private val FINALS = mapOf('ך' to 'כ', 'ם' to 'מ', 'ן' to 'נ', 'ף' to 'פ', 'ץ' to 'צ', 'ς' to 'σ',
            'ٱ' to 'ا', 'ى' to 'ي', 'ی' to 'ي', 'ک' to 'ك')
        private val DROP = setOf('ـ', 'ۥ', 'ۦ')
        private const val SUBSCRIPTS = "₀₁₂₃₄₅₆₇₈₉"

        /** Same as fold() in pipeline/build_lexicon.py. */
        fun fold(s: String): String {
            val n = Normalizer.normalize(s, Normalizer.Form.NFD).lowercase()
            val sb = StringBuilder()
            var i = 0
            while (i < n.length) {
                var cp = n.codePointAt(i)
                i += Character.charCount(cp)
                val sub = SUBSCRIPTS.indexOf(cp.toChar())
                if (cp < 0x10000 && sub >= 0) cp = '0'.code + sub
                if (cp == 'ₓ'.code) cp = 'x'.code
                if (cp < 0x10000 && cp.toChar() in DROP) continue
                if (cp < 0x10000) FINALS[cp.toChar()]?.let { cp = it.code }
                if (Character.isLetter(cp) || Character.getType(cp) == Character.DECIMAL_DIGIT_NUMBER.toInt()) sb.appendCodePoint(cp)
            }
            return sb.toString()
        }

        private val HEB_PREFIX = setOf('ו', 'ה', 'ב', 'כ', 'ל', 'מ', 'ש', 'ܘ', 'ܕ', 'ܒ', 'ܠ', 'ܡ')

        private val AR_PREFIX = setOf('و', 'ف', 'ب', 'ل', 'ك')

        private fun isArabic(k: String) = k.isNotEmpty() && k.all { it in '\u0600'..'\u06FF' }

        private val AR_CLITIC = listOf("وال", "فال", "بال", "كال", "لل", "ال", "وب", "ول", "فب", "فل", "وس", "فس", "و", "ف", "ب", "ل", "ك", "س")
        private val AR_IMPERF = listOf("ي", "ت", "ن", "ا")
        private val AR_SUFFIX = listOf(
            "تموهن", "تموها", "تموه", "كموه", "تمو", "هما", "كما", "تما", "تين", "تان", "يات", "هن", "هم", "كم", "كن",
            "نا", "ني", "ها", "ات", "ون", "ين", "ان", "وا", "تم", "تن", "ية", "ه", "ك", "ي", "ة", "ت", "ن", "ا", "و",
        )
        private val AR_DERIV = listOf("است", "مست", "ان", "ات", "ت", "م", "ا")

        /**
         * Possible stems and roots of an Arabic word (folded, no vowels), best first: the word without clitics
         * (و ف ب ل ك س, the article), without imperfect prefixes and pronoun / inflection suffixes, and the
         * three-letter root left when long vowels and derivational prefixes (م ت ا است) are taken out.
         */
        fun arabicCandidates(key: String): List<String> {
            val stems = LinkedHashSet<String>()
            val bases = LinkedHashSet<String>().apply { add(key) }
            for (c in AR_CLITIC) if (key.length - c.length >= 2 && key.startsWith(c)) bases.add(key.substring(c.length))
            for (b in bases.toList()) for (p in AR_IMPERF) if (b.length - 1 >= 3 && b.startsWith(p)) bases.add(b.substring(1))
            for (b in bases) {
                stems.add(b)
                for (sfx in AR_SUFFIX) if (b.length - sfx.length >= 2 && b.endsWith(sfx)) {
                    val st = b.substring(0, b.length - sfx.length)
                    stems.add(st)
                    for (s2 in AR_SUFFIX) if (st.length - s2.length >= 2 && st.endsWith(s2)) stems.add(st.substring(0, st.length - s2.length))
                }
            }
            val roots = LinkedHashSet<String>()
            for (st in stems) {
                val forms = LinkedHashSet<String>().apply { add(st) }
                for (d in AR_DERIV) if (st.length - d.length >= 3 && st.startsWith(d)) forms.add(st.substring(d.length))
                for (f in forms) {
                    val core = f.first() + f.substring(1).filter { it !in "اوىي" }
                    if (core.length == 3) roots.add(core)
                    val noWeak = f.filter { it !in "اوىي" }
                    if (noWeak.length == 3) roots.add(noWeak)
                    if (f.length == 3) roots.add(f)
                    if (f.length == 4 && f[2] == f[3]) roots.add(f.substring(0, 3))   // doubled last radical
                }
            }
            val long = stems.filter { it != key && it.length >= 3 }.sortedByDescending { it.length }
            return (long + roots + stems.filter { it.length == 2 }).distinct().take(80)
        }

        /** Arabic: without و / ف, the article ال and the prepositions ب ل ك (e.g. وبالكتاب -> كتاب). */
        private fun arabicStems(key: String): List<String> {
            val out = ArrayList<String>()
            var k = key
            if (k.length > 2 && k[0] in "وف") { k = k.substring(1); out.add(k) }
            if (k.length > 2 && k[0] in "بلك" ) { k = k.substring(1); out.add(k) }
            if (k.length > 3 && k.startsWith("ال")) { k = k.substring(2); out.add(k) }
            else if (k.length > 2 && k.startsWith("ل") && out.isNotEmpty()) { k = k.substring(1); out.add(k) }
            return out
        }

        private fun withoutPrefixes(key: String): List<String> {
            if (key.isNotEmpty() && (key[0] in AR_PREFIX || key.startsWith("ال"))) return arabicStems(key)
            if (key.isEmpty() || key[0] !in HEB_PREFIX) return emptyList()
            val out = ArrayList<String>()
            var k = key
            while (k.length > 2 && k[0] in HEB_PREFIX && out.size < 3) {
                k = k.substring(1)
                out.add(k)
            }
            return out
        }
    }
}
