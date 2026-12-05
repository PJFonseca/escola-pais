package pt.escolapais.app.ui.school

import pt.escolapais.app.ui.common.GapEmptyState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.automirrored.filled.EventNote
import androidx.compose.material.icons.automirrored.outlined.EventNote
import androidx.compose.material.icons.outlined.Quiz
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.Festival
import androidx.compose.material.icons.outlined.Event
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.TextButton
import androidx.compose.material.icons.filled.EventBusy
import androidx.compose.material.icons.filled.Grade
import androidx.compose.material.icons.filled.MeetingRoom
import androidx.compose.material.icons.outlined.MeetingRoom
import androidx.compose.material.icons.outlined.Login
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.EventBusy
import androidx.compose.material.icons.outlined.Grade
import androidx.compose.material.icons.outlined.Psychology
import pt.escolapais.app.ui.components.LabelTooltip
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.outlined.EventAvailable
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Surface
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.customActions
import kotlinx.coroutines.launch
import pt.escolapais.app.ui.common.formatTime
import pt.escolapais.app.ui.common.localTime
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.draw.alpha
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
import androidx.compose.material3.TabRow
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
import pt.escolapais.app.ui.components.SkeletonCard
import pt.escolapais.app.ui.common.formatLong
import pt.escolapais.app.ui.common.formatShort
import pt.escolapais.app.calendar.startAddTest
import pt.escolapais.app.calendar.testSpec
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
    val wantEvaluations by pt.escolapais.app.DeepLinks.openEvaluations.collectAsStateWithLifecycle()
    LaunchedEffect(wantEvaluations, studentId) {
        if (wantEvaluations) { vm.selectTab(SchoolTab.EVALUATIONS); pt.escolapais.app.DeepLinks.consumeEvaluations() }
    }
    val wantAccess by pt.escolapais.app.DeepLinks.openAccess.collectAsStateWithLifecycle()
    LaunchedEffect(wantAccess, studentId) {
        if (wantAccess) { vm.selectTab(SchoolTab.ACCESS); pt.escolapais.app.DeepLinks.consumeAccess() }
    }
    LaunchedEffect(refreshTick) { if (refreshTick > 0) vm.refresh() }
    SchoolContent(
        state, vm::selectTab, vm::refresh, onAddAccount, onLink, modifier,
        onView = vm::setScheduleView, onMonth = vm::changeMonth, onOpenDay = vm::openDay,
    )
}

private fun tabIcon(tab: SchoolTab, selected: Boolean): androidx.compose.ui.graphics.vector.ImageVector = when (tab) {
    SchoolTab.SCHEDULE -> if (selected) Icons.Filled.CalendarMonth else Icons.Outlined.CalendarMonth
    SchoolTab.ABSENCES -> if (selected) Icons.Filled.EventBusy else Icons.Outlined.EventBusy
    SchoolTab.EVALUATIONS -> if (selected) Icons.Filled.Grade else Icons.Outlined.Grade
    SchoolTab.BEHAVIOR -> if (selected) Icons.Filled.Psychology else Icons.Outlined.Psychology
    SchoolTab.EVENTS -> if (selected) Icons.AutoMirrored.Filled.EventNote else Icons.AutoMirrored.Outlined.EventNote
    SchoolTab.ACCESS -> if (selected) Icons.Filled.MeetingRoom else Icons.Outlined.MeetingRoom
}

