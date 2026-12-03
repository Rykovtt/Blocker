package app.cleanweb

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.cleanweb.data.Settings
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CarSettingsTest {
    private val ctx = ApplicationProvider.getApplicationContext<Context>()

    @Test fun androidAutoExcludedByDefaultAndAfterUpgrade() {
        val prefs = ctx.getSharedPreferences("settings", Context.MODE_PRIVATE)
        // A user from an older version who edited the excluded list (no Android Auto in it).
        prefs.edit().clear().putStringSet("excluded_apps", setOf("com.ftband.mono")).commit()
        val s = Settings(ctx)
        s.migrate()
        assertTrue(Settings.ANDROID_AUTO in s.current.excludedApps)
        assertTrue("com.ftband.mono" in s.current.excludedApps)
        assertTrue(s.current.pauseForCar)
        // Fresh install: in the defaults.
        prefs.edit().clear().commit()
        assertTrue(Settings.ANDROID_AUTO in Settings(ctx).current.excludedApps)
    }
}
