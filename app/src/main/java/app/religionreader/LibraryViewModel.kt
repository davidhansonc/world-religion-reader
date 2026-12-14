package app.religionreader

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.religionreader.data.AiSettings
import app.religionreader.data.ChatSeed
import app.religionreader.data.ChatStore
import app.religionreader.data.ChatTools
import app.religionreader.data.Lexicon
import app.religionreader.data.ReadingSpot
import app.religionreader.data.KeysBackup
import app.religionreader.data.Library
import app.religionreader.data.LibraryInstaller
import app.religionreader.data.LibraryManifest
import app.religionreader.data.ReadingPrefs
import app.religionreader.data.TranslationStore
import app.religionreader.data.Translator
import app.religionreader.platform.Platform
import java.net.URI
import java.net.URLDecoder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface LibraryState {
    data object Loading : LibraryState
    /** No database yet: the setup screen offers the download. */
    data class Missing(val manifest: LibraryManifest?, val error: String?) : LibraryState
    data class Ready(val library: Library, val generation: Int) : LibraryState
}

/** What the Reference screen opens with: a word or selection, and where it came from. */
data class ReferenceRequest(
    val query: String,
    val context: String = "",
    val source: String = "",
    val language: String = "",    // language name, e.g. "Hebrew"
)

/** A passage to open: from another app (religionreader://open?...) or from a link in the AI chat ([inApp]). */
data class DeepLink(
    val workKey: String,
    val bookRef: String?,
    val ref: String?,
    val version: String? = null,   // a version key to show (added beside the main text if needed)
    val inApp: Boolean = false,    // opened from inside the app: Back returns there
)

sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data object UpToDate : UpdateState
    data class Available(val manifest: LibraryManifest) : UpdateState
    data class AppTooOld(val manifest: LibraryManifest) : UpdateState
    data class Downloading(val progress: Float) : UpdateState
    data class Failed(val message: String) : UpdateState
}

/** Owns the open Library and the install/update flow; survives rotation. */
class LibraryViewModel : ViewModel() {

    val prefs = ReadingPrefs()
    val installer = LibraryInstaller()
    val ai = AiSettings()
    val keysBackup = KeysBackup(ai, prefs)
    val translations = TranslationStore()
    val bookmarks = app.religionreader.data.BookmarkStore()
    /** Runs AI translations; lives here so a chapter keeps translating when you leave the reader. */
    val translator = Translator(translations, ai, viewModelScope)

    var state: LibraryState by mutableStateOf(LibraryState.Loading)
        private set

    // ---- lexicons (lexicon.db, a separate download) ----
    val lexiconInstaller = LibraryInstaller(Lexicon.DB_NAME)
    var lexicon: Lexicon? by mutableStateOf(null)
        private set
    var lexiconUpdate: UpdateState by mutableStateOf(UpdateState.Idle)
        private set
    private var lexiconJob: Job? = null

    // ---- AI chat ----
    private val chatTools = ChatTools(
        library = { (state as? LibraryState.Ready)?.library },
        lexicon = { lexicon },
    )
    val chats = ChatStore(viewModelScope, ai, chatTools)
    /** AI search and word search (the Search tab). */
    val search = app.religionreader.data.AiSearch(viewModelScope, ai, chatTools) { (state as? LibraryState.Ready)?.library }
    /** Where the reader is, for the chat (set by the reader screen). */
    var readingSpot: ReadingSpot? = null
    /** Which of the study tabs (chat, search, reference) the top-bar button opens. */
    var studyTab: String = "chat"
    /** The word or selection the Reference screen opens with. */
    var pendingReference: ReferenceRequest? by mutableStateOf(null)

    fun startChat(seed: ChatSeed) = chats.startSeeded(seed)
    var update: UpdateState by mutableStateOf(UpdateState.Idle)
        private set

    /** A link from another app waiting to be opened (religionreader://open?w=<work key>&b=<book ref>&r=<passage ref>):
     *  the reader opens that book at that passage once the library is ready. */
    var pendingLink: DeepLink? by mutableStateOf(null)

    /** A reference from another app (religionreader://goto?q=...), shown in the Go to box. */
    var pendingGoTo: String? by mutableStateOf(null)

    private var generation = 0
    private var job: Job? = null

    init {
        viewModelScope.launch { load() }
        viewModelScope.launch { openLexicon() }
    }

    private suspend fun openLexicon() {
        lexiconInstaller.cleanUp()
        if (!lexiconInstaller.isInstalled()) return
        lexicon = runCatching { withContext(Dispatchers.IO) { Lexicon.open(lexiconInstaller.dbFile) } }.getOrNull()
    }

    private val lexiconManifestUrl: String
        get() = Platform.manifestUrl.substringBeforeLast('/') + "/lexicon-manifest.json"

    fun checkLexicon() {
        if (lexiconJob?.isActive == true) return
        lexiconUpdate = UpdateState.Checking
        lexiconJob = viewModelScope.launch {
            lexiconUpdate = try {
                val m = lexiconInstaller.fetchManifest(lexiconManifestUrl)
                when {
                    m.schemaVersion > LEXICON_SCHEMA -> UpdateState.AppTooOld(m)
                    lexiconInstaller.isInstalled() && m.version <= prefs.lexiconVersion -> UpdateState.UpToDate
                    else -> UpdateState.Available(m)
                }
            } catch (e: Exception) {
                UpdateState.Failed(e.message ?: e.toString())
            }
        }
    }

