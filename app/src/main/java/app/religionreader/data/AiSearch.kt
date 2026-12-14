package app.religionreader.data

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** One passage the AI search found. */
data class SearchResult(
    val workKey: String,
    val bookRef: String?,
    val ref: String?,
    val version: String?,
    val label: String,
    val why: String,
    val quote: String,
)

/**
 * AI search: the model searches the library with the chat's tools (full-text search of the English, go_to for
 * references it knows, read_passages to check) and reports the passages that answer the question, each with
 * why it fits. "Words" mode is the plain full-text search, without the AI.
 */
class AiSearch(
    private val scope: CoroutineScope,
    private val settings: AiSettings,
    private val tools: ChatTools,
    private val library: () -> Library?,
) {
    var query by mutableStateOf("")
    var busy by mutableStateOf<String?>(null)
        private set
    var results by mutableStateOf<List<SearchResult>>(emptyList())
        private set
    var summary by mutableStateOf("")
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var steps by mutableStateOf<List<String>>(emptyList())
        private set
    var wordHits by mutableStateOf<List<TextHit>?>(null)
        private set
    private var job: Job? = null

    fun stop() {
        job?.cancel()
        job = null
        busy = null
    }

    fun searchWords(q: String) {
        stop()
        query = q
        error = null
        job = scope.launch {
            busy = "Searching…"
            try {
                val lib = library() ?: throw IllegalStateException("The library is not open.")
                wordHits = withContext(Dispatchers.IO) { lib.searchText(wordQuery(q), null, 200) }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                error = "Search failed: ${e.message}"
            } finally {
                busy = null
            }
        }
    }

    fun searchAi(q: String) {
        stop()
        query = q
        error = null
        results = emptyList()
        summary = ""
        steps = emptyList()
        job = scope.launch {
            busy = "Thinking…"
            try {
                if (!settings.hasKey) throw AiException("AI search needs your Anthropic API key. Add it in Settings.")
                val client = AiClient(settings.apiKey, settings.model)
                val defs = tools.definitions().put(REPORT_TOOL)
                val msgs = JSONArray().put(JSONObject().put("role", "user").put("content", "Find: $q"))
                val system = tools.system(null, settings.divineName) + "\n\n" + SEARCH_SYSTEM
                var reported = false
                for (round in 0 until 14) {
                    val resp = client.chat(system, msgs, defs)
                    val content = resp.optJSONArray("content") ?: JSONArray()
                    msgs.put(JSONObject().put("role", "assistant").put("content", content))
                    val uses = (0 until content.length()).map { content.getJSONObject(it) }.filter { it.optString("type") == "tool_use" }
                    val text = (0 until content.length()).map { content.getJSONObject(it) }
                        .filter { it.optString("type") == "text" }.joinToString("\n") { it.optString("text") }.trim()
                    if (uses.isEmpty()) {
                        if (!reported && text.isNotBlank()) summary = text
                        break
                    }
                    val out = JSONArray()
                    for (u in uses) {
                        val input = u.optJSONObject("input") ?: JSONObject()
                        val name = u.optString("name")
                        val res = if (name == "report_results") {
                            reported = true
                            withContext(Dispatchers.IO) { report(input) }
                            "Shown to the reader."
                        } else {
                            val (step, r) = withContext(Dispatchers.IO) {
                                runCatching { tools.run(name, input) }.getOrElse { "Error in $name" to "Error: ${it.message}" }
                            }
                            steps = steps + step
                            busy = step
                            r
                        }
                        out.put(JSONObject().put("type", "tool_result").put("tool_use_id", u.optString("id")).put("content", res))
                    }
                    if (reported) break
                    msgs.put(JSONObject().put("role", "user").put("content", out))
                }
                if (!reported && results.isEmpty() && summary.isBlank()) error = "The search found nothing. Try other words."
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.message ?: e.toString()
            } finally {
                busy = null
            }
        }
    }

    /** report_results: keep only passages that exist in the library. */
    private fun report(x: JSONObject) {
        summary = x.optString("summary").trim()
        val lib = library()
        val arr = x.optJSONArray("results") ?: JSONArray()
        val out = ArrayList<SearchResult>()
        for (i in 0 until arr.length()) {
            val r = arr.optJSONObject(i) ?: continue
            val wk = r.optString("work_key").trim()
            val br = r.optString("book_ref").trim().ifBlank { null }
            if (wk.isEmpty()) continue
            if (lib != null && lib.findBook(wk, br) == null && lib.workByKey(wk) == null) continue
            out.add(SearchResult(wk, br, r.optString("ref").trim().ifBlank { null }, r.optString("version").trim().ifBlank { null },
                r.optString("label").ifBlank { wk }, r.optString("why"), r.optString("quote")))
        }
        results = out
    }

    companion object {
        /** Plain words -> an FTS query: each word as a prefix; FTS syntax (quotes, OR, *) is left as typed. */
        fun wordQuery(q: String): String {
            if (Regex("[\"*]|\\bOR\\b|\\bNEAR\\b").containsMatchIn(q)) return q
            return q.split(Regex("[^\\p{L}\\p{N}']+")).filter { it.isNotBlank() }.joinToString(" ") { "$it*" }
        }

        private val SEARCH_SYSTEM = """
            You are now the app's AI search. The reader describes what they are looking for: a topic, a teaching, a story,
            a half-remembered saying, a name, a comparison across religions. Search the library thoroughly: use search_text
            several times with synonyms, prefixes* and OR (the English translations are archaic in places: try thee/thou
            wording, older spellings and the translators' terms, e.g. 'Allah', 'Brahman', 'Dhamma', 'Tao'), use go_to for
            references you already know, and read_passages to check that a passage really says what you think. Search every
            relevant tradition unless the reader names one. Then call report_results once with the best passages (up to 25,
            most relevant first), each with the exact work_key, book_ref, ref and version key from the tools, a short label
            (title and reference), a short quote from the passage, and one sentence on why it fits. Do not report a passage
            you have not seen in a tool result.
        """.trimIndent().replace("\n", " ")

        private val REPORT_TOOL: JSONObject = JSONObject()
            .put("name", "report_results")
            .put("description", "Show the reader the passages found, most relevant first. Call once, at the end.")
            .put("input_schema", JSONObject().put("type", "object")
                .put("properties", JSONObject()
                    .put("summary", JSONObject().put("type", "string").put("description", "Two or three sentences answering the question overall"))
                    .put("results", JSONObject().put("type", "array").put("items", JSONObject().put("type", "object")
                        .put("properties", JSONObject()
                            .put("work_key", JSONObject().put("type", "string"))
                            .put("book_ref", JSONObject().put("type", "string").put("description", "Empty for a work with a single book"))
                            .put("ref", JSONObject().put("type", "string"))
                            .put("version", JSONObject().put("type", "string").put("description", "The version key the quote is from"))
                            .put("label", JSONObject().put("type", "string").put("description", "e.g. 'Qur'an 2:256'"))
                            .put("quote", JSONObject().put("type", "string").put("description", "A short quote, at most 40 words"))
                            .put("why", JSONObject().put("type", "string").put("description", "One sentence: why it fits")))
                        .put("required", JSONArray(listOf("work_key", "ref", "label", "why"))))))
                .put("required", JSONArray(listOf("results"))))
    }
}
