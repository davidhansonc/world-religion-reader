package app.religionreader.platform

import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalTextToolbar
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import app.religionreader.R
import app.religionreader.data.AiAction
import app.religionreader.ui.ReaderTextToolbar

/** Bundled Noto Sans Cuneiform (SIL OFL), so cuneiform signs show on every phone. */
val CuneiformFontFamily: FontFamily = FontFamily(Font(R.font.noto_sans_cuneiform))

/** Bundled Noto Sans Avestan and Noto Sans Brahmi (SIL OFL), for the generated Avestan and Brahmi scripts. */
val AvestanFontFamily: FontFamily = FontFamily(Font(R.font.noto_sans_avestan))
val BrahmiFontFamily: FontFamily = FontFamily(Font(R.font.noto_sans_brahmi))

/** Material You colors from the wallpaper (Android 12+), else null for the app's own. */
@Composable
fun platformColorScheme(dark: Boolean): ColorScheme? {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return null
    val c = LocalContext.current
    return if (dark) dynamicDarkColorScheme(c) else dynamicLightColorScheme(c)
}

/** Returns a function that asks where to save a new file (named [suggestedName]) and passes it on. */
@Composable
fun rememberSaveFilePicker(suggestedName: String, onResult: (DocFile) -> Unit): () -> Unit {
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { u ->
        if (u != null) onResult(uriFile(context, u))
    }
    return { launcher.launch(suggestedName) }
}

/** Returns a function that asks for a file to open (JSON or text) and passes it on. */
@Composable
fun rememberOpenFilePicker(onResult: (DocFile) -> Unit): () -> Unit {
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u ->
        if (u != null) onResult(uriFile(context, u))
    }
    return { launcher.launch(arrayOf("application/json", "text/plain", "*/*")) }
}

/**
 * The reader's text-selection menu: Translate / Parse / Define / Explain / Lexicon / Copy / Select all
 * (Android: the floating toolbar).
 */
@Composable
fun ReaderSelectionMenu(
    onAiAction: (AiAction, String) -> Unit,
    onReference: (String) -> Unit,
    content: @Composable () -> Unit,
) {
    val view = LocalView.current
    // The callbacks change with the reader's state; the toolbar calls the newest ones.
    val ai by rememberUpdatedState(onAiAction)
    val ref by rememberUpdatedState(onReference)
    val toolbar = remember(view) {
        ReaderTextToolbar(view, onAiAction = { a, t -> ai(a, t) }, onReference = { ref(it) })
    }
    CompositionLocalProvider(LocalTextToolbar provides toolbar, content = content)
}