@Composable
private fun tabTitle(tab: SchoolTab) = stringResource(
    when (tab) {
        SchoolTab.SCHEDULE -> R.string.tab_schedule
        SchoolTab.ABSENCES -> R.string.tab_absences
        SchoolTab.EVALUATIONS -> R.string.tab_evaluations
        SchoolTab.BEHAVIOR -> R.string.tab_behavior
        SchoolTab.EVENTS -> R.string.tab_events
        SchoolTab.ACCESS -> R.string.tab_access
    },
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SchoolContent(
    state: SchoolUiState,
    onTab: (SchoolTab) -> Unit,
    onRefresh: () -> Unit,
    onAddAccount: () -> Unit,
    onLink: (Source) -> Unit = {},
    modifier: Modifier = Modifier,
    onView: (ScheduleView) -> Unit = {},
    onMonth: (Int) -> Unit = {},
    onOpenDay: (java.time.LocalDate) -> Unit = {},
) {
    if (!state.hasSchoolAccount && state.isRefreshing) {
        // A ligar às contas: ainda não se sabe se a conta existe — não convidar a adicioná-la já.
        androidx.compose.foundation.layout.Box(modifier.fillMaxSize(), contentAlignment = androidx.compose.ui.Alignment.Center) {
            androidx.compose.material3.CircularProgressIndicator()
        }
        return
    }
    if (!state.hasSchoolAccount) {
        GapEmptyState(
            state.gap, Source.INOVAR, Icons.Outlined.School, R.string.invite_inovar_title, R.string.invite_inovar_text, onAddAccount, onLink, modifier.padding(16.dp),
        )
        return
    }
    Column(modifier.fillMaxSize()) {
        // Só ícones (cabem sem deslizar); o nome fica na descrição para o TalkBack e num balão ao premir longamente.
        val upcomingCount = remember(state.agenda, state.dates, state.today) {
            eventsWithin(
                schoolEvents((state.agenda as? Section.Content)?.items.orEmpty(), (state.dates as? Section.Content)?.items.orEmpty()),
                state.today,
            )
        }
        TabRow(selectedTabIndex = state.tab.ordinal) {
            SchoolTab.entries.forEach { tab ->
                val title = tabTitle(tab)
                val selected = state.tab == tab
                Tab(
                    selected = selected, onClick = { onTab(tab) },
                    modifier = Modifier.heightIn(min = 48.dp),
                    icon = {
                        LabelTooltip(title) {
                            if (tab == SchoolTab.EVENTS && upcomingCount > 0) {
                                val desc = pluralStringResource(R.plurals.events_badge_desc, upcomingCount, upcomingCount)
                                BadgedBox(
                                    badge = { Badge { Text(upcomingCount.toString()) } },
                                    modifier = Modifier.semantics { contentDescription = "$title. $desc" },
                                ) { Icon(tabIcon(tab, selected), null) }
                            } else {
                                Icon(tabIcon(tab, selected), title)
                            }
                        }
                    },
                )
            }
        }
        // Título da secção: com separadores só de ícones, diz sempre onde se está (e a que se referem os estados vazios).
        Text(
            tabTitle(state.tab),
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp).semantics { heading() },
        )
        val listState = rememberLazyListState()
        val agendaLayout = remember(state.agenda) { agendaItems(agendaDays((state.agenda as? Section.Content)?.items.orEmpty())) }
        val showAgenda = state.tab == SchoolTab.SCHEDULE && state.scheduleView == ScheduleView.AGENDA
        val todayIndex = remember(agendaLayout, state.today) { agendaIndexOf(agendaLayout, initialAgendaDay(agendaDaysOf(agendaLayout), state.today)) }
        // Rola para o dia inicial (ou o pedido no mês) quando a agenda aparece ou o pedido muda.
        // A chave é o índice de destino: se os dados chegam depois (cache -> ano inteiro), volta a posicionar.
        val targetIndex = remember(agendaLayout, state.focusDay, state.today) {
            val days = agendaDaysOf(agendaLayout)
            val target = state.focusDay?.let { f -> agendaDayAtOrAfter(days, f) } ?: initialAgendaDay(days, state.today)
            agendaIndexOf(agendaLayout, target)
        }
        LaunchedEffect(showAgenda, targetIndex, state.focusDay, state.studentId) {
            if (showAgenda && targetIndex != null) listState.scrollToItem(AGENDA_OFFSET + targetIndex)
        }
        val awayFromToday by remember(todayIndex) {
            derivedStateOf {
                val t = todayIndex?.plus(AGENDA_OFFSET)
                val info = listState.layoutInfo
                val last = info.visibleItemsInfo.lastOrNull()?.index ?: 0
                t != null && (listState.firstVisibleItemIndex > t || last < t)
            }
        }
        PullToRefreshBox(isRefreshing = state.isRefreshing, onRefresh = onRefresh, modifier = Modifier.fillMaxSize()) {
            LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item("stale") {
                    StaleBanner(
                        listOf(state.agenda, state.absenceSummary, state.evaluations, state.periodAssessments, state.behavior, state.dates, state.access),
                        state.loadedAt, onRefresh,
                    )
                }
                when (state.tab) {
                    SchoolTab.SCHEDULE -> scheduleTab(state, agendaLayout, onRefresh, onView, onMonth, onOpenDay)
                    SchoolTab.ABSENCES -> absencesTab(state, onRefresh)
                    SchoolTab.EVALUATIONS -> evaluationsTab(state, onRefresh)
                    SchoolTab.BEHAVIOR -> behaviorTab(state, onRefresh)
                    SchoolTab.EVENTS -> eventsTab(state, onRefresh, onOpenDay)
                    SchoolTab.ACCESS -> accessTab(state, onRefresh)
                }
            }
            if (showAgenda && awayFromToday) {
                val scope = rememberCoroutineScope()
                AssistChip(
                    onClick = { todayIndex?.let { scope.launch { listState.animateScrollToItem(AGENDA_OFFSET + it) } } },
                    label = { Text(stringResource(R.string.agenda_today_chip)) },
                    modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp).heightIn(min = 48.dp),
                    colors = AssistChipDefaults.assistChipColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                )
            }
        }
    }
}

