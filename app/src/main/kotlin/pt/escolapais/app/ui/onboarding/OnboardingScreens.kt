package pt.escolapais.app.ui.onboarding

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.Restaurant
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import pt.escolapais.core.result.ConnectorResult
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.text.KeyboardOptions
import pt.escolapais.app.BuildConfig
import pt.escolapais.app.R
import pt.escolapais.app.ui.common.ErrorKind
import pt.escolapais.app.ui.common.kind
import pt.escolapais.app.ui.common.openUrl
import pt.escolapais.app.ui.common.portalRes
import pt.escolapais.app.ui.components.EmptyState
import pt.escolapais.app.ui.components.SourceChip
import pt.escolapais.app.ui.components.StudentAvatar
import pt.escolapais.app.ui.components.StatusPill
import pt.escolapais.app.ui.components.ToneIcon
import pt.escolapais.app.ui.components.Tone
import pt.escolapais.app.ui.components.fullName
import pt.escolapais.core.matching.MatchConfidence
import pt.escolapais.core.matching.PendingLink
import pt.escolapais.core.model.Source
import pt.escolapais.core.result.ConnectorError

const val REPO_URL = "https://github.com/PJFonseca/escola-pais"
private const val SIGA_URL = "https://siga.edubox.pt/"

// ---------- 1. Boas-vindas ----------

@Composable
fun WelcomeScreen(onStart: () -> Unit, onTryDemo: (() -> Unit)? = null, onReceive: (() -> Unit)? = null) {
    var help by rememberSaveable { mutableStateOf(false) }
    OnboardingScaffold(
        title = stringResource(R.string.welcome_title), onBack = null,
        actions = {
            Button(onClick = onStart, Modifier.fillMaxWidth().heightIn(min = 56.dp)) { Text(stringResource(R.string.welcome_start)) }
            if (onReceive != null) {
                OutlinedButton(onClick = onReceive, Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(stringResource(R.string.welcome_receive)) }
            }
            TextButton(onClick = { help = true }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.welcome_how)) }
            if (onTryDemo != null) TextButton(onClick = onTryDemo, Modifier.fillMaxWidth()) { Text(stringResource(R.string.welcome_try_demo)) }
        },
    ) {
        Surface(shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.size(72.dp)) {
            Icon(Icons.Outlined.School, null, Modifier.padding(16.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer)
        }
        Text(stringResource(R.string.welcome_text), style = MaterialTheme.typography.bodyLarge)
    }
    if (help) {
        AlertDialog(
            onDismissRequest = { help = false },
            title = { Text(stringResource(R.string.welcome_how)) },
            text = { Text(stringResource(R.string.welcome_how_text)) },
            confirmButton = { TextButton(onClick = { help = false }) { Text(stringResource(R.string.action_ok)) } },
        )
    }
}

// ---------- 2. Aviso não oficial e privacidade ----------

@Composable
fun PrivacyScreen(onBack: () -> Unit, onContinue: () -> Unit) {
    var accepted by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current
    OnboardingScaffold(
        title = stringResource(R.string.privacy_title), onBack = onBack, step = 1,
        actions = {
            Button(onClick = onContinue, enabled = accepted, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
                Text(stringResource(R.string.action_continue))
            }
        },
    ) {
        InfoBlock(Icons.Outlined.Info, stringResource(R.string.unofficial_text))
        InfoBlock(Icons.Outlined.Lock, stringResource(R.string.privacy_text))
        Text(stringResource(R.string.privacy_direct), style = MaterialTheme.typography.bodyLarge)
        TextButton(onClick = { context.openUrl(REPO_URL) }) { Text(stringResource(R.string.privacy_open_source)) }
        Row(
            Modifier.fillMaxWidth().heightIn(min = 56.dp)
                .toggleable(value = accepted, role = Role.Checkbox, onValueChange = { accepted = it }),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Checkbox(checked = accepted, onCheckedChange = null)
            Text(stringResource(R.string.privacy_accept), style = MaterialTheme.typography.bodyLarge)
        }
    }
}

@Composable
private fun InfoBlock(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String) {
    Row(
        Modifier.fillMaxWidth().semantics(mergeDescendants = true) { },
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(icon, null, Modifier.size(24.dp), tint = MaterialTheme.colorScheme.primary)
        Text(text, style = MaterialTheme.typography.bodyLarge)
    }
}

// ---------- 3. Escolher plataformas ----------

