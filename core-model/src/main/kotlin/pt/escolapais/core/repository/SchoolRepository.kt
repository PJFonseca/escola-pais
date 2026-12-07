package pt.escolapais.core.repository

import kotlinx.coroutines.flow.StateFlow
import pt.escolapais.core.connector.Capability
import pt.escolapais.core.connector.Credentials
import pt.escolapais.core.connector.LoginInfo
import pt.escolapais.core.connector.SchoolConnector
import pt.escolapais.core.matching.PendingLink
import pt.escolapais.core.model.AbsenceRecord
import pt.escolapais.core.model.AbsenceSummary
import pt.escolapais.core.model.AgendaEvent
import pt.escolapais.core.model.Balance
import pt.escolapais.core.model.CardAccount
import pt.escolapais.core.model.CardStatementEntry
import pt.escolapais.core.model.CardStatementLine
import pt.escolapais.core.model.CardTopupReference
import pt.escolapais.core.model.SchoolAccessEvent
import pt.escolapais.core.model.BehaviorRecord
import pt.escolapais.core.model.Evaluation
import pt.escolapais.core.model.PeriodAssessment
import pt.escolapais.core.model.ImportantDate
import pt.escolapais.core.model.Invoice
import pt.escolapais.core.model.InvoiceDocument
import pt.escolapais.core.model.Meal
import pt.escolapais.core.model.MealAccount
import pt.escolapais.core.model.MenuDocument
import pt.escolapais.core.model.Message
import pt.escolapais.core.model.Source
import pt.escolapais.core.model.Student
import pt.escolapais.core.result.ConnectorError
import pt.escolapais.core.result.ConnectorResult
import java.time.LocalDate
import java.time.YearMonth

/**
 * Dados de um educando consolidados de várias plataformas.
 *
 * @property items dados de todas as plataformas que responderam (já ordenados pelo repositório).
 * @property failures erro por plataforma que falhou. Uma secção pode ter dados E falhas (ex.: SIGA ok, Inovar sem rede).
 */
data class Aggregate<out T>(
    val items: List<T>,
    val failures: Map<Source, ConnectorError> = emptyMap(),
) {
    /** Falhas que a UI deve mostrar (exclui `NotAvailableAtSchool`, que só esconde a secção). */
    val visibleFailures: Map<Source, ConnectorError>
        get() = failures.filterValues { it !is ConnectorError.NotAvailableAtSchool }

    /** Nenhuma plataforma do educando oferece esta funcionalidade (UI esconde a secção). */
    val notAvailableAnywhere: Boolean
        get() = items.isEmpty() && failures.isNotEmpty() &&
            failures.values.all { it is ConnectorError.NotAvailableAtSchool }

    companion object {
        fun <T> empty(): Aggregate<T> = Aggregate(emptyList())
    }
}

/**
 * API de alto nível que a UI (ViewModels, Workers, widget) consome. A UI NUNCA fala diretamente com conectores.
 *
 * Contas: uma conta = um [SchoolConnector] já construído pela app (SIGA ou Inovar). A app guarda as credenciais
 * no Keystore e chama [addAccount] no arranque/login.
 *
 * Educandos: [students] são os educandos confirmados; [pendingLinks] os que vieram das plataformas e ainda
 * precisam de decisão do encarregado ("É a mesma pessoa que Ana?" → [confirmLink] ou [createStudent]).
 *
 * Dados: todas as funções de dados recebem `studentId` ([Student.id]) e consultam TODAS as ligações desse
 * educando cujo conector tenha a capacidade, em paralelo. Nenhuma função lança exceções (exceto cancelamento).
 * Só leitura, exceto [setMeal] (escrita no sistema da câmara, issue #7).
 */
interface SchoolRepository {
    val students: StateFlow<List<Student>>
    val pendingLinks: StateFlow<List<PendingLink>>

    /**
     * Sobe sempre que uma conta é ligada ou removida (conectores e capacidades mudaram). No arranque a app liga as contas
     * guardadas uma a uma, por isso os ecrãs que carregaram antes de todas estarem ligadas voltam a carregar quando isto muda.
     * Por omissão nunca muda (repositórios de demo/testes).
     */
    val connectorsVersion: StateFlow<Int> get() = kotlinx.coroutines.flow.MutableStateFlow(0)

    /** Autentica [connector], regista a conta e atualiza os educandos dessa conta. */
    suspend fun addAccount(connector: SchoolConnector, credentials: Credentials): ConnectorResult<LoginInfo>

    /** Faz logout, esquece a conta e remove as ligações dessa conta (educandos sem ligações são removidos). */
    suspend fun removeAccount(accountKey: String)

    /** Contas registadas (accountKey → fonte). */
    fun accounts(): Map<String, Source>

    /** Volta a pedir `students()` a todas as contas. Devolve as falhas por accountKey (vazio = tudo ok). */
    suspend fun refreshStudents(): Map<String, ConnectorError>

    /** O encarregado confirmou que o candidato pendente [candidateKey] é o educando [studentId]. */
    suspend fun confirmLink(candidateKey: String, studentId: String)

    /** O encarregado disse que o candidato pendente [candidateKey] é um educando novo. */
    suspend fun createStudent(candidateKey: String): Student?

    /** Desfaz uma ligação; se o educando ficar sem ligações, é removido e a ligação volta a pendente. */
    suspend fun unlink(studentId: String, linkKey: String)

