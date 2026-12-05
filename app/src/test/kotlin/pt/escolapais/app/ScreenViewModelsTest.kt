package pt.escolapais.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import pt.escolapais.app.data.AppSettings
import pt.escolapais.app.data.InMemorySettingsStore
import pt.escolapais.app.ui.common.Section
import pt.escolapais.app.ui.common.scheduleOf
import pt.escolapais.app.ui.finance.FinanceViewModel
import pt.escolapais.app.ui.inbox.InboxFilter
import pt.escolapais.app.ui.inbox.InboxViewModel
import pt.escolapais.app.ui.meals.MealsViewModel
import pt.escolapais.app.ui.school.SchoolTab
import pt.escolapais.app.ui.school.defaultWeekStart
import pt.escolapais.app.ui.school.SchoolViewModel
import pt.escolapais.app.ui.shell.SelectionViewModel
import pt.escolapais.core.model.AgendaEventKind
import pt.escolapais.core.model.MealStatus
import pt.escolapais.core.model.Source
import pt.escolapais.core.result.ConnectorError
import pt.escolapais.core.result.Feature
import java.time.LocalDate
import java.time.YearMonth

class ScreenViewModelsTest {
    @get:Rule val main = MainDispatcherRule()

    // ----- Refeições -----

    @Test
    fun `refeicoes carregam mes, saldo e ementa e permitem mudar de mes`() {
        val repo = fakeRepo()
        val vm = MealsViewModel(repo, TEST_CLOCK)
        vm.load("demo-ana")
        val s = vm.state.value
        assertEquals(YearMonth.of(2026, 12), s.month)
        assertTrue(s.hasMeals)
        assertEquals(MealStatus.BOOKED, s.mealsByDay[LocalDate.of(2026, 12, 8)]?.status)
        assertEquals(MealStatus.UNAVAILABLE, s.mealsByDay[LocalDate.of(2026, 12, 5)]?.status) // sábado
        assertTrue(s.balance is Section.Content)
        assertTrue(s.menus is Section.Content)

        vm.changeMonth(1)
        assertEquals(YearMonth.of(2027, 1), vm.state.value.month)
        assertTrue(vm.state.value.meals is Section.Content)

        vm.selectDay(LocalDate.of(2027, 1, 4))
        assertEquals(LocalDate.of(2027, 1, 4), vm.state.value.selectedDay)
        vm.selectDay(null)
        assertEquals(null, vm.state.value.selectedDay)
    }

    // ----- Refeições: marcar / desmarcar -----

    @Test
    fun `desmarcar pede explicacao na primeira vez, depois confirmacao, e envia um so pedido`() {
        val repo = fakeRepo()
        val settings = InMemorySettingsStore(AppSettings(onboardingDone = true))
        var changed = 0
        val vm = MealsViewModel(repo, TEST_CLOCK, settings) { changed++ }
        vm.load("demo-ana")
        val today = LocalDate.of(2026, 12, 8) // marcado, pode desmarcar até às 10:00 (são 09:00)
        assertTrue(vm.state.value.canEdit(vm.state.value.mealsByDay[today]))

        vm.requestChange(today, book = false)
        assertEquals(today, vm.state.value.introFor?.date)
        assertEquals(null, vm.state.value.confirm)
        assertTrue(repo.setMealCalls.isEmpty())

        vm.acceptIntro()
        val req = vm.state.value.confirm!!
        assertFalse(req.book)
        assertTrue(repo.setMealCalls.isEmpty()) // nada enviado sem confirmar

        vm.confirmChange()
        vm.confirmChange() // segundo toque: ignorado
        assertEquals(1, repo.setMealCalls.size)
        val result = vm.state.value.changeResult as pt.escolapais.app.ui.meals.MealChangeResult.Done
        assertFalse(result.meal.booked)
        assertFalse(vm.state.value.mealsByDay[today]!!.booked)
        assertEquals(1, changed)

        // A explicação não volta a aparecer.
        vm.consumeChangeResult()
        vm.requestChange(today, book = true, plateId = "1")
        assertEquals(null, vm.state.value.introFor)
        assertTrue(vm.state.value.confirm!!.book)
        assertTrue(vm.state.value.confirm!!.withFine) // marcar no próprio dia tem multa na demonstração
        vm.confirmChange()
        assertTrue(repo.setMealCalls.last().acceptFine)
    }

    @Test
    fun `marcar exige prato quando ha varios e respeita a definicao`() {
        val repo = fakeRepo()
        val settings = InMemorySettingsStore(AppSettings(mealBookingIntroSeen = true))
        val vm = MealsViewModel(repo, TEST_CLOCK, settings)
        vm.load("demo-ana")
        val free = LocalDate.of(2026, 12, 9)
        vm.requestChange(free, book = true) // dois pratos, nenhum escolhido
        assertEquals(null, vm.state.value.confirm)
        vm.requestChange(free, book = true, plateId = "2")
        assertEquals("Vegetariano", vm.state.value.confirm?.plate?.name)
        vm.dismissChange()

        kotlinx.coroutines.runBlocking { settings.update { it.copy(mealBooking = false) } }
        assertFalse(vm.state.value.bookingEnabled)
        vm.requestChange(free, book = true, plateId = "2")
        assertEquals(null, vm.state.value.confirm)
        assertTrue(repo.setMealCalls.isEmpty())
    }

