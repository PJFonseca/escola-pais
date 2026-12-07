package pt.escolapais.app.ui.school

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import pt.escolapais.app.ui.common.Section
import pt.escolapais.app.ui.common.refreshedWith
import pt.escolapais.app.ui.common.toSection
import pt.escolapais.core.connector.Capability
import pt.escolapais.core.model.AbsenceRecord
import pt.escolapais.core.model.AbsenceSummary
import pt.escolapais.core.model.AgendaEvent
import pt.escolapais.core.model.BehaviorRecord
import pt.escolapais.core.model.Evaluation
import pt.escolapais.core.model.PeriodAssessment
import pt.escolapais.core.model.ImportantDate
import pt.escolapais.app.data.invalidateCache
import pt.escolapais.core.repository.SchoolRepository
import pt.escolapais.app.ui.common.PlatformGap
import pt.escolapais.app.ui.common.platformGap
import pt.escolapais.core.model.Source
import java.time.Clock
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.TemporalAdjusters

enum class SchoolTab { SCHEDULE, EVENTS, ABSENCES, EVALUATIONS, BEHAVIOR, ACCESS }

/** Horário em agenda contínua por dias ou em mês (com marcas nos dias de testes). */
enum class ScheduleView { AGENDA, MONTH }

data class SchoolUiState(
    val studentId: String? = null,
    val studentName: String? = null,
    /** O educando tem conta de escola (Inovar) ligada. */
    val hasSchoolAccount: Boolean = true,
    val gap: PlatformGap = PlatformGap.NONE,
    val tab: SchoolTab = SchoolTab.SCHEDULE,
    val today: LocalDate,
    val scheduleView: ScheduleView = ScheduleView.AGENDA,
    val month: YearMonth = YearMonth.from(today),
    /** Dia pedido (toque no mês) para onde a agenda deve rolar; null = abrir no dia inicial. */
    val focusDay: LocalDate? = null,
    /** Todo o horário disponível (ano letivo; só a semana corrente se a plataforma não der mais). */
    val agenda: Section<AgendaEvent> = Section.Loading,
    val absenceSummary: Section<AbsenceSummary> = Section.Loading,
    val absenceHistory: Section<AbsenceRecord> = Section.Loading,
    val evaluations: Section<Evaluation> = Section.Loading,
    /** Avaliações intercalares e de fim de período (um item por período). */
    val periodAssessments: Section<PeriodAssessment> = Section.Loading,
    val behavior: Section<BehaviorRecord> = Section.Loading,
    val dates: Section<ImportantDate> = Section.Loading,
    /** Entradas e saídas da escola (SIGE), mais recentes primeiro. */
    val access: Section<pt.escolapais.core.model.SchoolAccessEvent> = Section.Loading,
    /** Contas do cartão (saldo); vazio se indisponível. */
    val cardAccounts: List<pt.escolapais.core.model.CardAccount> = emptyList(),
    val isRefreshing: Boolean = false,
    val loadedAt: Instant? = null,
) {
    /** O horário obtido cobre menos de duas semanas: a plataforma só deu a semana corrente. */
    val onlyCurrentWeek: Boolean
        get() {
            val dates = (agenda as? Section.Content)?.items.orEmpty().map { it.date }
            return dates.isEmpty() || java.time.temporal.ChronoUnit.DAYS.between(dates.min(), dates.max()) < 14
        }
}

internal fun currentWeekStart(date: LocalDate): LocalDate = date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))

