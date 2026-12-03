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
import app.cleanweb.tracker.AppDomainCount
import app.cleanweb.tracker.TrackerDb
import app.cleanweb.tracker.TrackerReports
import app.cleanweb.ui.AppCard
import app.cleanweb.ui.CleanWebTheme
import app.cleanweb.ui.CompanyCard
import app.cleanweb.ui.Cw
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.text.NumberFormat

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class TrackersScreenshotTest {
    @get:Rule val compose = createComposeRule()

    @Test fun cards() {
        val db = TrackerDb(File("src/main/assets/trackers.txt").readLines().asSequence())
        val r = TrackerReports.build(
            listOf(
                AppDomainCount("Weather Pro", "www.google-analytics.com", 120, 0, System.currentTimeMillis() - 3_600_000, System.currentTimeMillis() - 60_000),
                AppDomainCount("Weather Pro", "googleads.g.doubleclick.net", 210, 0),
                AppDomainCount("Puzzle Game", "googleads.g.doubleclick.net", 90, 0),
                AppDomainCount("Puzzle Game", "ads.applovin.com", 300, 0),
                AppDomainCount("Puzzle Game", "t.appsflyer.com", 0, 45),
                AppDomainCount("Puzzle Game", "graph.facebook.com", 0, 12),
            ),
            db, "?",
        )
        val nf = NumberFormat.getIntegerInstance()
        compose.setContent {
            CleanWebTheme(ThemeMode.LIGHT) {
                Column(Modifier.fillMaxSize().background(Cw.colors.background).padding(top = 12.dp)) {
                    CompanyCard(r.companies.first { it.company == "Google" }, open = true, nf = nf, onToggle = {})
                    CompanyCard(r.companies.first { it.company == "AppsFlyer" }, open = false, nf = nf, onToggle = {})
                    AppCard(r.apps.first { it.app == "Puzzle Game" }, open = true, nf = nf, onToggle = {})
                }
            }
        }
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/trackers.png")
    }
}