@Composable
fun PlatformsScreen(
    accounts: AccountsUiState,
    onBack: () -> Unit,
    onAdd: (Source) -> Unit,
    onContinue: () -> Unit,
    showSteps: Boolean = true,
    continueLabel: String = stringResource(R.string.action_continue),
) {
    var help by rememberSaveable { mutableStateOf(false) }
    OnboardingScaffold(
        title = stringResource(R.string.platforms_title), onBack = onBack, step = if (showSteps) 2 else null,
        actions = {
            Button(
                onClick = onContinue, enabled = accounts.connected.isNotEmpty(),
                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
            ) { Text(continueLabel) }
        },
    ) {
        Text(stringResource(R.string.platforms_subtitle), style = MaterialTheme.typography.bodyLarge)
        PlatformCard(
            Icons.Outlined.Restaurant, stringResource(R.string.platform_siga_title), stringResource(R.string.platform_siga_text),
            accounts.isConnected(Source.SIGA),
        ) { onAdd(Source.SIGA) }
        PlatformCard(
            Icons.Outlined.School, stringResource(R.string.platform_inovar_title), stringResource(R.string.platform_inovar_text),
            accounts.isConnected(Source.INOVAR),
        ) { onAdd(Source.INOVAR) }
        TextButton(onClick = { help = true }) { Text(stringResource(R.string.platforms_help_link)) }
    }
    if (help) {
        AlertDialog(
            onDismissRequest = { help = false },
            title = { Text(stringResource(R.string.platforms_help_link)) },
            text = { Text(stringResource(R.string.platforms_help_text)) },
            confirmButton = { TextButton(onClick = { help = false }) { Text(stringResource(R.string.action_ok)) } },
        )
    }
}

@Composable
private fun PlatformCard(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    text: String,
    connected: Boolean,
    onAdd: () -> Unit,
) {
    Card(
        Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, null, tint = MaterialTheme.colorScheme.primary)
                Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
            }
            Text(text, style = MaterialTheme.typography.bodyMedium)
            if (connected) {
                StatusPill(Icons.Outlined.CheckCircle, stringResource(R.string.platform_connected), Tone.Success)
            } else {
                FilledTonalButton(onClick = onAdd, Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.action_add)) }
            }
        }
    }
}

