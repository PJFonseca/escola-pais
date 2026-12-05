package pt.escolapais.app.di

import kotlinx.serialization.Serializable
import pt.escolapais.core.connector.Credentials
import pt.escolapais.core.model.Source

/**
 * Conta guardada no cofre. [blocked] indica que o último re-login automático falhou por um motivo que
 * NÃO se repete sozinho (palavra-passe errada, captcha, passo no site): a app não volta a tentar até o
 * utilizador entrar de novo (evita bloquear a conta por tentativas repetidas).
 */
@Serializable
data class StoredAccount(
    val accountKey: String,
    val source: Source,
    /** Inovar: o agrupamento escrito, para reconstruir o conector. SIGA: `null`. */
    val portal: String? = null,
    val username: String,
    val password: String,
    val blocked: Block? = null,
) {
    val credentials: Credentials get() = Credentials(username, password)

    override fun toString(): String = "StoredAccount(accountKey=$accountKey, source=$source, blocked=${blocked?.kind})"
}

@Serializable
data class Block(val kind: Kind, val url: String? = null) {
    enum class Kind { AUTH_FAILED, CAPTCHA, ACTION_REQUIRED }
}

/**
 * Guarda as credenciais de cada conta no Android Keystore (implementação com security-crypto).
 * A UI chama [save] depois de um login bem-sucedido e [delete] ao remover uma conta ou apagar tudo.
 */
interface CredentialVault {
    suspend fun save(accountKey: String, source: Source, portal: String?, credentials: Credentials)
    suspend fun delete(accountKey: String)

    /** Todas as contas guardadas (para o re-login ao arranque). */
    suspend fun loadAll(): List<StoredAccount> = emptyList()

    /** Marca (ou, com `null`, desmarca) o bloqueio do re-login automático. */
    suspend fun setBlocked(accountKey: String, block: Block?) = Unit

    /** Implementação por omissão: não guarda nada (demo, previews e testes). */
    object None : CredentialVault {
        override suspend fun save(accountKey: String, source: Source, portal: String?, credentials: Credentials) = Unit
        override suspend fun delete(accountKey: String) = Unit
    }
}
