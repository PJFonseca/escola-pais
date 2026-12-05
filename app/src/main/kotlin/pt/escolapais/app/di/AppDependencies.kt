package pt.escolapais.app.di

import androidx.compose.runtime.staticCompositionLocalOf
import pt.escolapais.app.data.SettingsStore
import pt.escolapais.core.connector.SchoolConnector
import pt.escolapais.core.model.SCHOOL_ZONE
import pt.escolapais.core.repository.SchoolRepository
import pt.escolapais.core.result.ConnectorError
import pt.escolapais.core.result.ConnectorResult
import java.time.Clock

/** Cria conectores novos (um por conta). Implementado pelo `AppContainer`; a UI nunca constrói conectores. */
interface ConnectorFactory {
    fun newSiga(): SchoolConnector

    /** [agrupamento] como o utilizador o escreveu; `null` se for inválido. */
    fun newInovar(agrupamento: String): SchoolConnector?

    /** Nome da escola do agrupamento (endpoint público, sem login); falha se o endereço não for um Inovar. */
    suspend fun inovarSchoolName(agrupamento: String): ConnectorResult<String> =
        ConnectorResult.failure(ConnectorError.Unexpected("Indisponível"))
}

/** Tudo o que os ViewModels precisam. `AppContainer` implementa; `DemoDependencies` serve para demo e previews. */
interface AppDependencies {
    val repository: SchoolRepository
    val settings: SettingsStore
    val connectors: ConnectorFactory
    val credentialVault: CredentialVault get() = CredentialVault.None
    val clock: Clock get() = Clock.system(SCHOOL_ZONE)

    /** Chaves de avisos já registados (para o cartão "Novas avaliações" do Hoje). */
    fun seenKeys(): Set<String> = emptySet()

    /** Chamado depois de "apagar tudo": limpa cache, avisos vistos, widget e lembretes. */
    suspend fun onDataDeleted() = Unit

    /** Chamado depois de marcar/desmarcar uma refeição: widget e lembretes voltam a ler a cache (sem rede). */
    fun onMealsChanged() = Unit
}

val LocalAppDependencies = staticCompositionLocalOf<AppDependencies> {
    error("AppDependencies não fornecido")
}
