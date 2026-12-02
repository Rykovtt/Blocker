package app.cleanweb.ui

import android.content.Context
import android.content.pm.PackageManager
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.cleanweb.AppGraph
import app.cleanweb.R
import app.cleanweb.security.AppLock
import app.cleanweb.security.LockKind
import app.cleanweb.security.PinStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/**
 * Shows [content] only after the PIN for [kind] is entered (when one is set).
 * The folder lock also requires the app lock to be open first.
 */
@Composable
fun LockGate(kind: LockKind, onCancel: (() -> Unit)? = null, content: @Composable () -> Unit) {
    val ctx = LocalContext.current
    val pins = remember { AppGraph.get(ctx).pins }
    val settings by pins.state.collectAsStateWithLifecycle()
    val appOpen by AppLock.appOpen.collectAsStateWithLifecycle()
    val vaultOpen by AppLock.vaultOpen.collectAsStateWithLifecycle()
    when {
        settings.appLock && !appOpen -> UnlockScreen(LockKind.APP, onCancel)
        kind == LockKind.VAULT && settings.vaultLock && !vaultOpen -> UnlockScreen(LockKind.VAULT, onCancel)
        else -> content()
    }
}

/** Asks for the current PIN of [kind] (to turn a lock off or change it); biometrics allowed. */
@Composable
fun VerifyPinScreen(kind: LockKind, onOk: () -> Unit, onCancel: () -> Unit) = UnlockScreen(kind, onCancel, onOk)

@Composable
private fun UnlockScreen(kind: LockKind, onCancel: (() -> Unit)?, onOk: (() -> Unit)? = null) {
    val ctx = LocalContext.current
    val pins = remember { AppGraph.get(ctx).pins }
    val settings by pins.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var error by remember { mutableStateOf<String?>(null) }
    var checking by remember { mutableStateOf(false) }
    var waitUntil by remember { mutableLongStateOf(System.currentTimeMillis() + pins.lockedFor(kind)) }
    val canBio = settings.biometric && biometricAvailable(ctx)
    val bioTitle = stringResource(if (kind == LockKind.APP) R.string.lock_title_app else R.string.lock_title_vault)
    val bioCancel = stringResource(R.string.lock_use_pin)

    val success = { if (onOk != null) onOk() else AppLock.unlock(kind) }
    fun askBiometric() = showBiometric(ctx, bioTitle, bioCancel) { success() }
    LaunchedEffect(kind) { if (canBio) askBiometric() }

    PinPad(
        title = stringResource(if (kind == LockKind.APP) R.string.lock_title_app else R.string.lock_title_vault),
        subtitle = stringResource(R.string.lock_enter_pin),
        error = error,
        busy = checking,
        waitUntil = waitUntil,
        onBiometric = if (canBio) ::askBiometric else null,
        onCancel = onCancel,
        autoSubmitLength = pins.length(kind).takeIf { it >= PinStore.MIN_LENGTH } ?: PinStore.MIN_LENGTH,
    ) { pin, clear ->
        checking = true
        scope.launch {
            val ok = withContext(Dispatchers.Default) { pins.check(kind, pin) }
            checking = false
            if (ok) {
                success()
            } else {
                clear()
                val wait = pins.lockedFor(kind)
                waitUntil = System.currentTimeMillis() + wait
                error = ctx.getString(if (wait > 0) R.string.lock_too_many else R.string.lock_wrong)
            }
        }
    }
}

/** Two steps: enter a new PIN, then repeat it. [onDone] runs after the PIN is saved. */
@Composable
fun SetPinScreen(kind: LockKind, onDone: () -> Unit, onCancel: () -> Unit) {
    val ctx = LocalContext.current
    val pins = remember { AppGraph.get(ctx).pins }
    val scope = rememberCoroutineScope()
    var first by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    PinPad(
        title = stringResource(if (kind == LockKind.APP) R.string.lock_set_app else R.string.lock_set_vault),
        subtitle = stringResource(if (first == null) R.string.lock_new_pin else R.string.lock_repeat_pin),
        error = error,
        busy = saving,
        waitUntil = 0,
        onBiometric = null,
        onCancel = onCancel,
        submitLabel = stringResource(R.string.next),
    ) { pin, clear ->
        val f = first
        if (f == null) {
            first = pin
            error = null
            clear()
        } else if (f != pin) {
            first = null
            error = ctx.getString(R.string.lock_mismatch)
            clear()
        } else {
            saving = true
            scope.launch {
                withContext(Dispatchers.Default) { pins.set(kind, pin) }
                AppLock.unlock(kind)
                saving = false
                onDone()
            }
        }
    }
}

