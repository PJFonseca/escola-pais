package pt.escolapais.app.ui.inbox

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import pt.escolapais.app.R
import pt.escolapais.app.di.appViewModel
import pt.escolapais.app.ui.common.formatLong
import pt.escolapais.app.ui.common.localDate
import pt.escolapais.app.ui.components.EmptyState
import pt.escolapais.app.ui.components.SourceChip

/** Detalhe de uma mensagem. Abrir marca-a como lida só neste telemóvel. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MessageDetailScreen(key: String, onBack: () -> Unit) {
    val vm = appViewModel(activityScoped = true) { InboxViewModel(it.repository, it.settings, it.clock) }
    val state by vm.state.collectAsStateWithLifecycle()
    val item = state.items.let { (it as? pt.escolapais.app.ui.common.Section.Content)?.items?.firstOrNull { i -> i.key == key } }
    LaunchedEffect(item?.key) { if (item != null && !item.read) vm.markRead(item.key) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.message_title)) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.action_back)) } },
            )
        },
    ) { padding ->
        if (item == null) {
            EmptyState(Icons.Outlined.Info, stringResource(R.string.message_not_found), Modifier.padding(padding).padding(16.dp), text = stringResource(R.string.message_not_found_text),
                actionLabel = stringResource(R.string.action_back), onAction = onBack)
        } else {
            val m = item.message
            Column(
                Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(m.title, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.semantics { heading() })
                val meta = listOfNotNull(m.sender, m.sentAt?.localDate()?.formatLong(), item.student.displayName).joinToString(" · ")
                Text(meta, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                SourceChip(m.source)
                Text(m.body ?: stringResource(R.string.message_no_body), style = MaterialTheme.typography.bodyLarge)
            }
        }
    }
}
