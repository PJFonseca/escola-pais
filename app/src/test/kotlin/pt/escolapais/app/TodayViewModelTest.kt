package pt.escolapais.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import pt.escolapais.app.ui.common.Section
import pt.escolapais.app.ui.today.Attention
import pt.escolapais.app.ui.today.TodayViewModel
import pt.escolapais.core.model.Source
import pt.escolapais.core.result.ConnectorError
import pt.escolapais.core.result.Feature

class TodayViewModelTest {
    @get:Rule val main = MainDispatcherRule()

    @Test
    fun `resumo do dia da Ana tem almoco, aulas, teste, falta e fatura`() {
        val repo = fakeRepo()
        val vm = TodayViewModel(repo, TEST_CLOCK)
        vm.load(repo.target("demo-ana"))
        val state = vm.state.value
        assertFalse(state.isRefreshing)
        assertFalse(state.isAll)
        val s = state.summaries.single()

        assertTrue(s.todayMeal?.booked == true)
        assertEquals(4, s.todaySchedule.size)
        assertEquals(1, s.upcomingTests.size)
        assertEquals(1, s.unjustifiedAbsences)
        assertNotNull(s.recentAbsence)
        assertEquals(1, s.unreadMessages.size)

        val attention = s.attention
        assertTrue(attention.any { it is Attention.LunchDeadline })
        val invoice = attention.filterIsInstance<Attention.InvoiceDue>().single()
        assertEquals(3L, invoice.daysLeft)
    }

    @Test
    fun `vista Todos tem um resumo por educando e o Bruno nao tem escola`() {
        val repo = fakeRepo()
        val vm = TodayViewModel(repo, TEST_CLOCK)
        vm.load(repo.targetAll())
        val state = vm.state.value
        assertTrue(state.isAll)
        assertEquals(listOf("Ana", "Bruno"), state.summaries.map { it.student.displayName })
        val bruno = state.summaries.last()
        assertFalse(bruno.has(pt.escolapais.core.connector.Capability.AGENDA))
        assertTrue(bruno.agenda is Section.Loading) // nunca pedido: o UI mostra o convite
    }

    @Test
    fun `seccao desativada pela escola nao e erro`() {
        val repo = fakeRepo().apply { unavailable += Feature.AGENDA }
        val vm = TodayViewModel(repo, TEST_CLOCK)
        vm.load(repo.target("demo-ana"))
        val s = vm.state.value.summaries.single()
        assertEquals(Section.Unavailable, s.agenda)
        assertTrue(s.attention.none { it is Attention.SourceProblem })
    }

    @Test
    fun `erro de rede sem dados anteriores mostra Failed e o resto continua`() {
        val repo = fakeRepo().apply { errors[Feature.MEALS] = ConnectorError.Network("sem rede") }
        val vm = TodayViewModel(repo, TEST_CLOCK)
        vm.load(repo.target("demo-ana"))
        val s = vm.state.value.summaries.single()
        assertTrue(s.meals is Section.Failed)
        assertTrue(s.agenda is Section.Content)
    }

    @Test
    fun `atualizacao falhada por rede mantem os dados antigos como stale`() {
        val repo = fakeRepo()
        val vm = TodayViewModel(repo, TEST_CLOCK)
        vm.load(repo.target("demo-ana"))
        assertTrue((vm.state.value.summaries.single().meals as Section.Content).items.isNotEmpty())

        repo.errors[Feature.MEALS] = ConnectorError.Network("sem rede")
        vm.refresh()
        val meals = vm.state.value.summaries.single().meals
        assertTrue(meals is Section.Content)
        meals as Section.Content
        assertTrue(meals.stale)
        assertTrue(meals.items.isNotEmpty())
        assertNotNull(vm.state.value.summaries.single().todayMeal)
    }

    @Test
    fun `captcha vira pendencia da conta e nunca e repetido`() {
        val repo = fakeRepo().apply { errors[Feature.AGENDA] = ConnectorError.CaptchaRequired("https://exemplo.invalid/login") }
        val vm = TodayViewModel(repo, TEST_CLOCK)
        vm.load(repo.target("demo-ana"))
        val problem = vm.state.value.summaries.single().attention.filterIsInstance<Attention.SourceProblem>().single()
        assertEquals(Source.INOVAR, problem.source)
        assertTrue(problem.error is ConnectorError.CaptchaRequired)
    }

    @Test
    fun `mesmos alvos nao recarregam`() {
        val repo = fakeRepo()
        val vm = TodayViewModel(repo, TEST_CLOCK)
        val t = repo.target("demo-ana")
        vm.load(t)
        val first = vm.state.value
        vm.load(t)
        assertEquals(first, vm.state.value)
        assertNull(vm.state.value.summaries.single().nextWeek.firstOrNull()) // terça-feira: sem semana seguinte
    }
}
