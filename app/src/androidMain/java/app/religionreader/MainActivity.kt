package app.religionreader

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import app.religionreader.platform.Platform
import app.religionreader.ui.AppRoot

class MainActivity : ComponentActivity() {
    private val vm: LibraryViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        Platform.init(this)
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) takeLink(intent)
        enableEdgeToEdge()
        setContent { AppRoot(vm) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        takeLink(intent)
    }

    /** religionreader://open?w=bible.MAL&b=3&r=23 -> open Malachi 3 at verse 23 (see AppNav). */
    private fun takeLink(intent: Intent?) {
        if (intent?.action != Intent.ACTION_VIEW) return
        intent.data?.let { vm.openLink(it.toString()) }
    }
}
