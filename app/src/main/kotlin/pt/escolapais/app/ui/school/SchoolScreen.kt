package pt.escolapais.app.ui.school

import pt.escolapais.app.ui.common.GapEmptyState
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.School
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import pt.escolapais.app.R
import pt.escolapais.app.di.appViewModel
import pt.escolapais.app.ui.common.ScheduleLine
import pt.escolapais.app.ui.common.Section
import pt.escolapais.app.ui.common.formatLong
import pt.escolapais.app.ui.common.formatShort
import pt.escolapais.app.ui.common.scheduleOf
import pt.escolapais.app.ui.common.itemsOrEmpty
import pt.escolapais.app.ui.common.timeRange
import pt.escolapais.app.ui.common.weekdayLong
import pt.escolapais.app.ui.common.weekdayShort
import pt.escolapais.app.ui.components.AbsenceBadge
import pt.escolapais.app.ui.components.EmptyState
import pt.escolapais.app.ui.components.SectionBody
import pt.escolapais.app.ui.components.StaleBanner
import pt.escolapais.app.ui.components.TestBadge
import pt.escolapais.app.ui.components.TodayCard
import pt.escolapais.app.ui.components.Tone
import pt.escolapais.core.model.AbsenceRecord
import pt.escolapais.core.model.AbsenceSummary
import pt.escolapais.core.model.Source

@Composable
fun SchoolScreen(
    studentId: String,
    refreshTick: Int,
    onAddAccount: () -> Unit,
    onLink: (Source) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val vm = appViewModel { SchoolViewModel(it.repository, it.clock) }
    val state by vm.state.collectAsStateWithLifecycle()
    LaunchedEffect(studentId) { vm.load(studentId) }
    LaunchedEffect(refreshTick) { if (refreshTick > 0) vm.refresh() }
    SchoolContent(state, vm::selectTab, vm::refresh, vm::changeWeek, vm::selectDay, onAddAccount, onLink, modifier)
}

@Composable
private fun tabTitle(tab: SchoolTab) = stringResource(
    when (tab) {
        SchoolTab.SCHEDULE -> R.string.tab_schedule
        SchoolTab.ABSENCES -> R.string.tab_absences
        SchoolTab.EVALUATIONS -> R.string.tab_evaluations
        SchoolTab.BEHAVIOR -> R.string.tab_behavior
        SchoolTab.DATES -> R.string.tab_dates
    },
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SchoolContent(
    state: SchoolUiState,
    onTab: (SchoolTab) -> Unit,
    onRefresh: () -> Unit,
    onWeek: (Int) -> Unit,
    onDay: (java.time.LocalDate) -> Unit,
    onAddAccount: () -> Unit,
    onLink: (Source) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    if (!state.hasSchoolAccount) {
        GapEmptyState(
            state.gap, Source.INOVAR, Icons.Outlined.School, R.string.invite_inovar_title, R.string.invite_inovar_text, onAddAccount, onLink, modifier.padding(16.dp),
        )
        return
    }
    Column(modifier.fillMaxSize()) {
        ScrollableTabRow(selectedTabIndex = state.tab.ordinal, edgePadding = 8.dp) {
            SchoolTab.entries.forEach { tab ->
                Tab(
                    selected = state.tab == tab, onClick = { onTab(tab) },
                    modifier = Modifier.heightIn(min = 48.dp),
                    text = { Text(tabTitle(tab), style = MaterialTheme.typography.labelLarge) },
                )
            }
        }
        PullToRefreshBox(isRefreshing = state.isRefreshing, onRefresh = onRefresh, modifier = Modifier.fillMaxSize()) {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item("stale") {
                    StaleBanner(
                        listOf(state.agenda, state.absenceSummary, state.evaluations, state.behavior, state.dates),
                        state.loadedAt, onRefresh,
                    )
                }
                when (state.tab) {
                    SchoolTab.SCHEDULE -> scheduleTab(state, onRefresh, onWeek, onDay)
                    SchoolTab.ABSENCES -> absencesTab(state, onRefresh)
                    SchoolTab.EVALUATIONS -> evaluationsTab(state, onRefresh)
                    SchoolTab.BEHAVIOR -> behaviorTab(state, onRefresh)
                    SchoolTab.DATES -> datesTab(state, onRefresh)
                }
            }
        }
    }
}

