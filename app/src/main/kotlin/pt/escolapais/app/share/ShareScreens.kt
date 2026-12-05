package pt.escolapais.app.share

import android.Manifest
import android.app.KeyguardManager
import android.content.Context
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal
import android.view.WindowManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import kotlinx.coroutines.delay
import pt.escolapais.app.R
import pt.escolapais.app.di.findActivity
import pt.escolapais.app.di.appViewModel
import pt.escolapais.app.ui.components.StatusBanner
import pt.escolapais.app.ui.components.StatusPill
import pt.escolapais.app.ui.components.Tone
import pt.escolapais.app.ui.onboarding.OnboardingScaffold
import pt.escolapais.core.model.Source

// ---------- Peças comuns ----------

/** Impede capturas de ecrã e a pré-visualização nas apps recentes enquanto o ecrã estiver visível. */
@Composable
fun SecureWindow() {
    val context = LocalContext.current
    DisposableEffect(context) {
        val window = findActivity(context)?.window
        window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        onDispose { window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) }
    }
}

/** Abre o leitor de QR (ZXing, sem serviços Google). A permissão da câmara é pedida pelo leitor só quando abre. */
@Composable
fun rememberQrScanner(onResult: (String) -> Unit): () -> Unit {
    val context = LocalContext.current
    val prompt = stringResource(R.string.share_scan_prompt)
    val launcher = rememberLauncherForActivityResult(ScanContract()) { result ->
        // Android 13+: a permissão da câmara é largada quando a app fechar (só é precisa durante a leitura).
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            runCatching { context.revokeSelfPermissionOnKill(Manifest.permission.CAMERA) }
        }
        result.contents?.let(onResult)
    }
    return {
        launcher.launch(
            ScanOptions()
                .setDesiredBarcodeFormats(ScanOptions.QR_CODE)
                .setPrompt(prompt)
                .setBeepEnabled(false)
                .setOrientationLocked(false),
        )
    }
}

/** Desenha um QR (correção de erros M, margem 2). */
@Composable
fun QrCode(text: String, modifier: Modifier = Modifier) {
    val matrix = remember(text) {
        QRCodeWriter().encode(
            text, BarcodeFormat.QR_CODE, 0, 0,
            mapOf(EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M, EncodeHintType.MARGIN to 2),
        )
    }
    val description = stringResource(R.string.qr_description)
    // Sempre preto sobre branco (também no tema escuro): os leitores precisam de contraste.
    Canvas(
        modifier.widthIn(max = 360.dp).fillMaxWidth().aspectRatio(1f).background(Color.White)
            .semantics { contentDescription = description },
    ) {
        val n = matrix.width
        val cell = size.minDimension / n
        for (y in 0 until n) for (x in 0 until n) {
            if (matrix[x, y]) drawRect(Color.Black, Offset(x * cell, y * cell), Size(cell + 0.5f, cell + 0.5f))
        }
    }
}

