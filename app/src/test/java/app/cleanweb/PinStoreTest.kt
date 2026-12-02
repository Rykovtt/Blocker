package app.cleanweb

import androidx.test.core.app.ApplicationProvider
import app.cleanweb.security.LockKind
import app.cleanweb.security.PinStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PinStoreTest {
    private val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()

    @Test fun separatePinsAndOnlyHashesStored() {
        val p = PinStore(ctx)
        p.set(LockKind.APP, "1234")
        p.set(LockKind.VAULT, "987654")
        assertTrue(p.check(LockKind.APP, "1234"))
        assertFalse(p.check(LockKind.APP, "987654"))
        assertTrue(p.check(LockKind.VAULT, "987654"))
        assertEquals(6, p.length(LockKind.VAULT))
        val raw = ctx.getSharedPreferences("locks", 0).all.values.joinToString()
        assertFalse(raw.contains("1234") || raw.contains("987654"))
        p.remove(LockKind.APP)
        assertFalse(p.state.value.appLock)
        assertTrue(p.state.value.vaultLock)
    }

    @Test fun locksOutAfterFiveMistakes() {
        val p = PinStore(ctx)
        p.set(LockKind.VAULT, "2580")
        repeat(5) { assertFalse(p.check(LockKind.VAULT, "0000")) }
        assertTrue(p.lockedFor(LockKind.VAULT) > 0)
        assertFalse(p.check(LockKind.VAULT, "2580")) // even the right PIN waits
    }
}
