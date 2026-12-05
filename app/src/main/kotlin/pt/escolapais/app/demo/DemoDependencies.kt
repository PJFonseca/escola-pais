package pt.escolapais.app.demo

import pt.escolapais.app.data.AppSettings
import pt.escolapais.app.data.InMemorySettingsStore
import pt.escolapais.app.data.SettingsStore
import pt.escolapais.app.di.AppDependencies
import pt.escolapais.app.di.ConnectorFactory
import pt.escolapais.core.connector.Credentials
import pt.escolapais.core.connector.LoginInfo
import pt.escolapais.core.connector.SchoolConnector
import pt.escolapais.core.model.PlatformStudent
import pt.escolapais.core.model.Source
import pt.escolapais.core.repository.SchoolRepository
import pt.escolapais.core.result.ConnectorResult

/** Conector vazio para o modo demonstração (nunca faz pedidos de rede). */
class DemoConnector(override val source: Source) : SchoolConnector {
    override val isLoggedIn: Boolean = true
    override suspend fun login(credentials: Credentials): ConnectorResult<LoginInfo> =
        ConnectorResult.success(LoginInfo("demo:${source.name.lowercase()}", "Demonstração"))
    override suspend fun students(): ConnectorResult<List<PlatformStudent>> = ConnectorResult.success(emptyList())
    override suspend fun logout() = Unit
}

/** Dependências de demonstração, previews e testes: repositório fictício, sem rede e sem persistência. */
class DemoDependencies(
    override val repository: SchoolRepository = FakeSchoolRepository(),
    override val settings: SettingsStore = InMemorySettingsStore(AppSettings(onboardingDone = true)),
) : AppDependencies {
    override val connectors: ConnectorFactory = object : ConnectorFactory {
        override fun newSiga(): SchoolConnector = DemoConnector(Source.SIGA)
        override fun newInovar(agrupamento: String): SchoolConnector? =
            if (agrupamento.isBlank()) null else DemoConnector(Source.INOVAR)
        override suspend fun inovarSchoolName(agrupamento: String): pt.escolapais.core.result.ConnectorResult<String> =
            pt.escolapais.core.result.ConnectorResult.success("Agrupamento de demonstração")
    }
}