class SchoolViewModel(
    private val repository: SchoolRepository,
    private val clock: Clock,
) : ViewModel() {
    private val _state = MutableStateFlow(initial())
    val state: StateFlow<SchoolUiState> = _state.asStateFlow()

    init {
        // No arranque as contas ligam-se uma a uma: quando o conjunto de conectores muda (ou termina de ligar), recarrega
        // tudo como um pull-to-refresh, senão as secções que dependem de capacidades ainda em falta ficam por carregar.
        viewModelScope.launch { repository.connectorsVersion.drop(1).collect { refresh() } }
    }

    private fun initial(): SchoolUiState {
        return SchoolUiState(today = LocalDate.now(clock))
    }

    fun load(studentId: String) {
        if (_state.value.studentId == studentId) return
        _state.value = initial().copy(
            studentId = studentId, tab = _state.value.tab,
            studentName = repository.students.value.firstOrNull { it.id == studentId }?.displayName,
        )
        loadTab(_state.value.tab, force = true)
    }

    /** Recarrega só o separador visível, ignorando a cache. */
    fun refresh() {
        repository.invalidateCache()
        loadTab(_state.value.tab, force = true)
    }

    fun selectTab(tab: SchoolTab) {
        _state.update { it.copy(tab = tab) }
        loadTab(tab, force = false)
    }

    fun setScheduleView(view: ScheduleView) = _state.update { it.copy(scheduleView = view, focusDay = null, month = YearMonth.from(it.today)) }

    fun changeMonth(delta: Int) = _state.update { it.copy(month = it.month.plusMonths(delta.toLong())) }

    /** Toque num dia do mês: abre a agenda nesse dia (ou no primeiro dia com aulas a seguir). */
    fun openDay(day: LocalDate) = _state.update { it.copy(tab = SchoolTab.SCHEDULE, scheduleView = ScheduleView.AGENDA, focusDay = day, month = YearMonth.from(day)) }

    private fun loadTab(tab: SchoolTab, force: Boolean) {
        val s = _state.value
        val id = s.studentId ?: return
        val caps = repository.capabilities(id)
        val has = Capability.AGENDA in caps || Capability.ABSENCES in caps
        _state.update {
            it.copy(
                hasSchoolAccount = has,
                gap = platformGap(Source.INOVAR, has, repository.accounts(), repository.students.value.firstOrNull { st -> st.id == id }),
            )
        }
        val loaded = when (tab) {
            SchoolTab.SCHEDULE -> s.agenda !is Section.Loading
            SchoolTab.ABSENCES -> s.absenceSummary !is Section.Loading
            SchoolTab.EVALUATIONS -> s.evaluations !is Section.Loading
            SchoolTab.BEHAVIOR -> s.behavior !is Section.Loading
            SchoolTab.EVENTS -> s.dates !is Section.Loading && s.agenda !is Section.Loading
            SchoolTab.ACCESS -> s.access !is Section.Loading
        }
        if (loaded && !force) return
        viewModelScope.launch {
            _state.update { it.copy(isRefreshing = true) }
            when (tab) {
                SchoolTab.SCHEDULE -> {
                    val r = repository.agendaYear(id).toSection()
                    _state.update { it.copy(agenda = it.agenda.refreshedWith(r)) }
                }
                SchoolTab.ABSENCES -> {
                    val sum = repository.absenceSummary(id).toSection()
                    val hist = repository.absenceHistory(id).toSection()
                    _state.update { it.copy(absenceSummary = it.absenceSummary.refreshedWith(sum), absenceHistory = it.absenceHistory.refreshedWith(hist)) }
                }
                SchoolTab.EVALUATIONS -> {
                    val p = repository.periodAssessments(id).toSection()
                    val r = repository.evaluations(id).toSection()
                    _state.update { it.copy(periodAssessments = it.periodAssessments.refreshedWith(p), evaluations = it.evaluations.refreshedWith(r)) }
                }
                SchoolTab.BEHAVIOR -> {
                    val r = repository.behavior(id).toSection()
                    _state.update { it.copy(behavior = it.behavior.refreshedWith(r)) }
                }
                SchoolTab.ACCESS -> {
                    val r = repository.schoolAccess(id).toSection()
                    // Só o cartão (Unicard/Inovar): as contas do SIGA são das refeições e não entram no saldo do cartão.
                    val card = repository.cardAccounts(id).items.filter { it.source == Source.INOVAR }
                    _state.update { it.copy(access = it.access.refreshedWith(r), cardAccounts = card) }
                }
                SchoolTab.EVENTS -> {
                    val a = repository.agendaYear(id).toSection()
                    val r = repository.importantDates(id).toSection()
                    _state.update { it.copy(agenda = it.agenda.refreshedWith(a), dates = it.dates.refreshedWith(r)) }
                }
            }
            // Os pedidos acima esperam pelo login das contas: só agora se sabe ao certo que contas existem.
            val capsNow = repository.capabilities(id)
            val hasNow = Capability.AGENDA in capsNow || Capability.ABSENCES in capsNow
            _state.update {
                it.copy(
                    isRefreshing = false, loadedAt = clock.instant(), hasSchoolAccount = hasNow,
                    gap = platformGap(Source.INOVAR, hasNow, repository.accounts(), repository.students.value.firstOrNull { st -> st.id == id }),
                )
            }
        }
    }
}
