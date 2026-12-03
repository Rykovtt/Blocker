package app.cleanweb.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.cleanweb.AppGraph
import app.cleanweb.R
import app.cleanweb.security.LockKind

/** "Security" settings: separate PINs for the app and for the downloads folder, plus fingerprint. */
@Composable
fun SecuritySection() {
    val ctx = LocalContext.current
    val pins = remember { AppGraph.get(ctx).pins }
    val s by pins.state.collectAsStateWithLifecycle()
    fun flow(mode: PinActivity.Mode, kind: LockKind) = ctx.startActivity(PinActivity.intent(ctx, mode, kind))
    val c = Cw.colors

    SectionLabel(stringResource(R.string.lock_section))
    NeuGroup {
        SwitchRow(stringResource(R.string.lock_app_switch), stringResource(R.string.lock_app_hint), s.appLock) { on ->
            flow(if (on) PinActivity.Mode.CREATE else PinActivity.Mode.TURN_OFF, LockKind.APP)
        }
        if (s.appLock) {
            RowDivider()
            NeuRow(stringResource(R.string.lock_change_app), onClick = { flow(PinActivity.Mode.CHANGE, LockKind.APP) }) {
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = c.textMuted)
            }
        }
        RowDivider()
        SwitchRow(stringResource(R.string.lock_vault_switch), stringResource(R.string.lock_vault_hint), s.vaultLock) { on ->
            flow(if (on) PinActivity.Mode.CREATE else PinActivity.Mode.TURN_OFF, LockKind.VAULT)
        }
        if (s.vaultLock) {
            RowDivider()
            NeuRow(stringResource(R.string.lock_change_vault), onClick = { flow(PinActivity.Mode.CHANGE, LockKind.VAULT) }) {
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
}