    @Test
    fun `recusa da camara fica visivel e nao repete`() {
        val repo = fakeRepo()
        repo.setMealError = ConnectorError.Rejected("A câmara recusou a alteração.")
        val vm = MealsViewModel(repo, TEST_CLOCK, InMemorySettingsStore(AppSettings(mealBookingIntroSeen = true)))
        vm.load("demo-ana")
        vm.requestChange(LocalDate.of(2026, 12, 8), book = false)
        vm.confirmChange()
        val failed = vm.state.value.changeResult as pt.escolapais.app.ui.meals.MealChangeResult.Failed
        assertEquals("A câmara recusou a alteração.", (failed.error as ConnectorError.Rejected).userMessage)
        assertEquals(1, repo.setMealCalls.size)
        assertTrue(vm.state.value.mealsByDay[LocalDate.of(2026, 12, 8)]!!.booked)
    }

    @Test
    fun `aviso abre o dia certo noutro mes`() {
        val vm = MealsViewModel(fakeRepo(), TEST_CLOCK)
        vm.load("demo-ana")
        vm.openDay(LocalDate.of(2027, 1, 5))
        assertEquals(YearMonth.of(2027, 1), vm.state.value.month)
        assertEquals(LocalDate.of(2027, 1, 5), vm.state.value.selectedDay)
    }

    // ----- Escola -----

    @Test
    fun `escola carrega so o separador visivel e depois os outros a pedido`() {
        val repo = fakeRepo()
        val vm = SchoolViewModel(repo, TEST_CLOCK)
        vm.load("demo-ana")
        var s = vm.state.value
        assertTrue(s.hasSchoolAccount)
        assertTrue(s.agenda is Section.Content)
        assertTrue(s.evaluations is Section.Loading)

        vm.selectTab(SchoolTab.EVALUATIONS)
        s = vm.state.value
        assertEquals(SchoolTab.EVALUATIONS, s.tab)
        assertEquals(3, (s.evaluations as Section.Content).items.size)

        vm.selectTab(SchoolTab.ABSENCES)
        s = vm.state.value
        assertTrue(s.absenceSummary is Section.Content)
        assertTrue(s.absenceHistory is Section.Content)
    }

    @Test
    fun `mudar de semana recarrega o horario e a semana atual e a corrente`() {
        val repo = fakeRepo()
        val vm = SchoolViewModel(repo, TEST_CLOCK)
        vm.load("demo-ana")
        assertTrue(vm.state.value.isCurrentWeek)
        vm.changeWeek(1)
        assertFalse(vm.state.value.isCurrentWeek)
        assertEquals(LocalDate.of(2026, 12, 14), vm.state.value.weekStart)
        assertTrue(vm.state.value.agenda is Section.Content)
    }

    @Test
    fun `semana por omissao ao fim de semana e a seguinte`() {
        assertEquals(LocalDate.of(2026, 11, 30), defaultWeekStart(LocalDate.of(2026, 12, 4))) // sexta: a corrente
        assertEquals(LocalDate.of(2026, 12, 7), defaultWeekStart(LocalDate.of(2026, 12, 5))) // sábado: a seguinte
        assertEquals(LocalDate.of(2026, 12, 7), defaultWeekStart(LocalDate.of(2026, 12, 6))) // domingo: a seguinte
        assertEquals(LocalDate.of(2026, 12, 7), defaultWeekStart(LocalDate.of(2026, 12, 7)))
        val sat = java.time.Clock.fixed(java.time.Instant.parse("2026-12-05T10:00:00Z"), pt.escolapais.core.model.SCHOOL_ZONE)
        val vm = SchoolViewModel(fakeRepo(), sat)
        assertEquals(LocalDate.of(2026, 12, 7), vm.state.value.weekStart)
        assertEquals(LocalDate.of(2026, 12, 7), vm.state.value.selectedDay)
    }

    @Test
    fun `navegar pelo ano nao recarrega e o mes abre o dia na semana`() {
        val vm = SchoolViewModel(fakeRepo(), TEST_CLOCK)
        vm.load("demo-ana")
        vm.changeWeek(-3)
        assertTrue(vm.state.value.agenda is Section.Content)
        vm.setScheduleView(pt.escolapais.app.ui.school.ScheduleView.MONTH)
        vm.changeMonth(-1)
        assertEquals(java.time.YearMonth.of(2026, 10), vm.state.value.month)
        vm.openDay(LocalDate.of(2026, 10, 7))
        assertEquals(pt.escolapais.app.ui.school.ScheduleView.WEEK, vm.state.value.scheduleView)
        assertEquals(LocalDate.of(2026, 10, 5), vm.state.value.weekStart)
        assertEquals(LocalDate.of(2026, 10, 7), vm.state.value.selectedDay)
    }

