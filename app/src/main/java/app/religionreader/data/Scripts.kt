package app.religionreader.data

import java.text.Normalizer

/**
 * Versions generated in the app from a romanized text, so the original scripts show without storing the text
 * twice: Pali in Brahmi, Sinhala and Devanagari, and the Avestan in Avestan script (from Geldner's text in
 * avesta.org's romanization). AI translation always works from the romanized source.
 */
object Scripts {
    /** A generated version: [key] made from the version [sourceKey] of the same work. */
    data class Generated(val key: String, val label: String, val language: String, val rtl: Boolean, val convert: (String) -> String)

    /** Generated versions for a source version, by its language. */
    fun forSource(v: Version): List<Generated> = when (v.language) {
        "pi" -> listOf(
            Generated("pi.brah", "Pali · Brahmi script (generated)", "pi", false) { indic(it, BRAHMI) },
            Generated("pi.sinh", "Pali · Sinhala script (generated)", "pi", false) { indic(it, SINHALA) },
            Generated("pi.deva", "Pali · Devanagari (generated)", "pi", false) { indic(it, DEVANAGARI) },
        )
        "ae" -> if (v.key == "av") listOf(Generated("avs", "Avestan · Avestan script (generated)", "ae", true, ::avestan)) else emptyList()
        else -> emptyList()
    }

    /** Keys of generated versions (never used as the source of an AI translation). */
    val GENERATED_KEYS = setOf("cun", "pi.brah", "pi.sinh", "pi.deva", "avs")

    // ---------------------------------------------------------------- Pali (IAST / SuttaCentral roman)

    private class Indic(val cons: Map<String, String>, val vowels: Map<String, String>, val signs: Map<String, String>,
                        val virama: String, val anusvara: String, val danda: String = "।", val ddanda: String = "॥")

    private val BRAHMI = Indic(
        mapOf("k" to "𑀓", "kh" to "𑀔", "g" to "𑀕", "gh" to "𑀖", "ṅ" to "𑀗", "c" to "𑀘", "ch" to "𑀙", "j" to "𑀚", "jh" to "𑀛", "ñ" to "𑀜", "ṭ" to "𑀝", "ṭh" to "𑀞", "ḍ" to "𑀟", "ḍh" to "𑀠", "ṇ" to "𑀡", "t" to "𑀢", "th" to "𑀣", "d" to "𑀤", "dh" to "𑀥", "n" to "𑀦", "p" to "𑀧", "ph" to "𑀨", "b" to "𑀩", "bh" to "𑀪", "m" to "𑀫", "y" to "𑀬", "r" to "𑀭", "l" to "𑀮", "v" to "𑀯", "s" to "𑀲", "h" to "𑀳", "ḷ" to "𑀴"),
        mapOf("a" to "𑀅", "ā" to "𑀆", "i" to "𑀇", "ī" to "𑀈", "u" to "𑀉", "ū" to "𑀊", "e" to "𑀏", "o" to "𑀑"),
        mapOf("a" to "", "ā" to "𑀸", "i" to "𑀺", "ī" to "𑀻", "u" to "𑀼", "ū" to "𑀽", "e" to "𑁂", "o" to "𑁄"),
        "𑁆", "𑀁", "𑁇", "𑁈",
    )
    private val SINHALA = Indic(
        mapOf("k" to "ක", "kh" to "ඛ", "g" to "ග", "gh" to "ඝ", "ṅ" to "ඞ", "c" to "ච", "ch" to "ඡ", "j" to "ජ", "jh" to "ඣ", "ñ" to "ඤ", "ṭ" to "ට", "ṭh" to "ඨ", "ḍ" to "ඩ", "ḍh" to "ඪ", "ṇ" to "ණ", "t" to "ත", "th" to "ථ", "d" to "ද", "dh" to "ධ", "n" to "න", "p" to "ප", "ph" to "ඵ", "b" to "බ", "bh" to "භ", "m" to "ම", "y" to "ය", "r" to "ර", "l" to "ල", "v" to "ව", "s" to "ස", "h" to "හ", "ḷ" to "ළ"),
        mapOf("a" to "අ", "ā" to "ආ", "i" to "ඉ", "ī" to "ඊ", "u" to "උ", "ū" to "ඌ", "e" to "එ", "o" to "ඔ"),
        mapOf("a" to "", "ā" to "ා", "i" to "ි", "ī" to "ී", "u" to "ු", "ū" to "ූ", "e" to "ෙ", "o" to "ො"),
        "්", "ං", ".", "..",
    )
    private val DEVANAGARI = Indic(
        mapOf("k" to "क", "kh" to "ख", "g" to "ग", "gh" to "घ", "ṅ" to "ङ", "c" to "च", "ch" to "छ", "j" to "ज", "jh" to "झ", "ñ" to "ञ", "ṭ" to "ट", "ṭh" to "ठ", "ḍ" to "ड", "ḍh" to "ढ", "ṇ" to "ण", "t" to "त", "th" to "थ", "d" to "द", "dh" to "ध", "n" to "न", "p" to "प", "ph" to "फ", "b" to "ब", "bh" to "भ", "m" to "म", "y" to "य", "r" to "र", "l" to "ल", "v" to "व", "s" to "स", "h" to "ह", "ḷ" to "ळ"),
        mapOf("a" to "अ", "ā" to "आ", "i" to "इ", "ī" to "ई", "u" to "उ", "ū" to "ऊ", "e" to "ए", "o" to "ओ"),
        mapOf("a" to "", "ā" to "ा", "i" to "ि", "ī" to "ी", "u" to "ु", "ū" to "ू", "e" to "े", "o" to "ो"),
        "्", "ं",
    )
    private val ASPIRABLE = setOf("k", "g", "c", "j", "ṭ", "ḍ", "t", "d", "p", "b")