// ---------- Horário ----------

/** Itens antes da agenda na LazyColumn: banner de dados desatualizados e seletor de vista. */
private const val AGENDA_OFFSET = 2

private fun agendaDaysOf(items: List<AgendaItem>): List<AgendaDay> =
    items.filterIsInstance<AgendaItem.Header>().map { AgendaDay(it.date, emptyList()) }

private fun agendaIndexOf(items: List<AgendaItem>, day: java.time.LocalDate?): Int? = agendaHeaderIndex(items, day)

@OptIn(ExperimentalFoundationApi::class)
private fun LazyListScope.scheduleTab(
    state: SchoolUiState, layout: List<AgendaItem>, onRefresh: () -> Unit,
    onView: (ScheduleView) -> Unit, onMonth: (Int) -> Unit, onOpenDay: (java.time.LocalDate) -> Unit,
) {
    item("view") {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ScheduleView.entries.forEach { v ->
                FilterChip(
                    selected = state.scheduleView == v, onClick = { onView(v) },
                    label = { Text(stringResource(if (v == ScheduleView.AGENDA) R.string.schedule_view_agenda else R.string.schedule_view_month)) },
                    modifier = Modifier.heightIn(min = 48.dp),
                )
            }
        }
    }
    if (state.scheduleView == ScheduleView.MONTH) {
        item("month") {
            SectionBody(
                state.agenda, "schedule", onRefresh, unavailableSource = Source.INOVAR,
                empty = { Text(stringResource(R.string.school_no_classes_week), style = MaterialTheme.typography.bodyLarge) },
            ) { events -> MonthView(state, events, onMonth, onOpenDay) }
        }
        return
    }
    if (state.agenda !is Section.Content || layout.isEmpty()) {
        item("body") {
            SectionBody(
                state.agenda, "schedule", onRefresh, unavailableSource = Source.INOVAR,
                empty = { Text(stringResource(R.string.school_no_classes_week), style = MaterialTheme.typography.bodyLarge) },
            ) { _ -> Text(stringResource(R.string.school_no_classes_week), style = MaterialTheme.typography.bodyLarge) }
        }
        return
    }
    layout.forEach { item ->
        when (item) {
            is AgendaItem.WeekLabel -> item(key = "w${item.monday}") {
                Text(
                    stringResource(R.string.week_of, item.monday.dayOfMonth, item.monday.plusDays(4).formatShort()),
                    style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
            is AgendaItem.Header -> stickyHeader(key = "d${item.date}") { DayHeader(item.date, state.today) }
            is AgendaItem.Lesson -> item(key = "l${item.date}-${item.index}") { LessonRow(item.line, item.date, state) }
        }
    }
    item("end") {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (state.onlyCurrentWeek) {
                Text(stringResource(R.string.agenda_only_week), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(stringResource(R.string.school_legend), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun DayHeader(date: java.time.LocalDate, today: java.time.LocalDate) {
    val long = date.formatLong().replaceFirstChar { it.lowercase() }
    val text = when (dayRelation(date, today)) {
        DayRelation.TODAY -> stringResource(R.string.agenda_day_today, long)
        DayRelation.TOMORROW -> stringResource(R.string.agenda_day_tomorrow, long)
        DayRelation.OTHER -> long
    }
    Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxWidth()) {
        Text(
            text, style = MaterialTheme.typography.titleSmall,
            color = if (date == today) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(vertical = 8.dp).semantics { heading() },
        )
    }
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun LessonRow(l: ScheduleLine, date: java.time.LocalDate, state: SchoolUiState) {
    var detail by remember { mutableStateOf(false) }
    val context = androidx.compose.ui.platform.LocalContext.current
    val events = (state.agenda as? Section.Content)?.items.orEmpty()
    val addTest = l.test?.let { t -> { context.startAddTest(testSpec(state.studentId.orEmpty(), state.studentName.orEmpty(), t, events)) } }
    val subject = l.subject ?: stringResource(R.string.school_event)
    val desc = buildString {
        append(timeRange(l.start, l.end)).append(". ").append(subject)
        l.teacher?.let { append(". ").append(it) }
        if (l.hasTest) append(". ").append(stringResource(R.string.badge_test))
        l.absence?.let { append(". ").append(stringResource(if (it.justified == true) R.string.badge_absence_justified else R.string.badge_absence_unjustified)) }
    }
    val addLabel = stringResource(R.string.test_add_to_calendar)
    Surface(
        color = if (l.hasTest) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth().semantics(mergeDescendants = true) {
            contentDescription = desc
            if (addTest != null) customActions = listOf(CustomAccessibilityAction(addLabel) { addTest(); true })
        },
    ) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp)
                .combinedClickable(role = Role.Button, onClick = { detail = true }, onLongClick = addTest)
                .padding(horizontal = 12.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Coluna das horas: largura = a do conteúdo, nunca parte as horas (letra grande).
            Column(Modifier.width(IntrinsicSize.Max)) {
                Text(
                    l.start.localTime().formatTime(), style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1, softWrap = false,
                )
                Text(
                    l.end.localTime().formatTime(), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false,
                )
            }
            Column(Modifier.weight(1f)) {
                Text(subject, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                l.teacher?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (l.hasTest || l.absence != null) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (l.hasTest) TestBadge()
                        l.absence?.let { AbsenceBadge(it.justified) }
                    }
                }
            }
            if (addTest != null) {
                IconButton(onClick = addTest, Modifier.clearAndSetSemantics { }) {
                    Icon(Icons.Outlined.EventAvailable, null)
                }
            }
        }
    }
    if (detail) {
        ModalBottomSheet(onDismissRequest = { detail = false }) {
            LessonDetail(l, Modifier.padding(horizontal = 24.dp).padding(bottom = 24.dp), onAddTest = addTest)
        }
    }
}

/** Mês em grelha (segunda a domingo): ponto nos dias com teste; toque abre o detalhe do dia. */
@Composable
private fun MonthView(state: SchoolUiState, events: List<pt.escolapais.core.model.AgendaEvent>, onMonth: (Int) -> Unit, onOpenDay: (java.time.LocalDate) -> Unit) {
    val month = state.month
    val testDays = events.filter { it.isTest }.map { it.date }.toSet()
    val lessonDays = events.filter { it.isLesson }.map { it.date }.toSet()
    val first = currentWeekStart(month.atDay(1))
    val weeks = (0..5).map { w -> (0..6).map { first.plusDays((w * 7 + it).toLong()) } }.filter { w -> w.any { it.month == month.month } }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            IconButton(onClick = { onMonth(-1) }) { Icon(Icons.AutoMirrored.Outlined.KeyboardArrowLeft, stringResource(R.string.month_previous)) }
            Text(month.formatLong(), style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
            IconButton(onClick = { onMonth(1) }) { Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, stringResource(R.string.month_next)) }
        }
        Row(Modifier.fillMaxWidth()) {
            weeks.first().forEach { d ->
                Text(d.weekdayShort(), Modifier.weight(1f), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            }
        }
        weeks.forEach { week ->
            Row(Modifier.fillMaxWidth()) {
                week.forEach { d ->
                    val inMonth = d.month == month.month
                    val hasTest = d in testDays
                    val label = d.formatLong() + if (hasTest) ", " + stringResource(R.string.badge_test) else ""
                    Column(
                        Modifier.weight(1f).heightIn(min = 48.dp)
                            .clickable(role = Role.Button) { onOpenDay(d) }
                            .semantics(mergeDescendants = true) { contentDescription = label },
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
                    ) {
                        Text(
                            d.dayOfMonth.toString(), style = MaterialTheme.typography.bodyLarge,
                            color = when {
                                d == state.today -> MaterialTheme.colorScheme.primary
                                inMonth && d in lessonDays -> MaterialTheme.colorScheme.onSurface
                                else -> MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            fontWeight = if (d == state.today) androidx.compose.ui.text.font.FontWeight.Bold else null,
                        )
                        // Marca com texto (não só cor): "T" nos dias com teste.
                        Text(if (hasTest) "T" else " ", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }
        Text(stringResource(R.string.month_legend), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LessonDetail(l: ScheduleLine, modifier: Modifier = Modifier, onAddTest: (() -> Unit)? = null) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(l.subject ?: stringResource(R.string.school_event), style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
        Text(timeRange(l.start, l.end), style = MaterialTheme.typography.bodyLarge)
        l.teacher?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
        l.test?.let { t ->
            TestBadge()
            (t.title ?: t.details)?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
            if (onAddTest != null) {
                androidx.compose.material3.OutlinedButton(onClick = onAddTest, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.test_add_to_calendar))
                }
            }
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
    val periods = (state.periodAssessments as? Section.Content)?.items?.let(::periodsWithGrades).orEmpty()
    val periodsDone = state.periodAssessments !is Section.Loading
    val summary = (state.evaluations as? Section.Content)?.items.orEmpty()
    // Avaliações por período (intercalares e finais), mais recentes primeiro.
    periods.forEach { p -> item("period-${p.kind}-${p.periodId}") { PeriodAssessmentCard(p) } }
    if (state.periodAssessments is Section.Loading) item("periods-loading") { SkeletonCard() }
    if (periods.isNotEmpty() && summary.isNotEmpty()) item("summary-title") {
        Text(stringResource(R.string.evaluations_year_summary), style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
    }
    item("evaluations") {
        // Se há avaliações por período, o resumo do ano só aparece quando existe; senão mostra o estado vazio/indisponível.
        if (periods.isNotEmpty() && state.evaluations !is Section.Content) return@item
        if (periods.isNotEmpty() && summary.isEmpty()) return@item
        if (!periodsDone) return@item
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

// ---------- Acessos ----------

private fun LazyListScope.accessTab(state: SchoolUiState, onRefresh: () -> Unit) {
    if (state.cardAccounts.isNotEmpty()) item("card") {
        val total = pt.escolapais.core.model.Money(state.cardAccounts.sumOf { it.balanceCents }).format()
        val text = stringResource(R.string.access_card_balance, total)
        TodayCard(text, sources = listOf(Source.INOVAR), description = text) {
            if (state.cardAccounts.size > 1) {
                state.cardAccounts.forEach {
                    Text("${it.name}: ${pt.escolapais.core.model.Money(it.balanceCents).format()}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
    item("access") {
        SectionBody(
            state.access, "access", onRefresh, unavailableSource = Source.INOVAR,
            empty = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(stringResource(R.string.access_empty), style = MaterialTheme.typography.bodyLarge)
                    Text(stringResource(R.string.access_empty_hint), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            },
        ) { events ->
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                events.groupBy { it.at.atZone(pt.escolapais.core.model.SCHOOL_ZONE).toLocalDate() }.toSortedMap(compareByDescending { it }).forEach { (day, list) ->
                    val lines = list.sortedBy { it.at }
                    val title = "${day.weekdayLong()}, ${day.formatShort()}"
                    val lineTexts = lines.map { e ->
                        stringResource(if (e.kind == pt.escolapais.core.model.AccessKind.IN) R.string.access_in_at else R.string.access_out_at, e.at.localTime().formatTime())
                    }
                    TodayCard(title, sources = listOf(Source.INOVAR), description = title + ". " + lineTexts.joinToString(". ")) {
                        lines.forEachIndexed { i, e ->
                            val isIn = e.kind == pt.escolapais.core.model.AccessKind.IN
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                androidx.compose.material3.Icon(
                                    if (isIn) Icons.Outlined.Login else Icons.AutoMirrored.Outlined.Logout, null,
                                    tint = if (isIn) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.tertiary,
                                )
                                Text(lineTexts[i] + (e.place?.let { " · $it" } ?: ""), style = MaterialTheme.typography.bodyLarge)
                            }
                        }
                    }
                }
            }
        }
    }
}

// ---------- Datas ----------

// ---------- Eventos ----------

@Composable
private fun eventTypeLabel(t: EventType) = stringResource(
    when (t) {
        EventType.TEST -> R.string.badge_test
        EventType.ACTIVITY -> R.string.event_type_activity
        EventType.DATE -> R.string.event_type_date
        EventType.OTHER -> R.string.event_type_other
    },
)

private fun eventTypeIcon(t: EventType) = when (t) {
    EventType.TEST -> Icons.Outlined.Quiz
    EventType.ACTIVITY -> Icons.Outlined.Festival
    EventType.DATE -> Icons.Outlined.Event
    EventType.OTHER -> Icons.Outlined.Flag
}

@Composable
private fun relativeText(l: RelativeLabel): String = when (l) {
    RelativeLabel.Today -> stringResource(R.string.rel_today)
    RelativeLabel.Tomorrow -> stringResource(R.string.rel_tomorrow)
    is RelativeLabel.Days -> pluralStringResource(R.plurals.rel_days, l.n, l.n)
    is RelativeLabel.Weeks -> pluralStringResource(R.plurals.rel_weeks, l.n, l.n)
}

@Composable
private fun weekTitle(w: EventWeek, today: java.time.LocalDate): String = when (w.relation(today)) {
    WeekRelation.THIS -> stringResource(R.string.events_this_week)
    WeekRelation.NEXT -> stringResource(R.string.events_next_week)
    WeekRelation.OTHER -> stringResource(R.string.week_of, w.monday.dayOfMonth, w.monday.plusDays(4).formatShort())
}

private fun LazyListScope.eventsTab(state: SchoolUiState, onRefresh: () -> Unit, onOpenDay: (java.time.LocalDate) -> Unit) {
    val agenda = state.agenda as? Section.Content
    val dates = state.dates as? Section.Content
    if (agenda == null && dates == null) {
        item("events-state") {
            SectionBody(
                if (state.agenda is Section.Loading) state.dates else state.agenda, "events", onRefresh, unavailableSource = Source.INOVAR,
                empty = {}, content = {},
            )
        }
        return
    }
    val events = schoolEvents(agenda?.items.orEmpty(), dates?.items.orEmpty())
    if (events.isEmpty()) {
        item("events-empty") {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stringResource(R.string.events_empty_title), style = MaterialTheme.typography.titleMedium)
                Text(stringResource(R.string.events_empty_hint), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        return
    }
    val (upcoming, past) = splitEvents(events, state.today)
    val allAgenda = agenda?.items.orEmpty()
    if (upcoming.isNotEmpty()) {
        item("events-upcoming") {
            Text(stringResource(R.string.events_upcoming), style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
        }
        groupByWeek(upcoming).forEach { w ->
            item(key = "ew${w.monday}") {
                Text(weekTitle(w, state.today), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
            }
            w.events.forEachIndexed { i, e ->
                item(key = "e${e.date}-${e.start}-${e.type}-$i") { EventCard(e, state, allAgenda, past = false, onOpenDay = onOpenDay) }
            }
        }
    }
    if (past.isNotEmpty()) {
        item("events-past") { PastEvents(past, state, allAgenda, onOpenDay) }
    }
}

@Composable
private fun PastEvents(past: List<SchoolEvent>, state: SchoolUiState, agenda: List<pt.escolapais.core.model.AgendaEvent>, onOpenDay: (java.time.LocalDate) -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton(onClick = { open = !open }, modifier = Modifier.heightIn(min = 48.dp)) {
            Text(
                stringResource(if (open) R.string.events_past_hide else R.string.events_past_show, past.size),
                style = MaterialTheme.typography.titleSmall,
            )
        }
        if (open) past.forEach { EventCard(it, state, agenda, past = true, onOpenDay = onOpenDay) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EventCard(
    e: SchoolEvent, state: SchoolUiState, agenda: List<pt.escolapais.core.model.AgendaEvent>, past: Boolean,
    onOpenDay: (java.time.LocalDate) -> Unit,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val typeLabel = eventTypeLabel(e.type)
    val title = e.title ?: typeLabel
    val whenText = buildString {
        append(e.date.formatLong().replaceFirstChar { it.lowercase() })
        if (e.start != null && e.end != null) append(" · ").append(timeRange(e.start, e.end))
    }
    val rel = if (past) null else relativeLabel(e.date, state.today)
    val relText = rel?.let { relativeText(it) }
    val add = e.test?.takeIf { !past }?.let { t -> { context.startAddTest(testSpec(state.studentId.orEmpty(), state.studentName.orEmpty(), t, agenda)) } }
    val desc = listOfNotNull(typeLabel, title, whenText, relText, e.info).joinToString(". ")
    Box(Modifier.alpha(if (past) 0.65f else 1f)) {
        TodayCard(
            title, tone = if (e.type == EventType.TEST) Tone.Info else Tone.Neutral,
            description = desc, onClick = { onOpenDay(e.date) },
        ) {
            Text(whenText, style = MaterialTheme.typography.bodyMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (e.type == EventType.TEST) TestBadge()
                else pt.escolapais.app.ui.components.StatusPill(eventTypeIcon(e.type), typeLabel, Tone.Neutral)
                relText?.let { pt.escolapais.app.ui.components.StatusPill(Icons.Outlined.Event, it, Tone.Neutral) }
            }
            e.info?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            if (add != null) {
                androidx.compose.material3.OutlinedButton(onClick = add, modifier = Modifier.heightIn(min = 48.dp)) {
                    Icon(Icons.Outlined.EventAvailable, null)
                    Text(stringResource(R.string.test_add_to_calendar), Modifier.padding(start = 8.dp))
                }
            }
        }
    }
}
