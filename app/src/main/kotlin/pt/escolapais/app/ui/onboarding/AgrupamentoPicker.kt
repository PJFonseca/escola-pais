package pt.escolapais.app.ui.onboarding

import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import pt.escolapais.app.R
import pt.escolapais.core.matching.StudentMatcher

/** Agrupamento Inovar da lista `assets/inovar-agrupamentos.json`. [host] = subdomínio de `.inovarmais.com`. */
@Serializable
data class Agrupamento(
    val host: String,
    val name: String,
    val postalCode: String = "",
    val locality: String = "",
)

object Agrupamentos {
    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }

    fun parse(text: String): List<Agrupamento> =
        runCatching { json.decodeFromString<List<Agrupamento>>(text) }.getOrDefault(emptyList())
            .sortedBy { StudentMatcher.normalize(it.name) }

    fun load(context: Context): List<Agrupamento> =
        runCatching { context.assets.open("inovar-agrupamentos.json").bufferedReader().use { parse(it.readText()) } }
            .getOrDefault(emptyList())

    /** Pesquisa por nome ou localidade, sem acentos nem maiúsculas; todas as palavras escritas têm de aparecer. */
    fun search(list: List<Agrupamento>, query: String): List<Agrupamento> {
        val words = StudentMatcher.normalize(query).split(' ').filter { it.isNotEmpty() }
        if (words.isEmpty()) return list
        return list.filter { a ->
            val hay = StudentMatcher.normalize(a.name + " " + a.locality)
            words.all { it in hay }
        }
    }
}

/** Campo (só leitura) que abre a lista. Mostra o nome escolhido, nunca o endereço. */
@Composable
fun AgrupamentoField(
    selectedName: String?,
    enabled: Boolean,
    isError: Boolean,
    onClick: () -> Unit,
) {
    val label = stringResource(R.string.login_portal_label)
    val value = selectedName ?: stringResource(R.string.agr_field_placeholder)
    Surface(
        onClick = onClick, enabled = enabled, shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.surface,
        border = androidx.compose.foundation.BorderStroke(
            1.dp, if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.outline,
        ),
        modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp).semantics(mergeDescendants = true) {
            contentDescription = "$label: $value. " + " "
        },
    ) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(
                    value, style = MaterialTheme.typography.bodyLarge,
                    color = if (selectedName == null) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                )
            }
            Icon(Icons.Outlined.ArrowDropDown, contentDescription = null)
        }
    }
}

/** Lista em ecrã inteiro com pesquisa. [onManual] = "Não encontro a minha escola". */
@Composable
fun AgrupamentoPickerDialog(
    agrupamentos: List<Agrupamento>,
    onPick: (Agrupamento) -> Unit,
    onManual: () -> Unit,
    onDismiss: () -> Unit,
) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
            var query by remember { mutableStateOf("") }
            val results = remember(query, agrupamentos) { Agrupamentos.search(agrupamentos, query) }
            Column(Modifier.fillMaxSize()) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onDismiss, Modifier.heightIn(min = 48.dp)) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.action_back))
                    }
                    Text(
                        stringResource(R.string.agr_picker_title), style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.semantics { heading() },
                    )
                }
                OutlinedTextField(
                    value = query, onValueChange = { query = it }, singleLine = true,
                    label = { Text(stringResource(R.string.agr_search_label)) },
                    leadingIcon = { Icon(Icons.Outlined.Search, null) },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                )
                LazyColumn(Modifier.weight(1f).padding(top = 8.dp)) {
                    if (results.isEmpty()) {
                        item {
                            Text(
                                stringResource(R.string.agr_no_results), style = MaterialTheme.typography.bodyLarge,
                                modifier = Modifier.padding(16.dp),
                            )
                        }
                    }
                    items(results, key = { it.host }) { a ->
                        val desc = if (a.locality.isNotBlank()) "${a.name}, ${a.locality}" else a.name
                        Column(
                            Modifier.fillMaxWidth().heightIn(min = 56.dp)
                                .clickable(role = Role.Button) { onPick(a) }
                                .padding(horizontal = 16.dp, vertical = 8.dp)
                                .semantics(mergeDescendants = true) { contentDescription = desc },
                            verticalArrangement = Arrangement.Center,
                        ) {
                            Text(a.name, style = MaterialTheme.typography.bodyLarge)
                            if (a.locality.isNotBlank()) {
                                Text(a.locality, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        HorizontalDivider()
                    }
                    item {
                        TextButton(onClick = onManual, Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 8.dp)) {
                            Text(stringResource(R.string.agr_not_found))
                        }
                    }
                }
            }
        }
    }
}
