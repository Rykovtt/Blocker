package app.cleanweb.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import app.cleanweb.data.ThemeMode
import app.cleanweb.download.DownloadRecord
import app.cleanweb.download.DownloadStatus
import app.cleanweb.download.MediaKind
import app.cleanweb.security.LockKind
import app.cleanweb.ui.CleanWebTheme
import app.cleanweb.ui.Cw
import app.cleanweb.ui.PendingCard
import app.cleanweb.ui.SetPinScreen
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class VaultScreenshotTest {
    @get:Rule val compose = createComposeRule()

    @Test fun pinPad() {
        compose.setContent { CleanWebTheme(ThemeMode.LIGHT) { SetPinScreen(LockKind.VAULT, onDone = {}, onCancel = {}) } }
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/pin_pad.png")
    }

    @Test fun pendingDownloads() {
        fun rec(id: Long, name: String, status: DownloadStatus, bytes: Long, total: Long, err: String? = null) =
            DownloadRecord(id, "https://x.com/$name", null, name, MediaKind.VIDEO, null, status, bytes, total, null, err, System.currentTimeMillis())
        compose.setContent {
            CleanWebTheme(ThemeMode.LIGHT) {
                Column(Modifier.fillMaxSize().background(Cw.colors.background).padding(top = 16.dp)) {
                    PendingCard(rec(1, "trailer_720.mp4", DownloadStatus.RUNNING, 9_400_000, 24_800_000), {}, {}, {})
                    PendingCard(rec(2, "clip.webm", DownloadStatus.FAILED, 0, -1, "HTTP 403"), {}, {}, {})
                }
            }
        }
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/pending.png")
    }
}