    /** Junta [otherId] em [studentId] (decisão manual; nunca é desfeita automaticamente). */
    suspend fun merge(studentId: String, otherId: String)

    /** Separa um educando com várias plataformas num por plataforma (nunca volta a juntar sozinho). */
    suspend fun split(studentId: String)

    suspend fun rename(studentId: String, displayName: String)

    /** Capacidades disponíveis para o educando (união das contas ligadas). Para decidir que separadores mostrar. */
    fun capabilities(studentId: String): Set<Capability>

    // --- Dados (só leitura) ---
    suspend fun meals(studentId: String, month: YearMonth): Aggregate<Meal>
    suspend fun menus(studentId: String): Aggregate<MenuDocument>

    /** Semana que contém [date] (`null` = semana corrente). */
    suspend fun agendaWeek(studentId: String, date: LocalDate? = null): Aggregate<AgendaEvent>

    /** Agenda do ano letivo inteiro (quando a plataforma a dá); sem ela devolve só a semana corrente. */
    suspend fun agendaYear(studentId: String): Aggregate<AgendaEvent>
    suspend fun absenceSummary(studentId: String): Aggregate<AbsenceSummary>
    suspend fun absenceHistory(studentId: String): Aggregate<AbsenceRecord>
    suspend fun evaluations(studentId: String): Aggregate<Evaluation>
    /** Avaliações intercalares e de fim de período (um item por período), do mais recente para o mais antigo. */
    suspend fun periodAssessments(studentId: String): Aggregate<PeriodAssessment>
    suspend fun behavior(studentId: String): Aggregate<BehaviorRecord>
    suspend fun importantDates(studentId: String): Aggregate<ImportantDate>

    /** Mensagens + notificações (SIGA) + avisos (Inovar `SchoolInfoProvider.notices`), mais recentes primeiro. */
    suspend fun messages(studentId: String, since: LocalDate? = null): Aggregate<Message>
    suspend fun balance(studentId: String): Aggregate<Balance>
    suspend fun invoices(studentId: String): Aggregate<Invoice>

    /** Entradas e saídas da escola, mais recentes primeiro. */
    suspend fun schoolAccess(studentId: String): Aggregate<SchoolAccessEvent> =
        Aggregate(emptyList(), emptyMap())

    /** Contas do cartão escolar (saldo). */
    suspend fun cardAccounts(studentId: String): Aggregate<CardAccount> =
        Aggregate(emptyList(), emptyMap())

    /** Conta das refeições (saldo total e serviços); no máximo um item por plataforma. Distinta do cartão ([cardAccounts]). */
    suspend fun mealAccount(studentId: String): Aggregate<MealAccount> =
        Aggregate(emptyList(), emptyMap())

    /** Extrato do cartão NORMAL (página [page], 1 = mais recentes), mais recentes primeiro. */
    suspend fun cardStatement(studentId: String, page: Int = 1): Aggregate<CardStatementEntry> =
        Aggregate(emptyList(), emptyMap())

    /** Linhas de um movimento do extrato ([CardStatementEntry.documentId]). */
    suspend fun cardStatementDetails(studentId: String, documentId: Int): Aggregate<CardStatementLine> =
        Aggregate(emptyList(), emptyMap())

    /** PDF da fatura de um movimento do extrato. Só leitura; por omissão não disponível. */
    suspend fun cardStatementDocument(studentId: String, documentId: Int): ConnectorResult<InvoiceDocument> =
        ConnectorResult.failure(ConnectorError.NotAvailableAtSchool(pt.escolapais.core.result.Feature.CARD_STATEMENT))

    /** Referências (Multibanco/Payshop) para carregar o cartão. Só leitura: o pagamento é feito fora da app. */
    suspend fun topupReferences(studentId: String): Aggregate<CardTopupReference> =
        Aggregate(emptyList(), emptyMap())

    /** PDF da fatura/recibo [receiptId] ([Invoice.receiptId]). Só leitura; por omissão não disponível. */
    suspend fun invoiceDocument(studentId: String, receiptId: String): ConnectorResult<InvoiceDocument> =
        ConnectorResult.failure(ConnectorError.NotAvailableAtSchool(pt.escolapais.core.result.Feature.DOCUMENTS))

    // --- Escrita (só por ação explícita do encarregado; nunca em segundo plano) ---

    /**
     * Marca/desmarca o almoço de [date] na conta SIGA do educando ([pt.escolapais.core.connector.MealBookingProvider.setMeal]).
     * Devolve o dia relido do servidor. Por omissão: não disponível.
     */
    suspend fun setMeal(
        studentId: String, date: LocalDate, booked: Boolean, plateId: String? = null, acceptFine: Boolean = false,
    ): ConnectorResult<Meal> =
        ConnectorResult.failure(ConnectorError.NotAvailableAtSchool(pt.escolapais.core.result.Feature.MEALS))
}

/**
 * Persistência dos educandos confirmados. A app implementa com DataStore; testes usam [InMemoryStudentStore].
 * Pode conter nomes de menores: a app guarda-os só no armazenamento privado.
 */
interface StudentStore {
    suspend fun load(): List<Student>
    suspend fun save(students: List<Student>)
}

class InMemoryStudentStore(initial: List<Student> = emptyList()) : StudentStore {
    @Volatile private var data = initial
    override suspend fun load(): List<Student> = data
    override suspend fun save(students: List<Student>) { data = students }
}
