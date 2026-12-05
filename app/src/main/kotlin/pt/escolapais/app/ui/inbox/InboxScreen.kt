package pt.escolapais.app.ui.inbox

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.MarkEmailRead
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import pt.escolapais.app.R
import pt.escolapais.app.di.appViewModel
import pt.escolapais.app.ui.common.Section
import pt.escolapais.app.ui.common.agoText
import pt.escolapais.app.ui.common.formatShort
import pt.escolapais.app.ui.common.labelRes
import pt.escolapais.app.ui.common.localDate
import pt.escolapais.app.ui.components.EmptyState
import pt.escolapais.app.ui.components.SectionBody
import pt.escolapais.app.ui.components.StaleBanner
import pt.escolapais.app.ui.shell.SelectionUiState
import pt.escolapais.app.ui.shell.Targets
import pt.escolapais.app.ui.theme.LocalDarkTheme
import pt.escolapais.app.ui.theme.StudentPalette
import pt.escolapais.core.model.Source
import java.time.Duration
import java.time.Instant
import java.time.LocalDate

@Composable
fun InboxScreen(
    targets: Targets,
    selection: SelectionUiState,
    refreshTick: Int,
    onOpen: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val vm = appViewModel(activityScoped = true) { InboxViewModel(it.repository, it.settings, it.clock) }
    val state by vm.state.collectAsStateWithLifecycle()
    LaunchedEffect(targets) { vm.load(targets) }
    LaunchedEffect(refreshTick) { if (refreshTick > 0) vm.refresh() }
    InboxContent(state, selection, vm::setFilter, vm::refresh, onOpen, modifier)
}

@Composable
private fun filterLabel(f: InboxFilter) = stringResource(
    when (f) {
        InboxFilter.ALL -> R.string.inbox_filter_all
        InboxFilter.SCHOOL -> R.string.inbox_filter_school
        InboxFilter.MUNICIPALITY -> R.string.inbox_filter_municipality
    },
)

@Composable
private fun messageWhen(sentAt: Instant?): String {
    if (sentAt == null) return ""
    val days = Duration.between(sentAt, Instant.now()).toDays()
    return when {
        days < 1 -> agoText(sentAt)
        days < 7 -> pluralStringResource(R.plurals.ago_days, days.toInt(), days.toInt())
        else -> sentAt.localDate().formatShort()
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun InboxContent(
    state: InboxUiState,
    selection: SelectionUiState,
    onFilter: (InboxFilter) -> Unit,
    onRefresh: () -> Unit,
    onOpen: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val dark = LocalDarkTheme.current
    PullToRefreshBox(isRefreshing = state.isRefreshing, onRefresh = onRefresh, modifier = modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 8.dp)) {
            item("filters") {
                FlowRow(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    InboxFilter.entries.forEach { f ->
                        FilterChip(selected = state.filter == f, onClick = { onFilter(f) }, label = { Text(filterLabel(f)) }, modifier = Modifier.heightIn(min = 48.dp))
                    }
                }
            }
            item("stale") { Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) { StaleBanner(listOf(state.items), state.loadedAt, onRefresh) } }
            item("body") {
                Column(Modifier.padding(horizontal = 16.dp)) {
                    SectionBody(
                        state.items, "messages", onRefresh, unavailableSource = null,
                        empty = { EmptyState(Icons.Outlined.MarkEmailRead, stringResource(R.string.inbox_empty), text = stringResource(R.string.inbox_empty_text)) },
                    ) {
                        if (state.visible.isEmpty()) {
                            EmptyState(Icons.Outlined.MarkEmailRead, stringResource(R.string.inbox_empty), text = stringResource(R.string.inbox_empty_text))
                        }
                    }
                }
            }
            items(state.visible, key = { it.key }) { item ->
                val m = item.message
                val whenText = messageWhen(m.sentAt)
                val origin = stringResource(m.source.labelRes())
                val who = if (state.isAll) item.student.displayName else null
                val sub = listOfNotNull(who, origin.substringAfter("· ", origin), whenText.ifBlank { null }).joinToString(" · ")
                val unreadText = stringResource(R.string.inbox_unread)
                val desc = listOfNotNull(if (!item.read) unreadText else null, m.title, sub).joinToString(". ")
                Row(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 64.dp)
                        .clickable(role = Role.Button) { onOpen(item.key) }
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                        .semantics(mergeDescendants = true) { contentDescription = desc },
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(Modifier.size(12.dp).background(if (!item.read) MaterialTheme.colorScheme.primary else androidx.compose.ui.graphics.Color.Transparent, CircleShape)) {}
                    Column(Modifier.weight(1f)) {
                        Text(
                            m.title, style = MaterialTheme.typography.bodyLarge,
                            fontWeight = if (!item.read) FontWeight.Bold else FontWeight.Normal,
                        )
                        Text(sub, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (state.isAll) {
                        Row(
                            Modifier.size(width = 4.dp, height = 32.dp)
                                .background(StudentPalette.color(selection.colorIndex(item.student), dark), CircleShape),
                        ) {}
                    }
                }
                HorizontalDivider()
            }
        }
    }
}
