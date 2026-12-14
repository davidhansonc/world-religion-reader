package app.religionreader.data

/** One reading row: a ref and the passage each shown version has for it. */
data class AlignedRow(val ref: String, val cells: Map<Long, Passage>)

/**
 * Line up several versions of a book by passage ref. Rows follow the first version's
 * order; a passage another version has but the first lacks is put after the row of
 * that version's previous passage. Repeated refs within one version stay separate rows.
 */
fun align(order: List<Long>, byVersion: Map<Long, List<Passage>>): List<AlignedRow> {
    val rows = ArrayList<Pair<String, MutableMap<Long, Passage>>>()
    val index = HashMap<String, Int>()   // "ref#occurrence" -> row
    fun rebuild() {
        index.clear()
        val seen = HashMap<String, Int>()
        rows.forEachIndexed { i, (ref, _) ->
            val n = seen.merge(ref, 1, Int::plus)!!
            index["$ref#$n"] = i
        }
    }
    for (vid in order) {
        val ps = byVersion[vid] ?: continue
        var last = -1
        val seen = HashMap<String, Int>()
        for (p in ps) {
            val n = seen.merge(p.ref, 1, Int::plus)!!
            val at = index["${p.ref}#$n"]
            if (at != null && vid !in rows[at].second) {
                rows[at].second[vid] = p
                last = at
            } else {
                val pos = (last + 1).coerceAtMost(rows.size)
                rows.add(pos, p.ref to mutableMapOf(vid to p))
                rebuild()
                last = pos
            }
        }
    }
    return rows.map { (ref, cells) -> AlignedRow(ref, cells) }
}

/** Short tag shown before a parallel version's text. */
fun versionTag(v: Version): String = when {
    v.key == "wlc" -> "MT"
    v.key == "lxx" -> "LXX"
    v.key == "vulgate" -> "Vg"
    v.key == "peshitta" -> "Syr"
    v.key == "onkelos" -> "Tg Onq"
    v.key == "jonathan" -> "Tg Jon"
    v.key == "jerusalem" -> "Tg Yer"
    v.key == "neofiti" -> "Tg Neof"
    v.key == "targum" -> "Tg"
    v.key == "jps1917" -> "JPS"
    v.key == "brenton" -> "Brenton"
    v.key == "douay" -> "D-R"
    v.key == "onkelos-en" -> "Etheridge"
    v.key.endsWith("-en") -> "Eng"
    v.key.startsWith("dss.") -> v.label.substringAfter(" · ").substringBefore(" (Dead Sea").ifBlank { v.key.removePrefix("dss.") }
    v.isEnglish -> "Eng"
    else -> v.languageName
}
