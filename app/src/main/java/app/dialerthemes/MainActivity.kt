package app.dialerthemes

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.mutableStateOf
import app.dialerthemes.data.Prefs
import app.dialerthemes.ui.AppRoot

class MainActivity : ComponentActivity() {

    private val dialNumber = mutableStateOf<String?>(null)
    private val openStayReady = mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Prefs.init(this)
        enableEdgeToEdge()
        handle(intent)
        setContent { AppRoot(dialNumber, openStayReady) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handle(intent)
    }

    private fun handle(i: Intent?) {
        if (i == null) return
        val data = i.data
        if ((i.action == Intent.ACTION_DIAL || i.action == Intent.ACTION_VIEW) && data?.scheme == "tel") {
            dialNumber.value = data.schemeSpecificPart.orEmpty()
        }
        if (i.getStringExtra(EXTRA_OPEN) == OPEN_STAY_READY) openStayReady.value = true
    }

    companion object {
        const val EXTRA_OPEN = "open"
        const val OPEN_STAY_READY = "stay_ready"
    }
}
