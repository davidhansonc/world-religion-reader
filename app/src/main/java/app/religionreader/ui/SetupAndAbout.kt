package app.religionreader.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.OutlinedTextField
import app.religionreader.platform.rememberOpenFilePicker
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.religionreader.LibraryViewModel
import app.religionreader.UpdateState
import app.religionreader.data.Library

/** Shown when no library is installed yet. */
@Composable
fun SetupScreen(vm: LibraryViewModel, error: String?) {
    Column(
        Modifier
            .fillMaxSize()
            .padding(32.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("World Religion Reader", style = MaterialTheme.typography.headlineMedium, fontFamily = TextFont)
        Text(
            "The library of the scriptures of the world's religions needs to be downloaded once. " +
                "Wi-Fi is recommended.",
            textAlign = TextAlign.Center,
        )
        if (error != null) Text(error, color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center)
        UpdateControls(vm, firstInstall = true)
        var restoreMsg by remember { mutableStateOf<String?>(null) }
        val scope = rememberCoroutineScope()
        val openFile = rememberOpenFilePicker { u ->
            scope.launch {
                restoreMsg = vm.keysBackup.restoreFrom(u).fold({ it }, { it.message ?: "Couldn't read the file." })
            }
        }
        TextButton(onClick = { openFile() }) {
            Text("Restore keys from backup file…")
        }
        restoreMsg?.let { Text(it, textAlign = TextAlign.Center) }
    }
}

/** Library info, update check and attribution. */
@Composable
fun AboutScreen(library: Library, vm: LibraryViewModel, onBack: () -> Unit) {
    val meta = rememberQuery(library) {
        listOf("built_at", "corpus_versions").associateWith { library.meta(it) }
    }
    ScreenScaffold(title = "About", onBack = onBack) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Library", style = MaterialTheme.typography.titleMedium)
            Text("Built: ${meta?.get("built_at") ?: "—"}")
            meta?.get("corpus_versions")?.takeIf { it.isNotBlank() }?.let {
                Text(it, style = MaterialTheme.typography.bodySmall)
            }
            UpdateControls(vm, firstInstall = false)

            HorizontalDivider()
            Text("Texts and licenses", style = MaterialTheme.typography.titleMedium)
            Text(
                "Each version shows its own source and license in the Versions panel of the reader. " +
                    "Texts marked CC BY-NC may be used for non-commercial purposes only.",
                style = MaterialTheme.typography.bodySmall,
            )
            SOURCES.forEach { (name, line) ->
                Text(name, style = MaterialTheme.typography.titleSmall)
                Text(line, style = MaterialTheme.typography.bodySmall)
            }
            Text(
                "The texts have been converted to plain text; notes and apparatus were removed. Converted texts " +
                    "are shared under the same license as their source.",
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

@Composable
private fun UpdateControls(vm: LibraryViewModel, firstInstall: Boolean) {
    Column(
        Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        horizontalAlignment = if (firstInstall) Alignment.CenterHorizontally else Alignment.Start,
    ) {
        when (val u = vm.update) {
            UpdateState.Idle ->
                OutlinedButton(onClick = vm::checkForUpdate) {
                    Text(if (firstInstall) "Check for library" else "Check for updates")
                }
            UpdateState.Checking -> CircularProgressIndicator()
            UpdateState.UpToDate -> {
                Text("The library is up to date.")
                OutlinedButton(onClick = vm::checkForUpdate) { Text("Check again") }
            }
            is UpdateState.Available -> {
                Text(if (firstInstall) "Library: ${u.manifest.sizeMb} MB" else "A new library is available (${u.manifest.sizeMb} MB).")
                Button(onClick = { vm.download(u.manifest) }) { Text("Download") }
            }
            is UpdateState.AppTooOld ->
                Text("A newer library is available, but it needs a newer version of the app.")
            is UpdateState.Downloading -> {
                LinearProgressIndicator(progress = { u.progress }, modifier = Modifier.fillMaxWidth())
                Text(if (u.progress >= 1f) "Unpacking…" else "${(u.progress * 100).toInt()}%")
                OutlinedButton(onClick = vm::cancelDownload) { Text("Cancel") }
            }
            is UpdateState.Failed -> {
                Text(u.message, color = MaterialTheme.colorScheme.error)
                OutlinedButton(onClick = vm::checkForUpdate) { Text("Try again") }
            }
        }
    }
}

private val SOURCES = listOf(
    "Qur'an" to "Arabic text of the Tanzil Project (tanzil.net, CC BY 3.0, unmodified) with the public-domain English " +
        "of Pickthall, Yusuf Ali (1934), Palmer, Rodwell and Sale, from github.com/fawazahmed0/quran-api.",
    "Hadith" to "Arabic and English of Bukhari, Muslim, Abu Dawud, Tirmidhi, Nasa'i, Ibn Majah, the Muwatta and three " +
        "forty-hadith collections, from github.com/fawazahmed0/hadith-api (sunnah.com texts).",
    "Latter-day Saint scriptures" to "Book of Mormon, Doctrine and Covenants and Pearl of Great Price, from " +
        "github.com/bcbooks/scriptures-json (public domain text, without the copyrighted introductions).",
    "Buddhism" to "The Pali Canon (Mahāsaṅgīti edition) with the English of Bhikkhu Sujato and Bhikkhu Brahmali, and the " +
        "Chinese Āgamas, from SuttaCentral's bilara-data (CC0).",
    "Hinduism" to "Rigveda from VedaWeb (University of Cologne; Sanskrit CC BY 4.0, Griffith and Müller public domain). " +
        "Bhagavad Gita, Valmiki Ramayana, Mahabharata (critical edition), Atharvaveda, Yajurveda, Samaveda (Griffith) and " +
        "Ramcharitmanas from DharmicData (github.com/bhavykhatri/DharmicData, Open Database License).",
    "Sikhism" to "Guru Granth Sahib, Dasam Granth, Sarbloh Granth, Bhai Gurdas and Bhai Nand Lal from the Shabad OS " +
        "database (github.com/shabados/shabados, MIT), with the English translations it carries.",
    "Chinese classics" to "Analects in Chinese and English from James Legge's Chinese Classics (Project Gutenberg, public " +
        "domain); Mencius, the Great Learning, the Doctrine of the Mean and the Book of Odes from chinese-poetry (MIT); " +
        "the Daodejing from openbilly/daodejing_json with Legge's English (Project Gutenberg).",
    "Original scripts" to "Pali in Brahmi, Sinhala and Devanagari, and the Avesta in Avestan script, are generated in the app " +
        "from the romanized texts (fonts: Noto Sans Brahmi and Noto Sans Avestan, SIL OFL). AI translation always works from the romanized text.",
    "Lexicons (Reference)" to "A separate download: Lane's Arabic-English Lexicon (Perseus); Monier-Williams, Macdonell and Apte " +
        "(Cologne Digital Sanskrit Dictionaries); NCPED, Digital Pali Dictionary (CC BY-NC), PTS Pali-English Dictionary and " +
        "Dictionary of Pali Proper Names (SuttaCentral); CC-CEDICT (CC BY-SA) and Unihan for Chinese; Abbott-Smith and Dodson " +
        "for Greek. No open lexicon was found for Avestan or Gurmukhi. Reference lists each lexicon with its license.",
)
