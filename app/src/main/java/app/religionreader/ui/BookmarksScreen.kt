package app.religionreader.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.religionreader.data.Bookmark
import app.religionreader.data.BookmarkStore
import app.religionreader.platform.rememberOpenFilePicker
import app.religionreader.platform.rememberSaveFilePicker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date

/** Your bookmarks, newest first: open one, add a note, delete; export and import for backup. */
@Composable
fun BookmarksScreen(store: BookmarkStore, onBack: () -> Unit, onOpen: (Bookmark) -> Unit) {
    val list by produceState<List<Bookmark>?>(null, store.revision) { value = store.all() }
    val scope = rememberCoroutineScope()
    var message by remember { mutableStateOf<String?>(null) }
    var editing by remember { mutableStateOf<Bookmark?>(null) }
    var deleting by remember { mutableStateOf<Bookmark?>(null) }

    val exportFile = rememberSaveFilePicker("world-religion-reader-bookmarks.json") { f ->
        scope.launch {
            message = try {
                val json = store.exportJson()
                withContext(Dispatchers.IO) { f.writeText(json) }
                "Exported."
            } catch (e: Exception) {
                "Export failed: ${e.message}"
            }
        }
    }
    val importFile = rememberOpenFilePicker { f ->
        scope.launch {
            message = try {
                val json = withContext(Dispatchers.IO) { f.readText() }
                "Imported ${store.importJson(json)} new bookmarks."
            } catch (e: Exception) {
                "Import failed: ${e.message}"
            }
        }
    }

    ScreenScaffold(
        title = "Bookmarks",
        onBack = onBack,
        actions = {
            TextButton(onClick = { exportFile() }) { Text("Export") }
            TextButton(onClick = { importFile() }) { Text("Import") }
        },
    ) { padding ->
        val items = list ?: return@ScreenScaffold Loading(padding)
        LazyColumn(contentPadding = padding) {
            message?.let { m -> item { Text(m, Modifier.padding(16.dp)) } }
            if (items.isEmpty()) {
                item {
                    Text(
                        "No bookmarks yet. In the reader, tap a passage's number and choose Bookmark, " +
                            "or use the menu to bookmark the place you are reading.",
                        Modifier.padding(16.dp),
                    )
                }
            }
            items(items, key = { "${it.workKey}|${it.bookRef}|${it.ref}" }) { b ->
                ListItem(
                    headlineContent = {
                        Text(
                            buildString {
                                append(b.workTitle)
                                if (b.bookRef != null && b.bookLabel.isNotEmpty()) append(" · ").append(b.bookLabel)
                                append(" · ").append(b.ref)
                            },
                            maxLines = 2, overflow = TextOverflow.Ellipsis,
                        )
                    },
                    supportingContent = {
                        Column {
                            if (b.note.isNotBlank()) Text(b.note, style = MaterialTheme.typography.bodyMedium)
                            if (b.snippet.isNotBlank()) Text(b.snippet, maxLines = 2, overflow = TextOverflow.Ellipsis,
                                fontStyle = FontStyle.Italic, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(b.createdAt)),
                                style = MaterialTheme.typography.labelSmall)
                        }
                    },
                    trailingContent = {
                        Row {
                            IconButton(onClick = { editing = b }) { Icon(Icons.Filled.Edit, contentDescription = "Note") }
                            IconButton(onClick = { deleting = b }) { Icon(Icons.Filled.Delete, contentDescription = "Delete") }
                        }
                    },
                    modifier = Modifier.clickable { onOpen(b) },
                )
                HorizontalDivider()
            }
        }
    }

    editing?.let { b ->
        var draft by remember(b) { mutableStateOf(b.note) }
        AlertDialog(
            onDismissRequest = { editing = null },
            title = { Text("Note") },
            text = {
                OutlinedTextField(draft, { draft = it }, Modifier.fillMaxWidth(), minLines = 3,
                    placeholder = { Text("Why you saved this passage") })
            },
            confirmButton = {
                TextButton(onClick = { editing = null; scope.launch { store.setNote(b, draft.trim()) } }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { editing = null }) { Text("Cancel") } },
        )
    }

    deleting?.let { b ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Delete this bookmark?") },
            text = { Text("${b.workTitle} ${b.bookLabel} ${b.ref}") },
            confirmButton = {
                TextButton(onClick = { deleting = null; scope.launch { store.remove(b.workKey, b.bookRef, b.ref) } }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Cancel") } },
        )
    }
}
