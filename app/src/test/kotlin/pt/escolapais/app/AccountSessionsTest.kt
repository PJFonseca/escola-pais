package pt.escolapais.app

import kotlinx.coroutines.test.runTest
import pt.escolapais.app.di.Block
import pt.escolapais.app.di.ConnectorFactory
import pt.escolapais.app.di.CredentialVault
import pt.escolapais.app.di.StoredAccount
import pt.escolapais.app.session.AccountSessions
import pt.escolapais.core.connector.Credentials
import pt.escolapais.core.connector.LoginInfo
import pt.escolapais.core.connector.SchoolConnector
import pt.escolapais.core.model.PlatformStudent
import pt.escolapais.core.model.Source
import pt.escolapais.core.repository.DefaultSchoolRepository
import pt.escolapais.core.repository.InMemoryStudentStore
import pt.escolapais.core.result.ConnectorError
import pt.escolapais.core.result.ConnectorResult
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AccountSessionsTest {
    private class Clk(var now: Instant = Instant.parse("2026-12-08T09:00:00Z")) : Clock() {
        override fun getZone() = ZoneOffset.UTC
        override fun withZone(zone: java.time.ZoneId?) = this
        override fun instant() = now
    }

    private class ScriptedConnector(val results: ArrayDeque<ConnectorResult<LoginInfo>>) : SchoolConnector {
        var logins = 0
        override val source = Source.SIGA
        override var isLoggedIn = false
        override suspend fun login(credentials: Credentials): ConnectorResult<LoginInfo> {
            logins++
            return results.removeFirst().also { isLoggedIn = it is ConnectorResult.Success }
        }
        override suspend fun students(): ConnectorResult<List<PlatformStudent>> = ConnectorResult.success(emptyList())
        override suspend fun logout() { isLoggedIn = false }
    }

    private class MemVault(accounts: List<StoredAccount>) : CredentialVault {
        val map = accounts.associateBy { it.accountKey }.toMutableMap()
        override suspend fun save(accountKey: String, source: Source, portal: String?, credentials: Credentials) = Unit
        override suspend fun delete(accountKey: String) { map.remove(accountKey) }
        override suspend fun loadAll() = map.values.toList()
        override suspend fun setBlocked(accountKey: String, block: Block?) { map[accountKey]?.let { map[accountKey] = it.copy(blocked = block) } }
    }

    private val ok = ConnectorResult.success(LoginInfo("siga:node1", "SIGA"))
    private val clock = Clk()
    private val account = StoredAccount("siga:node1", Source.SIGA, null, "u", "p")

    private fun sessions(connector: ScriptedConnector, vault: MemVault) = AccountSessions(
        DefaultSchoolRepository(InMemoryStudentStore()), vault,
        object : ConnectorFactory {
            override fun newSiga(): SchoolConnector = connector
            override fun newInovar(agrupamento: String): SchoolConnector? = null
        },
        clock, retryIntervalMillis = 60_000,
    )

    @Test
    fun `restaura a sessão com as credenciais do cofre`() = runTest {
        val c = ScriptedConnector(ArrayDeque(listOf(ok)))
        val s = sessions(c, MemVault(listOf(account)))
        s.restore()
        assertTrue(c.isLoggedIn)
        assertTrue(s.problems.isEmpty())
    }

    @Test
    fun `palavra-passe errada bloqueia a conta e não volta a tentar`() = runTest {
        val c = ScriptedConnector(ArrayDeque(listOf(ConnectorResult.failure(ConnectorError.AuthFailed()))))
        val vault = MemVault(listOf(account))
        val s = sessions(c, vault)
        s.restore()
        assertEquals(ConnectorError.AuthFailed(), s.problems["siga:node1"]?.error)
        assertEquals(Block.Kind.AUTH_FAILED, vault.map["siga:node1"]?.blocked?.kind)
        clock.now = clock.now.plusSeconds(3600)
        s.beforeFetch()
        assertEquals(1, c.logins)
        // novo arranque da app: conta bloqueada nem sequer tenta
        val c2 = ScriptedConnector(ArrayDeque())
        sessions(c2, vault).restore()
        assertEquals(0, c2.logins)
    }

    @Test
    fun `captcha nunca é repetido e guarda o endereço do site`() = runTest {
        val c = ScriptedConnector(ArrayDeque(listOf(ConnectorResult.failure(ConnectorError.CaptchaRequired("https://portal")))))
        val vault = MemVault(listOf(account))
        val s = sessions(c, vault)
        s.restore()
        clock.now = clock.now.plusSeconds(3600)
        s.beforeFetch()
        assertEquals(1, c.logins)
        val s2 = sessions(ScriptedConnector(ArrayDeque()), vault)
        s2.restore()
        assertEquals(ConnectorError.CaptchaRequired("https://portal"), s2.problems["siga:node1"]?.error)
    }

    @Test
    fun `falha de rede repete no máximo uma vez por intervalo e recupera`() = runTest {
        val net = ConnectorResult.failure(ConnectorError.Network())
        val c = ScriptedConnector(ArrayDeque(listOf(net, net, ok)))
        val s = sessions(c, MemVault(listOf(account)))
        s.restore()
        assertEquals(1, c.logins)
        s.beforeFetch() // ainda dentro do intervalo
        assertEquals(1, c.logins)
        clock.now = clock.now.plusSeconds(61)
        s.beforeFetch() // 2.ª tentativa falha
        assertEquals(2, c.logins)
        clock.now = clock.now.plusSeconds(61)
        s.beforeFetch() // 3.ª recupera
        assertEquals(3, c.logins)
        assertTrue(s.problems.isEmpty())
    }
}
