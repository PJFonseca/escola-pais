package pt.escolapais.app.ui.today

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import pt.escolapais.app.ui.common.ScheduleLine
import pt.escolapais.app.ui.common.Section
import pt.escolapais.app.ui.common.failuresOrEmpty
import pt.escolapais.app.ui.common.itemsOrEmpty
import pt.escolapais.app.ui.common.needsAccountAction
import pt.escolapais.app.ui.common.refreshedWith
import pt.escolapais.app.ui.common.scheduleOf
import pt.escolapais.app.ui.common.toSection
import pt.escolapais.app.ui.shell.Targets
import pt.escolapais.core.connector.Capability
import pt.escolapais.core.model.AbsenceSummary
import pt.escolapais.core.model.AgendaEvent
import pt.escolapais.core.model.Invoice
import pt.escolapais.core.model.InvoiceStatus
import pt.escolapais.core.model.Meal
import pt.escolapais.core.model.MealStatus
import pt.escolapais.core.model.Message
import pt.escolapais.core.model.PeriodAssessment
import pt.escolapais.core.model.SCHOOL_ZONE
import pt.escolapais.core.model.Source
import pt.escolapais.core.model.Student
import pt.escolapais.app.data.invalidateCache
import pt.escolapais.core.repository.SchoolRepository
import pt.escolapais.core.result.ConnectorError
import java.time.Clock
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters

/** Pendência no topo do Hoje ("Precisa de atenção"). */
sealed interface Attention {
    /** Almoço marcado que ainda pode ser desmarcado. */
    data class LunchDeadline(val meal: Meal) : Attention

    /** Fatura em atraso (`daysLeft < 0`), a vencer em breve, ou por pagar sem data-limite (`daysLeft == null`). */
    data class InvoiceDue(val invoice: Invoice, val daysLeft: Long?) : Attention

    /** Conta que precisa de uma ação do encarregado (captcha, palavra-passe, confirmar no portal). */
    data class SourceProblem(val source: Source, val error: ConnectorError) : Attention
}

