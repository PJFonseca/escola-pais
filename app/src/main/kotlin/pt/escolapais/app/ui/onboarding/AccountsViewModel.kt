package pt.escolapais.app.ui.onboarding

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import pt.escolapais.app.di.ConnectorFactory
import pt.escolapais.app.di.CredentialVault
import pt.escolapais.core.connector.Credentials
import pt.escolapais.core.connector.SchoolConnector
import pt.escolapais.core.model.Source
import pt.escolapais.core.repository.SchoolRepository
import pt.escolapais.core.result.ConnectorError
import pt.escolapais.core.result.ConnectorResult

/** Problema ao entrar numa conta. */
sealed interface LoginProblem {
    /** O endereço do agrupamento escrito não é válido. */
    data object InvalidPortal : LoginProblem
    data class Connector(val error: ConnectorError) : LoginProblem
}

sealed interface LoginPhase {
    data object Idle : LoginPhase
    data class Working(val source: Source) : LoginPhase
    data class Done(val source: Source, val accountKey: String) : LoginPhase
    data class Failed(val source: Source, val problem: LoginProblem) : LoginPhase
}

data class AccountsUiState(
    /** Contas ligadas (accountKey → fonte). */
    val connected: Map<String, Source> = emptyMap(),
    val phase: LoginPhase = LoginPhase.Idle,
) {
    fun isConnected(source: Source) = source in connected.values
}

/**
 * Adicionar contas (onboarding e Definições). Em caso de captcha NUNCA repete o login: devolve
 * [LoginProblem.Connector] com `CaptchaRequired` e a UI abre o WebView.
 */
class AccountsViewModel(
    private val repository: SchoolRepository,
    private val connectors: ConnectorFactory,
    private val vault: CredentialVault,
) : ViewModel() {
    private val _state = MutableStateFlow(AccountsUiState(connected = repository.accounts()))
    val state: StateFlow<AccountsUiState> = _state.asStateFlow()

    fun loginSiga(username: String, password: String) {
        login(Source.SIGA, portal = null, username, password) { connectors.newSiga() }
    }

    fun loginInovar(portal: String, username: String, password: String) {
        login(Source.INOVAR, portal.trim(), username, password) { connectors.newInovar(portal) }
    }

    /** Confirma um agrupamento escrito à mão: devolve o nome da escola ou o erro. */
    suspend fun verifyPortal(portal: String): ConnectorResult<String> = connectors.inovarSchoolName(portal.trim())

    fun clearPhase() = _state.update { it.copy(phase = LoginPhase.Idle) }

    /** Volta a ler as contas do repositório (p.ex. depois de "apagar tudo"). */
    fun refreshConnected() = _state.update { it.copy(connected = repository.accounts(), phase = LoginPhase.Idle) }

    private fun login(
        source: Source,
        portal: String?,
        username: String,
        password: String,
        create: () -> SchoolConnector?,
    ) {
        if (_state.value.phase is LoginPhase.Working) return
        val connector = create()
        if (connector == null) {
            _state.update { it.copy(phase = LoginPhase.Failed(source, LoginProblem.InvalidPortal)) }
            return
        }
        _state.update { it.copy(phase = LoginPhase.Working(source)) }
        viewModelScope.launch {
            val credentials = Credentials(username.trim(), password)
            when (val r = repository.addAccount(connector, credentials)) {
                is ConnectorResult.Success -> {
                    vault.save(r.value.accountKey, source, portal, credentials)
                    _state.update {
                        it.copy(connected = repository.accounts(), phase = LoginPhase.Done(source, r.value.accountKey))
                    }
                }
                is ConnectorResult.Failure ->
                    _state.update { it.copy(phase = LoginPhase.Failed(source, LoginProblem.Connector(r.error))) }
            }
        }
    }
}
