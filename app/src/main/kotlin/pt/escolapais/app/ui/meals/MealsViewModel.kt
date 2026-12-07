package pt.escolapais.app.ui.meals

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
import pt.escolapais.core.model.MealPlate
import pt.escolapais.core.model.MealStatus
import pt.escolapais.core.model.Money
import pt.escolapais.core.result.ConnectorError
import pt.escolapais.core.result.ConnectorResult
import pt.escolapais.app.data.InMemorySettingsStore
import pt.escolapais.app.data.SettingsStore
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth

/** Alteração que o encarregado pediu e que falta confirmar. Tudo o que o diálogo mostra vem daqui. */
data class MealChangeRequest(
    val date: LocalDate,
    val book: Boolean,
    val plate: MealPlate? = null,
    val price: Money? = null,
    val deadline: LocalDateTime? = null,
    /** Marcar tem multa: o diálogo mostra o aviso e o envio leva `acceptFine = true`. */
    val withFine: Boolean = false,
    val fine: Money? = null,
)

sealed interface MealChangeResult {
    /** Estado verificado (relido do servidor). */
    data class Done(val meal: Meal) : MealChangeResult
    data class Failed(val error: ConnectorError) : MealChangeResult
}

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
    /** Algum conector do educando sabe marcar/desmarcar. */
    val hasBooking: Boolean = false,
    /** Definição "Marcar refeições (beta)". */
    val bookingSetting: Boolean = false,
    val bookingIntroSeen: Boolean = false,
    /** Primeira utilização: explicação a mostrar antes da confirmação. */
    val introFor: MealChangeRequest? = null,
    /** Diálogo de confirmação aberto. */
    val confirm: MealChangeRequest? = null,
    /** Pedido enviado, à espera da câmara. */
    val saving: Boolean = false,
    val changeResult: MealChangeResult? = null,
) {
    val bookingEnabled: Boolean get() = hasBooking && bookingSetting

    /** O dia pode ser alterado agora pela app. */
    fun canEdit(meal: Meal?): Boolean =
        bookingEnabled && meal != null && meal.editable && meal.status != MealStatus.UNAVAILABLE && meal.canChange(now) &&
            (meal.booked || meal.plateOptions.isNotEmpty())

    val mealsByDay: Map<LocalDate, Meal>
        get() = (meals as? Section.Content)?.items.orEmpty()
            .groupBy { it.date }.mapValues { (_, l) -> l.firstOrNull { it.status != MealStatus.UNAVAILABLE } ?: l.first() }
    val canGoPrevious: Boolean get() = true
}

