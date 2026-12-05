package pt.escolapais.app.ui.settings

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import pt.escolapais.app.R
import pt.escolapais.app.calendar.CalendarSync
import pt.escolapais.app.calendar.DeviceCalendar
import pt.escolapais.app.notify.SyncScheduler

private const val APP_CALENDAR_NAME = "Escola Pais"

/** Definições > Calendário: escolher um calendário existente (ou criar o «Escola Pais») e ligar a sincronização dos testes. */
@Composable
fun CalendarSettingsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val sync = remember { CalendarSync(context) }
    var enabled by remember { mutableStateOf(sync.store.enabled) }
    var calendarId by remember { mutableStateOf(sync.store.calendarId) }
    var label by remember { mutableStateOf(sync.store.calendarLabel) }
    var permission by remember { mutableStateOf(sync.gateway.hasPermission()) }
    var choosing by remember { mutableStateOf(false) }
    var confirmOff by remember { mutableStateOf(false) }
    var calendars by remember { mutableStateOf(emptyList<DeviceCalendar>()) }
    var error by remember { mutableStateOf<Int?>(null) }

    fun loadCalendars() { calendars = sync.gateway.writableCalendars(); choosing = true }
    fun finishChoice(id: Long, name: String, created: Boolean) {
        sync.store.calendarId = id
        sync.store.createdByApp = created
        sync.store.calendarLabel = name
        sync.store.enabled = true
        calendarId = id; label = name; enabled = true; choosing = false
        SyncScheduler(context).syncNow()
    }

    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        permission = result.values.all { it }
        if (permission) loadCalendars()
    }

    SettingsScaffold(stringResource(R.string.settings_calendar), onBack) {
        Text(
            stringResource(R.string.calendar_intro), style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(16.dp),
        )
        Row(
            Modifier.fillMaxWidth().heightIn(min = 56.dp)
                .toggleable(value = enabled, role = Role.Switch) { on ->
                    when {
                        !on -> confirmOff = true
                        !permission -> request.launch(arrayOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR))
                        else -> loadCalendars()
                    }
                }
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(stringResource(R.string.calendar_sync_switch), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
            Switch(checked = enabled, onCheckedChange = null)
        }
        if (!permission) {
            Text(
                stringResource(R.string.calendar_permission_needed), style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp),
            )
            Button(
                onClick = { request.launch(arrayOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR)) },
                modifier = Modifier.padding(16.dp).heightIn(min = 48.dp),
            ) { Text(stringResource(R.string.calendar_allow)) }
        }
        if (enabled && calendarId != null && !choosing) {
            Text(
                stringResource(R.string.calendar_current, label.orEmpty()), style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
            OutlinedButton(onClick = ::loadCalendars, modifier = Modifier.padding(horizontal = 16.dp).heightIn(min = 48.dp)) {
                Text(stringResource(R.string.calendar_change))
            }
        }
        if (choosing) {
            SectionTitle(stringResource(R.string.calendar_choose))
            if (calendars.isEmpty()) {
                Text(stringResource(R.string.calendar_none), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 16.dp))
            }
            calendars.forEach { c ->
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 56.dp)
                        .clickable(role = Role.Button) { finishChoice(c.id, "${c.name} (${c.account})", created = false) }
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(Modifier.size(16.dp).clip(CircleShape).background(Color(c.color)))
                    Column {
                        Text(c.name, style = MaterialTheme.typography.bodyLarge)
                        Text(c.account, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            Button(
                onClick = {
                    val id = sync.gateway.createCalendar(APP_CALENDAR_NAME)
                    if (id != null) finishChoice(id, APP_CALENDAR_NAME, created = true) else error = R.string.calendar_create_failed
                },
                modifier = Modifier.padding(16.dp).heightIn(min = 48.dp),
            ) { Text(stringResource(R.string.calendar_create)) }
            error?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(horizontal = 16.dp)) }
        }
    }

    if (confirmOff) {
        fun off(deleteCalendar: Boolean) {
            sync.disable(deleteCalendar)
            enabled = false; calendarId = null; label = null; confirmOff = false; choosing = false
        }
        val created = sync.store.createdByApp
        AlertDialog(
            onDismissRequest = { confirmOff = false },
            title = { Text(stringResource(R.string.calendar_off_title)) },
            text = { Text(stringResource(R.string.calendar_off_text)) },
            confirmButton = {
                Column(horizontalAlignment = Alignment.End) {
                    if (created) TextButton(onClick = { off(true) }) { Text(stringResource(R.string.calendar_off_delete_calendar)) }
                    TextButton(onClick = { off(false) }) {
                        Text(stringResource(if (created) R.string.calendar_off_keep_calendar else R.string.calendar_off_confirm))
                    }
                }
            },
            dismissButton = { TextButton(onClick = { confirmOff = false }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
}