    private fun indic(text: String, s: Indic): String {
        val t = Normalizer.normalize(text.lowercase(), Normalizer.Form.NFC).replace('ṃ', 'ṁ').replace("ŋ", "ṁ")
        val out = StringBuilder()
        var i = 0
        var pendingCons = false   // a consonant was written and still needs its vowel (or a virama)
        fun closeCons() { if (pendingCons) { out.append(s.virama); pendingCons = false } }
        while (i < t.length) {
            val ch = t[i].toString()
            var cons: String? = null
            if (ch in ASPIRABLE && i + 1 < t.length && t[i + 1] == 'h') cons = ch + "h"
            else if (s.cons.containsKey(ch)) cons = ch
            if (cons != null) {
                closeCons()
                out.append(s.cons[cons])
                pendingCons = true
                i += cons.length
                continue
            }
            if (s.vowels.containsKey(ch)) {
                if (pendingCons) { out.append(s.signs[ch]); pendingCons = false } else out.append(s.vowels[ch])
                i++
                continue
            }
            closeCons()
            when (ch) {
                "ṁ" -> out.append(s.anusvara)
                "." -> out.append(" " + s.danda)
                "’", "‘", "'", "“", "”", "\"", "—", "–", "-" -> out.append(if (ch == "—" || ch == "–") " " else "")
                else -> out.append(ch)
            }
            i++
        }
        closeCons()
        return out.toString()
    }

    // ---------------------------------------------------------------- Avestan (avesta.org romanization)

    private val AV_DIGRAPH = linkedMapOf(
        "ngh" to "𐬢𐬵", "xv" to "𐬓", "sh" to "𐬱", "zh" to "𐬲", "th" to "𐬚", "dh" to "𐬜", "gh" to "𐬖",
        "kh" to "𐬑", "ng" to "𐬢",
    )
    private val AV = mapOf(
        'a' to "𐬀", 'â' to "𐬁", 'å' to "𐬂", 'à' to "𐬃", 'ã' to "𐬄", 'ê' to "𐬉", 'o' to "𐬊", 'ô' to "𐬋",
        'i' to "𐬌", 'î' to "𐬍", 'u' to "𐬎", 'û' to "𐬏", 'k' to "𐬐", 'x' to "𐬑", 'g' to "𐬔", 'c' to "𐬗",
        'j' to "𐬘", 'd' to "𐬛", 'p' to "𐬞", 'f' to "𐬟", 'b' to "𐬠", 'w' to "𐬡", 'n' to "𐬥", 'ñ' to "𐬧",
        'm' to "𐬨", 'r' to "𐬭", 'l' to "𐬮", 's' to "𐬯", 'z' to "𐬰", 'h' to "𐬵", 'ý' to "𐬫",
    )

    fun avestan(text: String): String {
        val words = Normalizer.normalize(text, Normalizer.Form.NFC).replace('-', ' ').split(' ')
        return words.joinToString(" ") { w -> avWord(w) }
    }

    private fun avWord(w: String): String {
        val out = StringBuilder()
        var i = 0
        fun isLetter(k: Int) = k in w.indices && (w[k].isLetter())
        while (i < w.length) {
            val c = w[i]
            val initial = !isLetter(i - 1)
            val final = !isLetter(i + 1)
            val di = AV_DIGRAPH.entries.firstOrNull { w.startsWith(it.key, i) }
            when {
                di != null -> { out.append(di.value); i += di.key.length; continue }
                c == 'e' -> out.append(if (final) "𐬈" else "𐬆")
                c == 't' -> out.append(if (final) "𐬝" else "𐬙")
                c == 'v' -> out.append(if (initial) "𐬬" else "𐬎𐬎")
                c == 'y' -> out.append(if (initial) "𐬫" else "𐬌𐬌")
                c == '.' -> out.append(" 𐬼")
                c == ',' -> out.append(" 𐬻")
                c == '!' || c == ';' -> out.append(" 𐬼")
                else -> out.append(AV[c] ?: c.toString())
            }
            i++
        }
        return out.toString()
    }
}
