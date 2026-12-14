package app.religionreader.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.fromHtml
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import app.religionreader.LibraryViewModel
import app.religionreader.ReferenceRequest
import app.religionreader.UpdateState
import app.religionreader.data.AiAction
import app.religionreader.data.AiClient
import app.religionreader.data.ChatSeed
import app.religionreader.data.ChatTools
import app.religionreader.data.LANGUAGES
import app.religionreader.data.LexEntry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Language filters: label -> codes. */
private val LANG_FILTERS = listOf(
    "Arabic" to setOf("ar"), "Sanskrit" to setOf("sa"), "Pali" to setOf("pi"), "Chinese" to setOf("lzh", "zh"),
    "Greek" to setOf("grc"),
)

private fun filterFor(languageName: String): String? {
    val code = LANGUAGES.entries.firstOrNull { it.value.equals(languageName, true) }?.key ?: return null
    return LANG_FILTERS.firstOrNull { code in it.second }?.first
}

/**
 * Lexicon: dictionary lookup only, in the open lexicons, by the word, its dictionary form or an English gloss.
 * The AI lives in Chat; each entry has "Ask in chat".
 */
@Composable
fun ReferenceScreen(vm: LibraryViewModel, onBack: () -> Unit, onOpenSettings: () -> Unit, onOpenChat: () -> Unit, onOpenSearch: () -> Unit = {}) {
    vm.studyTab = "reference"
    val req = remember { vm.pendingReference.also { vm.pendingReference = null } ?: ReferenceRequest("") }
    var query by rememberSaveable { mutableStateOf(req.query) }
    var submitted by rememberSaveable { mutableStateOf(req.query) }
    var filter by rememberSaveable { mutableStateOf(filterFor(req.language)) }
    var results by remember { mutableStateOf<List<LexEntry>?>(null) }
    var english by remember { mutableStateOf<List<LexEntry>>(emptyList()) }
    var aiLemmas by remember { mutableStateOf<List<String>?>(null) }
    var aiBusy by remember { mutableStateOf(false) }
    val lexicon = vm.lexicon
    val langs = LANG_FILTERS.firstOrNull { it.first == filter }?.second.orEmpty()
    val languageName = filter ?: req.language.ifBlank { "the original language" }

    fun words(q: String): List<String> {
        val base = (listOf(q) + q.split(Regex("[\\s,;:.·־׃،؛।॥，。、；：！？「」『』]+"))).map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        // Chinese is written without spaces: also try the words of 2-4 characters and each character
        val han = q.filter { Character.UnicodeScript.of(it.code) == Character.UnicodeScript.HAN }
        if (han.isEmpty()) return base.take(9)
        val cjk = ArrayList<String>()
        val h = han.take(16)
        for (n in 4 downTo 1) for (i in 0..h.length - n) cjk.add(h.substring(i, i + n))
        return (base.take(3) + cjk).distinct().take(60)
    }

    fun askInChat(entries: List<LexEntry>) {
        val word = submitted.ifBlank { query }
        vm.startChat(ChatSeed("Lexicon", word, req.context, req.source, ChatTools.entriesText(entries, 6000), languageName))
        onOpenChat()
    }

    LaunchedEffect(submitted, filter, lexicon) {
        val lx = lexicon ?: return@LaunchedEffect
        val q = submitted.trim()
        if (q.isEmpty()) { results = null; english = emptyList(); return@LaunchedEffect }
        aiLemmas = null
        results = withContext(Dispatchers.IO) { lx.lookup(words(q), langs) }
        english = if (q.all { it.code < 0x250 }) withContext(Dispatchers.IO) { lx.searchEnglish(q, langs, 40) } else emptyList()
        // Nothing for an inflected form: ask the AI for its dictionary forms (lemma, root) and look those up.
        val nonEnglish = q.any { it.code >= 0x250 } || filter != null
        if (results.isNullOrEmpty() && english.isEmpty() && nonEnglish && vm.ai.hasKey) {
            aiBusy = true
            try {
                val lemmas = vm.ai.client().lemmas(q, languageName, req.context)
                aiLemmas = lemmas
                if (lemmas.isNotEmpty()) results = withContext(Dispatchers.IO) { lx.lookup(lemmas.flatMap { words(it) }.distinct(), langs) }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
            } finally {
                aiBusy = false
            }
        }
    }

    ScreenScaffold(
        title = "Lexicon",
        subtitle = req.source.ifBlank { null },
        onBack = onBack,
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).imePadding()) {
            StudyTabs(2, onChat = onOpenChat, onSearch = onOpenSearch, onReference = {})
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = TextFont),
                    placeholder = { Text("A word, its dictionary form, or English") },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { submitted = query.trim() }),
                )
                Button(onClick = { submitted = query.trim() }, modifier = Modifier.padding(top = 4.dp)) { Text("Look up") }
            }
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                FilterChip(selected = filter == null, onClick = { filter = null }, label = { Text("All") })
                LANG_FILTERS.forEach { (label, _) ->
                    FilterChip(selected = filter == label, onClick = { filter = label }, label = { Text(label) })
                }
            }
            if (lexicon == null) {
                LexiconDownload(vm)
            } else {
                LazyColumn(
                    Modifier.fillMaxSize(),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    item {
                        if (submitted.isBlank()) {
                            Text("Look up a word in ${lexicon.lexicons.size} open lexicons. Select a word in a text and choose Lexicon, " +
                                "or type one here: in its own script (vowels and accents optional), in transliteration, " +
                                "or an English word to find the words glossed that way.",
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        } else if (aiBusy) {
                            Text("Not found as written; asking the AI for its dictionary form…", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        } else if (!aiLemmas.isNullOrEmpty() && !results.isNullOrEmpty()) {
                            Text("Dictionary form (AI): ${aiLemmas!!.joinToString(", ")}", style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        } else if (results?.isEmpty() == true && english.isEmpty()) {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("Nothing found${filter?.let { " in the $it lexicons" } ?: ""}. An inflected form may need its dictionary form.",
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                                OutlinedButton(onClick = { askInChat(emptyList()) }) { Text("Ask in chat about “$submitted”") }
                            }
                        }
                    }
                    items(results.orEmpty(), key = { "e${it.id}" }) { EntryCard(it) { askInChat(listOf(it)) } }
                    if (english.isNotEmpty()) {
                        item { Text("Glossed “${submitted}”", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp)) }
                        items(english.filter { e -> results.orEmpty().none { it.id == e.id } }, key = { "g${it.id}" }) { EntryCard(it) { askInChat(listOf(it)) } }
                    }
                    item { LexiconList(vm) }
                }
            }
        }
    }
}


