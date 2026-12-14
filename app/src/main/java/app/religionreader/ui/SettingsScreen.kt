package app.religionreader.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import app.religionreader.data.AiClient
import app.religionreader.data.AiSettings
import app.religionreader.data.KeysBackup
import app.religionreader.data.ReadingPrefs
import app.religionreader.platform.Platform
import app.religionreader.platform.rememberOpenFilePicker
import app.religionreader.platform.rememberSaveFilePicker
import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(
    ai: AiSettings,
    prefs: ReadingPrefs,
    backup: KeysBackup,
    onBack: () -> Unit,
) {
    var key by remember { mutableStateOf(ai.apiKey) }
    var showKey by remember { mutableStateOf(false) }
    var model by remember { mutableStateOf(ai.model) }
    var divineName by remember { mutableStateOf(ai.divineName) }
    var status by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    var backupName by remember { mutableStateOf<String?>(null) }
    var backupStatus by remember { mutableStateOf<Pair<String, Boolean>?>(null) }   // message, is error

    fun save() {
        val changed = ai.apiKey != key || ai.model != model || ai.divineName != divineName
        ai.apiKey = key
        ai.model = model
        ai.divineName = divineName
        if (changed) backup.updateLater()   // keep the backup file in step
    }
    fun reload() {
        key = ai.apiKey; model = ai.model; divineName = ai.divineName
    }
    LaunchedEffect(Unit) { backupName = withContext(Dispatchers.IO) { backup.fileName() } }

    val saveFile = rememberSaveFilePicker(KeysBackup.SUGGESTED_NAME) { u ->
        save()
        scope.launch {
            backup.saveTo(u)
                .onSuccess { name -> backupName = name; backupStatus = "Saved to $name. It will be kept up to date." to false }
                .onFailure { backupStatus = (it.message ?: "Couldn't write the file.") to true }
        }
    }
    val openFile = rememberOpenFilePicker { u ->
        scope.launch {
            backup.restoreFrom(u)
                .onSuccess { msg ->
                    reload()
                    backup.updateLater()
                    backupName = withContext(Dispatchers.IO) { backup.fileName() }
                    backupStatus = msg to false
                }
                .onFailure { backupStatus = (it.message ?: "Couldn't read the file.") to true }
        }
    }
    // Also save when leaving by the system back gesture.
    DisposableEffect(Unit) { onDispose { save() } }

    ScreenScaffold(title = "Settings", onBack = { save(); onBack() }) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("AI translation and help", style = MaterialTheme.typography.titleMedium)
            Text(
                "Translate a passage or a whole chapter into English or Koine Greek, and select text to " +
                    "translate, parse or define it. Translations are saved on this ${Platform.device}. " +
                    "This uses your own Anthropic API key and is billed to your account. " +
                    "Create a key in the Claude Console at platform.claude.com.",
                style = MaterialTheme.typography.bodyMedium,
            )
            OutlinedTextField(
                value = key,
                onValueChange = { key = it.trim(); status = null },
                label = { Text("Anthropic API key") },
                placeholder = { Text("sk-ant-…") },
                singleLine = true,
                visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
                trailingIcon = {
                    TextButton(onClick = { showKey = !showKey }) { Text(if (showKey) "Hide" else "Show") }
                },
                modifier = Modifier.fillMaxWidth(),
            )
            Text(
                if (Platform.isDesktop) "The key is stored only on this computer, in the app's settings folder. " +
                    "To move it to another computer or keep a copy, use the backup file below."
                else "The key is stored only on this device, in the app's private storage, and is not included in Android's " +
                    "backups. To keep it through an uninstall, use the backup file below.",
                style = MaterialTheme.typography.bodySmall,
            )

            Text("Model", style = MaterialTheme.typography.titleSmall)
            AiSettings.MODELS.forEach { (id, label) ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .selectable(selected = model == id, onClick = { model = id; status = null }, role = Role.RadioButton)
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = model == id, onClick = null)
                    Text(label, Modifier.padding(start = 12.dp))
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(onClick = { save(); status = "Saved." }) { Text("Save") }
                OutlinedButton(
                    enabled = key.isNotBlank(),
                    onClick = {
                        save()
                        status = "Testing…"
                        scope.launch {
                            status = try {
                                AiClient(key, model).test()
                                "Key works with $model."
                            } catch (e: Exception) {
                                e.message ?: e.toString()
                            }
                        }
                    },
                ) { Text("Test key") }
                if (key.isNotBlank()) {
                    TextButton(onClick = { key = ""; save(); status = "Key removed." }) { Text("Remove") }
                }
            }
            status?.let { Text(it) }

            HorizontalDivider()
            Text(
                "When you translate or use these actions, the text, the passages around it, existing translations " +
                    "shown beside it and the work's title are sent to Anthropic. Nothing else from the app is sent.",
                style = MaterialTheme.typography.bodySmall,
            )

            HorizontalDivider()
            Text("Koine Greek translations", style = MaterialTheme.typography.titleMedium)
            OutlinedTextField(
                value = divineName,
                onValueChange = { divineName = it },
                label = { Text("Divine name (YHWH) in Koine") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Text(
                "Used for the God of Israel when a text names him and you translate into Koine. Default: ${AiSettings.DEFAULT_DIVINE_NAME}.",
                style = MaterialTheme.typography.bodySmall,
            )

            HorizontalDivider()
            Text("Backup file", style = MaterialTheme.typography.titleMedium)
            Text(
                if (Platform.isDesktop) "Save the API key to a file (e.g. in Documents) to copy them to " +
                    "another computer or restore them later. Restore also reads the Greek and Spanish readers' backup " +
                    "files (their API key), so a file copied from the phone works here too."
                else "The API key is erased if the app is uninstalled. Save them to a file on the phone " +
                    "(e.g. Documents) and restore from it after reinstalling. Installing a new APK over the old one " +
                    "keeps them anyway. Restore also reads the Greek and Spanish readers' backup files (their API key).",
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(
                backupName?.let { "Kept up to date in: $it" } ?: "No backup file yet.",
                style = MaterialTheme.typography.bodySmall,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(onClick = { backupStatus = null; saveFile() }) {
                    Text("Save backup file…")
                }
                OutlinedButton(onClick = { backupStatus = null; openFile() }) {
                    Text("Restore…")
                }
            }
            if (backupName != null) {
                TextButton(onClick = {
                    backup.forget(); backupName = null
                    backupStatus = "The file is kept, but no longer updated." to false
                }) { Text("Stop updating the file") }
            }
            backupStatus?.let { (msg, bad) ->
                Text(msg, color = if (bad) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
            }
            Text(
                "The file holds the key in plain text: keep it on the ${Platform.device}, not in a shared or synced folder.",
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}