/** Kit-style keypad: round convex keys, dots for entered digits. */
@Composable
private fun PinPad(
    title: String,
    subtitle: String,
    error: String?,
    busy: Boolean,
    waitUntil: Long,
    onBiometric: (() -> Unit)?,
    onCancel: (() -> Unit)?,
    submitLabel: String? = null,
    autoSubmitLength: Int = 0,
    onSubmit: (pin: String, clear: () -> Unit) -> Unit,
) {
    val c = Cw.colors
    var pin by remember { mutableStateOf("") }
    val shake = remember { Animatable(0f) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(waitUntil) { while (now < waitUntil) { delay(500); now = System.currentTimeMillis() } }
    val waiting = now < waitUntil
    LaunchedEffect(error) {
        if (error != null) for (x in listOf(18f, -14f, 10f, -6f, 0f)) shake.animateTo(x)
    }
    val clear = { pin = "" }
    fun press(d: Char) {
        if (busy || waiting || pin.length >= PinStore.MAX_LENGTH) return
        pin += d
        // Unlocking submits on its own once the PIN could be complete; setting a PIN uses the button.
        if (submitLabel == null && pin.length == autoSubmitLength) onSubmit(pin, clear)
    }

    Column(
        Modifier.fillMaxSize().background(c.background).safeDrawingPadding().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (onCancel != null) NeuIconButton(onCancel, stringResource(R.string.back), Icons.AutoMirrored.Filled.ArrowBack)
        }
        Spacer(Modifier.weight(0.5f))
        IconTile(icon = Icons.Filled.Lock, size = 64.dp)
        Spacer(Modifier.height(20.dp))
        Text(title, style = MaterialTheme.typography.headlineSmall, color = c.text, textAlign = TextAlign.Center)
        Spacer(Modifier.height(6.dp))
        Text(
            when {
                waiting -> stringResource(R.string.lock_wait, ((waitUntil - now) / 1000 + 1).toInt())
                error != null -> error
                else -> subtitle
            },
            style = MaterialTheme.typography.bodyMedium,
            color = if (error != null || waiting) c.blocked else c.textMuted,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(24.dp))
        Row(
            Modifier.offset { IntOffset(shake.value.roundToInt(), 0) }.height(20.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val shown = if (autoSubmitLength > 0) autoSubmitLength else maxOf(PinStore.MIN_LENGTH, pin.length)
            repeat(shown) { i ->
                Box(
                    Modifier.size(14.dp).clip(CircleShape)
                        .background(if (i < pin.length) c.accentHorizontal else androidx.compose.ui.graphics.Brush.linearGradient(listOf(c.track, c.track))),
                )
            }
        }
        Spacer(Modifier.weight(0.5f))
        val rows = listOf("123", "456", "789")
        for (r in rows) {
            Row(horizontalArrangement = Arrangement.spacedBy(24.dp), modifier = Modifier.padding(vertical = 10.dp)) {
                r.forEach { d -> Key(d.toString()) { press(d) } }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(24.dp), verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 10.dp)) {
            Box(Modifier.size(72.dp), contentAlignment = Alignment.Center) {
                if (onBiometric != null) {
                    Box(Modifier.size(72.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onBiometric), contentAlignment = Alignment.Center) {
                        Icon(painterResource(R.drawable.ic_fingerprint), stringResource(R.string.lock_fingerprint), tint = c.accentEnd, modifier = Modifier.size(34.dp))
                    }
                }
            }
            Key("0") { press('0') }
            Box(
                Modifier.size(72.dp).clip(CircleShape).clickable(role = Role.Button) { if (pin.isNotEmpty()) pin = pin.dropLast(1) },
                contentAlignment = Alignment.Center,
            ) { Icon(painterResource(R.drawable.ic_backspace), stringResource(R.string.lock_erase), tint = c.textMuted, modifier = Modifier.size(28.dp)) }
        }
        Spacer(Modifier.height(16.dp))
        if (submitLabel != null) {
            GradientButton(submitLabel, { onSubmit(pin, clear) }, Modifier.fillMaxWidth(), enabled = pin.length >= PinStore.MIN_LENGTH && !busy)
        } else {
            Box(Modifier.height(54.dp))
        }
    }
}

@Composable
private fun Key(label: String, onClick: () -> Unit) {
    val c = Cw.colors
    Box(
        Modifier.size(72.dp).neu(c, 36.dp, elevation = 6.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Text(label, style = MaterialTheme.typography.headlineSmall, color = c.text) }
}

fun biometricAvailable(context: Context): Boolean {
    if (Build.VERSION.SDK_INT >= 29) {
        val bm = context.getSystemService(BiometricManager::class.java) ?: return false
        @Suppress("DEPRECATION")
        return bm.canAuthenticate() == BiometricManager.BIOMETRIC_SUCCESS
    }
    return context.packageManager.hasSystemFeature(PackageManager.FEATURE_FINGERPRINT)
}

/** System fingerprint / face dialog. [onSuccess] runs on the main thread. */
fun showBiometric(context: Context, title: String, cancel: String, onSuccess: () -> Unit) {
    if (!biometricAvailable(context)) return
    val executor = context.mainExecutor
    runCatching {
        BiometricPrompt.Builder(context)
            .setTitle(title)
            .setNegativeButton(cancel, executor) { _, _ -> }
            .build()
            .authenticate(CancellationSignal(), executor, object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult?) = onSuccess()
            })
    }
}

/** Small explanation shown under lock settings. */
@Composable
fun ForgotPinNote(kind: LockKind) {
    Text(
        stringResource(if (kind == LockKind.APP) R.string.lock_forgot_app else R.string.lock_forgot_vault),
        style = MaterialTheme.typography.bodySmall,
        color = Cw.colors.textMuted,
        modifier = Modifier.padding(horizontal = 28.dp, vertical = 4.dp),
    )
}
