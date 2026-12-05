package pt.escolapais.app.ui.settings

import android.app.Activity
import kotlinx.coroutines.launch
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import pt.escolapais.app.BuildConfig
import pt.escolapais.app.DemoMode
import pt.escolapais.app.demo.DemoDependencies
import pt.escolapais.app.di.LocalAppDependencies
import pt.escolapais.app.R
import pt.escolapais.app.data.ThemeMode
import pt.escolapais.app.di.appViewModel
import pt.escolapais.app.ui.common.openUrl
import pt.escolapais.app.ui.common.portalRes
import pt.escolapais.app.ui.common.reportProblemUrl
import pt.escolapais.app.ui.components.StudentAvatar
import pt.escolapais.app.ui.components.StatusPill
import pt.escolapais.app.ui.components.Tone
import pt.escolapais.app.ui.components.fullName
import pt.escolapais.app.ui.onboarding.REPO_URL
import pt.escolapais.app.ui.theme.LocalDarkTheme
import pt.escolapais.app.ui.theme.StudentPalette
import pt.escolapais.core.model.Source

private const val LICENSE_URL = "$REPO_URL/blob/main/LICENSE"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SettingsScaffold(title: String, onBack: () -> Unit, content: @Composable () -> Unit) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(title, modifier = Modifier.semantics { heading() }) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.action_back)) } },
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) { content() }
    }
}

@Composable
internal fun SectionTitle(text: String) {
    Text(
        text, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 24.dp, bottom = 4.dp).semantics { heading() },
    )
}

