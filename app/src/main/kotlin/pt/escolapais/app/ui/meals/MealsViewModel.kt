package pt.escolapais.app.ui.meals

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import pt.escolapais.app.ui.common.Section
import pt.escolapais.app.ui.common.refreshedWith
import pt.escolapais.app.ui.common.toSection
import pt.escolapais.core.connector.Capability
import pt.escolapais.core.model.Balance
import pt.escolapais.core.model.Meal
import pt.escolapais.core.model.MenuDocument
import pt.escolapais.app.data.invalidateCache
import pt.escolapais.core.repository.SchoolRepository
import pt.escolapais.app.ui.common.PlatformGap
import pt.escolapais.app.ui.common.platformGap
import pt.escolapais.core.model.Source
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth

data class MealsUiState(
    val studentId: String? = null,
    val hasMeals: Boolean = true,
    val gap: PlatformGap = PlatformGap.NONE,
    val today: LocalDate,
    val now: LocalDateTime,
    val month: YearMonth,
    val meals: Section<Meal> = Section.Loading,
    val balance: Section<Balance> = Section.Loading,
    val menus: Section<MenuDocument> = Section.Loading,
    val selectedDay: LocalDate? = null,
    val isRefreshing: Boolean = false,
    val loadedAt: Instant? = null,
) {
    val mealsByDay: Map<LocalDate, Meal>
        get() = (meals as? Section.Content)?.items.orEmpty()
            .groupBy { it.date }.mapValues { (_, l) -> l.firstOrNull { it.status != pt.escolapais.core.model.MealStatus.UNAVAILABLE } ?: l.first() }
    val canGoPrevious: Boolean get() = true
}

class MealsViewModel(
    private val repository: SchoolRepository,
    private val clock: Clock,
) : ViewModel() {
    private val _state = MutableStateFlow(initial())
    val state: StateFlow<MealsUiState> = _state.asStateFlow()
    private var job: Job? = null

    private fun initial(): MealsUiState {
        val now = LocalDateTime.now(clock)
        return MealsUiState(today = now.toLocalDate(), now = now, month = YearMonth.from(now))
    }

    fun load(studentId: String) {
        if (_state.value.studentId == studentId) return
        val fresh = initial().copy(studentId = studentId)
        _state.value = fresh
        reload(all = true)
    }

    fun refresh() {
        repository.invalidateCache()
        reload(all = true)
    }

    fun changeMonth(delta: Int) {
        _state.update { it.copy(month = it.month.plusMonths(delta.toLong()), meals = Section.Loading, selectedDay = null) }
        reload(all = false)
    }

    fun selectDay(date: LocalDate?) = _state.update { it.copy(selectedDay = date) }

    private fun reload(all: Boolean) {
        val id = _state.value.studentId ?: return
        job?.cancel()
        val now = LocalDateTime.now(clock)
        _state.update {
            it.copy(
                hasMeals = Capability.MEALS in repository.capabilities(id),
                gap = platformGap(Source.SIGA, Capability.MEALS in repository.capabilities(id), repository.accounts(), repository.students.value.firstOrNull { s -> s.id == id }),
                today = now.toLocalDate(), now = now, isRefreshing = true,
            )
        }
        job = viewModelScope.launch {
            coroutineScope {
                val month = _state.value.month
                launch {
                    val r = repository.meals(id, month).toSection()
                    _state.update { it.copy(meals = it.meals.refreshedWith(r)) }
                }
                if (all) {
                    launch {
                        val r = repository.balance(id).toSection()
                        _state.update { it.copy(balance = it.balance.refreshedWith(r)) }
                    }
                    launch {
                        val r = repository.menus(id).toSection()
                        _state.update { it.copy(menus = it.menus.refreshedWith(r)) }
                    }
                }
            }
            _state.update { it.copy(isRefreshing = false, loadedAt = clock.instant()) }
        }
    }
}
