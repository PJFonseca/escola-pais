package pt.escolapais.app.ui.settings

import android.Manifest
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import pt.escolapais.app.R
import pt.escolapais.app.data.NotificationPrefs
import pt.escolapais.app.di.appViewModel

/** Definições > Avisos: o que a app pode avisar e com que antecedência (sem analytics, tudo local). */
@Composable
fun NotificationSettingsScreen(onBack: () -> Unit) {
    val vm = appViewModel(activityScoped = true) { SettingsViewModel(it.repository, it.settings, it.credentialVault, it::onDataDeleted) }
    val state by vm.state.collectAsStateWithLifecycle()
    val prefs = state.settings.notifications
    val context = LocalContext.current

    var allowed by remember { mutableStateOf(NotificationManagerCompat.from(context).areNotificationsEnabled()) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) allowed = NotificationManagerCompat.from(context).areNotificationsEnabled()
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        allowed = NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    SettingsScaffold(stringResource(R.string.settings_notifications), onBack) {
        Text(
            stringResource(R.string.notif_settings_intro), style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(16.dp),
        )
        if (!allowed) {
            Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.notif_settings_blocked), style = MaterialTheme.typography.bodyLarge)
                Button(
                    onClick = {
                        if (Build.VERSION.SDK_INT >= 33) permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                        else context.startActivity(
                            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName),
                        )
                    },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) { Text(stringResource(R.string.notif_settings_allow)) }
                Button(
                    onClick = {
                        context.startActivity(
                            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName),
                        )
                    },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) { Text(stringResource(R.string.notif_settings_open_system)) }
            }
        }
        SwitchRow(R.string.notif_pref_lunch, R.string.notif_pref_lunch_desc, prefs.lunch) { on -> vm.setNotifications { it.copy(lunch = on) } }
        if (prefs.lunch) {
            Text(
                stringResource(R.string.notif_pref_lead), style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp),
            )
            Column(Modifier.selectableGroup()) {
                NotificationPrefs.LEAD_OPTIONS.forEach { minutes ->
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 48.dp)
                            .selectable(selected = prefs.lunchLeadMinutes == minutes, role = Role.RadioButton) {
                                vm.setNotifications { it.copy(lunchLeadMinutes = minutes) }
                            }
                            .padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        RadioButton(selected = prefs.lunchLeadMinutes == minutes, onClick = null)
                        Text(leadLabel(minutes), style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        }
        SwitchRow(R.string.notif_pref_tests, null, prefs.tests) { on -> vm.setNotifications { it.copy(tests = on) } }
        SwitchRow(R.string.notif_pref_absences, null, prefs.absences) { on -> vm.setNotifications { it.copy(absences = on) } }
        SwitchRow(R.string.notif_pref_payments, null, prefs.payments) { on -> vm.setNotifications { it.copy(payments = on) } }
        SwitchRow(R.string.notif_pref_grades, null, prefs.grades) { on -> vm.setNotifications { it.copy(grades = on) } }
        SwitchRow(R.string.notif_pref_messages, null, prefs.messages) { on -> vm.setNotifications { it.copy(messages = on) } }
        Text(
            stringResource(R.string.notif_pref_access_header), style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp),
        )
        Text(
            stringResource(R.string.notif_pref_access_desc), style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp),
        )
        state.students.forEach { st ->
            SwitchRowText(stringResource(R.string.notif_pref_access_child, st.displayName), null, st.id in prefs.accessStudents) { on ->
                vm.setNotifications { it.copy(accessStudents = if (on) it.accessStudents + st.id else it.accessStudents - st.id) }
            }
        }
        SwitchRow(R.string.notif_pref_low_balance, R.string.notif_pref_low_balance_desc, prefs.lowBalance) { on -> vm.setNotifications { it.copy(lowBalance = on) } }
    }
}

@Composable
private fun leadLabel(minutes: Int): String = when {
    minutes < 60 -> stringResource(R.string.notif_lead_minutes, minutes)
    minutes == 60 -> stringResource(R.string.notif_lead_hours_one)
    else -> stringResource(R.string.notif_lead_hours_other, minutes / 60)
}

@Composable
private fun SwitchRow(title: Int, detail: Int?, checked: Boolean, onChange: (Boolean) -> Unit) =
    SwitchRowText(stringResource(title), detail?.let { stringResource(it) }, checked, onChange)

@Composable
private fun SwitchRowText(title: String, detail: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp)
            .toggleable(value = checked, role = Role.Switch, onValueChange = onChange)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (detail != null) Text(detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = null)
    }
}
