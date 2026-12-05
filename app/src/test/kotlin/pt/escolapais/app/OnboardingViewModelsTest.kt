package pt.escolapais.app

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import pt.escolapais.app.data.InMemorySettingsStore
import pt.escolapais.app.data.ThemeMode
import pt.escolapais.app.demo.DemoDependencies
import pt.escolapais.app.demo.FakeSchoolRepository
import pt.escolapais.app.di.CredentialVault
import pt.escolapais.app.ui.onboarding.AccountsViewModel
import pt.escolapais.app.ui.onboarding.LinkingViewModel
import pt.escolapais.app.ui.onboarding.LoginPhase
import pt.escolapais.app.ui.onboarding.LoginProblem
import pt.escolapais.app.ui.settings.SettingsViewModel
import pt.escolapais.core.connector.Credentials
import pt.escolapais.core.matching.PendingLink
import pt.escolapais.core.model.Source
import pt.escolapais.core.result.ConnectorError

class OnboardingViewModelsTest {
    @get:Rule val main = MainDispatcherRule()

    private class RecordingVault : CredentialVault {
        val saved = mutableListOf<Triple<String, Source, String?>>()
        val deleted = mutableListOf<String>()
        override suspend fun save(accountKey: String, source: Source, portal: String?, credentials: Credentials) {
            saved += Triple(accountKey, source, portal)
        }
        override suspend fun delete(accountKey: String) { deleted += accountKey }
    }

    private fun emptyRepo() = FakeSchoolRepository(TEST_CLOCK, initialStudents = emptyList(), initialAccounts = emptyMap())

    @Test
    fun `login SIGA bem sucedido guarda credenciais e liga a conta`() {
        val repo = emptyRepo()
        val vault = RecordingVault()
        val vm = AccountsViewModel(repo, DemoDependencies(repo).connectors, vault)
        vm.loginSiga(" pai.exemplo ", "segredo")
        val s = vm.state.value
        assertTrue(s.phase is LoginPhase.Done)
        assertTrue(s.isConnected(Source.SIGA))
        assertFalse(s.isConnected(Source.INOVAR))
        assertEquals(Source.SIGA, vault.saved.single().second)
    }

    @Test
    fun `palavra-passe errada nao liga nem guarda`() {
        val repo = emptyRepo().apply { addAccountError = ConnectorError.AuthFailed() }
        val vault = RecordingVault()
        val vm = AccountsViewModel(repo, DemoDependencies(repo).connectors, vault)
        vm.loginSiga("pai.exemplo", "errada")
        val phase = vm.state.value.phase as LoginPhase.Failed
        assertTrue((phase.problem as LoginProblem.Connector).error is ConnectorError.AuthFailed)
        assertTrue(vm.state.value.connected.isEmpty())
        assertTrue(vault.saved.isEmpty())
    }

    @Test
    fun `captcha devolve o erro e nao repete o login`() {
        val repo = emptyRepo().apply { addAccountError = ConnectorError.CaptchaRequired("https://exemplo.invalid/") }
        var attempts = 0
        val connectors = DemoDependencies(repo).connectors
        val counting = object : pt.escolapais.app.di.ConnectorFactory {
            override fun newSiga() = connectors.newSiga().also { attempts++ }
            override fun newInovar(agrupamento: String) = connectors.newInovar(agrupamento)
        }
        val vm = AccountsViewModel(repo, counting, CredentialVault.None)
        vm.loginSiga("pai.exemplo", "segredo")
        val phase = vm.state.value.phase as LoginPhase.Failed
        assertTrue((phase.problem as LoginProblem.Connector).error is ConnectorError.CaptchaRequired)
        assertEquals(1, attempts)
    }

    @Test
    fun `agrupamento invalido nao chega ao repositorio`() {
        val repo = emptyRepo()
        val vm = AccountsViewModel(repo, DemoDependencies(repo).connectors, CredentialVault.None)
        vm.loginInovar("   ", "pai.exemplo", "segredo")
        val phase = vm.state.value.phase as LoginPhase.Failed
        assertEquals(LoginProblem.InvalidPortal, phase.problem)
        assertTrue(repo.accounts().isEmpty())
    }

    @Test
    fun `associacao nunca e automatica e confirma ou cria`() {
        val candidate = FakeSchoolRepository.demoCandidate(Source.INOVAR, "Ana Exemplo")
        val other = FakeSchoolRepository.demoCandidate(Source.INOVAR, "Carlos Exemplo").copy(externalId = "novo-2")
        val repo = FakeSchoolRepository(
            TEST_CLOCK,
            initialStudents = FakeSchoolRepository.demoStudents().map { s -> s.copy(links = s.links.filter { it.source == Source.SIGA }) },
            initialPending = listOf(PendingLink(candidate, emptyList()), PendingLink(other, emptyList())),
        )
        val vm = LinkingViewModel(repo)
        assertEquals(2, vm.state.value.pending.size)

        vm.confirm(candidate.key, "demo-ana")
        assertEquals(1, vm.state.value.pending.size)
        assertEquals(setOf(Source.SIGA, Source.INOVAR), repo.students.value.first { it.id == "demo-ana" }.sources)

        vm.createNew(other.key)
        assertTrue(vm.state.value.pending.isEmpty())
        assertEquals(3, vm.state.value.students.size)
        assertFalse(vm.state.value.busy)
    }

    @Test
    fun `definicoes removem conta, apagam credenciais e tudo`() = runBlocking {
        val repo = fakeRepo()
        val vault = RecordingVault()
        val store = InMemorySettingsStore()
        val vm = SettingsViewModel(repo, store, vault)
        assertEquals(2, vm.state.value.accounts.size)

        vm.setTheme(ThemeMode.DARK)
        vm.setHighContrast(true)
        assertEquals(ThemeMode.DARK, vm.state.value.settings.themeMode)
        assertTrue(vm.state.value.settings.highContrast)

        vm.removeAccount(FakeSchoolRepository.INOVAR_KEY)
        assertEquals(listOf(FakeSchoolRepository.INOVAR_KEY), vault.deleted)
        assertEquals(listOf(Source.SIGA), vm.state.value.accounts.map { it.source })
        assertTrue(vm.state.value.students.all { it.sources == setOf(Source.SIGA) })

        vm.rename("demo-ana", "  Aninha ")
        assertEquals("Aninha", vm.state.value.students.first { it.id == "demo-ana" }.displayName)

        vm.deleteAll()
        assertTrue(vm.state.value.accounts.isEmpty())
        assertTrue(vm.state.value.students.isEmpty())
        assertEquals(ThemeMode.SYSTEM, vm.state.value.settings.themeMode)
    }
}
