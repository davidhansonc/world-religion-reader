package app.religionreader.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import app.religionreader.LibraryState
import app.religionreader.LibraryViewModel

/** The whole app: setup until the library is installed, then the screens (Android and desktop). */
@Composable
fun AppRoot(vm: LibraryViewModel) {
    AneTheme {
        Surface(Modifier.fillMaxSize()) {
            when (val s = vm.state) {
                LibraryState.Loading -> Box(Modifier.fillMaxSize(), Alignment.Center) {
                    CircularProgressIndicator()
                }
                is LibraryState.Missing -> SetupScreen(vm, s.error)
                // A new generation (library updated) restarts navigation,
                // since row ids in the old back stack are no longer valid.
                is LibraryState.Ready -> key(s.generation) { AppNav(s.library, vm) }
            }
        }
    }
}