@Composable
private fun EntryCard(e: LexEntry, onAsk: () -> Unit) {
    var open by remember(e.id) { mutableStateOf(false) }
    Card(Modifier.fillMaxWidth().clickable { open = !open }) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(e.lexicon.name, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
            Text(e.headword, fontFamily = TextFont, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
            if (!open) {
                e.gloss?.let { Text(it, style = MaterialTheme.typography.bodyMedium, maxLines = 2) }
            } else {
                SelectionContainer {
                    Text(AnnotatedString.fromHtml(e.body), fontFamily = TextFont, style = MaterialTheme.typography.bodyMedium)
                }
                Text(e.lexicon.license, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            TextButton(onClick = onAsk, contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)) { Text("Ask in chat") }
        }
    }
}

@Composable
private fun LexiconDownload(vm: LibraryViewModel) {
    LaunchedEffect(Unit) { if (vm.lexiconUpdate is UpdateState.Idle) vm.checkLexicon() }
    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("The lexicons are a separate download.", style = MaterialTheme.typography.titleMedium)
        Text("Open lexicons for the languages of the library, where they exist. If none is published yet, " +
            "use Explain on a selected word, or ask in Chat.")
        when (val u = vm.lexiconUpdate) {
            UpdateState.Idle, UpdateState.Checking -> LinearProgressIndicator(Modifier.fillMaxWidth())
            is UpdateState.Available -> Button(onClick = { vm.downloadLexicon(u.manifest) }) { Text("Download (${u.manifest.sizeMb} MB)") }
            is UpdateState.Downloading -> {
                LinearProgressIndicator(progress = { u.progress }, modifier = Modifier.fillMaxWidth())
                TextButton(onClick = { vm.cancelLexiconDownload() }) { Text("Cancel") }
            }
            is UpdateState.AppTooOld -> Text("These lexicons need a newer version of the app.")
            is UpdateState.Failed -> {
                Text(u.message, color = MaterialTheme.colorScheme.error)
                OutlinedButton(onClick = { vm.checkLexicon() }) { Text("Try again") }
            }
            UpdateState.UpToDate -> Text("Opening…")
        }
    }
}

/** Every lexicon with its size, license and source; and a check for a newer build. */
@Composable
private fun LexiconList(vm: LibraryViewModel) {
    var open by remember { mutableStateOf(false) }
    val lx = vm.lexicon ?: return
    Column(Modifier.fillMaxWidth().padding(top = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton(onClick = { open = !open }) { Text(if (open) "Hide the lexicons and licenses" else "The lexicons and their licenses") }
        if (!open) return
        lx.lexicons.forEach { l ->
            Column {
                Text(l.name, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium)
                Text("${"%,d".format(l.entries)} entries · ${l.languages.joinToString(", ") { LANGUAGES[it] ?: it }}",
                    style = MaterialTheme.typography.bodySmall)
                l.info?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                Text(l.license, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                l.source?.let { Text("Source: $it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
        }
        when (val u = vm.lexiconUpdate) {
            is UpdateState.Available -> Button(onClick = { vm.downloadLexicon(u.manifest) }) { Text("Update the lexicons (${u.manifest.sizeMb} MB)") }
            is UpdateState.Downloading -> LinearProgressIndicator(progress = { u.progress }, modifier = Modifier.fillMaxWidth())
            UpdateState.Checking -> LinearProgressIndicator(Modifier.fillMaxWidth())
            UpdateState.UpToDate -> Text("The lexicons are up to date.", style = MaterialTheme.typography.bodySmall)
            is UpdateState.Failed -> Text(u.message, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            else -> OutlinedButton(onClick = { vm.checkLexicon() }) { Text("Check for updated lexicons") }
        }
    }
}
