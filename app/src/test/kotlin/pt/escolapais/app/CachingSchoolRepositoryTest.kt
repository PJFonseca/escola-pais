package pt.escolapais.app

import kotlinx.coroutines.test.runTest
import pt.escolapais.app.data.CachingSchoolRepository
import pt.escolapais.app.data.InMemoryDataCache
import pt.escolapais.app.demo.FakeSchoolRepository
import pt.escolapais.app.session.AccountHealth
import pt.escolapais.app.session.AccountProblem
import pt.escolapais.core.connector.Capability
import pt.escolapais.core.model.Source
import pt.escolapais.core.repository.Aggregate
import pt.escolapais.core.result.ConnectorError
import pt.escolapais.core.result.Feature
import java.time.Clock
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CachingSchoolRepositoryTest {
    private class MutableClock(var now: Instant) : Clock() {
        override fun getZone() = ZoneOffset.UTC
        override fun withZone(zone: java.time.ZoneId?) = this
        override fun instant() = now
    }

    private class Health(var map: Map<String, AccountProblem> = emptyMap()) : AccountHealth {
        override val problems get() = map
        override suspend fun beforeFetch() = Unit
        override fun onAccountAdded(accountKey: String) { map = map - accountKey }
        override fun onAccountRemoved(accountKey: String) { map = map - accountKey }
    }

    private val clock = MutableClock(TEST_CLOCK.instant())
    private val fake = FakeSchoolRepository(TEST_CLOCK)
    private val health = Health()
    private val repo = CachingSchoolRepository(fake, InMemoryDataCache(), health, clock, ttlMillis = 60_000)
    private val ana get() = fake.students.value.first { it.displayName.startsWith("Ana") }.id
    private val month = YearMonth.of(2026, 12)

    @Test
    fun `dentro do prazo serve a cache sem ir à fonte`() = runTest {
        val first = repo.meals(ana, month)
        assertTrue(first.items.isNotEmpty())
        fake.errors[Feature.MEALS] = ConnectorError.Network() // se fosse à fonte, falharia
        clock.now = clock.now.plusSeconds(30)
        val second = repo.meals(ana, month)
        assertEquals(first.items, second.items)
        assertTrue(second.failures.isEmpty())
    }

    @Test
    fun `invalidate força ir à fonte e, se falhar por rede, mantém os dados em cache com a falha visível`() = runTest {
        val first = repo.meals(ana, month)
        fake.errors[Feature.MEALS] = ConnectorError.Network()
        repo.invalidate()
        clock.now = clock.now.plusSeconds(1)
        val offline = repo.meals(ana, month)
        assertEquals(first.items, offline.items)
        assertTrue(offline.visibleFailures.containsKey(Source.SIGA))
        // depois de recuperar volta ao normal
        fake.errors.clear()
        clock.now = clock.now.plusSeconds(1)
        assertTrue(repo.meals(ana, month).failures.isEmpty())
    }

    @Test
    fun `depois do prazo volta à fonte`() = runTest {
        repo.meals(ana, month)
        fake.errors[Feature.MEALS] = ConnectorError.Network()
        clock.now = clock.now.plusSeconds(120)
        assertTrue(repo.meals(ana, month).visibleFailures.isNotEmpty())
    }

    @Test
    fun `sem cache e com falha devolve a falha`() = runTest {
        fake.errors[Feature.MEALS] = ConnectorError.Network()
        val r = repo.meals(ana, month)
        assertTrue(r.items.isEmpty())
        assertTrue(r.visibleFailures.isNotEmpty())
    }

    @Test
    fun `conta com problema aparece como falha dessa plataforma e os dados em cache mantêm-se`() = runTest {
        val before = repo.invoices(ana)
        assertTrue(before.items.isNotEmpty())
        val sigaKey = fake.students.value.first { it.id == ana }.link(Source.SIGA)!!.accountKey
        health.map = mapOf(sigaKey to AccountProblem(sigaKey, Source.SIGA, ConnectorError.CaptchaRequired("https://x")))
        val after = repo.invoices(ana)
        assertEquals(before.items, after.items)
        assertEquals(ConnectorError.CaptchaRequired("https://x"), after.visibleFailures[Source.SIGA])
        assertTrue(sigaKey in repo.accounts())
    }

    @Test
    fun `modo só cache nunca vai à fonte`() = runTest {
        val first = repo.meals(ana, month)
        fake.errors[Feature.MEALS] = ConnectorError.Network()
        val view = repo.cacheOnlyView()
        assertEquals(first.items, view.meals(ana, month).items)
        assertEquals(Aggregate.empty<Any>(), Aggregate(view.meals(ana, YearMonth.of(2027, 1)).items))
    }

    @Test
    fun `capacidades guardadas servem quando a conta está sem sessão`() {
        val live = repo.capabilities(ana)
        assertTrue(Capability.MEALS in live)
        val sigaKey = fake.students.value.first { it.id == ana }.link(Source.SIGA)!!.accountKey
        health.map = mapOf(sigaKey to AccountProblem(sigaKey, Source.SIGA, ConnectorError.Network()))
        assertTrue(Capability.MEALS in repo.capabilities(ana))
    }

    @Test
    fun `marcar atualiza a cache com o dia verificado e a vista so-cache nunca escreve`() = runTest {
        repo.meals(ana, month) // enche a cache
        val day = java.time.LocalDate.of(2026, 12, 9) // livre na demonstração
        val r = repo.setMeal(ana, day, booked = true, plateId = "2")
        assertTrue(r.isSuccess)
        // Widget/lembretes leem só a cache: já veem o almoço marcado.
        val cached = repo.cacheOnlyView().meals(ana, month).items.first { it.date == day }
        assertTrue(cached.booked)

        val calls = fake.setMealCalls.size
        val bg = repo.cacheOnlyView().setMeal(ana, day.plusDays(5), booked = true, plateId = "1")
        assertTrue(!bg.isSuccess)
        assertEquals(calls, fake.setMealCalls.size)
    }
}
