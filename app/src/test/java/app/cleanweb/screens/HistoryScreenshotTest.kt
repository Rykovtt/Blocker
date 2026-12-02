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
import app.cleanweb.ui.CleanWebTheme
import app.cleanweb.ui.Cw
import app.cleanweb.ui.DownloadCard
import app.cleanweb.ui.ScreenTitle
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
class HistoryScreenshotTest {
    @get:Rule val compose = createComposeRule()

    private fun rec(id: Long, name: String, kind: MediaKind, status: DownloadStatus, bytes: Long, total: Long, error: String? = null) =
        DownloadRecord(id, "https://x.com/$name", null, name, kind, null, status, bytes, total, null, error, System.currentTimeMillis() - id * 600_000)

    @Test fun history() {
        compose.setContent {
            CleanWebTheme(ThemeMode.LIGHT) {
                Column(Modifier.fillMaxSize().background(Cw.colors.background).padding(top = 12.dp)) {
                    ScreenTitle("Загрузки", Modifier.padding(horizontal = 24.dp, vertical = 8.dp))
                    DownloadCard(rec(1, "trailer_720.mp4", MediaKind.VIDEO, DownloadStatus.RUNNING, 9_400_000, 24_800_000), {}, {}, {}, {}, {})
                    DownloadCard(rec(2, "sunset.jpg", MediaKind.IMAGE, DownloadStatus.DONE, 812_000, 812_000), {}, {}, {}, {}, {})
                    DownloadCard(rec(3, "clip.webm", MediaKind.VIDEO, DownloadStatus.FAILED, 0, -1, "HTTP 403"), {}, {}, {}, {}, {})
                }
            }
        }
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/history.png")
    }
}