// ---------- Horário ----------

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
private fun LazyListScope.scheduleTab(state: SchoolUiState, onRefresh: () -> Unit, onWeek: (Int) -> Unit, onDay: (java.time.LocalDate) -> Unit) {
    item("week") { WeekHeader(state, onWeek) }
    item("body") {
        var detail by remember { mutableStateOf<ScheduleLine?>(null) }
        if (!state.isCurrentWeek && state.agenda is Section.Unavailable) {
            EmptyState(
                Icons.Outlined.Info, stringResource(R.string.week_only_current_title), tone = Tone.Info,
                text = stringResource(R.string.week_only_current_text),
            )
        } else {
            SectionBody(
                state.agenda, "schedule", onRefresh, unavailableSource = Source.INOVAR,
                empty = { Text(stringResource(R.string.school_no_classes_week), style = MaterialTheme.typography.bodyLarge) },
            ) { events ->
                val days = state.weekDays.filter { it.dayOfWeek.value <= 5 || events.any { e -> e.date == it } }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    days.forEach { d ->
                        val selected = d == state.selectedDay
                        val desc = d.formatLong()
                        FilterChip(
                            selected = selected, onClick = { onDay(d) },
                            label = { Text("${d.weekdayShort()} ${d.dayOfMonth}") },
                            modifier = Modifier.heightIn(min = 48.dp).semantics { contentDescription = desc },
                        )
                    }
                }
                val lines = scheduleOf(events, state.selectedDay)
                TodayCard(state.selectedDay.formatLong(), sources = listOf(Source.INOVAR)) {
                    if (lines.isEmpty()) {
                        Text(stringResource(R.string.school_no_classes), style = MaterialTheme.typography.bodyLarge)
                    } else {
                        lines.forEach { l ->
                            Column(
                                Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(role = Role.Button) { detail = l }.padding(vertical = 4.dp),
                            ) {
                                Text(timeRange(l.start, l.end), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(l.subject ?: stringResource(R.string.school_event), style = MaterialTheme.typography.bodyLarge)
                                    if (l.hasTest) TestBadge()
                                    l.absence?.let { AbsenceBadge(it.justified) }
                                }
                                l.teacher?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                            }
                        }
                    }
                }
                Text(stringResource(R.string.school_legend), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        detail?.let { l ->
            ModalBottomSheet(onDismissRequest = { detail = null }) {
                LessonDetail(l, Modifier.padding(horizontal = 24.dp).padding(bottom = 24.dp))
            }
        }
    }
}

@Composable
private fun WeekHeader(state: SchoolUiState, onWeek: (Int) -> Unit) {
    val end = state.weekStart.plusDays(4)
    val label = stringResource(R.string.week_of, state.weekStart.dayOfMonth, end.formatShort())
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        IconButton(onClick = { onWeek(-1) }) { Icon(Icons.AutoMirrored.Outlined.KeyboardArrowLeft, stringResource(R.string.week_previous)) }
        Text(label, style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
        IconButton(onClick = { onWeek(1) }) { Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, stringResource(R.string.week_next)) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LessonDetail(l: ScheduleLine, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(l.subject ?: stringResource(R.string.school_event), style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
        Text(timeRange(l.start, l.end), style = MaterialTheme.typography.bodyLarge)
        l.teacher?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
        l.test?.let { t ->
            TestBadge()
            (t.title ?: t.details)?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
        }
        l.absence?.let { a ->
            AbsenceBadge(a.justified)
            Text(
                stringResource(
                    when {
                        a.justified == true -> R.string.absence_detail_justified
                        a.unjustifiable -> R.string.absence_detail_unjustifiable
                        else -> R.string.absence_detail_to_justify
                    },
                ),
                style = MaterialTheme.typography.bodyMedium,
            )
            a.description?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
        }
    }
}

// ---------- Faltas ----------

private fun LazyListScope.absencesTab(state: SchoolUiState, onRefresh: () -> Unit) {
    item("absences") {
        SectionBody(
            state.absenceSummary, "absences", onRefresh, unavailableSource = Source.INOVAR,
            empty = {
                EmptyState(Icons.Outlined.Info, stringResource(R.string.absences_tab_empty), tone = Tone.Success)
            },
        ) { summaries ->
            val history = state.absenceHistory.itemsOrEmpty()
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                summaries.forEach { AbsenceSubjectCard(it, history.filter { r -> r.subject == it.subject }) }
                Text(stringResource(R.string.absences_read_only), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AbsenceSubjectCard(s: AbsenceSummary, records: List<AbsenceRecord>) {
    var expanded by rememberSaveable(s.subject) { mutableStateOf(false) }
    val parts = buildList {
        add(stringResource(R.string.absences_to_justify_n, s.unjustified))
        add(pluralStringResource(R.plurals.absences_justified_n, s.justified, s.justified))
        if (s.missingMaterial > 0) add(stringResource(R.string.absences_material_n, s.missingMaterial))
        if (s.disciplinary > 0) add(stringResource(R.string.absences_disciplinary_n, s.disciplinary))
        if (s.lateness > 0) add(stringResource(R.string.absences_lateness_n, s.lateness))
        s.limit?.let { add(stringResource(R.string.absences_limit, it)) }
    }
    val line = parts.joinToString(" · ")
    val expandedText = stringResource(if (expanded) R.string.state_expanded else R.string.state_collapsed)
    TodayCard(
        s.subject, sources = listOf(Source.INOVAR), tone = if (s.unjustified > 0) Tone.Warning else Tone.Neutral,
        description = "${s.subject}. $line",
        onClick = if (records.isNotEmpty()) ({ expanded = !expanded }) else null,
    ) {
        Text(line, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.semantics { stateDescription = expandedText })
        if (expanded) records.sortedByDescending { it.date }.forEach { r ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(r.date.formatShort(), style = MaterialTheme.typography.bodyMedium)
                AbsenceBadge(r.justified)
            }
        }
    }
}

// ---------- Avaliações ----------

@Composable
private fun termLabel(term: String): String {
    val t = term.uppercase()
    val n = t.drop(1).toIntOrNull()
    return when {
        t.startsWith("P") && n != null -> stringResource(R.string.term_period, n)
        t.startsWith("S") && n != null -> stringResource(R.string.term_semester, n)
        t.startsWith("T") && n != null -> stringResource(R.string.term_trimester, n)
        t == "CIF" -> stringResource(R.string.term_cif)
        t == "NF" -> stringResource(R.string.term_final)
        t.startsWith("EX") -> stringResource(R.string.term_exam, t.removePrefix("EX"))
        else -> term
    }
}

private fun LazyListScope.evaluationsTab(state: SchoolUiState, onRefresh: () -> Unit) {
    item("evaluations") {
        SectionBody(
            state.evaluations, "evaluations", onRefresh, unavailableSource = Source.INOVAR,
            empty = { Text(stringResource(R.string.evaluations_empty), style = MaterialTheme.typography.bodyLarge) },
        ) { list ->
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                list.forEach { e ->
                    val grades = e.grades.map { termLabel(it.term) to it.value }
                    TodayCard(
                        e.subject, sources = listOf(Source.INOVAR),
                        description = e.subject + ". " + grades.joinToString(". ") { "${it.first}: ${it.second}" } + (e.status?.let { ". $it" } ?: ""),
                    ) {
                        if (grades.isEmpty()) Text(stringResource(R.string.evaluations_no_grades), style = MaterialTheme.typography.bodyMedium)
                        grades.forEach { (label, value) ->
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(label, style = MaterialTheme.typography.bodyLarge)
                                Text(value, style = MaterialTheme.typography.titleMedium)
                            }
                        }
                        e.status?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    }
                }
            }
        }
    }
}

// ---------- Comportamento ----------

private fun LazyListScope.behaviorTab(state: SchoolUiState, onRefresh: () -> Unit) {
    item("behavior") {
        SectionBody(
            state.behavior, "behavior", onRefresh, unavailableSource = Source.INOVAR,
            empty = { EmptyState(Icons.Outlined.Info, stringResource(R.string.behavior_empty), tone = Tone.Success) },
        ) { list ->
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                list.sortedByDescending { it.date }.forEach { b ->
                    val title = listOfNotNull(b.date?.formatShort(), b.category).joinToString(" · ").ifBlank { stringResource(R.string.behavior_record) }
                    TodayCard(
                        title, sources = listOf(Source.INOVAR),
                        description = listOfNotNull(title, b.subject, b.description, b.teacher).joinToString(". "),
                    ) {
                        Text(b.description, style = MaterialTheme.typography.bodyLarge)
                        val who = listOfNotNull(b.subject, b.teacher).joinToString(" · ")
                        if (who.isNotBlank()) Text(who, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

// ---------- Datas ----------

private fun LazyListScope.datesTab(state: SchoolUiState, onRefresh: () -> Unit) {
    item("dates") {
        SectionBody(
            state.dates, "dates", onRefresh, unavailableSource = Source.INOVAR,
            empty = { Text(stringResource(R.string.dates_empty), style = MaterialTheme.typography.bodyLarge) },
        ) { list ->
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                list.sortedBy { it.date }.forEach { d ->
                    val past = d.date.isBefore(state.today)
                    TodayCard(
                        d.date.formatLong(), tone = if (past) Tone.Neutral else Tone.Neutral, sources = listOf(Source.INOVAR),
                        description = "${d.date.formatLong()}. ${d.description}",
                    ) {
                        Text(d.description, style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        }
    }
}
