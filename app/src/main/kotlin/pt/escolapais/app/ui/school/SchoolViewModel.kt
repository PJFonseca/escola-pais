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
import java.time.temporal.TemporalAdjusters

enum class SchoolTab { SCHEDULE, ABSENCES, EVALUATIONS, BEHAVIOR, DATES }

data class SchoolUiState(
    val studentId: String? = null,
    /** O educando tem conta de escola (Inovar) ligada. */
    val hasSchoolAccount: Boolean = true,
    val gap: PlatformGap = PlatformGap.NONE,
    val tab: SchoolTab = SchoolTab.SCHEDULE,
    val today: LocalDate,
    val weekStart: LocalDate,
    val selectedDay: LocalDate,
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
}

internal fun currentWeekStart(date: LocalDate): LocalDate = date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))

class SchoolViewModel(
    private val repository: SchoolRepository,
    private val clock: Clock,
) : ViewModel() {
    private val _state = MutableStateFlow(initial())
    val state: StateFlow<SchoolUiState> = _state.asStateFlow()

    private fun initial(): SchoolUiState {
        val today = LocalDate.now(clock)
        val monday = currentWeekStart(today)
        // Ao fim de semana mostra a segunda-feira seguinte? Não: mantém a semana corrente, com o dia de hoje selecionado.
        return SchoolUiState(today = today, weekStart = monday, selectedDay = if (today.dayOfWeek >= DayOfWeek.SATURDAY) monday else today)
    }

    fun load(studentId: String) {
        if (_state.value.studentId == studentId) return
        _state.value = initial().copy(studentId = studentId, tab = _state.value.tab)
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

    fun changeWeek(delta: Int) {
        _state.update {
            val start = it.weekStart.plusWeeks(delta.toLong())
            it.copy(weekStart = start, selectedDay = if (start == currentWeekStart(it.today)) it.today.coerceDay(start) else start, agenda = Section.Loading)
        }
        loadTab(SchoolTab.SCHEDULE, force = true)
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
                    val week = _state.value.weekStart
                    val r = repository.agendaWeek(id, if (week == currentWeekStart(_state.value.today)) null else week).toSection()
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
            _state.update { it.copy(isRefreshing = false, loadedAt = clock.instant()) }
        }
    }
}