// ---------- 4. Login ----------

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LoginScreen(
    source: Source,
    phase: LoginPhase,
    onBack: () -> Unit,
    agrupamentos: List<Agrupamento> = emptyList(),
    onVerifyPortal: suspend (String) -> ConnectorResult<String> = { ConnectorResult.failure(ConnectorError.Unexpected("")) },
    onSubmit: (portal: String, username: String, password: String) -> Unit,
    onDone: () -> Unit,
    onCaptcha: (url: String?) -> Unit,
) {
    var portal by rememberSaveable { mutableStateOf("") }
    var portalName by rememberSaveable { mutableStateOf<String?>(null) }
    var manual by rememberSaveable { mutableStateOf(false) }
    var manualText by rememberSaveable { mutableStateOf("") }
    var picking by rememberSaveable { mutableStateOf(false) }
    var verifying by remember { mutableStateOf(false) }
    var verifyError by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    var username by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    var showPassword by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current
    val working = phase is LoginPhase.Working
    val problem = (phase as? LoginPhase.Failed)?.problem
    val canSubmit = !working && username.isNotBlank() && password.isNotEmpty() && (source == Source.SIGA || (portal.isNotBlank() && portalName != null))

    LaunchedEffect(phase) { if (phase is LoginPhase.Done) onDone() }

    OnboardingScaffold(
        title = stringResource(if (source == Source.SIGA) R.string.login_siga_title else R.string.login_inovar_title),
        onBack = if (working) null else onBack,
        actions = {
            Button(
                onClick = { onSubmit(portal, username, password) }, enabled = canSubmit,
                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
            ) { Text(stringResource(R.string.login_enter)) }
            if (source == Source.SIGA) {
                TextButton(onClick = { context.openUrl(SIGA_URL) }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.login_forgot)) }
            }
        },
    ) {
        Text(
            stringResource(if (source == Source.SIGA) R.string.login_siga_text else R.string.login_inovar_text),
            style = MaterialTheme.typography.bodyLarge,
        )
        if (source == Source.INOVAR) {
            if (!manual) {
                AgrupamentoField(
                    selectedName = portalName, enabled = !working,
                    isError = problem == LoginProblem.InvalidPortal, onClick = { picking = true },
                )
            } else {
                Text(stringResource(R.string.agr_manual_text), style = MaterialTheme.typography.bodyMedium)
                OutlinedTextField(
                    value = manualText,
                    onValueChange = { manualText = it; portal = ""; portalName = null; verifyError = false },
                    singleLine = true, enabled = !working,
                    label = { Text(stringResource(R.string.login_portal_label)) },
                    supportingText = { Text(stringResource(R.string.login_portal_hint)) },
                    isError = problem == LoginProblem.InvalidPortal || verifyError,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedButton(
                    onClick = {
                        verifying = true; verifyError = false
                        scope.launch {
                            val r = onVerifyPortal(manualText.trim())
                            verifying = false
                            val name = r.getOrNull()
                            if (name != null) { portal = manualText.trim(); portalName = name } else verifyError = true
                        }
                    },
                    enabled = !working && !verifying && manualText.isNotBlank(),
                    modifier = Modifier.heightIn(min = 48.dp),
                ) { Text(stringResource(R.string.agr_manual_verify)) }
                Column(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
                    when {
                        verifying -> Text(stringResource(R.string.agr_manual_checking), style = MaterialTheme.typography.bodyMedium)
                        portalName != null -> Text(
                            stringResource(R.string.agr_manual_found, portalName.orEmpty()),
                            style = MaterialTheme.typography.titleMedium,
                        )
                        verifyError -> ErrorText(stringResource(R.string.agr_manual_error))
                    }
                }
                TextButton(
                    onClick = { manual = false; portal = ""; portalName = null; verifyError = false },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) { Text(stringResource(R.string.agr_manual_back_to_list)) }
            }
            if (picking) {
                AgrupamentoPickerDialog(
                    agrupamentos = agrupamentos,
                    onPick = { portal = it.host; portalName = it.name; picking = false },
                    onManual = { picking = false; manual = true; portal = ""; portalName = null },
                    onDismiss = { picking = false },
                )
            }
        }
        OutlinedTextField(
            value = username, onValueChange = { username = it }, singleLine = true, enabled = !working,
            label = { Text(stringResource(R.string.login_username)) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Next),
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = password, onValueChange = { password = it }, singleLine = true, enabled = !working,
            label = { Text(stringResource(R.string.login_password)) },
            visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
            trailingIcon = {
                IconButton(onClick = { showPassword = !showPassword }) {
                    Icon(
                        if (showPassword) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                        stringResource(if (showPassword) R.string.login_hide_password else R.string.login_show_password),
                    )
                }
            },
            modifier = Modifier.fillMaxWidth(),
        )
        Column(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
            if (working) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 3.dp)
                    Column {
                        Text(stringResource(R.string.login_working), style = MaterialTheme.typography.titleMedium)
                        Text(
                            stringResource(R.string.login_working_step, stringResource(source.portalRes())),
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            if (problem != null) LoginProblemView(source, problem, onCaptcha)
        }
    }
}

@Composable
private fun LoginProblemView(source: Source, problem: LoginProblem, onCaptcha: (String?) -> Unit) {
    val portal = stringResource(source.portalRes())
    when (problem) {
        LoginProblem.InvalidPortal -> ErrorText(stringResource(R.string.login_error_portal))
        is LoginProblem.Connector -> when (val e = problem.error) {
            is ConnectorError.AuthFailed -> ErrorText(stringResource(R.string.login_error_credentials))
            is ConnectorError.CaptchaRequired -> EmptyState(
                Icons.Outlined.Info, stringResource(R.string.error_captcha_title), compact = true, tone = Tone.Warning,
                text = stringResource(R.string.error_captcha_text),
                actionLabel = stringResource(R.string.error_captcha_action), onAction = { onCaptcha(e.webLoginUrl) },
            )
            else -> when (e.kind()) {
                ErrorKind.OFFLINE -> ErrorText(stringResource(R.string.error_offline_title) + ". " + stringResource(R.string.error_offline_text))
                ErrorKind.PORTAL_DOWN -> ErrorText(stringResource(R.string.error_portal_title, portal) + ". " + stringResource(R.string.error_portal_text))
                ErrorKind.ACTION_ON_SITE -> ErrorText(stringResource(R.string.error_site_title, portal) + ". " + stringResource(R.string.error_site_text))
                else -> ErrorText(stringResource(R.string.login_error_generic))
            }
        }
    }
}

@Composable
private fun ErrorText(text: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ToneIcon(Icons.Outlined.Info, Tone.Danger, size = 24)
        Text(text, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.error)
    }
}

