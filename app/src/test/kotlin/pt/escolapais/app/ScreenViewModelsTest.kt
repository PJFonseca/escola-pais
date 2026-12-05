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
