package app.cleanweb.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.cleanweb.AppGraph
import app.cleanweb.R
import app.cleanweb.security.LockKind

private sealed interface PinFlow {
    data class Create(val kind: LockKind) : PinFlow
    data class TurnOff(val kind: LockKind) : PinFlow
    data class ChangeVerify(val kind: LockKind) : PinFlow
}

/** "Security" settings: separate PINs for the app and for the downloads folder, plus fingerprint. */
@Composable
fun SecuritySection() {
    val ctx = LocalContext.current
    val pins = remember { AppGraph.get(ctx).pins }
    val s by pins.state.collectAsStateWithLifecycle()
    var flow by remember { mutableStateOf<PinFlow?>(null) }
    val c = Cw.colors

    SectionLabel(stringResource(R.string.lock_section))
    NeuGroup {
        SwitchRow(stringResource(R.string.lock_app_switch), stringResource(R.string.lock_app_hint), s.appLock) { on ->
            flow = if (on) PinFlow.Create(LockKind.APP) else PinFlow.TurnOff(LockKind.APP)
        }
        if (s.appLock) {
            RowDivider()
            NeuRow(stringResource(R.string.lock_change_app), onClick = { flow = PinFlow.ChangeVerify(LockKind.APP) }) {
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = c.textMuted)
            }
        }
        RowDivider()
        SwitchRow(stringResource(R.string.lock_vault_switch), stringResource(R.string.lock_vault_hint), s.vaultLock) { on ->
            flow = if (on) PinFlow.Create(LockKind.VAULT) else PinFlow.TurnOff(LockKind.VAULT)
        }
        if (s.vaultLock) {
            RowDivider()
            NeuRow(stringResource(R.string.lock_change_vault), onClick = { flow = PinFlow.ChangeVerify(LockKind.VAULT) }) {
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = c.textMuted)
            }
        }
        if ((s.appLock || s.vaultLock) && biometricAvailable(ctx)) {
            RowDivider()
            SwitchRow(stringResource(R.string.lock_bio_switch), stringResource(R.string.lock_bio_hint), s.biometric) { pins.setBiometric(it) }
        }
    }
    if (s.appLock) ForgotPinNote(LockKind.APP)
    if (s.vaultLock) ForgotPinNote(LockKind.VAULT)

    flow?.let { f ->
        // Full-screen keypad above the settings.
        Dialog(onDismissRequest = { flow = null }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            Column {
                when (f) {
                    is PinFlow.Create -> SetPinScreen(f.kind, onDone = { flow = null }, onCancel = { flow = null })
                    is PinFlow.TurnOff -> VerifyPinScreen(f.kind, onOk = { pins.remove(f.kind); flow = null }, onCancel = { flow = null })
                    is PinFlow.ChangeVerify -> VerifyPinScreen(f.kind, onOk = { flow = PinFlow.Create(f.kind) }, onCancel = { flow = null })
                }
            }
        }
    }
}