    @Test
    fun `datas desativadas pela escola mostram nao disponivel`() {
        val repo = fakeRepo().apply { unavailable += Feature.IMPORTANT_DATES }
        val vm = SchoolViewModel(repo, TEST_CLOCK)
        vm.load("demo-ana")
        vm.selectTab(SchoolTab.DATES)
        assertEquals(Section.Unavailable, vm.state.value.dates)
    }

    @Test
    fun `educando sem conta da escola recebe convite`() {
        val repo = fakeRepo()
        val vm = SchoolViewModel(repo, TEST_CLOCK)
        vm.load("demo-bruno")
        assertFalse(vm.state.value.hasSchoolAccount)
    }

    @Test
    fun `horario junta o teste a aula que coincide no tempo`() {
        val repo = fakeRepo()
        val vm = SchoolViewModel(repo, TEST_CLOCK)
        vm.load("demo-ana")
        val events = (vm.state.value.agenda as Section.Content).items
        assertTrue(events.any { it.kind == AgendaEventKind.TEST })
        val thursday = scheduleOf(events, LocalDate.of(2026, 12, 10))
        assertEquals(4, thursday.size) // o teste não gera linha própria
        assertEquals(1, thursday.count { it.hasTest })
        val monday = scheduleOf(events, LocalDate.of(2026, 12, 7))
        assertEquals(1, monday.count { it.absence != null })
    }

    // ----- Finanças -----

    @Test
    fun `financas separam o que ha a pagar do historico`() {
        val repo = fakeRepo()
        val vm = FinanceViewModel(repo, TEST_CLOCK)
        vm.load("demo-ana")
        val s = vm.state.value
        assertTrue(s.hasFinance)
        assertEquals(1, s.toPay.size)
        assertEquals(2, s.history.size)
        assertEquals("26,28 €", s.totalToPay.format())
        assertFalse(s.isOverdue(s.toPay.first()))
        assertTrue(s.balance is Section.Content)
    }

    @Test
    fun `financas sem erro de credenciais mostram o erro da secao`() {
        val repo = fakeRepo().apply { errors[Feature.INVOICES] = ConnectorError.SessionExpired() }
        val vm = FinanceViewModel(repo, TEST_CLOCK)
        vm.load("demo-ana")
        assertTrue(vm.state.value.invoices is Section.Failed)
        assertTrue(vm.state.value.balance is Section.Content)
    }

    // ----- Mensagens -----

    @Test
    fun `caixa de mensagens junta origens, filtra e marca como lida so localmente`() {
        val repo = fakeRepo()
        val settings = InMemorySettingsStore()
        val vm = InboxViewModel(repo, settings, TEST_CLOCK)
        vm.load(repo.target("demo-ana"))
        var s = vm.state.value
        assertEquals(3, s.visible.size)
        assertEquals(1, s.unreadCount)

        vm.setFilter(InboxFilter.MUNICIPALITY)
        assertTrue(vm.state.value.visible.all { it.message.source == Source.SIGA })
        vm.setFilter(InboxFilter.SCHOOL)
        assertEquals(2, vm.state.value.visible.size)

        val unread = vm.state.value.visible.first { !it.read }
        vm.markRead(unread.key)
        assertEquals(0, vm.state.value.unreadCount)
        assertEquals(unread.key, vm.find(unread.key)?.key)
    }

    @Test
    fun `mensagens de todos os educandos`() {
        val repo = fakeRepo()
        val vm = InboxViewModel(repo, InMemorySettingsStore(), TEST_CLOCK)
        vm.load(repo.targetAll())
        assertTrue(vm.state.value.isAll)
        assertEquals(setOf("Ana", "Bruno"), vm.state.value.visible.map { it.student.displayName }.toSet())
    }

    // ----- Seleção de educando -----

    @Test
    fun `selecao por omissao e o primeiro, Todos so onde permitido, cor estavel`() {
        val repo = fakeRepo()
        val store = InMemorySettingsStore()
        val vm = SelectionViewModel(repo, store)
        var s = vm.state.value
        assertTrue(s.loaded)
        assertEquals("Ana", s.selected?.displayName)
        assertFalse(s.isAllSelected)

        vm.select(null) // "Todos os educandos"
        s = vm.state.value
        assertTrue(s.isAllSelected)
        assertTrue(s.targets(allowAll = true).isAll)
        assertFalse(s.targets(allowAll = false).isAll)
        assertEquals("Ana", s.targets(allowAll = false).single?.displayName)

        vm.select("demo-bruno")
        assertEquals("Bruno", vm.state.value.selected?.displayName)

        vm.setColor("demo-bruno", 3)
        val bruno = vm.state.value.students.first { it.id == "demo-bruno" }
        assertEquals(3, vm.state.value.colorIndex(bruno))
    }

    @Test
    fun `selecao e Todos com um so educando cai no educando`() {
        val repo = fakeRepo()
        val store = InMemorySettingsStore(AppSettings(selectedStudentId = AppSettings.ALL_STUDENTS))
        val vm = SelectionViewModel(repo, store)
        assertTrue(vm.state.value.isAllSelected)
    }
}
