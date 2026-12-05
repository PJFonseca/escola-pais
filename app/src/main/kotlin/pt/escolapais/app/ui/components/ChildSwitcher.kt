package pt.escolapais.app.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import pt.escolapais.app.R
import pt.escolapais.app.ui.shell.SelectionUiState
import pt.escolapais.core.model.Student

/** Nome completo (para as iniciais) do educando. */
fun Student.fullName(): String = links.firstOrNull()?.fullName ?: displayName

/**
 * Seletor de educando (barra superior): avatar + nome + seta. Com 1 educando mostra só o nome, sem seta.
 * A folha inferior lista os educandos e, se [allowAll], "Todos os educandos".
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChildSwitcher(
    selection: SelectionUiState,
    allowAll: Boolean,
    onSelect: (studentId: String?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val students = selection.students
    if (students.isEmpty()) return
    val showAll = allowAll && selection.isAllSelected
    val current = selection.selected
    val interactive = students.size > 1
    var open by remember { mutableStateOf(false) }

    val label = if (showAll) stringResource(R.string.switcher_all_short) else current?.displayName.orEmpty()
    val description = if (interactive) stringResource(R.string.switcher_description, label) else label
    Row(
        modifier
            .heightIn(min = 48.dp)
            .then(if (interactive) Modifier.clickable(role = Role.Button) { open = true } else Modifier)
            .padding(horizontal = 8.dp)
            .semantics(mergeDescendants = true) { contentDescription = description },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (showAll) {
            Surface(shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.size(40.dp)) {
                Icon(Icons.Outlined.Groups, null, Modifier.padding(8.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer)
            }
        } else if (current != null) {
            StudentAvatar(current.fullName(), selection.colorIndex(current), photoBase64 = current.photoBase64)
        }
        Text(label, style = MaterialTheme.typography.titleMedium)
        if (interactive) Icon(Icons.Outlined.ArrowDropDown, contentDescription = null)
    }

    if (open) {
        val sheetState = rememberModalBottomSheetState()
        val scope = rememberCoroutineScope()
        fun choose(id: String?) {
            scope.launch { sheetState.hide() }.invokeOnCompletion { open = false }
            onSelect(id)
        }
        ModalBottomSheet(onDismissRequest = { open = false }, sheetState = sheetState) {
            Column(Modifier.selectableGroup().padding(bottom = 24.dp)) {
                Text(
                    stringResource(R.string.switcher_title),
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp).semantics { heading() },
                )
                if (allowAll) {
                    SwitcherRow(
                        selected = showAll, onClick = { choose(null) },
                        label = stringResource(R.string.switcher_all),
                        avatar = {
                            Surface(shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.size(40.dp)) {
                                Icon(Icons.Outlined.Groups, null, Modifier.padding(8.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer)
                            }
                        },
                    )
                }
                students.forEach { s ->
                    SwitcherRow(
                        selected = !showAll && s.id == current?.id,
                        onClick = { choose(s.id) },
                        label = s.displayName,
                        detail = s.links.firstOrNull()?.let { l -> listOfNotNull(l.gradeLabel, l.schoolName).joinToString(" · ") }?.ifBlank { null },
                        avatar = { StudentAvatar(s.fullName(), selection.colorIndex(s), photoBase64 = s.photoBase64) },
                    )
                }
            }
        }
    }
}

@Composable
private fun SwitcherRow(
    selected: Boolean,
    onClick: () -> Unit,
    label: String,
    avatar: @Composable () -> Unit,
    detail: String? = null,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .selectable(selected = selected, onClick = onClick, role = Role.RadioButton)
            .padding(horizontal = 24.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        avatar()
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyLarge)
            if (detail != null) Text(detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        RadioButton(selected = selected, onClick = null)
    }
}