class MealsViewModel(
    private val repository: SchoolRepository,
    private val clock: Clock,
    private val settings: SettingsStore = InMemorySettingsStore(),
    /** Widget e lembretes voltam a ler a cache depois de uma alteração. */
    private val onMealsChanged: () -> Unit = {},
) : ViewModel() {
    private val _state = MutableStateFlow(initial())
    val state: StateFlow<MealsUiState> = _state.asStateFlow()
    private var job: Job? = null

    init {
        // Contas ligadas uma a uma no arranque: recarrega quando o conjunto de conectores muda (como um pull-to-refresh).
        viewModelScope.launch { repository.connectorsVersion.drop(1).collect { refresh() } }
        viewModelScope.launch {
            settings.settings.collect { s ->
                _state.update { it.copy(bookingSetting = s.mealBooking, bookingIntroSeen = s.mealBookingIntroSeen) }
            }
        }
    }

    private fun initial(): MealsUiState {
        val now = LocalDateTime.now(clock)
        return MealsUiState(today = now.toLocalDate(), now = now, month = YearMonth.from(now))
    }

    fun load(studentId: String) {
        if (_state.value.studentId == studentId) return
        val old = _state.value
        val fresh = initial().copy(studentId = studentId, bookingSetting = old.bookingSetting, bookingIntroSeen = old.bookingIntroSeen)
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

    /** Abre a folha de [date] (vindo de um aviso), mudando de mês se for preciso. */
    fun openDay(date: LocalDate) {
        val month = YearMonth.from(date)
        if (month != _state.value.month) {
            _state.update { it.copy(month = month, meals = Section.Loading, selectedDay = date) }
            reload(all = false)
        } else {
            _state.update { it.copy(selectedDay = date) }
        }
    }

    // ---------- Marcar / desmarcar ----------

    /** O encarregado tocou em "Marcar/Desmarcar almoço". Nada é enviado: segue-se a explicação (1.ª vez) e a confirmação. */
    fun requestChange(date: LocalDate, book: Boolean, plateId: String? = null) {
        val s = _state.value
        if (s.saving) return
        val now = LocalDateTime.now(clock)
        val meal = s.mealsByDay[date]
        if (!s.copy(now = now).canEdit(meal) || meal == null || meal.booked == book) return
        val plate = if (book) {
            meal.plateOptions.firstOrNull { it.id == plateId } ?: meal.plateOptions.singleOrNull() ?: return
        } else null
        val request = MealChangeRequest(
            date = date, book = book, plate = plate, price = meal.price, deadline = meal.bookingDeadline,
            withFine = book && meal.bookingWithFine, fine = meal.fine.takeIf { book && meal.bookingWithFine },
        )
        _state.update { if (it.bookingIntroSeen) it.copy(confirm = request) else it.copy(introFor = request) }
    }

    /** Explicação lida: não volta a aparecer; passa à confirmação. */
    fun acceptIntro() {
        val request = _state.value.introFor ?: return
        _state.update { it.copy(introFor = null, confirm = request, bookingIntroSeen = true) }
        viewModelScope.launch { settings.update { it.copy(mealBookingIntroSeen = true) } }
    }

    fun dismissChange() = _state.update { it.copy(introFor = null, confirm = null) }

    /** Confirmado: envia UM pedido. Toques repetidos enquanto envia são ignorados. */
    fun confirmChange() {
        val s = _state.value
        val request = s.confirm ?: return
        val id = s.studentId ?: return
        if (s.saving) return
        _state.update { it.copy(confirm = null, saving = true) }
        viewModelScope.launch {
            val r = repository.setMeal(id, request.date, request.book, request.plate?.id, acceptFine = request.withFine)
            val result = when (r) {
                is ConnectorResult.Success -> MealChangeResult.Done(r.value)
                is ConnectorResult.Failure -> MealChangeResult.Failed(r.error)
            }
            _state.update { st ->
                val meals = st.meals
                val patched = if (r is ConnectorResult.Success && meals is Section.Content && st.month == YearMonth.from(request.date)) {
                    meals.copy(items = (meals.items.filterNot { it.date == r.value.date && it.source == r.value.source } + r.value).sortedBy { it.date })
                } else meals
                st.copy(saving = false, changeResult = result, meals = patched)
            }
            onMealsChanged()
            // O saldo e o calendário podem ter mudado (mesmo numa falha, o estado real só se sabe relendo).
            reload(all = true)
        }
    }

    fun consumeChangeResult() = _state.update { it.copy(changeResult = null) }

    private fun reload(all: Boolean) {
        val id = _state.value.studentId ?: return
        job?.cancel()
        val now = LocalDateTime.now(clock)
        _state.update {
            it.copy(
                hasMeals = Capability.MEALS in repository.capabilities(id),
                hasBooking = Capability.MEAL_BOOKING in repository.capabilities(id),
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
            // Os pedidos acima esperam pelo login das contas: só agora se sabe ao certo que contas existem.
            val capsNow = repository.capabilities(id)
            _state.update {
                it.copy(
                    isRefreshing = false, loadedAt = clock.instant(),
                    hasMeals = Capability.MEALS in capsNow, hasBooking = Capability.MEAL_BOOKING in capsNow,
                    gap = platformGap(Source.SIGA, Capability.MEALS in capsNow, repository.accounts(), repository.students.value.firstOrNull { s -> s.id == id }),
                )
            }
        }
    }
}