@Composable
internal fun NavRow(title: String, detail: String? = null, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (detail != null) Text(detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

// ---------- Definições ----------

@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    onAddAccount: () -> Unit,
    onStudents: () -> Unit,
    onNotifications: () -> Unit,
    onCalendar: () -> Unit = {},
    onPrivacy: () -> Unit,
    onAbout: () -> Unit,
    onShare: () -> Unit = {},
    onReceive: () -> Unit = {},
) {
    val vm = appViewModel(activityScoped = true) { SettingsViewModel(it.repository, it.settings, it.credentialVault, it::onDataDeleted) }
    val state by vm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var removing by remember { mutableStateOf<AccountItem?>(null) }

    SettingsScaffold(stringResource(R.string.settings_title), onBack) {
        SectionTitle(stringResource(R.string.settings_accounts))
        state.accounts.forEach { acc ->
            Row(
                Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(acc.source.accountTitle()), style = MaterialTheme.typography.bodyLarge)
                    StatusPill(Icons.Outlined.CheckCircle, stringResource(R.string.platform_connected), Tone.Success)
                }
                TextButton(onClick = { removing = acc }) { Text(stringResource(R.string.action_remove)) }
            }
        }
        NavRow(stringResource(R.string.settings_add_account), onClick = onAddAccount)
        if (state.accounts.isNotEmpty()) {
            NavRow(stringResource(R.string.settings_share), stringResource(R.string.settings_share_detail), onShare)
        }
        NavRow(stringResource(R.string.settings_receive), onClick = onReceive)
        HorizontalDivider(Modifier.padding(top = 8.dp))

        NavRow(
            stringResource(R.string.settings_students),
            if (state.pendingCount > 0) stringResource(R.string.settings_students_pending, state.pendingCount) else null,
            onStudents,
        )
        HorizontalDivider()

        SectionTitle(stringResource(R.string.settings_appearance))
        Column(Modifier.selectableGroup()) {
            ThemeMode.entries.forEach { mode ->
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 48.dp)
                        .selectable(selected = state.settings.themeMode == mode, role = Role.RadioButton, onClick = { vm.setTheme(mode) })
                        .padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    RadioButton(selected = state.settings.themeMode == mode, onClick = null)
                    Text(
                        stringResource(
                            when (mode) {
                                ThemeMode.SYSTEM -> R.string.theme_system
                                ThemeMode.LIGHT -> R.string.theme_light
                                ThemeMode.DARK -> R.string.theme_dark
                            },
                        ),
                        style = MaterialTheme.typography.bodyLarge,
                    )
                }
            }
        }
        Row(
            Modifier.fillMaxWidth().heightIn(min = 56.dp)
                .toggleable(value = state.settings.highContrast, role = Role.Switch, onValueChange = vm::setHighContrast)
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(stringResource(R.string.settings_high_contrast), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
            Switch(checked = state.settings.highContrast, onCheckedChange = null)
        }
        Text(
            stringResource(R.string.settings_text_size_hint), style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp),
        )
        HorizontalDivider(Modifier.padding(top = 8.dp))

        NavRow(stringResource(R.string.settings_notifications), stringResource(R.string.settings_notifications_detail), onNotifications)
        HorizontalDivider()
        NavRow(stringResource(R.string.settings_calendar), stringResource(R.string.settings_calendar_detail), onCalendar)
        HorizontalDivider()
        Row(
            Modifier.fillMaxWidth().heightIn(min = 56.dp)
                .toggleable(value = state.settings.mealBooking, role = Role.Switch, onValueChange = vm::setMealBooking)
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.settings_meal_booking), style = MaterialTheme.typography.bodyLarge)
                Text(
                    stringResource(R.string.settings_meal_booking_detail), style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(checked = state.settings.mealBooking, onCheckedChange = null)
        }
        HorizontalDivider()
        val demo = LocalAppDependencies.current is DemoDependencies
        val activity = context as? Activity
        if (demo) {
            NavRow(stringResource(R.string.settings_demo_exit), stringResource(R.string.settings_demo_exit_detail)) {
                activity?.let { DemoMode.set(it, false) }
            }
        } else {
            NavRow(stringResource(R.string.settings_demo), stringResource(R.string.settings_demo_detail)) {
                activity?.let { DemoMode.set(it, true) }
            }
        }
        NavRow(stringResource(R.string.settings_privacy), onClick = onPrivacy)
        NavRow(stringResource(R.string.settings_help)) { context.openUrl(REPO_URL) }
        NavRow(stringResource(R.string.settings_report)) { context.openUrl(reportProblemUrl()) }
        NavRow(stringResource(R.string.settings_about), onClick = onAbout)
    }

    removing?.let { acc ->
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text(stringResource(R.string.remove_account_title, stringResource(acc.source.accountTitle()))) },
            text = { Text(stringResource(R.string.remove_account_text)) },
            confirmButton = {
                TextButton(onClick = { vm.removeAccount(acc.accountKey); removing = null }) { Text(stringResource(R.string.action_remove)) }
            },
            dismissButton = { TextButton(onClick = { removing = null }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
}

private fun Source.accountTitle(): Int = when (this) {
    Source.SIGA -> R.string.account_siga
    Source.INOVAR -> R.string.account_inovar
}

// ---------- Educandos e associação ----------

private val colorNames = listOf(
    R.string.color_blue, R.string.color_green, R.string.color_orange, R.string.color_purple,
    R.string.color_pink, R.string.color_turquoise, R.string.color_gold, R.string.color_slate,
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StudentsSettingsScreen(
    onBack: () -> Unit,
    onLinkPending: () -> Unit,
    joinStudentId: String? = null,
    joinSource: pt.escolapais.core.model.Source? = null,
) {
    val vm = appViewModel(activityScoped = true) { SettingsViewModel(it.repository, it.settings, it.credentialVault, it::onDataDeleted) }
    val state by vm.state.collectAsStateWithLifecycle()
    val dark = LocalDarkTheme.current
    var renaming by remember { mutableStateOf<pt.escolapais.core.model.Student?>(null) }
    var joining by remember { mutableStateOf<pt.escolapais.core.model.Student?>(null) }
    var joinFilter by remember { mutableStateOf<pt.escolapais.core.model.Source?>(null) }
    var confirmJoin by remember { mutableStateOf<Pair<pt.escolapais.core.model.Student, pt.escolapais.core.model.Student>?>(null) }
    var splitting by remember { mutableStateOf<pt.escolapais.core.model.Student?>(null) }
    var joinHandled by remember { mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(joinStudentId, state.students) {
        if (!joinHandled && joinStudentId != null) {
            state.students.firstOrNull { it.id == joinStudentId }?.let {
                joining = it; joinFilter = joinSource; joinHandled = true
            }
        }
    }
    var unlinking by remember { mutableStateOf<Pair<pt.escolapais.core.model.Student, pt.escolapais.core.model.PlatformStudent>?>(null) }

    SettingsScaffold(stringResource(R.string.settings_students), onBack) {
        if (state.pendingCount > 0) {
            NavRow(stringResource(R.string.students_pending_title, state.pendingCount), stringResource(R.string.students_pending_text), onLinkPending)
            HorizontalDivider()
        }
        if (state.students.isEmpty()) {
            Text(stringResource(R.string.students_none), Modifier.padding(16.dp), style = MaterialTheme.typography.bodyLarge)
        }
        state.students.forEach { s ->
            val colorIndex = state.settings.studentColors[s.id] ?: StudentPalette.defaultIndex(s.id)
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    StudentAvatar(s.fullName(), colorIndex, photoBase64 = s.photoBase64)
                    Text(s.displayName, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    IconButton(onClick = { renaming = s }) { Icon(Icons.Outlined.Edit, stringResource(R.string.students_rename_description, s.displayName)) }
                }
                s.links.forEach { l ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            stringResource(R.string.students_link_line, stringResource(l.source.portalRes()), l.fullName),
                            Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium,
                        )
                        if (s.links.size > 1) TextButton(onClick = { unlinking = s to l }) { Text(stringResource(R.string.students_unlink)) }
                    }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (state.students.size > 1) {
                        TextButton(onClick = { joining = s; joinFilter = null }) { Text(stringResource(R.string.students_join)) }
                    }
                    if (s.links.size > 1) TextButton(onClick = { splitting = s }) { Text(stringResource(R.string.students_split)) }
                }
                Text(stringResource(R.string.students_color), style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    repeat(StudentPalette.size) { i ->
                        val name = stringResource(colorNames[i])
                        val selected = i == colorIndex
                        Box(
                            Modifier.size(48.dp)
                                .selectable(selected = selected, role = Role.RadioButton, onClick = { vm.setColor(s.id, i) })
                                .semantics { contentDescription = name },
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(
                                Modifier.size(36.dp)
                                    .background(StudentPalette.color(i, dark), CircleShape)
                                    .then(if (selected) Modifier.border(3.dp, MaterialTheme.colorScheme.onSurface, CircleShape) else Modifier),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (selected) Icon(Icons.Outlined.Check, null, tint = StudentPalette.onColor(dark))
                            }
                        }
                    }
                }
            }
            HorizontalDivider()
        }
    }

    renaming?.let { s ->
        var name by remember(s.id) { mutableStateOf(s.displayName) }
        AlertDialog(
            onDismissRequest = { renaming = null },
            title = { Text(stringResource(R.string.students_rename)) },
            text = {
                OutlinedTextField(
                    value = name, onValueChange = { name = it }, singleLine = true,
                    label = { Text(stringResource(R.string.students_name_label)) },
                )
            },
            confirmButton = { TextButton(onClick = { vm.rename(s.id, name); renaming = null }, enabled = name.isNotBlank()) { Text(stringResource(R.string.action_save)) } },
            dismissButton = { TextButton(onClick = { renaming = null }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
    joining?.let { s ->
        val options = state.students.filter { o ->
            o.id != s.id && (joinFilter == null || o.links.any { it.source == joinFilter })
        }
        AlertDialog(
            onDismissRequest = { joining = null },
            title = { Text(stringResource(R.string.students_join_title, s.displayName)) },
            text = {
                Column {
                    if (options.isEmpty()) Text(stringResource(R.string.students_join_none))
                    options.forEach { o ->
                        val platforms = o.links.map { it.source }.distinct().map { stringResource(it.portalRes()) }.joinToString(", ")
                        TextButton(onClick = { confirmJoin = s to o; joining = null }, modifier = Modifier.fillMaxWidth()) {
                            Text(
                                o.displayName + " (" + platforms + ")",
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { joining = null }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
    confirmJoin?.let { (a, b) ->
        AlertDialog(
            onDismissRequest = { confirmJoin = null },
            title = { Text(stringResource(R.string.students_join_confirm_title, a.displayName, b.displayName)) },
            text = { Text(stringResource(R.string.students_join_confirm_text)) },
            confirmButton = { TextButton(onClick = { vm.merge(a.id, b.id); confirmJoin = null }) { Text(stringResource(R.string.students_join_action)) } },
            dismissButton = { TextButton(onClick = { confirmJoin = null }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
    splitting?.let { s ->
        AlertDialog(
            onDismissRequest = { splitting = null },
            title = { Text(stringResource(R.string.students_split_title, s.displayName)) },
            text = { Text(stringResource(R.string.students_split_text)) },
            confirmButton = { TextButton(onClick = { vm.split(s.id); splitting = null }) { Text(stringResource(R.string.students_split)) } },
            dismissButton = { TextButton(onClick = { splitting = null }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
    unlinking?.let { (s, l) ->
        AlertDialog(
            onDismissRequest = { unlinking = null },
            title = { Text(stringResource(R.string.students_unlink_title, s.displayName)) },
            text = { Text(stringResource(R.string.students_unlink_text)) },
            confirmButton = { TextButton(onClick = { vm.unlink(s.id, l.key); unlinking = null }) { Text(stringResource(R.string.students_unlink)) } },
            dismissButton = { TextButton(onClick = { unlinking = null }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
}

// ---------- Privacidade ----------

@Composable
fun PrivacySettingsScreen(onBack: () -> Unit, onDeleted: () -> Unit) {
    val vm = appViewModel(activityScoped = true) { SettingsViewModel(it.repository, it.settings, it.credentialVault, it::onDataDeleted) }
    var confirm by remember { mutableStateOf(false) }
    SettingsScaffold(stringResource(R.string.settings_privacy), onBack) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.privacy_text), style = MaterialTheme.typography.bodyLarge)
            Text(stringResource(R.string.privacy_stored_title), style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
            Text(stringResource(R.string.privacy_stored_text), style = MaterialTheme.typography.bodyLarge)
            Text(stringResource(R.string.privacy_not_stored), style = MaterialTheme.typography.bodyLarge)
            androidx.compose.material3.Button(onClick = { confirm = true }, Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
                Text(stringResource(R.string.privacy_delete_all))
            }
        }
    }
    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text(stringResource(R.string.privacy_delete_title)) },
            text = { Text(stringResource(R.string.privacy_delete_text)) },
            confirmButton = { TextButton(onClick = { vm.deleteAll(); confirm = false; onDeleted() }) { Text(stringResource(R.string.privacy_delete_confirm)) } },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
}

// ---------- Sobre ----------

@Composable
fun AboutScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    SettingsScaffold(stringResource(R.string.settings_about), onBack) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineSmall)
            Text(stringResource(R.string.about_version, BuildConfig.VERSION_NAME), style = MaterialTheme.typography.bodyLarge)
            UpdateCheckRow()
            Text(stringResource(R.string.unofficial_text), style = MaterialTheme.typography.bodyLarge)
            Text(stringResource(R.string.about_license_title), style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
            Text(stringResource(R.string.about_license_text), style = MaterialTheme.typography.bodyLarge)
            TextButton(onClick = { context.openUrl(LICENSE_URL) }) { Text(stringResource(R.string.about_license_link)) }
            TextButton(onClick = { context.openUrl(REPO_URL) }) { Text(stringResource(R.string.privacy_open_source)) }
            Text(stringResource(R.string.about_ai_title), style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
            Text(stringResource(R.string.about_ai_text), style = MaterialTheme.typography.bodyLarge)
            TextButton(onClick = { context.openUrl(reportProblemUrl()) }) { Text(stringResource(R.string.settings_report)) }
        }
    }
}

/** "Procurar atualizações": pedido explícito (ignora o limite de 30 s); a versão nova abre o diálogo de atualização. */
@Composable
private fun UpdateCheckRow() {
    val controller = pt.escolapais.app.ui.update.rememberUpdateController()
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var checking by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<pt.escolapais.app.update.ManualCheck?>(null) }
    Column {
        TextButton(
            enabled = !checking,
            onClick = {
                checking = true; result = null
                scope.launch { result = controller.checkNow(); checking = false }
            },
        ) { Text(stringResource(if (checking) R.string.update_checking else R.string.update_check)) }
        when (result) {
            pt.escolapais.app.update.ManualCheck.UP_TO_DATE -> Text(stringResource(R.string.update_up_to_date), style = MaterialTheme.typography.bodyMedium)
            pt.escolapais.app.update.ManualCheck.FAILED -> Text(stringResource(R.string.update_check_failed), style = MaterialTheme.typography.bodyMedium)
            else -> {}
        }
    }
}
