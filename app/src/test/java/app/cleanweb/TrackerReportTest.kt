package app.cleanweb

import app.cleanweb.tracker.AppDomainCount
import app.cleanweb.tracker.TrackerCategory
import app.cleanweb.tracker.TrackerDb
import app.cleanweb.tracker.TrackerReports
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class TrackerReportTest {
    private val db = TrackerDb(File("src/main/assets/trackers.txt").readLines().asSequence())

    @Test fun referenceLoadsAndMatchesSubdomains() {
        assertTrue(db.companies.size >= 60)
        assertEquals("Google", db.match("ssl.google-analytics.com")?.company)
        assertEquals(TrackerCategory.ATTRIBUTION, db.match("t.appsflyer.com")?.category)
        assertEquals("Yandex", db.match("mc.yandex.ru")?.company)
        assertNull(db.match("yandex.ru"))          // the search engine itself is not a tracker
        assertNull(db.match("google.com"))
        assertNull(db.match("privatbank.ua"))
    }

    @Test fun neverBulkBlocksWhatAppsNeed() {
        val meta = db.blockableDomains("Meta (Facebook)")
        assertTrue("facebook.net" in meta)
        assertFalse("graph.facebook.com" in meta) // Facebook login uses it
    }

    @Test fun reportGroupsByAppAndCompany() {
        val rows = listOf(
            AppDomainCount("Game", "ads.applovin.com", blocked = 40, allowed = 0),
            AppDomainCount("Game", "t.appsflyer.com", blocked = 0, allowed = 12),
            AppDomainCount("Game", "example.com", blocked = 0, allowed = 99),      // not a tracker
            AppDomainCount("News", "www.google-analytics.com", blocked = 7, allowed = 3),
            AppDomainCount(null, "mc.yandex.ru", blocked = 5, allowed = 0),
        )
        val r = TrackerReports.build(rows, db, unknownApp = "?")
        assertEquals(4, r.companies.size)
        assertEquals(67, r.requests)
        assertEquals(52, r.blocked)
        val game = r.apps.first { it.app == "Game" }
        assertEquals(2, game.companies.size)
        assertEquals("AppLovin", game.companies.first().company)
        assertEquals(12, r.companies.first { it.company == "AppsFlyer" }.allowed)
        assertTrue(r.apps.any { it.app == "?" })
    }
}