// ---------- 5. Confirmar educandos ----------

@Composable
fun LinkingScreen(
    state: LinkingUiState,
    colorIndex: (String) -> Int,
    onBack: () -> Unit,
    onConfirm: (candidateKey: String, studentId: String) -> Unit,
    onCreateNew: (candidateKey: String) -> Unit,
    onContinue: () -> Unit,
    showSteps: Boolean = true,
) {
    OnboardingScaffold(
        title = stringResource(if (state.pending.isEmpty()) R.string.linking_done_title else R.string.linking_title),
        onBack = onBack, step = if (showSteps) 3 else null,
        actions = {
            Button(
                onClick = onContinue, enabled = state.pending.isEmpty() && !state.busy && state.students.isNotEmpty(),
                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
            ) { Text(stringResource(R.string.action_continue)) }
        },
    ) {
        if (state.pending.isEmpty() && state.students.isEmpty()) {
            Text(stringResource(R.string.linking_none), style = MaterialTheme.typography.bodyLarge)
        }
        state.pending.forEach { p -> PendingLinkCard(p, state.busy, onConfirm, onCreateNew) }
        if (state.pending.isEmpty()) {
            state.students.forEach { s ->
                Row(
                    Modifier.fillMaxWidth().semantics(mergeDescendants = true) { },
                    horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
                ) {
                    StudentAvatar(s.fullName(), colorIndex(s.id), photoBase64 = s.photoBase64)
                    Column(Modifier.weight(1f)) {
                        Text(s.displayName, style = MaterialTheme.typography.titleMedium)
                        Row { s.sources.forEach { SourceChip(it) } }
                    }
                }
            }
            Text(stringResource(R.string.linking_fix_later), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PendingLinkCard(
    p: PendingLink,
    busy: Boolean,
    onConfirm: (String, String) -> Unit,
    onCreateNew: (String) -> Unit,
) {
    val c = p.candidate
    val detail = listOfNotNull(c.gradeLabel, c.schoolName).joinToString(" · ")
    val suggestions = p.suggestions.take(2)
    Card(
        Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                StudentAvatar(c.fullName, 0, photoBase64 = c.photoBase64)
                Column(Modifier.weight(1f)) {
                    Text(c.fullName, style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
                    if (detail.isNotBlank()) Text(detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                SourceChip(c.source)
            }
            if (suggestions.isEmpty()) {
                Text(stringResource(R.string.linking_new_text), style = MaterialTheme.typography.bodyMedium)
                Button(onClick = { onCreateNew(c.key) }, enabled = !busy, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.linking_add, c.fullName.substringBefore(' ')))
                }
            } else {
                suggestions.forEachIndexed { i, s ->
                    Text(
                        stringResource(R.string.linking_question, s.student.displayName),
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    val label = stringResource(R.string.linking_yes)
                    // Nunca liga sozinho: a sugestão mais provável só vem realçada.
                    if (s.confidence == MatchConfidence.HIGH && i == 0) {
                        Button(onClick = { onConfirm(c.key, s.student.id) }, enabled = !busy, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(label) }
                    } else {
                        OutlinedButton(onClick = { onConfirm(c.key, s.student.id) }, enabled = !busy, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(label) }
                    }
                }
                TextButton(onClick = { onCreateNew(c.key) }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.linking_no), textAlign = TextAlign.Center)
                }
            }
        }
    }
}

// ---------- 6. Notificações (opcional) ----------

@Composable
fun NotificationsScreen(onBack: () -> Unit, onFinish: () -> Unit) {
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { onFinish() }
    OnboardingScaffold(
        title = stringResource(R.string.notif_title), onBack = onBack, step = 4,
        actions = {
            Button(
                onClick = {
                    if (Build.VERSION.SDK_INT >= 33) launcher.launch(Manifest.permission.POST_NOTIFICATIONS) else onFinish()
                },
                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
            ) { Text(stringResource(R.string.notif_enable)) }
            TextButton(onClick = onFinish, Modifier.fillMaxWidth()) { Text(stringResource(R.string.notif_not_now)) }
        },
    ) {
        Icon(Icons.Outlined.NotificationsActive, null, Modifier.size(48.dp), tint = MaterialTheme.colorScheme.primary)
        Text(stringResource(R.string.notif_text), style = MaterialTheme.typography.bodyLarge)
        Text(stringResource(R.string.notif_example), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
