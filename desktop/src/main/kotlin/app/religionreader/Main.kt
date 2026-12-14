package app.religionreader

import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import app.religionreader.ui.AppRoot
import java.awt.Desktop
import javax.swing.SwingUtilities

/** The macOS app: one window with the same screens as the Android app. */
fun main() {
    System.setProperty("apple.awt.application.name", "World Religion Reader")
    val vm = LibraryViewModel()

    // religionreader://open?w=...&b=...&r=... and religionreader://goto?q=... links from other apps.
    // Registered before the window opens, so a link that launches the app isn't lost.
    if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.APP_OPEN_URI)) {
        Desktop.getDesktop().setOpenURIHandler { e -> SwingUtilities.invokeLater { vm.openLink(e.uri.toString()) } }
    }

    application {
        Window(
            onCloseRequest = ::exitApplication,
            title = "World Religion Reader",
            icon = painterResource("icon.png"),
            state = rememberWindowState(size = DpSize(1000.dp, 860.dp)),
        ) {
            AppRoot(vm)
        }
    }
}
