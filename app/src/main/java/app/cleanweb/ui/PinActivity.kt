package app.cleanweb.ui

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.cleanweb.AppGraph
import app.cleanweb.security.LockKind

/**
 * Full-screen PIN flows from Settings: create, turn off (asks the current PIN) and change.
 * A real screen rather than a dialog, so the keypad and its button stay clear of the system bars.
 */
class PinActivity : ComponentActivity() {
    enum class Mode { CREATE, TURN_OFF, CHANGE }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        val g = AppGraph.get(this)
        val mode = runCatching { Mode.valueOf(intent.getStringExtra(EXTRA_MODE)!!) }.getOrDefault(Mode.CREATE)
        val kind = runCatching { LockKind.valueOf(intent.getStringExtra(EXTRA_KIND)!!) }.getOrDefault(LockKind.APP)
        setContent {
            val settings by g.settings.state.collectAsStateWithLifecycle()
            CleanWebTheme(settings.theme) {
                var verified by remember { mutableStateOf(mode == Mode.CREATE) }
                when {
                    mode == Mode.TURN_OFF -> VerifyPinScreen(kind, onOk = { g.pins.remove(kind); finish() }, onCancel = { finish() })
                    !verified -> VerifyPinScreen(kind, onOk = { verified = true }, onCancel = { finish() })
                    else -> SetPinScreen(kind, onDone = { finish() }, onCancel = { finish() })
                }
            }
        }
    }

    companion object {
        private const val EXTRA_MODE = "mode"
        private const val EXTRA_KIND = "kind"

        fun intent(context: Context, mode: Mode, kind: LockKind) =
            Intent(context, PinActivity::class.java).putExtra(EXTRA_MODE, mode.name).putExtra(EXTRA_KIND, kind.name)
    }
}