@Composable
private fun Countdown(expiresAtEpochSeconds: Long, onTick: () -> Unit) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis() / 1000) }
    LaunchedEffect(expiresAtEpochSeconds) {
        while (true) {
            now = System.currentTimeMillis() / 1000
            onTick()
            delay(1000)
        }
    }
    val left = (expiresAtEpochSeconds - now).coerceAtLeast(0)
    Text(
        stringResource(R.string.share_time_left, "%d:%02d".format(left / 60, left % 60)),
        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun BigCode(code: String) {
    Text(
        code.toList().joinToString(" "), style = MaterialTheme.typography.displayMedium.copy(fontWeight = FontWeight.Bold, letterSpacing = 4.sp),
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.fillMaxWidth().semantics { contentDescription = code.toList().joinToString(" ") },
    )
}

@Composable
internal fun accountLabel(source: Source, portal: String?): String = when (source) {
    Source.SIGA -> stringResource(R.string.account_siga)
    Source.INOVAR -> if (portal.isNullOrBlank()) stringResource(R.string.account_inovar) else stringResource(R.string.account_inovar_portal, portal)
}

/**
 * Pede o PIN/padrão/impressão digital do telemóvel. Sem bloqueio de ecrã configurado não há nada a pedir: segue.
 * Android 11+: BiometricPrompt do sistema (biometria ou credencial); antes: ecrã de confirmação do KeyguardManager.
 */
@Composable
private fun rememberDeviceAuth(onSuccess: () -> Unit, onFailure: () -> Unit): () -> Unit {
    val context = LocalContext.current
    val title = stringResource(R.string.share_unlock_title)
    val subtitle = stringResource(R.string.share_unlock_subtitle)
    val legacy = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (it.resultCode == android.app.Activity.RESULT_OK) onSuccess() else onFailure()
    }
    return remember(context) {
        {
            val keyguard = context.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
            if (!keyguard.isDeviceSecure) {
                onSuccess()
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                runCatching {
                BiometricPrompt.Builder(context)
                    .setTitle(title).setSubtitle(subtitle)
                    .setAllowedAuthenticators(
                        BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL,
                    )
                    .build()
                    .authenticate(
                        CancellationSignal(), context.mainExecutor,
                        object : BiometricPrompt.AuthenticationCallback() {
                            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult?) = onSuccess()
                            override fun onAuthenticationError(errorCode: Int, errString: CharSequence?) = onFailure()
                        },
                    )
                }.onFailure { onFailure() } // nunca fechar a app por causa do pedido de autenticação
            } else {
                @Suppress("DEPRECATION")
                val intent = keyguard.createConfirmDeviceCredentialIntent(title, subtitle)
                if (intent == null) onSuccess() else legacy.launch(intent)
            }
        }
    }
}

// ---------- Quem envia ----------

