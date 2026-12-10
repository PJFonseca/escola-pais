package pt.escolapais.app.ui.today

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Campaign
import androidx.compose.material.icons.outlined.Grade
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Payments
import androidx.compose.material.icons.outlined.Quiz
import androidx.compose.material.icons.outlined.Restaurant
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import pt.escolapais.app.R
import pt.escolapais.app.di.appViewModel
import pt.escolapais.app.ui.common.ScheduleLine
import pt.escolapais.app.ui.common.Section
import pt.escolapais.app.ui.common.agoText
import pt.escolapais.app.ui.common.formatEuro
import pt.escolapais.app.ui.common.formatLong
import pt.escolapais.app.ui.common.formatShort
import pt.escolapais.app.ui.common.formatTime
import pt.escolapais.app.ui.common.itemsOrEmpty
import pt.escolapais.app.ui.common.localTime
import pt.escolapais.app.ui.common.portalRes
import pt.escolapais.app.ui.components.colors
import pt.escolapais.app.ui.common.weekdayLong
import pt.escolapais.app.ui.common.weekdayShort
import pt.escolapais.app.ui.components.AbsenceBadge
import pt.escolapais.app.ui.components.ErrorState
import pt.escolapais.app.ui.components.SkeletonCard
import pt.escolapais.app.ui.components.StaleBanner
import pt.escolapais.app.ui.components.StatusPill
import pt.escolapais.app.ui.components.TestBadge
import pt.escolapais.app.ui.components.Tone
import pt.escolapais.app.ui.components.TodayCard
import pt.escolapais.app.ui.components.UnavailableState
import pt.escolapais.app.ui.components.ToneIcon
import pt.escolapais.app.ui.shell.SelectionUiState
import pt.escolapais.app.ui.shell.Targets
import pt.escolapais.app.ui.theme.LocalDarkTheme
import pt.escolapais.app.ui.theme.StudentPalette
import pt.escolapais.core.connector.Capability
import pt.escolapais.core.model.MealStatus
import pt.escolapais.core.model.Source

/** Destinos a partir do ecrã Hoje. */
data class TodayNav(
    val onOpenMeals: () -> Unit = {},
    val onOpenSchool: () -> Unit = {},
    val onOpenEvaluations: () -> Unit = {},
    val onOpenFinance: () -> Unit = {},
    val onOpenMessages: () -> Unit = {},
    /** Escola > Entradas e saídas. */
    val onOpenAccess: () -> Unit = {},
    /** Escola > Faltas. */
    val onOpenAbsences: () -> Unit = {},
    /** Escola > Eventos (onde estão os próximos testes). */
    val onOpenTests: () -> Unit = {},
    /** Finanças > Cartão. */
    val onOpenCard: () -> Unit = {},
    val onSelectStudent: (String) -> Unit = {},
    val onAddAccount: () -> Unit = {},
    val accounts: Map<String, Source> = emptyMap(),
    val onLinkProfile: (String, Source) -> Unit = { _, _ -> },
)