/** Resumo do dia de um educando. As secções falham e carregam de forma independente. */
data class TodaySummary(
    val student: Student,
    val capabilities: Set<Capability> = emptySet(),
    val today: LocalDate,
    val now: LocalDateTime,
    val meals: Section<Meal> = Section.Loading,
    val agenda: Section<AgendaEvent> = Section.Loading,
    /** Eventos da semana seguinte (só carregados ao fim de semana, para mostrar o próximo dia com aulas). */
    val nextWeek: List<AgendaEvent> = emptyList(),
    val absences: Section<AbsenceSummary> = Section.Loading,
    val messages: Section<Message> = Section.Loading,
    val invoices: Section<Invoice> = Section.Loading,
    /** Períodos cujas notas saíram nos últimos 7 dias (cartão "Novas avaliações"). */
    val newGrades: List<PeriodAssessment> = emptyList(),
    /** Acessos de hoje à escola (Unicard), por ordem; vazio = nada hoje. */
    val todayAccess: List<pt.escolapais.core.model.SchoolAccessEvent> = emptyList(),
    /** Saldo do cartão NORMAL (Unicard/Inovar) em cêntimos; `null` se o educando não tem saldo de cartão. */
    val cardBalanceCents: Long? = null,
) {
    /** Primeira entrada de hoje. */
    val firstEntry: pt.escolapais.core.model.SchoolAccessEvent? get() =
        todayAccess.filter { it.kind == pt.escolapais.core.model.AccessKind.IN }.minByOrNull { it.at }

    /** Última saída de hoje (depois da primeira entrada, se esta existir). */
    val lastExit: pt.escolapais.core.model.SchoolAccessEvent? get() {
        val entry = firstEntry
        return todayAccess.filter { it.kind == pt.escolapais.core.model.AccessKind.OUT && (entry == null || it.at >= entry.at) }
            .maxByOrNull { it.at }
    }

    /** Almoço de hoje marcado e que ainda se pode desmarcar (prazo não passado). */
    val cancellableLunch: Meal? get() = todayMeal?.takeIf { it.booked && it.canChange(now) }

    fun has(c: Capability) = c in capabilities

    val todayMeal: Meal? get() = meals.itemsOrEmpty().filter { it.date == today }
        .let { list -> list.firstOrNull { it.status != MealStatus.UNAVAILABLE } ?: list.firstOrNull() }

    val nextBookedMeal: Meal? get() = meals.itemsOrEmpty().filter { it.booked && it.date > today }.minByOrNull { it.date }

    val todaySchedule: List<ScheduleLine> get() = scheduleOf(agenda.itemsOrEmpty(), today)

    /** Primeiro dia com aulas depois de hoje (esta semana ou, ao fim de semana, a seguinte). */
    val nextSchoolDay: Pair<LocalDate, List<ScheduleLine>>? get() {
        val events = agenda.itemsOrEmpty() + nextWeek
        val day = events.filter { it.isLesson && it.date > today }.minOfOrNull { it.date } ?: return null
        return day to scheduleOf(events, day)
    }

    val upcomingTests: List<AgendaEvent> get() {
        val limit = today.plusDays(7)
        val nowInstant = now.atZone(SCHOOL_ZONE).toInstant()
        return agenda.itemsOrEmpty().filter { it.isTest && it.end >= nowInstant && it.date <= limit }.sortedBy { it.start }
    }

    val unjustifiedAbsences: Int get() = absences.itemsOrEmpty().sumOf { it.unjustified }

    /** Última falta por justificar conhecida pela agenda da semana. */
    val recentAbsence: AgendaEvent? get() =
        agenda.itemsOrEmpty().filter { it.absence != null && it.absence?.justified != true }.maxByOrNull { it.start }

    val unreadMessages: List<Message> get() = messages.itemsOrEmpty().filter { !it.read }

    val attention: List<Attention> get() = buildList {
        val problems = listOf(meals, agenda, absences, messages, invoices)
            .flatMap { it.failuresOrEmpty().entries }
            .filter { it.value.needsAccountAction() }
            .distinctBy { it.key }
        problems.forEach { add(Attention.SourceProblem(it.key, it.value)) }
        todayMeal?.takeIf { it.booked && it.canChange(now) && it.bookingDeadline != null }?.let { add(Attention.LunchDeadline(it)) }
        invoices.itemsOrEmpty().mapNotNull { inv ->
            val due = inv.dueDate
            val days = due?.let { ChronoUnit.DAYS.between(today, it) }
            when {
                inv.status == InvoiceStatus.OVERDUE -> Attention.InvoiceDue(inv, days ?: -1)
                inv.status == InvoiceStatus.PENDING && (days == null || days <= 7) -> Attention.InvoiceDue(inv, days)
                else -> null
            }
        }.sortedBy { it.daysLeft ?: Long.MAX_VALUE }.forEach { add(it) }
    }

    /** Há pelo menos uma secção a carregar. */
    val isLoading: Boolean get() = listOf(meals, agenda, absences, messages, invoices).any { it is Section.Loading }
}

data class TodayUiState(
    val summaries: List<TodaySummary> = emptyList(),
    val isAll: Boolean = false,
    val isRefreshing: Boolean = false,
    val loadedAt: Instant? = null,
)

