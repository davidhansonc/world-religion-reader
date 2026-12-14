package app.religionreader.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import app.religionreader.DeepLink
import app.religionreader.LibraryViewModel
import app.religionreader.data.ChatSeed

/**
 * Search: "AI" asks the model to find passages that answer a question (it searches the English, checks the texts
 * and explains each hit); "Words" is the plain full-text search of the English translations.
 */
@Composable
fun SearchScreen(
    vm: LibraryViewModel,
    onBack: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenChat: () -> Unit,
    onOpenReference: () -> Unit,
    onOpen: (DeepLink) -> Unit,
) {
    vm.studyTab = "search"
    val s = vm.search
    var input by rememberSaveable { mutableStateOf(s.query) }
    var ai by rememberSaveable { mutableStateOf(true) }

    fun go() {
        val q = input.trim()
        if (q.isEmpty()) return
        if (ai) s.searchAi(q) else s.searchWords(q)
    }

    ScreenScaffold(title = "Search", onBack = onBack) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).imePadding()) {
            StudyTabs(1, onChat = onOpenChat, onSearch = {}, onReference = onOpenReference)
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    modifier = Modifier.weight(1f),
                    textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = TextFont),
                    placeholder = { Text(if (ai) "What are you looking for? e.g. teachings on forgiving enemies" else "Words in the English, e.g. compassion") },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { go() }),
                    maxLines = 4,
                )
                if (s.busy != null) OutlinedButton(onClick = { s.stop() }, modifier = Modifier.padding(top = 4.dp)) { Text("Stop") }
                else Button(onClick = { go() }, modifier = Modifier.padding(top = 4.dp)) { Text("Search") }
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(selected = ai, onClick = { ai = true }, label = { Text("AI") })
                FilterChip(selected = !ai, onClick = { ai = false }, label = { Text("Words") })
            }
            s.busy?.let {
                LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp))
                Text(it, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp))
            }
            s.error?.let { e ->
                Text(e, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(16.dp))
                if (ai && !vm.ai.hasKey) TextButton(onClick = onOpenSettings, modifier = Modifier.padding(horizontal = 8.dp)) { Text("Open Settings") }
            }
            LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (ai) {
                    if (s.summary.isNotBlank()) item {
                        Text(s.summary, fontFamily = TextFont, style = MaterialTheme.typography.bodyLarge)
                    }
                    items(s.results) { r ->
                        Card(Modifier.fillMaxWidth().clickable { onOpen(DeepLink(r.workKey, r.bookRef, r.ref, r.version, inApp = true)) }) {
                            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(r.label, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                                if (r.quote.isNotBlank()) Text("“${r.quote}”", fontFamily = TextFont, fontStyle = FontStyle.Italic)
                                if (r.why.isNotBlank()) Text(r.why, style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                    if (s.busy == null && (s.results.isNotEmpty() || s.summary.isNotBlank())) item {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            OutlinedButton(onClick = {
                                val text = buildString {
                                    appendLine(s.summary)
                                    s.results.forEach { r ->
                                        appendLine("- [${r.label}](open:${listOf(r.workKey, r.bookRef.orEmpty(), r.ref.orEmpty(), r.version.orEmpty()).joinToString("|")}): ${r.quote} — ${r.why}")
                                    }
                                }
                                vm.startChat(ChatSeed("AI search", s.query, "", "", text))
                                onOpenChat()
                            }) { Text("Continue in chat") }
                            if (s.steps.isNotEmpty()) Text("Steps: " + s.steps.joinToString(" · "),
                                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text("AI answers can contain mistakes. Model: ${vm.ai.model}",
                                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    if (s.busy == null && s.results.isEmpty() && s.summary.isBlank() && s.error == null) item {
                        Text("Ask in your own words. The AI searches the English translations of every collection, checks " +
                            "the passages, and lists the ones that fit, with why. Tap a result to open it. It uses your " +
                            "Anthropic API key (Settings).", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                } else {
                    val hits = s.wordHits
                    if (hits == null) item {
                        Text("Finds passages in the English translations. Words match their beginnings (forgiv finds " +
                            "forgive and forgiveness); you can also use OR, \"exact phrases\" and -excluded words. No AI, no key needed.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    } else {
                        item { Text(if (hits.size >= 200) "The first 200 passages" else "${hits.size} passages",
                            style = MaterialTheme.typography.labelMedium) }
                        items(hits, key = { it.passageId }) { h ->
                            Column(
                                Modifier.fillMaxWidth().clickable {
                                    onOpen(DeepLink(h.workKey, h.bookRef, h.ref, h.versionKey, inApp = true))
                                }.padding(vertical = 4.dp),
                            ) {
                                Text("${h.workTitle} · ${h.bookLabel} · ${h.ref}", fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodyMedium)
                                Text(marked(h.snippet), fontFamily = TextFont, style = MaterialTheme.typography.bodyMedium)
                                Text(h.versionLabel, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }
    }
}

/** A snippet with the [matched] words in bold. */
private fun marked(s: String): AnnotatedString = buildAnnotatedString {
    var i = 0
    while (i < s.length) {
        val a = s.indexOf('[', i)
        val b = if (a >= 0) s.indexOf(']', a) else -1
        if (a < 0 || b < 0) { append(s.substring(i)); break }
        append(s.substring(i, a))
        pushStyle(SpanStyle(fontWeight = FontWeight.Bold))
        append(s.substring(a + 1, b))
        pop()
        i = b + 1
    }
}