    fun downloadLexicon(manifest: LibraryManifest) {
        if (lexiconJob?.isActive == true) return
        lexiconUpdate = UpdateState.Downloading(0f)
        lexiconJob = viewModelScope.launch {
            try {
                lexiconInstaller.download(manifest) { p -> lexiconUpdate = UpdateState.Downloading(p) }
                withContext(NonCancellable) {
                    lexicon?.close()
                    lexicon = null
                    withContext(Dispatchers.IO) { lexiconInstaller.commit() }
                    prefs.lexiconVersion = manifest.version
                    openLexicon()
                    lexiconUpdate = UpdateState.UpToDate
                }
            } catch (e: CancellationException) {
                lexiconInstaller.cleanUp()
                lexiconUpdate = UpdateState.Idle
                throw e
            } catch (e: Exception) {
                lexiconInstaller.cleanUp()
                lexiconUpdate = UpdateState.Failed(e.message ?: e.toString())
                if (lexicon == null) openLexicon()
            }
        }
    }

    fun cancelLexiconDownload() {
        lexiconJob?.cancel()
    }

    private suspend fun load() {
        try {
            installer.cleanUp()
            if (!installer.isInstalled() && installer.hasBundledDb()) installer.installBundled()
            if (installer.isInstalled()) {
                openLibrary()
            } else {
                state = LibraryState.Missing(null, null)
                checkForUpdate()
            }
        } catch (e: Exception) {
            state = LibraryState.Missing(null, e.message ?: e.toString())
        }
    }

    private suspend fun openLibrary() {
        val lib = withContext(Dispatchers.IO) { Library.open(installer.dbFile) }
        state = LibraryState.Ready(lib, ++generation)
    }

    fun checkForUpdate() {
        val url = Platform.manifestUrl
        if (url.isBlank() || "YOUR_GITHUB_USER" in url) {
            update = UpdateState.Failed("No download address is set (libraryManifestUrl in gradle.properties).")
            return
        }
        if (job?.isActive == true) return
        update = UpdateState.Checking
        job = viewModelScope.launch {
            update = try {
                val m = installer.fetchManifest(url)
                when {
                    m.schemaVersion > Platform.supportedSchema -> UpdateState.AppTooOld(m)
                    installer.isInstalled() && m.version <= prefs.installedVersion -> UpdateState.UpToDate
                    else -> UpdateState.Available(m)
                }
            } catch (e: Exception) {
                UpdateState.Failed(e.message ?: e.toString())
            }
        }
    }

    fun download(manifest: LibraryManifest) {
        if (job?.isActive == true) return
        update = UpdateState.Downloading(0f)
        job = viewModelScope.launch {
            try {
                installer.download(manifest) { p ->
                    // Called from IO thread; Compose snapshot state is thread-safe to write.
                    update = UpdateState.Downloading(p)
                }
                // Past this point the swap must finish even if the user cancels.
                withContext(NonCancellable) {
                    (state as? LibraryState.Ready)?.library?.close()
                    state = LibraryState.Loading
                    withContext(Dispatchers.IO) { installer.commit() }
                    prefs.installedVersion = manifest.version
                    openLibrary()
                    update = UpdateState.UpToDate
                }
            } catch (e: CancellationException) {
                installer.cleanUp()
                update = UpdateState.Idle
                throw e
            } catch (e: Exception) {
                installer.cleanUp()
                update = UpdateState.Failed(e.message ?: e.toString())
                if (state is LibraryState.Loading || state is LibraryState.Missing) {
                    if (installer.isInstalled()) openLibrary()
                    else state = LibraryState.Missing(manifest, null)
                }
            }
        }
    }

    fun cancelDownload() {
        job?.cancel()
    }

    /**
     * A link from another app: religionreader://open?w=bible.MAL&b=3&r=23 opens Malachi 3 at verse 23 (see AppNav);
     * religionreader://goto?q=... shows the Go to box with that reference.
     */
    fun openLink(link: String) {
        val u = runCatching { URI(link) }.getOrNull() ?: return
        if (u.scheme != "religionreader") return
        val q = (u.rawQuery ?: "").split('&').mapNotNull { kv ->
            val i = kv.indexOf('=')
            if (i <= 0) null else kv.substring(0, i) to URLDecoder.decode(kv.substring(i + 1), "UTF-8")
        }.toMap().filterValues { it.isNotBlank() }
        when (u.host) {
            "goto" -> q["q"]?.let { pendingGoTo = it }
            "open" -> q["w"]?.let { w -> pendingLink = DeepLink(w, q["b"], q["r"]) }
        }
    }

    override fun onCleared() {
        (state as? LibraryState.Ready)?.library?.close()
        lexicon?.close()
    }

    companion object {
        const val LEXICON_SCHEMA = 1
    }
}