@Composable
fun TodayScreen(
    targets: Targets,
    selection: SelectionUiState,
    refreshTick: Int,
    nav: TodayNav,
    modifier: Modifier = Modifier,
) {
    val vm = appViewModel { TodayViewModel(it.repository, it.clock, it::seenKeys) }
    val state by vm.state.collectAsStateWithLifecycle()
    LaunchedEffect(targets) { vm.load(targets) }
    LaunchedEffect(refreshTick) { if (refreshTick > 0) vm.refresh() }
    TodayContent(state, selection, nav, vm::refresh, modifier)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TodayContent(
    state: TodayUiState,
    selection: SelectionUiState,
    nav: TodayNav,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
) {
    PullToRefreshBox(isRefreshing = state.isRefreshing, onRefresh = onRefresh, modifier = modifier.fillMaxSize()) {
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val first = state.summaries.firstOrNull()
            if (first != null) item(key = "header") {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        first.today.formatLong(), style = MaterialTheme.typography.headlineSmall,
                        modifier = Modifier.semantics { heading() },
                    )
                    state.loadedAt?.let {
                        Text(
                            stringResource(R.string.updated_ago, agoText(it)),
                            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            if (first != null) item(key = "stale") {
                val sections = state.summaries.flatMap { listOf(it.meals, it.agenda, it.absences, it.messages, it.invoices) }
                StaleBanner(sections, state.loadedAt, onRefresh)
            }
            if (state.isAll) {
                items(state.summaries, key = { it.student.id }) { s -> AllStudentsCard(s, selection, nav) }
            } else {
                state.summaries.firstOrNull()?.let { s -> singleStudent(s, nav, onRefresh) }
            }
        }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.singleStudent(s: TodaySummary, nav: TodayNav, onRefresh: () -> Unit) {
    val attention = s.attention
    if (attention.isNotEmpty()) item("attention") { AttentionCard(s, attention, nav, onRefresh) }
    if (s.has(Capability.MEALS)) item("lunch") { LunchCard(s, nav, onRefresh) }
    if (s.has(Capability.AGENDA)) {
        item("school") { SchoolTodayCard(s, nav, onRefresh) }
        if (s.upcomingTests.isNotEmpty()) item("tests") { TestsCard(s, nav) }
    }
    if (s.todayAccess.isNotEmpty()) item("access") { AccessCard(s, nav) }
    s.cardBalanceCents?.let { cents -> item("card") { CardBalanceCard(cents, nav) } }
    if (s.newGrades.isNotEmpty()) item("grades") { NewGradesCard(s, nav) }
    // Faltas: só quando há injustificadas; sem elas o bloco não aparece.
    if (s.has(Capability.ABSENCES) && s.absences is Section.Content && s.unjustifiedAbsences > 0) item("absences") { AbsencesCard(s, nav, onRefresh) }
    if (s.has(Capability.MESSAGES) && s.messages is Section.Content && s.unreadMessages.isNotEmpty()) item("notices") { NoticesCard(s, nav) }
    gapInvite(s, nav, Source.SIGA, Capability.MEALS, R.string.invite_siga_today, R.string.not_linked_siga_today, s.meals is Section.Loading)
    gapInvite(s, nav, Source.INOVAR, Capability.AGENDA, R.string.invite_inovar_today, R.string.not_linked_inovar_today, s.agenda is Section.Loading)
}

private fun androidx.compose.foundation.lazy.LazyListScope.gapInvite(
    s: TodaySummary, nav: TodayNav, source: Source, cap: Capability, addText: Int, linkText: Int, loading: Boolean,
) {
    if (loading) return // enquanto carrega não sabemos se a conta existe — não piscar o convite
    when (pt.escolapais.app.ui.common.platformGap(source, s.has(cap), nav.accounts, s.student)) {
        pt.escolapais.app.ui.common.PlatformGap.NO_ACCOUNT -> item("invite_$source") { InviteCard(addText, nav.onAddAccount) }
        pt.escolapais.app.ui.common.PlatformGap.NOT_LINKED ->
            item("invite_$source") { InviteCard(linkText) { nav.onLinkProfile(s.student.id, source) } }
        pt.escolapais.app.ui.common.PlatformGap.NONE -> Unit
    }
}

@Composable
private fun InviteCard(textRes: Int, onAdd: () -> Unit) {
    TodayCard(title = stringResource(R.string.invite_title), tone = Tone.Info, onClick = onAdd) {
        Text(stringResource(textRes), style = MaterialTheme.typography.bodyLarge)
    }
}

// ---------- Precisa de atenção ----------

@Composable
private fun AttentionCard(s: TodaySummary, items: List<Attention>, nav: TodayNav, onRefresh: () -> Unit) {
    val name = s.student.displayName
    val sources = items.mapNotNull {
        when (it) {
            is Attention.LunchDeadline -> it.meal.source
            is Attention.InvoiceDue -> it.invoice.source
            is Attention.SourceProblem -> it.source
        }
    }.toSet()
    val texts = items.map { attentionText(it, name) }
    TodayCard(
        title = stringResource(R.string.today_attention), tone = Tone.Warning, sources = sources,
        description = stringResource(R.string.today_attention) + ". " + texts.joinToString(". "),
    ) {
        items.forEachIndexed { i, a ->
            when (a) {
                is Attention.SourceProblem -> ErrorState(mapOf(a.source to a.error), "today", onRefresh, compact = true)
                is Attention.LunchDeadline -> AttentionRow(Icons.Outlined.Restaurant, texts[i])
                is Attention.InvoiceDue -> {
                    AttentionRow(Icons.Outlined.Payments, texts[i])
                    OutlinedButton(onClick = nav.onOpenFinance) { Text(stringResource(R.string.action_see_how_to_pay)) }
                }
            }
        }
    }
}

@Composable
private fun attentionText(a: Attention, name: String): String = when (a) {
    is Attention.LunchDeadline -> stringResource(R.string.attention_lunch, a.meal.bookingDeadline?.formatTime().orEmpty())
    is Attention.InvoiceDue -> {
        val amount = (a.invoice.amountDue ?: a.invoice.total).formatEuro()
        val label = a.invoice.lines.firstOrNull()?.substringAfter("— ", "")?.ifBlank { null }
        when (val d = a.daysLeft) {
            null -> stringResource(R.string.attention_invoice_open, label ?: a.invoice.number, amount)
            else -> when {
                d < 0 -> stringResource(R.string.attention_invoice_overdue, label ?: a.invoice.number, amount)
                d == 0L -> stringResource(R.string.attention_invoice_today, label ?: a.invoice.number, amount)
                else -> pluralStringResource(R.plurals.attention_invoice_due, d.toInt(), label ?: a.invoice.number, d.toInt(), amount)
            }
        }
    }
    is Attention.SourceProblem -> stringResource(R.string.attention_source_problem, stringResource(a.source.portalRes()))
}

@Composable
private fun AttentionRow(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
        ToneIcon(icon, Tone.Warning, Modifier.padding(top = 2.dp), size = 22)
        Text(text, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
    }
}

// ---------- Almoço ----------

@Composable
private fun LunchCard(s: TodaySummary, nav: TodayNav, onRefresh: () -> Unit) {
    val title = stringResource(R.string.today_lunch)
    when (val sec = s.meals) {
        Section.Loading -> SkeletonCard()
        Section.Unavailable -> TodayCard(title, tone = Tone.Info) { UnavailableState(Source.SIGA, compact = true) }
        is Section.Failed -> TodayCard(title, tone = Tone.Neutral) { ErrorState(sec.failures, "lunch", onRefresh, compact = true) }
        is Section.Content -> {
            val meal = s.todayMeal
            val name = s.student.displayName
            val source = listOf(Source.SIGA)
            if (meal == null || meal.status == MealStatus.UNAVAILABLE) {
                val next = s.nextBookedMeal
                val head = stringResource(R.string.lunch_none_today)
                val detail = next?.let { stringResource(R.string.lunch_next_booked, it.date.weekdayLong(), it.date.formatShort()) }
                TodayCard(title, sources = source, description = listOfNotNull(title, head, detail).joinToString(". "), onClick = nav.onOpenMeals) {
                    Text(head, style = MaterialTheme.typography.bodyLarge)
                    if (detail != null) Text(detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } else if (meal.booked) {
                // "Cancelar almoço": só enquanto o prazo não passou; depois o bloco desaparece do Hoje.
                val cancellable = s.cancellableLunch
                if (cancellable != null && cancellable.bookingDeadline != null) {
                    val cancelTitle = stringResource(R.string.today_cancel_lunch)
                    val deadline = stringResource(R.string.lunch_can_change, cancellable.bookingDeadline!!.formatTime())
                    val plate = listOfNotNull(cancellable.plate, cancellable.price?.formatEuro()).joinToString(" · ").ifBlank { null }
                    val fine = cancellable.fine?.takeIf { !it.isZero }?.let { stringResource(R.string.lunch_fine, it.formatEuro()) }
                    TodayCard(
                        cancelTitle, sources = source, tone = Tone.Warning,
                        description = listOfNotNull(cancelTitle, plate, deadline, fine).joinToString(". "), onClick = nav.onOpenMeals,
                    ) {
                        if (plate != null) Text(plate, style = MaterialTheme.typography.bodyLarge)
                        Text(deadline, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (fine != null) Text(fine, style = MaterialTheme.typography.bodyMedium, color = Tone.Warning.colors().content)
                    }
                }
            } else {
                val head = stringResource(R.string.lunch_not_booked)
                val detail = stringResource(R.string.lunch_not_booked_detail, name)
                TodayCard(title, sources = source, description = listOf(title, head, detail).joinToString(". "), onClick = nav.onOpenMeals) {
                    Text(head, style = MaterialTheme.typography.bodyLarge)
                    Text(detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

// ---------- Hoje na escola ----------

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SchoolTodayCard(s: TodaySummary, nav: TodayNav, onRefresh: () -> Unit) {
    val title = stringResource(R.string.today_school)
    when (val sec = s.agenda) {
        Section.Loading -> SkeletonCard()
        Section.Unavailable -> TodayCard(title, tone = Tone.Info) { UnavailableState(Source.INOVAR, compact = true) }
        is Section.Failed -> TodayCard(title) { ErrorState(sec.failures, "schedule", onRefresh, compact = true) }
        is Section.Content -> {
            val lines = s.todaySchedule
            val sources = listOf(Source.INOVAR)
            if (lines.isEmpty()) {
                val head = stringResource(R.string.school_no_classes)
                val next = s.nextSchoolDay?.let { (day, l) ->
                    stringResource(R.string.school_next_day, day.weekdayLong(), day.formatShort(), l.firstOrNull()?.start?.localTime()?.formatTime().orEmpty())
                }
                TodayCard(title, sources = sources, description = listOfNotNull(title, head, next).joinToString(". "), onClick = nav.onOpenSchool) {
                    Text(head, style = MaterialTheme.typography.bodyLarge)
                    if (next != null) Text(next, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } else {
                val shown = lines.take(8)
                val lineDescriptions = shown.map { scheduleLineDescription(it) }
                val desc = stringResource(R.string.today_school) + ". " + lineDescriptions.joinToString(". ")
                TodayCard(title, sources = sources, description = desc, onClick = nav.onOpenSchool) {
                    shown.forEach { ScheduleRow(it) }
                    if (lines.size > shown.size) {
                        Text(stringResource(R.string.school_see_full), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    }
                }
            }
        }
    }
}

@Composable
fun scheduleLineDescription(l: ScheduleLine): String {
    val parts = mutableListOf(l.start.localTime().formatTime() + " " + (l.subject ?: stringResource(R.string.school_event)))
    if (l.hasTest) parts += stringResource(R.string.test_for, l.subject ?: "")
    l.absence?.let { parts += stringResource(if (it.justified == true) R.string.absence_justified_desc else R.string.absence_unjustified_desc) }
    return parts.joinToString(". ")
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ScheduleRow(l: ScheduleLine, showEnd: Boolean = false, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
        Text(
            l.start.localTime().formatTime(),
            style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.widthIn(min = 48.dp), maxLines = 1, softWrap = false,
        )
        Column(Modifier.weight(1f)) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(l.subject ?: stringResource(R.string.school_event), style = MaterialTheme.typography.bodyLarge)
                if (l.hasTest) TestBadge()
                l.absence?.let { AbsenceBadge(it.justified) }
            }
        }
    }
}

// ---------- Próximos testes ----------

@Composable
private fun TestsCard(s: TodaySummary, nav: TodayNav) {
    if (s.agenda !is Section.Content) return
    val title = stringResource(R.string.today_tests)
    val tests = s.upcomingTests.take(3)
    if (tests.isEmpty()) return // sem testes nos próximos 7 dias o bloco não aparece
    run {
        val lines = tests.map { t ->
            val day = if (t.date == s.today) stringResource(R.string.day_today) else t.date.weekdayLong().replaceFirstChar { it.uppercase() }
            day to (t.subject ?: t.title ?: stringResource(R.string.school_event))
        }
        TodayCard(
            title, sources = listOf(Source.INOVAR),
            description = title + ". " + lines.joinToString(". ") { "${it.first}, ${it.second}" }, onClick = nav.onOpenTests,
        ) {
            lines.forEach { (day, subject) ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    ToneIcon(Icons.Outlined.Quiz, Tone.Info)
                    Text("$day · $subject", style = MaterialTheme.typography.bodyLarge)
                }
            }
        }
    }
}

// ---------- Novas avaliações ----------

@Composable
private fun NewGradesCard(s: TodaySummary, nav: TodayNav) {
    val title = stringResource(R.string.today_new_grades)
    val lines = s.newGrades.map { p ->
        stringResource(if (p.kind == pt.escolapais.core.model.AssessmentKind.FINAL) R.string.today_new_grades_final else R.string.today_new_grades_intercalar, p.periodName)
    }
    TodayCard(
        title, tone = Tone.Info, sources = listOf(Source.INOVAR),
        description = title + ". " + lines.joinToString(". "), onClick = nav.onOpenEvaluations,
    ) {
        lines.forEach { l ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                ToneIcon(Icons.Outlined.Grade, Tone.Info)
                Text(l, style = MaterialTheme.typography.bodyLarge)
            }
        }
    }
}

// ---------- Faltas ----------

@Composable
private fun AbsencesCard(s: TodaySummary, nav: TodayNav, onRefresh: () -> Unit) {
    val title = stringResource(R.string.today_absences)
    when (val sec = s.absences) {
        Section.Loading -> SkeletonCard()
        Section.Unavailable -> TodayCard(title, tone = Tone.Info) { UnavailableState(Source.INOVAR, compact = true) }
        is Section.Failed -> TodayCard(title) { ErrorState(sec.failures, "absences", onRefresh, compact = true) }
        is Section.Content -> {
            val n = s.unjustifiedAbsences
            if (n > 0) {
                val head = pluralStringResource(R.plurals.absences_to_justify, n, n)
                val recent = s.recentAbsence?.let { "${it.subject.orEmpty()}, ${it.date.weekdayLong()}".trim(' ', ',') }
                TodayCard(
                    title, tone = Tone.Warning, sources = listOf(Source.INOVAR),
                    description = listOfNotNull(title, head, recent).joinToString(". "), onClick = nav.onOpenAbsences,
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        ToneIcon(Icons.Outlined.Warning, Tone.Warning)
                        Text(head, style = MaterialTheme.typography.bodyLarge)
                    }
                    if (recent != null) Text(recent, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}

// ---------- Entradas e saídas (hoje) ----------

/** Entrada e saída de hoje ("Entrou às 08:03 · Saiu às 14:00"); só a entrada se ainda não saiu. Toque: Escola > Entradas e saídas. */
@Composable
private fun AccessCard(s: TodaySummary, nav: TodayNav) {
    val parts = listOfNotNull(
        s.firstEntry?.let { stringResource(R.string.today_access_in, it.at.localTime().formatTime()) },
        s.lastExit?.let { stringResource(R.string.today_access_out, it.at.localTime().formatTime()) },
    )
    if (parts.isEmpty()) return
    val title = stringResource(R.string.tab_access)
    val text = parts.joinToString(" · ")
    TodayCard(title, sources = listOf(Source.INOVAR), description = "$title. $text", onClick = nav.onOpenAccess) {
        Text(text, style = MaterialTheme.typography.bodyLarge)
    }
}

// ---------- Saldo do cartão ----------

/** Saldo do cartão NORMAL (Unicard/Inovar), não o saldo das refeições. Toque: Finanças > Cartão. */
@Composable
private fun CardBalanceCard(cents: Long, nav: TodayNav) {
    val title = stringResource(R.string.today_card)
    val text = stringResource(R.string.finance_balance, pt.escolapais.core.model.Money(cents).formatEuro())
    TodayCard(title, sources = listOf(Source.INOVAR), description = "$title. $text", onClick = nav.onOpenCard) {
        Text(text, style = MaterialTheme.typography.bodyLarge)
    }
}

// ---------- Avisos novos ----------

@Composable
private fun NoticesCard(s: TodaySummary, nav: TodayNav) {
    val unread = s.unreadMessages
    if (unread.isEmpty()) return // o bloco de avisos só aparece quando há avisos novos
    val title = stringResource(R.string.today_notices, unread.size)
    val sources = unread.map { it.source }.toSet()
    TodayCard(title, sources = sources, description = title + ". " + unread.first().title, onClick = nav.onOpenMessages) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            ToneIcon(Icons.Outlined.Campaign, Tone.Info)
            Text(unread.first().title, style = MaterialTheme.typography.bodyLarge)
        }
    }
}

// ---------- Vista "Todos os educandos" ----------

@Composable
private fun AllStudentsCard(s: TodaySummary, selection: SelectionUiState, nav: TodayNav) {
    val dark = LocalDarkTheme.current
    val side = StudentPalette.color(selection.colorIndex(s.student), dark)
    val name = s.student.displayName
    data class Line(val icon: androidx.compose.ui.graphics.vector.ImageVector, val tone: Tone, val text: String)
    val lines = buildList {
        if (s.has(Capability.MEALS)) {
            val m = s.todayMeal
            add(
                when {
                    s.meals is Section.Loading -> Line(Icons.Outlined.Restaurant, Tone.Neutral, stringResource(R.string.loading))
                    m?.booked == true -> Line(Icons.Outlined.Restaurant, Tone.Success, stringResource(R.string.lunch_booked))
                    m != null && m.status == MealStatus.NOT_BOOKED -> Line(Icons.Outlined.Restaurant, Tone.Neutral, stringResource(R.string.lunch_not_booked_short))
                    s.meals is Section.Failed -> Line(Icons.Outlined.Info, Tone.Info, stringResource(R.string.all_section_error))
                    else -> Line(Icons.Outlined.Restaurant, Tone.Neutral, stringResource(R.string.lunch_none_today))
                },
            )
        }
        if (s.has(Capability.AGENDA) && s.agenda is Section.Content) {
            s.upcomingTests.firstOrNull()?.let { t ->
                add(Line(Icons.Outlined.Quiz, Tone.Info, stringResource(R.string.all_test, t.date.weekdayShort().lowercase(), t.subject ?: "")))
            }
        }
        if (s.has(Capability.ABSENCES) && s.absences is Section.Content) {
            val n = s.unjustifiedAbsences
            if (n > 0) add(Line(Icons.Outlined.Warning, Tone.Warning, pluralStringResource(R.plurals.absences_to_justify, n, n)))
        }
        if (s.attention.isEmpty() && none { it.tone == Tone.Warning } && !s.isLoading) {
            add(Line(Icons.Outlined.CheckCircle, Tone.Success, stringResource(R.string.all_in_order)))
        }
        s.attention.filterIsInstance<Attention.InvoiceDue>().firstOrNull()?.let {
            add(Line(Icons.Outlined.Payments, Tone.Warning, attentionText(it, name)))
        }
    }
    TodayCard(
        title = name, sideColor = side, onClick = { nav.onSelectStudent(s.student.id) },
        description = name + ". " + lines.joinToString(". ") { it.text },
    ) {
        lines.forEach { l ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                ToneIcon(l.icon, l.tone)
                Text(l.text, style = MaterialTheme.typography.bodyLarge)
            }
        }
    }
}
