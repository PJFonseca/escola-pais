package pt.escolapais.core.result

import kotlinx.coroutines.CancellationException

/**
 * Erros comuns a todos os conectores. A UI decide o que mostrar a partir do tipo,
 * nunca a partir do texto da mensagem.
 */
sealed class ConnectorError {
    /** Mensagem técnica para logs (NUNCA incluir credenciais, tokens ou dados pessoais). */
    abstract val message: String

    /** Utilizador/palavra-passe inválidos (ou conta bloqueada). Não repetir automaticamente. */
    data class AuthFailed(override val message: String = "Credenciais inválidas") : ConnectorError()

    /**
     * A plataforma exige reCAPTCHA (SIGA `requiresAndIsMissingCaptcha`, Inovar `BurnedUser`).
     * A app NÃO tenta contornar: pede ao utilizador para entrar via WebView em [webLoginUrl].
     */
    data class CaptchaRequired(
        val webLoginUrl: String? = null,
        override val message: String = "reCAPTCHA exigido",
    ) : ConnectorError()

    /**
     * Funcionalidade desativada pela escola/município (Inovar `401 Unauthorized by configuration`,
     * `403`, menu invisível). Não é erro: a UI esconde a secção.
     */
    data class NotAvailableAtSchool(
        val feature: Feature,
        override val message: String = "Não disponível nesta escola",
    ) : ConnectorError()

    /** Sem rede, timeout, DNS, TLS, 5xx. Pode ser repetido mais tarde. */
    data class Network(
        override val message: String = "Erro de rede",
        val httpCode: Int? = null,
        val cause: Throwable? = null,
    ) : ConnectorError()

    /** Sessão/token expirou e não foi possível renovar (o conector tenta 1 re-login antes de devolver isto). */
    data class SessionExpired(override val message: String = "Sessão expirada") : ConnectorError()

    /** O utilizador tem de concluir um passo no site oficial (ex.: SIGA `firstLogin`, alterar password). */
    data class ActionRequiredOnWebsite(
        val url: String? = null,
        override val message: String = "Ação necessária no site oficial",
    ) : ConnectorError()

    /**
     * Uma alteração pedida pelo encarregado (ex.: marcar/desmarcar almoço) não foi permitida, foi recusada pela plataforma
     * ou não foi confirmada ao reler. [userMessage] está em pt-PT e pode ser mostrada tal como está.
     */
    data class Rejected(
        val userMessage: String,
        override val message: String = "Alteração não efetuada",
    ) : ConnectorError()

    /** Resposta inesperada (formato mudou, JSON inválido, código desconhecido). */
    data class Unexpected(
        override val message: String,
        val cause: Throwable? = null,
    ) : ConnectorError()
}

/** Funcionalidades que uma escola pode desativar (para [ConnectorError.NotAvailableAtSchool]). */
enum class Feature {
    MEALS, MENUS, AGENDA, ABSENCES, EVALUATIONS, PERIOD_ASSESSMENTS, BEHAVIOR, IMPORTANT_DATES, NOTICES, MESSAGES,
    BALANCE, INVOICES, SUMMARIES, DOCUMENTS, SCHOOL_ACCESS, CARD_BALANCE, MEAL_ACCOUNT, CARD_TOPUP, CARD_STATEMENT,
}

/**
 * Resultado de uma operação de conector. Nome distinto de [kotlin.Result] de propósito.
 */
sealed interface ConnectorResult<out T> {
    data class Success<out T>(val value: T) : ConnectorResult<T>
    data class Failure(val error: ConnectorError) : ConnectorResult<Nothing>

    val isSuccess: Boolean get() = this is Success

    fun getOrNull(): T? = (this as? Success)?.value
    fun errorOrNull(): ConnectorError? = (this as? Failure)?.error

    companion object {
        fun <T> success(value: T): ConnectorResult<T> = Success(value)
        fun failure(error: ConnectorError): ConnectorResult<Nothing> = Failure(error)
    }
}

inline fun <T, R> ConnectorResult<T>.map(transform: (T) -> R): ConnectorResult<R> = when (this) {
    is ConnectorResult.Success -> ConnectorResult.Success(transform(value))
    is ConnectorResult.Failure -> this
}

inline fun <T, R> ConnectorResult<T>.flatMap(transform: (T) -> ConnectorResult<R>): ConnectorResult<R> = when (this) {
    is ConnectorResult.Success -> transform(value)
    is ConnectorResult.Failure -> this
}

inline fun <T> ConnectorResult<T>.onSuccess(action: (T) -> Unit): ConnectorResult<T> {
    if (this is ConnectorResult.Success) action(value)
    return this
}

inline fun <T> ConnectorResult<T>.onFailure(action: (ConnectorError) -> Unit): ConnectorResult<T> {
    if (this is ConnectorResult.Failure) action(error)
    return this
}

inline fun <T> ConnectorResult<T>.getOrElse(fallback: (ConnectorError) -> T): T = when (this) {
    is ConnectorResult.Success -> value
    is ConnectorResult.Failure -> fallback(error)
}

/** Exceção para transportar um [ConnectorError] dentro do código de um conector. */
class ConnectorException(val error: ConnectorError) : Exception(error.message, (error as? ConnectorError.Network)?.cause)

/**
 * Executa [block] convertendo exceções em [ConnectorResult.Failure]:
 * [ConnectorException] → o seu erro; [java.io.IOException] → [ConnectorError.Network];
 * outras → [ConnectorError.Unexpected]. [CancellationException] é sempre relançada.
 */
inline fun <T> connectorCatching(block: () -> T): ConnectorResult<T> = try {
    ConnectorResult.Success(block())
} catch (e: CancellationException) {
    throw e
} catch (e: ConnectorException) {
    ConnectorResult.Failure(e.error)
} catch (e: java.io.IOException) {
    ConnectorResult.Failure(ConnectorError.Network(e.message ?: e.javaClass.simpleName, cause = e))
} catch (e: Exception) {
    ConnectorResult.Failure(ConnectorError.Unexpected(e.message ?: e.javaClass.simpleName, e))
}
