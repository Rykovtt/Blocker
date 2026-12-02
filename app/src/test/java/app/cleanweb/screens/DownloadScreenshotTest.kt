package app.cleanweb.screens

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import app.cleanweb.data.ThemeMode
import app.cleanweb.download.MediaItem
import app.cleanweb.download.MediaKind
import app.cleanweb.download.Preview
import app.cleanweb.ui.CleanWebTheme
import app.cleanweb.ui.Cw
import app.cleanweb.ui.MediaCard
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
class DownloadScreenshotTest {
    @get:Rule val compose = createComposeRule()

    private fun fake(w: Int, h: Int, a: Int, b: Int): Bitmap {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val p = Paint().apply { shader = LinearGradient(0f, 0f, w.toFloat(), h.toFloat(), a, b, Shader.TileMode.CLAMP) }
        Canvas(bmp).drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
        return bmp
    }

    @Test fun foundMediaCards() {
        val video = MediaItem("https://cdn.example.com/v/trailer_720.mp4", MediaKind.VIDEO)
        val img1 = MediaItem("https://example.com/photos/sunset.jpg", MediaKind.IMAGE)
        val img2 = MediaItem("https://example.com/photos/mountains.webp", MediaKind.IMAGE)
        val previews = mutableStateMapOf(
            video.url to Preview(fake(256, 144, 0xFF1E3C72.toInt(), 0xFFE96443.toInt()), 24_800_000, false),
            img1.url to Preview(fake(256, 256, 0xFFF7971E.toInt(), 0xFFFFD200.toInt()), 812_000, false),
            img2.url to Preview(fake(256, 256, 0xFF11998E.toInt(), 0xFF38EF7D.toInt()), 1_450_000, false),
        )
        compose.setContent {
            CleanWebTheme(ThemeMode.LIGHT) {
                Column(Modifier.fillMaxSize().background(Cw.colors.background).padding(top = 12.dp)) {
                    MediaCard(video, "https://example.com", wide = true, done = false, previews = previews, modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) {}
                    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        MediaCard(img1, "https://example.com", wide = false, done = true, previews = previews, modifier = Modifier.weight(1f)) {}
                        MediaCard(img2, "https://example.com", wide = false, done = false, previews = previews, modifier = Modifier.weight(1f)) {}
                    }
                }
            }
        }
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/download_cards.png")
    }
}