@Composable
fun SendShareScreen(onBack: () -> Unit, onDone: () -> Unit) {
    SecureWindow()
    val vm = appViewModel { SendShareViewModel(it.credentialVault, it.repository, it.settings, it.clock) }
    val state by vm.state.collectAsStateWithLifecycle()
    var authFailed by remember { mutableStateOf(false) }
    val auth = rememberDeviceAuth(onSuccess = { authFailed = false; vm.unlocked() }, onFailure = { authFailed = true })
    val scan = rememberQrScanner(vm::onScanned)
    val finish = { vm.clear(); onDone() }

    OnboardingScaffold(
        title = stringResource(R.string.share_title), onBack = { vm.clear(); onBack() },
        actions = {
            when (state.phase) {
                SendPhase.Locked -> Button(onClick = auth, Modifier.fillMaxWidth().heightIn(min = 56.dp)) { Text(stringResource(R.string.share_unlock)) }
                SendPhase.Choose -> Button(onClick = scan, enabled = state.canScan, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
                    Text(stringResource(R.string.share_scan))
                }
                is SendPhase.Confirm -> {
                    Button(onClick = vm::confirmCode, Modifier.fillMaxWidth().heightIn(min = 56.dp)) { Text(stringResource(R.string.share_confirm_same)) }
                    OutlinedButton(onClick = vm::rejectCode, Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(stringResource(R.string.share_confirm_different)) }
                }
                is SendPhase.Showing -> Button(onClick = finish, Modifier.fillMaxWidth().heightIn(min = 56.dp)) { Text(stringResource(R.string.action_done)) }
                SendPhase.Expired -> Button(onClick = vm::restart, Modifier.fillMaxWidth().heightIn(min = 56.dp)) { Text(stringResource(R.string.share_restart)) }
                SendPhase.NoAccounts -> Button(onClick = finish, Modifier.fillMaxWidth().heightIn(min = 56.dp)) { Text(stringResource(R.string.action_back)) }
            }
        },
    ) {
        state.notice?.let {
            StatusBanner(
                Icons.Outlined.ErrorOutline,
                stringResource(
                    when (it) {
                        SendNotice.NOT_A_SHARE_CODE -> R.string.share_notice_not_code
                        SendNotice.INVITE_EXPIRED -> R.string.share_notice_expired
                        SendNotice.CODES_DIFFER -> R.string.share_notice_differ
                    },
                ),
                tone = Tone.Warning, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
        when (val p = state.phase) {
            SendPhase.Locked -> {
                Text(stringResource(R.string.share_intro), style = MaterialTheme.typography.bodyLarge)
                StatusBanner(Icons.Outlined.WarningAmber, stringResource(R.string.share_warning), tone = Tone.Warning)
                if (authFailed) StatusBanner(Icons.Outlined.ErrorOutline, stringResource(R.string.share_unlock_failed), tone = Tone.Danger)
            }
            SendPhase.Choose -> {
                Text(stringResource(R.string.share_choose), style = MaterialTheme.typography.titleMedium)
                state.accounts.forEach { acc ->
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 56.dp)
                            .toggleable(value = acc.selected, role = Role.Checkbox, onValueChange = { vm.toggle(acc.accountKey) }),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Checkbox(checked = acc.selected, onCheckedChange = null)
                        Text(accountLabel(acc.source, acc.portal), style = MaterialTheme.typography.bodyLarge)
                    }
                }
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 56.dp)
                        .toggleable(value = state.includeStudents, role = Role.Switch, onValueChange = vm::setIncludeStudents),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.share_include_students), style = MaterialTheme.typography.bodyLarge)
                        Text(
                            stringResource(R.string.share_include_students_detail, state.studentCount),
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(checked = state.includeStudents, onCheckedChange = null)
                }
                StatusBanner(Icons.Outlined.WarningAmber, stringResource(R.string.share_warning), tone = Tone.Warning)
                Text(stringResource(R.string.share_step_scan), style = MaterialTheme.typography.bodyLarge)
            }
            is SendPhase.Confirm -> {
                Text(stringResource(R.string.share_confirm_title), style = MaterialTheme.typography.titleMedium)
                Text(stringResource(R.string.share_confirm_text), style = MaterialTheme.typography.bodyLarge)
                BigCode(p.code)
            }
            is SendPhase.Showing -> {
                Text(stringResource(R.string.share_show_text), style = MaterialTheme.typography.bodyLarge)
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { QrCode(p.qrText) }
                Countdown(p.expiresAtEpochSeconds, vm::tick)
            }
            SendPhase.Expired -> Text(stringResource(R.string.share_expired), style = MaterialTheme.typography.bodyLarge)
            SendPhase.NoAccounts -> Text(stringResource(R.string.share_no_accounts), style = MaterialTheme.typography.bodyLarge)
        }
    }
}

// ---------- Quem recebe ----------

