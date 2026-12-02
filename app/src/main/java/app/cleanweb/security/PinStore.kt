package app.cleanweb.security

import android.content.Context
import android.util.Base64
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/** Which lock: the whole app, or only the downloads folder. */
enum class LockKind { APP, VAULT }

data class LockSettings(val appLock: Boolean, val vaultLock: Boolean, val biometric: Boolean)

/**
 * PIN codes for the app and for the downloads folder. Only a salted PBKDF2 hash is stored.
 * After 5 wrong tries input is blocked for 30 s, doubling with every further mistake.
 */
class PinStore(context: Context) {
    private val prefs = context.getSharedPreferences("locks", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(read())
    val state: StateFlow<LockSettings> = _state.asStateFlow()

    private fun read() = LockSettings(
        appLock = prefs.contains(key(LockKind.APP, "hash")),
        vaultLock = prefs.contains(key(LockKind.VAULT, "hash")),
        biometric = prefs.getBoolean("biometric", false),
    )

    private fun key(kind: LockKind, name: String) = "${kind.name.lowercase()}_$name"

    fun isSet(kind: LockKind) = prefs.contains(key(kind, "hash"))

    /** Number of digits, so the keypad can check as soon as the last one is typed. */
    fun length(kind: LockKind) = prefs.getInt(key(kind, "len"), 0)

    /** Slow on purpose (~0.1–0.3 s): call off the main thread. */
    fun set(kind: LockKind, pin: String) {
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        prefs.edit()
            .putString(key(kind, "salt"), b64(salt))
            .putString(key(kind, "hash"), b64(hash(pin, salt)))
            .putInt(key(kind, "len"), pin.length)
            .putInt(key(kind, "fails"), 0)
            .putLong(key(kind, "until"), 0)
            .commit()
        _state.value = read()
    }

    fun remove(kind: LockKind) {
        prefs.edit().remove(key(kind, "salt")).remove(key(kind, "hash")).remove(key(kind, "len")).remove(key(kind, "fails")).remove(key(kind, "until")).commit()
        if (!isSet(LockKind.APP) && !isSet(LockKind.VAULT)) prefs.edit().putBoolean("biometric", false).commit()
        _state.value = read()
    }

    fun setBiometric(on: Boolean) {
        prefs.edit().putBoolean("biometric", on).apply()
        _state.value = read()
    }

    /** Milliseconds until input is allowed again (0 = now). */
    fun lockedFor(kind: LockKind): Long = (prefs.getLong(key(kind, "until"), 0) - System.currentTimeMillis()).coerceAtLeast(0)

    /** Slow on purpose: call off the main thread. */
    fun check(kind: LockKind, pin: String): Boolean {
        if (lockedFor(kind) > 0) return false
        val salt = prefs.getString(key(kind, "salt"), null)?.let(::unb64) ?: return false
        val expected = prefs.getString(key(kind, "hash"), null)?.let(::unb64) ?: return false
        val ok = MessageDigest.isEqual(expected, hash(pin, salt))
        if (ok) {
            prefs.edit().putInt(key(kind, "fails"), 0).putLong(key(kind, "until"), 0).apply()
        } else {
            val fails = prefs.getInt(key(kind, "fails"), 0) + 1
            val e = prefs.edit().putInt(key(kind, "fails"), fails)
            if (fails >= 5) e.putLong(key(kind, "until"), System.currentTimeMillis() + 30_000L * (1L shl (fails - 5).coerceAtMost(6)))
            e.apply()
        }
        return ok
    }

    companion object {
        const val MIN_LENGTH = 4
        const val MAX_LENGTH = 8

        fun hash(pin: String, salt: ByteArray): ByteArray {
            val spec = PBEKeySpec(pin.toCharArray(), salt, 120_000, 256)
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        }

        private fun b64(b: ByteArray) = Base64.encodeToString(b, Base64.NO_WRAP)
        private fun unb64(s: String) = Base64.decode(s, Base64.NO_WRAP)
    }
}
