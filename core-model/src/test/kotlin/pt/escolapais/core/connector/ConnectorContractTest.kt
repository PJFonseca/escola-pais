package pt.escolapais.core.connector

import kotlinx.coroutines.test.runTest
import pt.escolapais.core.model.PlatformStudent
import pt.escolapais.core.model.Source
import pt.escolapais.core.result.ConnectorError
import pt.escolapais.core.result.ConnectorResult
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class ConnectorContractTest {
    /** Conector falso que mostra como se implementam só algumas capacidades. */
    private class FakeConnector : AgendaProvider {
        override val source = Source.INOVAR
        override var isLoggedIn = false
        override suspend fun login(credentials: Credentials): ConnectorResult<LoginInfo> {
            isLoggedIn = true
            return ConnectorResult.success(LoginInfo("inovar:agr-exemplo", "Inovar · agr-exemplo"))
        }
        override suspend fun students() = ConnectorResult.success(
            listOf(PlatformStudent(Source.INOVAR, "inovar:agr-exemplo", "42", "Ana Exemplo")),
        )
        override suspend fun logout() { isLoggedIn = false }
        override suspend fun currentWeek(student: PlatformStudent) = ConnectorResult.success(emptyList<pt.escolapais.core.model.AgendaEvent>())
    }

    @Test fun capabilitiesDerivedFromInterfaces() {
        val c = FakeConnector()
        assertEquals(setOf(Capability.AGENDA), c.capabilities)
        assertFalse(c is MealsProvider)
    }

    @Test fun weekDefaultsToNotAvailable() = runTest {
        val c = FakeConnector()
        c.login(Credentials("u", "p"))
        assertTrue(c.isLoggedIn)
        val st = c.students().getOrNull()!!.single()
        assertIs<ConnectorError.NotAvailableAtSchool>(c.week(st, LocalDate.of(2026, 1, 5)).errorOrNull())
    }

    @Test fun userAgentFormat() {
        assertEquals(
            "escola-pais/0.1.0 (+https://github.com/PJFonseca/escola-pais)",
            ConnectorEnvironment("0.1.0").userAgent,
        )
        assertFalse("secret" in Credentials("user", "secret").toString())
    }
}
