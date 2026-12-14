package app.religionreader.ui

import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable

/** Chat, Search and Lexicon share one top-bar button; these tabs switch between them. */
@Composable
fun StudyTabs(selected: Int, onChat: () -> Unit, onSearch: () -> Unit, onReference: () -> Unit) {
    TabRow(selectedTabIndex = selected) {
        Tab(selected = selected == 0, onClick = { if (selected != 0) onChat() }, text = { Text("Chat") })
        Tab(selected = selected == 1, onClick = { if (selected != 1) onSearch() }, text = { Text("Search") })
        Tab(selected = selected == 2, onClick = { if (selected != 2) onReference() }, text = { Text("Lexicon") })
    }
}
