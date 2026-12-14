package app.religionreader.data

import androidx.compose.runtime.mutableStateMapOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** A passage or a whole book (chapter) to translate with the AI. */
data class TranslationJob(
    val workKey: String,
    val workTitle: String,
    val bookRef: String?,
    val bookLabel: String,
    val source: Version,
    val passages: List<Pair<String, String>>,          // ref -> text, in order
    val aids: List<Pair<String, Map<String, String>>>,  // existing translations to help
    val target: Target,
) {
    val key: String get() = jobKey(workKey, bookRef, target)
}

data class JobState(val done: Int, val total: Int, val error: String? = null, val running: Boolean = true)

fun jobKey(workKey: String, bookRef: String?, target: Target) = "$workKey|${bookRef ?: ""}|${target.code}"

/**
 * Sends passages to the AI in batches (about 2,500 characters each), saving each batch as it
 * arrives, so a long chapter shows progress and a failure keeps what was already translated.
 */
class Translator(
    private val store: TranslationStore,
    private val settings: AiSettings,
    private val scope: CoroutineScope,
) {
    val states = mutableStateMapOf<String, JobState>()
    private val jobs = HashMap<String, Job>()

    fun isRunning(key: String) = jobs[key]?.isActive == true

    fun start(job: TranslationJob) {
        if (isRunning(job.key) || job.passages.isEmpty()) return
        val total = job.passages.size
        states[job.key] = JobState(0, total)
        jobs[job.key] = scope.launch {
            var done = 0
            try {
                val client = AiClient(settings.apiKey, settings.model)
                for (batch in batches(job.passages)) {
                    val result = client.translate(
                        TranslateRequest(
                            source = "${job.workTitle}, ${job.bookLabel}",
                            language = job.source.languageName,
                            versionLabel = job.source.label,
                            passages = batch,
                            aids = job.aids,
                            target = job.target,
                            divineName = settings.divineName,
                        ),
                    )
                    val now = System.currentTimeMillis()
                    val items = batch.mapNotNull { (ref, _) ->
                        val text = result[ref] ?: return@mapNotNull null
                        SavedTranslation(job.workKey, job.bookRef, ref, job.target, text, job.source.key,
                            settings.model, now, job.workTitle, job.bookLabel)
                    }
                    if (items.isEmpty()) throw AiException("The answer didn't match the passages, so nothing was saved. Try again.")
                    store.save(items)
                    done += batch.size
                    states[job.key] = JobState(done, total)
                }
                states[job.key] = JobState(total, total, running = false)
            } catch (e: CancellationException) {
                states[job.key] = JobState(done, total, error = "Stopped.", running = false)
                throw e
            } catch (e: Exception) {
                states[job.key] = JobState(done, total, error = e.message ?: e.toString(), running = false)
            }
        }
    }

    fun cancel(key: String) {
        jobs[key]?.cancel()
    }

    fun dismiss(key: String) {
        if (!isRunning(key)) states.remove(key)
    }

    private fun batches(ps: List<Pair<String, String>>): List<List<Pair<String, String>>> {
        val out = ArrayList<List<Pair<String, String>>>()
        var cur = ArrayList<Pair<String, String>>()
        var size = 0
        for (p in ps) {
            if (cur.isNotEmpty() && (size + p.second.length > BATCH_CHARS || cur.size >= BATCH_PASSAGES)) {
                out.add(cur)
                cur = ArrayList()
                size = 0
            }
            cur.add(p)
            size += p.second.length
        }
        if (cur.isNotEmpty()) out.add(cur)
        return out
    }

    private companion object {
        const val BATCH_CHARS = 2500
        const val BATCH_PASSAGES = 40
    }
}
