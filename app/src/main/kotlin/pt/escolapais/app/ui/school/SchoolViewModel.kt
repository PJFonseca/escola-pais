package pt.escolapais.app.ui.school

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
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

enum class SchoolTab { SCHEDULE, ABSENCES, EVALUATIONS, BEHAVIOR, DATES }

/** Horário em semana (com o dia escolhido) ou em mês (com marcas nos dias de testes). */
enum class ScheduleView { WEEK, MONTH }

data class SchoolUiState(
    val studentId: String? = null,
    val studentName: String? = null,
    /** O educando tem conta de escola (Inovar) ligada. */
    val hasSchoolAccount: Boolean = true,
    val gap: PlatformGap = PlatformGap.NONE,
    val tab: SchoolTab = SchoolTab.SCHEDULE,
    val today: LocalDate,
    val weekStart: LocalDate,
    val selectedDay: LocalDate,
    val scheduleView: ScheduleView = ScheduleView.WEEK,
    val month: YearMonth = YearMonth.from(weekStart),
    /** Todo o horário disponível (ano letivo; só a semana corrente se a plataforma não der mais). */
    val agenda: Section<AgendaEvent> = Section.Loading,
    val absenceSummary: Section<AbsenceSummary> = Section.Loading,
    val absenceHistory: Section<AbsenceRecord> = Section.Loading,
    val evaluations: Section<Evaluation> = Section.Loading,
    val behavior: Section<BehaviorRecord> = Section.Loading,
    val dates: Section<ImportantDate> = Section.Loading,
    val isRefreshing: Boolean = false,
    val loadedAt: Instant? = null,
) {
    val isCurrentWeek: Boolean get() = weekStart == currentWeekStart(today)
    val weekDays: List<LocalDate> get() = (0..6).map { weekStart.plusDays(it.toLong()) }

    /** O horário obtido cobre menos de duas semanas: a plataforma só deu a semana corrente. */
    val onlyCurrentWeek: Boolean
        get() {
            val dates = (agenda as? Section.Content)?.items.orEmpty().map { it.date }
            return dates.isEmpty() || java.time.temporal.ChronoUnit.DAYS.between(dates.min(), dates.max()) < 14
        }
}

internal fun currentWeekStart(date: LocalDate): LocalDate = date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))

/** Semana mostrada ao abrir: a corrente, mas ao sábado e domingo já a próxima (a semana útil que interessa). */
internal fun defaultWeekStart(today: LocalDate): LocalDate =
    if (today.dayOfWeek >= DayOfWeek.SATURDAY) today.with(TemporalAdjusters.next(DayOfWeek.MONDAY)) else currentWeekStart(today)

class SchoolViewModel(
    private val repository: SchoolRepository,
    private val clock: Clock,
) : ViewModel() {
    private val _state = MutableStateFlow(initial())
    val state: StateFlow<SchoolUiState> = _state.asStateFlow()

    private fun initial(): SchoolUiState {
        val today = LocalDate.now(clock)
        val monday = defaultWeekStart(today)
        return SchoolUiState(today = today, weekStart = monday, selectedDay = if (today.dayOfWeek >= DayOfWeek.SATURDAY) monday else today)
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

    fun selectDay(day: LocalDate) = _state.update { it.copy(selectedDay = day) }

    /** Navega sem rede: o horário do ano já está carregado (ou só há a semana corrente). */
    fun changeWeek(delta: Int) {
        _state.update {
            val start = it.weekStart.plusWeeks(delta.toLong())
            it.copy(weekStart = start, selectedDay = if (start == currentWeekStart(it.today)) it.today.coerceDay(start) else start, month = YearMonth.from(start))
        }
    }

    fun setScheduleView(view: ScheduleView) = _state.update { it.copy(scheduleView = view, month = YearMonth.from(it.selectedDay)) }

    fun changeMonth(delta: Int) = _state.update { it.copy(month = it.month.plusMonths(delta.toLong())) }

    /** Toque num dia do mês: abre o detalhe desse dia na vista de semana. */
    fun openDay(day: LocalDate) = _state.update {
        it.copy(scheduleView = ScheduleView.WEEK, selectedDay = day, weekStart = currentWeekStart(day), month = YearMonth.from(day))
    }

    private fun LocalDate.coerceDay(start: LocalDate) = if (this < start || this > start.plusDays(6)) start else this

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
            SchoolTab.DATES -> s.dates !is Section.Loading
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
                    val r = repository.evaluations(id).toSection()
                    _state.update { it.copy(evaluations = it.evaluations.refreshedWith(r)) }
                }
                SchoolTab.BEHAVIOR -> {
                    val r = repository.behavior(id).toSection()
                    _state.update { it.copy(behavior = it.behavior.refreshedWith(r)) }
                }
                SchoolTab.DATES -> {
                    val r = repository.importantDates(id).toSection()
                    _state.update { it.copy(dates = it.dates.refreshedWith(r)) }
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
