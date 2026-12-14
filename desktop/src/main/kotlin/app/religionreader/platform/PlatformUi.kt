package app.religionreader.platform

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.ContextMenuDataProvider
import androidx.compose.foundation.ContextMenuItem
import androidx.compose.foundation.ContextMenuState
import androidx.compose.foundation.text.LocalTextContextMenu
import androidx.compose.foundation.text.TextContextMenu
import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.platform.Font
import app.religionreader.data.AiAction
import java.awt.FileDialog
import java.awt.Frame
import java.io.File

/** Bundled Noto Sans Cuneiform (SIL OFL), so cuneiform signs show on every Mac. */
val CuneiformFontFamily: FontFamily = FontFamily(Font(resource = "noto_sans_cuneiform.ttf"))

/** Bundled Noto Sans Avestan and Noto Sans Brahmi (SIL OFL), for the generated Avestan and Brahmi scripts. */
val AvestanFontFamily: FontFamily = FontFamily(Font(resource = "noto_sans_avestan.ttf"))
val BrahmiFontFamily: FontFamily = FontFamily(Font(resource = "noto_sans_brahmi.ttf"))

/** The app's own colors (no wallpaper colors on desktop). */
@Composable
fun platformColorScheme(dark: Boolean): ColorScheme? = null

/** Returns a function that shows the Save dialog (with [suggestedName]) and passes the chosen file on. */
@Composable
fun rememberSaveFilePicker(suggestedName: String, onResult: (DocFile) -> Unit): () -> Unit {
    val callback by rememberUpdatedState(onResult)
    return remember(suggestedName) {
        {
            val d = FileDialog(null as Frame?, "Save", FileDialog.SAVE)
            d.directory = File(System.getProperty("user.home"), "Documents").takeIf { it.isDirectory }?.path
            d.file = suggestedName
            d.isVisible = true
            val name = d.file
            if (name != null) {
                val f = File(d.directory, if (name.contains('.')) name else "$name.json")
                callback(pathFile(f))
            }
        }
    }
}

/** Returns a function that shows the Open dialog and passes the chosen file on. */
@Composable
fun rememberOpenFilePicker(onResult: (DocFile) -> Unit): () -> Unit {
    val callback by rememberUpdatedState(onResult)
    return remember {
        {
            val d = FileDialog(null as Frame?, "Open", FileDialog.LOAD)
            d.directory = File(System.getProperty("user.home"), "Documents").takeIf { it.isDirectory }?.path
            d.isVisible = true
            val name = d.file
            if (name != null) callback(pathFile(File(d.directory, name)))
        }
    }
}

/**
 * The reader's text-selection menu. On desktop it is the right-click (Control-click) menu of the
 * selected text: Translate / Parse / Define / Explain / Lexicon, then the usual Copy and Select All.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ReaderSelectionMenu(
    onAiAction: (AiAction, String) -> Unit,
    onReference: (String) -> Unit,
    content: @Composable () -> Unit,
) {
    val ai by rememberUpdatedState(onAiAction)
    val ref by rememberUpdatedState(onReference)
    val default = LocalTextContextMenu.current
    val menu = remember(default) {
        object : TextContextMenu {
            @Composable
            override fun Area(textManager: TextContextMenu.TextManager, state: ContextMenuState, content: @Composable () -> Unit) {
                ContextMenuDataProvider({
                    val text = textManager.selectedText.text.replace(Regex("\\s+"), " ").trim()
                    if (text.isEmpty()) emptyList()
                    else AiAction.entries.map { a -> ContextMenuItem(a.label) { ai(a, text) } } +
                        ContextMenuItem("Lexicon") { ref(text) }
                }) {
                    default.Area(textManager, state, content)
                }
            }
        }
    }
    CompositionLocalProvider(LocalTextContextMenu provides menu, content = content)
}
