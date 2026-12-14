package app.religionreader.data

import app.religionreader.platform.DocFile
import app.religionreader.platform.Platform
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.time.Instant

/**
 * A file on the device (Documents, Downloads, ...) holding the Anthropic API key, model, Koine
 * divine name and GitHub token, as in the Greek and Spanish readers. The app's own storage is
 * erased on uninstall; this file is not. Save it once: the app keeps write access and rewrites it
 * whenever the keys change. After a reinstall, Restore reads it back.
 *
 * Restore also takes the backup file of David's other reader apps (any file with a "settings"
 * object), but only their API key and model: their GitHub token is for a different repository.
 * Their files are never written to. The file is plain JSON: the key and token are in clear text.
 */
class KeysBackup(private val ai: AiSettings, private val reading: ReadingPrefs) {

    private val prefs = Platform.prefs(AiSettings.PREFS)
    private val io = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** The file being kept up to date, if any. */
    val file: DocFile? get() = prefs.getString(URI, null)?.let { runCatching { Platform.docFile(it) }.getOrNull() }

    fun fileName(f: DocFile? = file): String? = f?.name

    fun json(): String = JSONObject()
        .put("app", APP)
        .put("saved", Instant.now().toString())
        .put(
            "settings",
            JSONObject()
                .put("apiKey", ai.apiKey)
                .put("model", ai.model)
                .put("divineName", ai.divineName)
                .put("ghToken", reading.githubToken),
        )
        .toString(1)

    /** Write the keys to a file just chosen with the system's save dialog, and keep it. */
    suspend fun saveTo(f: DocFile): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            f.writeText(json())
            keep(f)
            f.name
        }
    }

    /** Rewrite the kept file, if there is one (call after the keys change). Runs in the background. */
    fun updateLater() {
        val f = file ?: return
        io.launch { runCatching { f.writeText(json()) } }
    }

    /** Read a backup file (this app's or another reader app's) and apply what it holds. */
    suspend fun restoreFrom(f: DocFile): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val text = f.readText()
            val o = try { JSONObject(text) } catch (e: Exception) { null }
            val s = o?.optJSONObject("settings") ?: error("That isn't a backup file from this app or another reader app.")
            val own = o.optString("app") == APP
            val got = mutableListOf<String>()
            s.optString("apiKey").trim().takeIf { it.isNotEmpty() }?.let { ai.apiKey = it; got += "API key" }
            s.optString("model").trim().takeIf { m -> AiSettings.MODELS.any { it.first == m } }?.let { ai.model = it }
            if (own) {
                s.optString("divineName").trim().takeIf { it.isNotEmpty() }?.let { ai.divineName = it }
                s.optString("ghToken").trim().takeIf { it.isNotEmpty() }?.let { reading.githubToken = it; got += "GitHub token" }
                keep(f)   // our own file: keep it up to date from now on
            }
            val name = f.name
            when {
                got.isEmpty() -> "$name has no API key or token in it."
                own -> "Restored the ${got.joinToString(" and ")} from $name."
                else -> "Restored the API key from $name (another app's file). " +
                    "Use \"Save backup file\" to make this app's own file."
            }
        }
    }

    /** Stop updating the file (the file itself is left alone). */
    fun forget() {
        file?.release()
        prefs.remove(URI)
    }

    private fun keep(f: DocFile) {
        f.keep()
        prefs.putString(URI, f.stored)
    }

    companion object {
        const val APP = "world-religion-reader"
        const val SUGGESTED_NAME = "world-religion-reader-keys.json"
        private const val URI = "backup_uri"
    }
}