class TodayViewModel(
    private val repository: SchoolRepository,
    private val clock: Clock,
    /** Avisos já registados ("gradesat|..."): dizem quando as notas foram detetadas pela primeira vez. */
    private val seen: () -> Set<String> = { emptySet() },
) : ViewModel() {
    private val _state = MutableStateFlow(TodayUiState())
    val state: StateFlow<TodayUiState> = _state.asStateFlow()

    init {
        // No arranque as contas ligam-se uma a uma: quando o conjunto de conectores muda (ou termina de ligar), recarrega
        // tudo como um pull-to-refresh, senão as secções que dependem de capacidades ainda em falta ficam por carregar.
        viewModelScope.launch { repository.connectorsVersion.drop(1).collect { refresh() } }
    }

    private var job: Job? = null
    private var current: Targets? = null

    fun load(targets: Targets) {
        if (targets == current) return
        current = targets
        start(targets)
    }

    fun refresh() {
        repository.invalidateCache()
        current?.let { start(it) }
    }

    private fun start(targets: Targets) {
        job?.cancel()
        val now = LocalDateTime.now(clock)
        val previous = _state.value.summaries.associateBy { it.student.id }
        _state.value = TodayUiState(
            summaries = targets.students.map { s ->
                previous[s.id]?.copy(student = s, today = now.toLocalDate(), now = now)
                    ?: TodaySummary(s, repository.capabilities(s.id), now.toLocalDate(), now)
            },
            isAll = targets.isAll,
            isRefreshing = true,
            loadedAt = _state.value.loadedAt,
        )
        job = viewModelScope.launch {
            coroutineScope {
                targets.students.forEach { s -> launch { loadStudent(s, now) } }
            }
            _state.update { it.copy(isRefreshing = false, loadedAt = clock.instant()) }
        }
    }

    private fun update(studentId: String, change: (TodaySummary) -> TodaySummary) {
        _state.update { st -> st.copy(summaries = st.summaries.map { if (it.student.id == studentId) change(it) else it }) }
    }

    private suspend fun loadStudent(student: Student, now: LocalDateTime) = coroutineScope {
        val id = student.id
        val today = now.toLocalDate()
        val caps = repository.capabilities(id)
        update(id) { it.copy(capabilities = caps) }
        if (Capability.MEALS in caps) launch {
            val r = repository.meals(id, YearMonth.from(today)).toSection()
            update(id) { it.copy(meals = it.meals.refreshedWith(r)) }
        }
        if (Capability.AGENDA in caps) launch {
            val r = repository.agendaWeek(id, null).toSection()
            update(id) { it.copy(agenda = it.agenda.refreshedWith(r)) }
            val weekend = today.dayOfWeek >= DayOfWeek.SATURDAY
            if (weekend && r is Section.Content) {
                val monday = today.with(TemporalAdjusters.next(DayOfWeek.MONDAY))
                val next = repository.agendaWeek(id, monday)
                update(id) { it.copy(nextWeek = next.items) }
            }
        }
        if (Capability.ABSENCES in caps) launch {
            val r = repository.absenceSummary(id).toSection()
            update(id) { it.copy(absences = it.absences.refreshedWith(r)) }
        }
        if (Capability.MESSAGES in caps) launch {
            val r = repository.messages(id, today.minusDays(30)).toSection()
            update(id) { it.copy(messages = it.messages.refreshedWith(r)) }
        }
        if (Capability.PERIOD_ASSESSMENTS in caps) {
            val recent = pt.escolapais.app.notify.NotificationPlanner.recentGrades(seen(), id, today)
            if (recent.isNotEmpty()) launch {
                val items = repository.periodAssessments(id).items
                    .filter { it.hasGrades && "${it.kind}|${it.periodId}" in recent }
                update(id) { it.copy(newGrades = items) }
            }
        }
        if (Capability.SCHOOL_ACCESS in caps) launch {
            val todays = repository.schoolAccess(id).items
                .filter { it.at.atZone(SCHOOL_ZONE).toLocalDate() == today }.sortedBy { it.at }
            update(id) { it.copy(todayAccess = todays) }
        }
        // Só o cartão (Unicard/Inovar): as contas do SIGA são das refeições, não do cartão.
        if (Capability.CARD_BALANCE in caps || Capability.CARD_STATEMENT in caps) launch {
            val accounts = repository.cardAccounts(id).items.filter { it.source == Source.INOVAR }
            update(id) { it.copy(cardBalanceCents = if (accounts.isEmpty()) null else accounts.sumOf { a -> a.balanceCents }) }
        }
        if (Capability.FINANCE in caps) launch {
            val r = repository.invoices(id).toSection()
            update(id) { it.copy(invoices = it.invoices.refreshedWith(r)) }
        }
    }
}