/** [onFinished] recebe `true` se houver contas importadas com sucesso. */
@Composable
fun ReceiveShareScreen(onBack: () -> Unit, onFinished: (imported: Boolean) -> Unit) {
    SecureWindow()
    val vm = appViewModel {
        ReceiveShareViewModel(ShareImporter(it.repository, it.connectors, it.credentialVault, it.settings), it.clock)
    }
    val state by vm.state.collectAsStateWithLifecycle()
    val scan = rememberQrScanner(vm::onScanned)

    OnboardingScaffold(
        title = stringResource(R.string.receive_title),
        onBack = if (state.phase is ReceivePhase.Importing) null else onBack,
        actions = {
            when (val p = state.phase) {
                is ReceivePhase.Waiting -> Button(onClick = scan, Modifier.fillMaxWidth().heightIn(min = 56.dp)) { Text(stringResource(R.string.receive_scan)) }
                is ReceivePhase.Review -> {
                    Button(onClick = vm::confirmImport, Modifier.fillMaxWidth().heightIn(min = 56.dp)) { Text(stringResource(R.string.receive_import)) }
                    TextButton(onClick = vm::restart, Modifier.fillMaxWidth()) { Text(stringResource(R.string.action_cancel)) }
                }
                is ReceivePhase.Done -> Button(
                    onClick = { onFinished(p.report.accounts.any { it !is AccountImport.Failed }) },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
                ) { Text(stringResource(R.string.action_continue)) }
                ReceivePhase.Expired -> Button(onClick = vm::restart, Modifier.fillMaxWidth().heightIn(min = 56.dp)) { Text(stringResource(R.string.receive_new_code)) }
                ReceivePhase.Importing -> Unit
            }
        },
    ) {
        state.notice?.takeIf { state.phase is ReceivePhase.Waiting }?.let {
            StatusBanner(
                Icons.Outlined.ErrorOutline,
                stringResource(
                    when (it) {
                        ShareFailure.NOT_A_SHARE_CODE, ShareFailure.INVALID_CONTENT -> R.string.receive_notice_not_code
                        ShareFailure.DECRYPT_FAILED -> R.string.receive_notice_decrypt
                        ShareFailure.ALREADY_USED -> R.string.receive_notice_used
                        ShareFailure.UNSUPPORTED_VERSION -> R.string.receive_notice_version
                        ShareFailure.EXPIRED -> R.string.receive_expired
                    },
                ),
                tone = Tone.Warning, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
        when (val p = state.phase) {
            is ReceivePhase.Waiting -> {
                Text(stringResource(R.string.receive_intro), style = MaterialTheme.typography.bodyLarge)
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { QrCode(p.qrText) }
                Text(stringResource(R.string.receive_code), style = MaterialTheme.typography.titleMedium)
                BigCode(p.code)
                Text(stringResource(R.string.receive_code_hint), style = MaterialTheme.typography.bodyMedium)
                Countdown(p.expiresAtEpochSeconds, vm::tick)
            }
            is ReceivePhase.Review -> {
                Text(stringResource(R.string.receive_review_title), style = MaterialTheme.typography.titleMedium)
                Text(stringResource(R.string.receive_review_accounts), style = MaterialTheme.typography.labelLarge)
                p.summary.accounts.forEach { Text("• " + accountLabel(it.source, it.portal), style = MaterialTheme.typography.bodyLarge) }
                if (p.summary.studentNames.isNotEmpty()) {
                    Text(stringResource(R.string.receive_review_students), style = MaterialTheme.typography.labelLarge)
                    Text(p.summary.studentNames.joinToString(", "), style = MaterialTheme.typography.bodyLarge)
                }
                StatusBanner(Icons.Outlined.Info, stringResource(R.string.receive_review_text))
            }
            ReceivePhase.Importing -> Row(
                Modifier.fillMaxWidth().padding(vertical = 24.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                CircularProgressIndicator()
                Text(stringResource(R.string.receive_importing), style = MaterialTheme.typography.bodyLarge)
            }
            is ReceivePhase.Done -> {
                p.report.accounts.forEach { r ->
                    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(accountLabel(r.source, r.portal), style = MaterialTheme.typography.bodyLarge)
                        when (r) {
                            is AccountImport.Added -> StatusPill(Icons.Outlined.CheckCircle, stringResource(R.string.receive_added), Tone.Success)
                            is AccountImport.Updated -> StatusPill(Icons.Outlined.CheckCircle, stringResource(R.string.receive_updated), Tone.Success)
                            is AccountImport.Failed -> StatusPill(Icons.Outlined.ErrorOutline, stringResource(R.string.receive_failed), Tone.Danger)
                        }
                    }
                }
                if (p.report.studentsApplied > 0) {
                    Text(stringResource(R.string.receive_students_applied, p.report.studentsApplied), style = MaterialTheme.typography.bodyLarge)
                }
                if (p.report.accounts.any { it is AccountImport.Failed }) {
                    StatusBanner(Icons.Outlined.Info, stringResource(R.string.receive_failed_hint), tone = Tone.Warning)
                }
            }
            ReceivePhase.Expired -> Text(stringResource(R.string.receive_expired), style = MaterialTheme.typography.bodyLarge)
        }
    }
}
