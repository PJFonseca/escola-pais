package pt.escolapais.core.repository

import kotlinx.coroutines.test.runTest
import pt.escolapais.core.connector.AgendaProvider
import pt.escolapais.core.connector.Capability
import pt.escolapais.core.connector.Credentials
import pt.escolapais.core.connector.FinanceProvider
import pt.escolapais.core.connector.LoginInfo
import pt.escolapais.core.connector.MealBookingProvider
import pt.escolapais.core.connector.MealsProvider
import pt.escolapais.core.model.AgendaEvent
import pt.escolapais.core.model.Balance
import pt.escolapais.core.model.Invoice
import pt.escolapais.core.model.Meal
import pt.escolapais.core.model.MealStatus
import pt.escolapais.core.model.Money
import pt.escolapais.core.model.PlatformStudent
import pt.escolapais.core.matching.StudentMatcher
import pt.escolapais.core.model.Source
import pt.escolapais.core.model.Student
import pt.escolapais.core.result.ConnectorError
import pt.escolapais.core.result.ConnectorResult
import java.time.LocalDate
import java.time.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class DefaultSchoolRepositoryTest {
    private val sigaKid = PlatformStudent(Source.SIGA, "siga:node9", "1001", "ANA EXEMPLO SILVA", "EB Exemplo")
    private val inovarKid = PlatformStudent(Source.INOVAR, "inovar:agr-exemplo", "42", "Ana Exemplo Silva", "Escola Básica Exemplo")

    private class FakeSiga(val kid: PlatformStudent, val failMeals: Boolean = false) : MealsProvider, FinanceProvider {
        override val source = Source.SIGA
        override var isLoggedIn = false
        override suspend fun login(credentials: Credentials): ConnectorResult<LoginInfo> =
            if (credentials.password == "errada") ConnectorResult.failure(ConnectorError.AuthFailed())
            else { isLoggedIn = true; ConnectorResult.success(LoginInfo(kid.accountKey, "SIGA · node9")) }
        override suspend fun students() = ConnectorResult.success(listOf(kid))
        override suspend fun logout() { isLoggedIn = false }
        override suspend fun meals(student: PlatformStudent, month: YearMonth): ConnectorResult<List<Meal>> =
            if (failMeals) ConnectorResult.failure(ConnectorError.Network())
            else ConnectorResult.success(
                listOf(
                    Meal(Source.SIGA, month.atDay(3), MealStatus.BOOKED),
                    Meal(Source.SIGA, month.atDay(2), MealStatus.NOT_BOOKED),
                ),
            )
        override suspend fun balance(student: PlatformStudent) =
            ConnectorResult.success(Balance(Source.SIGA, Money.ofEuros("12,30")))
        override suspend fun invoices(student: PlatformStudent) = ConnectorResult.success(emptyList<Invoice>())
    }

    private class FakeInovar(val kid: PlatformStudent) : AgendaProvider {
        override val source = Source.INOVAR
        override var isLoggedIn = false
        override suspend fun login(credentials: Credentials): ConnectorResult<LoginInfo> {
            isLoggedIn = true
            return ConnectorResult.success(LoginInfo(kid.accountKey, "Inovar · agr-exemplo"))
        }
        override suspend fun students() = ConnectorResult.success(listOf(kid))
        override suspend fun logout() { isLoggedIn = false }
        override suspend fun currentWeek(student: PlatformStudent) = ConnectorResult.success(emptyList<AgendaEvent>())
    }

    private val creds = Credentials("utilizador", "segredo")

    /** SIGA com escrita: regista os pedidos. */
    private class FakeBookingSiga(val kid: PlatformStudent) : MealBookingProvider {
        val calls = mutableListOf<Triple<LocalDate, Boolean, Boolean>>()
        override val source = Source.SIGA
        override var isLoggedIn = false
        override suspend fun login(credentials: Credentials): ConnectorResult<LoginInfo> {
            isLoggedIn = true
            return ConnectorResult.success(LoginInfo(kid.accountKey, "SIGA"))
        }
        override suspend fun students() = ConnectorResult.success(listOf(kid))
        override suspend fun logout() { isLoggedIn = false }
        override suspend fun meals(student: PlatformStudent, month: YearMonth) = ConnectorResult.success(emptyList<Meal>())
        override suspend fun setMeal(student: PlatformStudent, date: LocalDate, booked: Boolean, plateId: String?, acceptFine: Boolean): ConnectorResult<Meal> {
            calls += Triple(date, booked, acceptFine)
            return ConnectorResult.success(Meal(Source.SIGA, date, if (booked) MealStatus.BOOKED else MealStatus.NOT_BOOKED))
        }
    }

    @Test fun setMealGoesToTheSingleBookingAccountOnly() = runTest {
        val repo = DefaultSchoolRepository(InMemoryStudentStore(), newId = { "s1" })
        val siga = FakeBookingSiga(sigaKid)
        repo.addAccount(siga, creds)
        val st = assertNotNull(repo.createStudent(sigaKid.key))
        assertTrue(Capability.MEAL_BOOKING in repo.capabilities(st.id))
        val d = LocalDate.of(2026, 12, 7)
        val r = repo.setMeal(st.id, d, booked = false)
        assertEquals(MealStatus.NOT_BOOKED, (r as ConnectorResult.Success).value.status)
        assertEquals(listOf(Triple(d, false, false)), siga.calls)
    }

    @Test fun setMealWithoutBookingCapabilityIsNotAvailable() = runTest {
        val repo = DefaultSchoolRepository(InMemoryStudentStore(), newId = { "s1" })
        repo.addAccount(FakeSiga(sigaKid), creds)
        val st = assertNotNull(repo.createStudent(sigaKid.key))
        val r = repo.setMeal(st.id, LocalDate.of(2026, 12, 7), booked = true)
        assertIs<ConnectorError.NotAvailableAtSchool>((r as ConnectorResult.Failure).error)
    }

    @Test fun addAccountCreatesPendingThenAutoLinksAcrossPlatforms() = runTest {
        val store = InMemoryStudentStore()
        val repo = DefaultSchoolRepository(store, newId = { "s1" })

        assertTrue(repo.addAccount(FakeSiga(sigaKid), creds).isSuccess)
        assertEquals(1, repo.pendingLinks.value.size)
        val created = assertNotNull(repo.createStudent(sigaKid.key))
        assertEquals("Ana Silva", created.displayName)
        assertTrue(repo.pendingLinks.value.isEmpty())

        repo.addAccount(FakeInovar(inovarKid), creds)
        // Mesmo nome e escola: ligado automaticamente a um único perfil.
        assertTrue(repo.pendingLinks.value.isEmpty())

        val student = repo.students.value.single()
        assertEquals(setOf(Source.SIGA, Source.INOVAR), student.sources)
        assertEquals(setOf(Capability.MEALS, Capability.FINANCE, Capability.AGENDA), repo.capabilities("s1"))
        assertEquals(repo.students.value, store.load())
    }

    @Test fun authFailureDoesNotRegisterAccount() = runTest {
        val repo = DefaultSchoolRepository(InMemoryStudentStore())
        val r = repo.addAccount(FakeSiga(sigaKid), Credentials("u", "errada"))
        assertIs<ConnectorError.AuthFailed>(r.errorOrNull())
        assertTrue(repo.accounts().isEmpty())
    }

    @Test fun aggregatesDataAndMarksMissingCapabilityAsNotAvailable() = runTest {
        val repo = DefaultSchoolRepository(InMemoryStudentStore(), newId = { "s1" })
        repo.addAccount(FakeSiga(sigaKid), creds)
        repo.createStudent(sigaKid.key)
        repo.addAccount(FakeInovar(inovarKid), creds)
        repo.confirmLink(inovarKid.key, "s1")

        val meals = repo.meals("s1", YearMonth.of(2026, 10))
        assertEquals(listOf(LocalDate.of(2026, 10, 2), LocalDate.of(2026, 10, 3)), meals.items.map { it.date })
        assertIs<ConnectorError.NotAvailableAtSchool>(meals.failures[Source.INOVAR])
        assertTrue(meals.visibleFailures.isEmpty())

        val agenda = repo.agendaWeek("s1")
        assertTrue(agenda.items.isEmpty())
        assertTrue(agenda.failures.keys == setOf(Source.SIGA))

        assertEquals(Money(1230), repo.balance("s1").items.single().total)
    }

    @Test fun networkFailureIsVisible() = runTest {
        val repo = DefaultSchoolRepository(InMemoryStudentStore(), newId = { "s1" })
        repo.addAccount(FakeSiga(sigaKid, failMeals = true), creds)
        repo.createStudent(sigaKid.key)
        val meals = repo.meals("s1", YearMonth.of(2026, 10))
        assertIs<ConnectorError.Network>(meals.visibleFailures[Source.SIGA])
    }

    @Test fun unlinkReturnsCandidateToPendingAndRemoveAccountCleansUp() = runTest {
        val repo = DefaultSchoolRepository(InMemoryStudentStore(), newId = { "s1" })
        repo.addAccount(FakeSiga(sigaKid), creds)
        repo.createStudent(sigaKid.key)
        repo.addAccount(FakeInovar(inovarKid), creds)
        repo.confirmLink(inovarKid.key, "s1")

        repo.unlink("s1", inovarKid.key)
        assertEquals(inovarKid.key, repo.pendingLinks.value.single().candidate.key)

        repo.removeAccount(sigaKid.accountKey)
        assertTrue(repo.students.value.isEmpty())
        assertEquals(setOf(inovarKid.accountKey), repo.accounts().keys)
    }

    @Test fun manualMergeAndSplitPersistAndSplitIsNotAutoMergedAgain() = runTest {
        val a = Student("a", "Ana", listOf(sigaKid.copy(fullName = "Educando 1")))
        val b = Student("b", "Rui", listOf(inovarKid.copy(fullName = "Rui Outro Nome")))
        val store = InMemoryStudentStore(listOf(a, b))
        val removed = mutableListOf<Pair<String, String>>()
        var n = 0
        val repo = DefaultSchoolRepository(store, newId = { "n${++n}" }, onMerged = { r, k -> removed += r to k })
        repo.load()

        repo.merge("a", "b")
        assertEquals(listOf("b" to "a"), removed)
        assertEquals(setOf(Source.SIGA, Source.INOVAR), store.load().single().sources)

        repo.split("a")
        val parts = store.load()
        assertEquals(2, parts.size)
        assertTrue(parts.all { it.apart.isNotEmpty() })

        // reconciliar com nomes agora iguais não volta a juntar
        val same = parts.map { it.copy(links = it.links.map { l -> l.copy(fullName = "Ana Exemplo Silva") }) }
        val again = StudentMatcher.reconcile(same, emptyList())
        assertEquals(2, again.students.size)
    }
}
