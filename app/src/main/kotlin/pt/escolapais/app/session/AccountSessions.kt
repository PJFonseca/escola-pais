package pt.escolapais.app.session

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import pt.escolapais.app.di.Block
import pt.escolapais.app.di.ConnectorFactory
import pt.escolapais.app.di.CredentialVault
import pt.escolapais.app.di.StoredAccount
import pt.escolapais.core.model.Source
import pt.escolapais.core.repository.DefaultSchoolRepository
import pt.escolapais.core.result.ConnectorError
import pt.escolapais.core.result.ConnectorResult
import java.time.Clock
import java.util.concurrent.ConcurrentHashMap

/** Conta guardada que não conseguiu iniciar sessão ao arranque. */
data class AccountProblem(val accountKey: String, val source: Source, val error: ConnectorError)

/** O que o repositório com cache precisa de saber sobre o estado das contas. */
interface AccountHealth {
    /** Contas com problema, por `accountKey`. */
    val problems: Map<String, AccountProblem>

    /** Espera pelo restauro inicial e, se houver contas por ligar (falha de rede), tenta de novo (com intervalo mínimo). */
    suspend fun beforeFetch()

    fun onAccountAdded(accountKey: String)
    fun onAccountRemoved(accountKey: String)

    object None : AccountHealth {
        override val problems: Map<String, AccountProblem> = emptyMap()
        override suspend fun beforeFetch() = Unit
        override fun onAccountAdded(accountKey: String) = Unit
        override fun onAccountRemoved(accountKey: String) = Unit
    }
}

/**
 * Restaura as sessões ao arranque (e nos trabalhos em segundo plano) a partir das credenciais do cofre.
 *
 * Regras de segurança contra bloqueios:
 * - perante [ConnectorError.CaptchaRequired], [ConnectorError.AuthFailed] ou [ConnectorError.ActionRequiredOnWebsite]
 *   a conta fica "bloqueada" (guardado no cofre) e NUNCA se repete o login sozinho; só o utilizador, ao entrar de novo;
 * - falhas de rede/portal ficam como problema transitório e são repetidas, no máximo uma vez por [retryIntervalMillis].
 */
class AccountSessions(
    private val repository: DefaultSchoolRepository,
    private val vault: CredentialVault,
    private val connectors: ConnectorFactory,
    private val clock: Clock,
    private val retryIntervalMillis: Long = 60_000,
) : AccountHealth {
    private val problemMap = ConcurrentHashMap<String, AccountProblem>()
    private val stored = ConcurrentHashMap<String, StoredAccount>()
    private val restored = CompletableDeferred<Unit>()
    private val lock = Mutex()
    @Volatile private var lastAttempt = 0L

    override val problems: Map<String, AccountProblem> get() = problemMap.toMap()

    /** Carrega os educandos e tenta iniciar sessão em todas as contas do cofre. Idempotente. */
    suspend fun restore() {
        if (restored.isCompleted) return
        lock.withLock {
            if (restored.isCompleted) return
            // Sem `finally`: se o restauro for cancelado a meio (ex.: scope de um ViewModel), fica por fazer e o
            // próximo chamador volta a tentar.
            run {
                repository.load()
                vault.loadAll().forEach { stored[it.accountKey] = it }
                stored.values.forEach { connect(it) }
                // Educandos ligados a contas que já não estão no cofre (ex.: chave do Keystore perdida): pedir novo login.
                repository.students.value.flatMap { it.links }
                    .filter { !stored.containsKey(it.accountKey) && it.accountKey !in repository.accounts() }
                    .forEach { problemMap.putIfAbsent(it.accountKey, AccountProblem(it.accountKey, it.source, ConnectorError.AuthFailed())) }
                lastAttempt = clock.millis()
                restored.complete(Unit)
            }
        }
    }

    /** Só carrega os educandos guardados (sem rede nem logins): lembretes e widget a partir da cache. */
    suspend fun loadLocal() = repository.load()

    suspend fun awaitRestored() {
        if (!restored.isCompleted) restore() else restored.await()
    }

    override suspend fun beforeFetch() {
        awaitRestored()
        if (problemMap.values.none { it.error.isTransient() }) return
        if (clock.millis() - lastAttempt < retryIntervalMillis) return
        lock.withLock {
            if (clock.millis() - lastAttempt < retryIntervalMillis) return
            lastAttempt = clock.millis()
            problemMap.values.filter { it.error.isTransient() }.forEach { p -> stored[p.accountKey]?.let { connect(it) } }
        }
    }

    override fun onAccountAdded(accountKey: String) {
        problemMap.remove(accountKey)
        // O cofre é atualizado pela UI logo a seguir (vault.save); guardamos o que for preciso na próxima leitura.
        stored.remove(accountKey)
    }

    override fun onAccountRemoved(accountKey: String) {
        problemMap.remove(accountKey)
        stored.remove(accountKey)
    }

    private suspend fun connect(account: StoredAccount) {
        account.blocked?.let {
            problemMap[account.accountKey] = AccountProblem(account.accountKey, account.source, it.toError())
            return
        }
        val connector = when (account.source) {
            Source.SIGA -> connectors.newSiga()
            Source.INOVAR -> account.portal?.let { connectors.newInovar(it) }
        }
        if (connector == null) {
            problemMap[account.accountKey] =
                AccountProblem(account.accountKey, account.source, ConnectorError.Unexpected("Agrupamento inválido"))
            return
        }
        when (val r = repository.addAccount(connector, account.credentials)) {
            is ConnectorResult.Success -> problemMap.remove(account.accountKey)
            is ConnectorResult.Failure -> {
                problemMap[account.accountKey] = AccountProblem(account.accountKey, account.source, r.error)
                r.error.toBlock()?.let { vault.setBlocked(account.accountKey, it) }
            }
        }
    }
}

/** Erros que se resolvem sozinhos (rede, portal em baixo, sessão) e justificam nova tentativa. */
internal fun ConnectorError.isTransient(): Boolean = when (this) {
    is ConnectorError.Network, is ConnectorError.SessionExpired -> true
    else -> false
}

internal fun ConnectorError.toBlock(): Block? = when (this) {
    is ConnectorError.AuthFailed -> Block(Block.Kind.AUTH_FAILED)
    is ConnectorError.CaptchaRequired -> Block(Block.Kind.CAPTCHA, webLoginUrl)
    is ConnectorError.ActionRequiredOnWebsite -> Block(Block.Kind.ACTION_REQUIRED, url)
    else -> null
}

internal fun Block.toError(): ConnectorError = when (kind) {
    Block.Kind.AUTH_FAILED -> ConnectorError.AuthFailed()
    Block.Kind.CAPTCHA -> ConnectorError.CaptchaRequired(url)
    Block.Kind.ACTION_REQUIRED -> ConnectorError.ActionRequiredOnWebsite(url)
}
