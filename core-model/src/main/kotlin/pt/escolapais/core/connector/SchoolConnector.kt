package pt.escolapais.core.connector

import pt.escolapais.core.model.PlatformStudent
import pt.escolapais.core.model.Source
import pt.escolapais.core.result.ConnectorResult

/**
 * Informação devolvida por um login bem-sucedido.
 * @property accountKey chave estável da conta/instância (ex.: "siga:node2", "inovar:agr-exemplo.inovarmais.com");
 *   é a mesma que vai em [PlatformStudent.accountKey].
 * @property accountLabel texto para a UI (ex.: "SIGA · node2", "Inovar · agr-exemplo"). Sem dados pessoais.
 */
data class LoginInfo(
    val accountKey: String,
    val accountLabel: String,
)

/**
 * Contrato base de um conector. Uma instância = UMA conta numa plataforma (stateful: guarda a sessão).
 *
 * Regras para quem implementa:
 * - Nenhum método lança exceções (exceto `CancellationException`): devolve [ConnectorResult.Failure].
 * - Todos os pedidos HTTP levam o User-Agent de [ConnectorEnvironment.userAgent].
 * - Se a sessão expirar, o conector refaz o login UMA vez com as credenciais de [login] e repete o pedido;
 *   se falhar, devolve `SessionExpired` (ou `AuthFailed`/`CaptchaRequired`).
 * - Nunca tentar contornar reCAPTCHA: devolver `CaptchaRequired`.
 * - Só leitura nesta iteração (escrita = issue #7).
 * - Métodos de dados recebem um [PlatformStudent] devolvido por [students] DESTE conector
 *   (`student.source == source`); caso contrário devolvem `Unexpected`.
 * - Funções são seguras para chamar a partir de qualquer dispatcher (o conector usa `Dispatchers.IO` internamente).
 *
 * As capacidades de dados são sub-interfaces ([MealsProvider], [AgendaProvider], ...): cada conector
 * implementa só as que a plataforma tem. A app descobre-as com `is` ou [capabilities].
 */
interface SchoolConnector {
    val source: Source

    /** Autentica e guarda a sessão. Pode ser chamado de novo para renovar. */
    suspend fun login(credentials: Credentials): ConnectorResult<LoginInfo>

    /** Educandos associados à conta (requer login). */
    suspend fun students(): ConnectorResult<List<PlatformStudent>>

    /** Termina a sessão no servidor (melhor esforço) e limpa o estado local. Nunca falha. */
    suspend fun logout()

    /** Há sessão ativa (não garante que o token ainda é válido no servidor). */
    val isLoggedIn: Boolean
}

/** Capacidades possíveis de um conector (para menus/UI). */
enum class Capability {
    MEALS, MENUS, AGENDA, ABSENCES, EVALUATIONS, PERIOD_ASSESSMENTS, SCHOOL_INFO, MESSAGES, FINANCE,

    /** Marcar/desmarcar refeições (escrita no sistema da câmara; ver [MealBookingProvider]). */
    MEAL_BOOKING,

    /** Entradas e saídas da escola ([SchoolAccessProvider]). */
    SCHOOL_ACCESS,

    /** Saldo do cartão escolar ([CardBalanceProvider]). */
    CARD_BALANCE,

    /** Conta das refeições: saldo e serviços ([MealAccountProvider]). */
    MEAL_ACCOUNT,

    /** Referências para carregar o cartão ([CardTopupProvider]). */
    CARD_TOPUP,

    /** Extrato do cartão NORMAL ([CardStatementProvider]). */
    CARD_STATEMENT,
}

/** Capacidades implementadas por este conector (derivadas das interfaces). */
val SchoolConnector.capabilities: Set<Capability>
    get() = buildSet {
        if (this@capabilities is MealsProvider) add(Capability.MEALS)
        if (this@capabilities is MealBookingProvider) add(Capability.MEAL_BOOKING)
        if (this@capabilities is MenusProvider) add(Capability.MENUS)
        if (this@capabilities is AgendaProvider) add(Capability.AGENDA)
        if (this@capabilities is AbsencesProvider) add(Capability.ABSENCES)
        if (this@capabilities is EvaluationsProvider) add(Capability.EVALUATIONS)
        if (this@capabilities is PeriodAssessmentsProvider) add(Capability.PERIOD_ASSESSMENTS)
        if (this@capabilities is SchoolInfoProvider) add(Capability.SCHOOL_INFO)
        if (this@capabilities is MessagesProvider) add(Capability.MESSAGES)
        if (this@capabilities is FinanceProvider) add(Capability.FINANCE)
        if (this@capabilities is SchoolAccessProvider) add(Capability.SCHOOL_ACCESS)
        if (this@capabilities is CardBalanceProvider) add(Capability.CARD_BALANCE)
        if (this@capabilities is MealAccountProvider) add(Capability.MEAL_ACCOUNT)
        if (this@capabilities is CardTopupProvider) add(Capability.CARD_TOPUP)
        if (this@capabilities is CardStatementProvider) add(Capability.CARD_STATEMENT)
    }
