package app.cleanweb.security

import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Which locks are open right now (in memory only).
 * Both close when CleanWeb has been in the background for [RELOCK_MS] (short trips such as
 * the share sheet don't count); the folder also closes when its screen is left or locked by hand.
 */
object AppLock {
    private const val RELOCK_MS = 30_000L

    private val _appOpen = MutableStateFlow(false)
    val appOpen: StateFlow<Boolean> = _appOpen.asStateFlow()

    private val _vaultOpen = MutableStateFlow(false)
    val vaultOpen: StateFlow<Boolean> = _vaultOpen.asStateFlow()

    private var backgroundSince = 0L

    fun install() {
        ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStop(owner: LifecycleOwner) {
                backgroundSince = System.currentTimeMillis()
            }

            override fun onStart(owner: LifecycleOwner) {
                if (backgroundSince > 0 && System.currentTimeMillis() - backgroundSince > RELOCK_MS) {
                    _appOpen.value = false
                    _vaultOpen.value = false
                }
            }
        })
    }

    fun unlock(kind: LockKind) {
        when (kind) {
            LockKind.APP -> _appOpen.value = true
            LockKind.VAULT -> _vaultOpen.value = true
        }
    }

    fun lockVault() { _vaultOpen.value = false }
}
