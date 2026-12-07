package pt.escolapais.core.repository

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import pt.escolapais.core.connector.AbsencesProvider
import pt.escolapais.core.connector.AgendaProvider
import pt.escolapais.core.connector.SchoolAccessProvider
import pt.escolapais.core.connector.CardBalanceProvider
import pt.escolapais.core.connector.CardStatementProvider
import pt.escolapais.core.connector.CardTopupProvider
import pt.escolapais.core.connector.InvoiceDocumentProvider
import pt.escolapais.core.connector.MealAccountProvider
import pt.escolapais.core.model.SchoolAccessEvent
import pt.escolapais.core.model.CardAccount
import pt.escolapais.core.model.CardStatementEntry
import pt.escolapais.core.model.CardStatementLine
import pt.escolapais.core.model.CardTopupReference
import pt.escolapais.core.model.InvoiceDocument
import pt.escolapais.core.model.MealAccount
import pt.escolapais.core.connector.Capability
import pt.escolapais.core.connector.MealBookingProvider
import pt.escolapais.core.connector.Credentials
import pt.escolapais.core.connector.EvaluationsProvider
import pt.escolapais.core.connector.PeriodAssessmentsProvider
import pt.escolapais.core.model.PeriodAssessment
import pt.escolapais.core.connector.FinanceProvider
import pt.escolapais.core.connector.LoginInfo
import pt.escolapais.core.connector.MealsProvider
import pt.escolapais.core.connector.MenusProvider
import pt.escolapais.core.connector.MessagesProvider
import pt.escolapais.core.connector.SchoolConnector
import pt.escolapais.core.connector.SchoolInfoProvider
import pt.escolapais.core.connector.capabilities
import pt.escolapais.core.matching.PendingLink
import pt.escolapais.core.matching.StudentMatcher
import pt.escolapais.core.model.AbsenceRecord
import pt.escolapais.core.model.AbsenceSummary
import pt.escolapais.core.model.AgendaEvent
import pt.escolapais.core.model.Balance
import pt.escolapais.core.model.BehaviorRecord
import pt.escolapais.core.model.Evaluation
import pt.escolapais.core.model.ImportantDate
import pt.escolapais.core.model.Invoice
import pt.escolapais.core.model.Meal
import pt.escolapais.core.model.MenuDocument
import pt.escolapais.core.model.Message
import pt.escolapais.core.model.PlatformStudent
import pt.escolapais.core.model.Source
import pt.escolapais.core.model.Student
import pt.escolapais.core.model.pairKey
import pt.escolapais.core.result.ConnectorError
import pt.escolapais.core.result.ConnectorResult
import pt.escolapais.core.result.map
import pt.escolapais.core.result.Feature
import java.time.LocalDate
import java.time.YearMonth
import java.util.UUID

/**
 * Implementação de referência de [SchoolRepository]: sem cache de dados (a app pode decorar com cache/DataStore).
 * Os educandos confirmados são persistidos em [store]; os pendentes vivem em memória e reaparecem no próximo
 * [refreshStudents].
 */
class DefaultSchoolRepository(
    private val store: StudentStore,
    private val newId: () -> String = { UUID.randomUUID().toString() },
    /** Chamado quando um educando é fundido noutro: (id removido, id que ficou). Para migrar cores, seleção, avisos. */
    private val onMerged: (removedId: String, keptId: String) -> Unit = { _, _ -> },
) : SchoolRepository {

    private val mutex = Mutex()
    private val connectors = java.util.concurrent.ConcurrentHashMap<String, SchoolConnector>()
    private val _students = MutableStateFlow<List<Student>>(emptyList())
    private val _pending = MutableStateFlow<List<PendingLink>>(emptyList())
    private var loaded = false

    override val students: StateFlow<List<Student>> = _students.asStateFlow()
    override val pendingLinks: StateFlow<List<PendingLink>> = _pending.asStateFlow()

    private val _connectorsVersion = MutableStateFlow(0)
    override val connectorsVersion: StateFlow<Int> = _connectorsVersion.asStateFlow()

    private suspend fun ensureLoaded() {
        if (!loaded) {
            _students.value = store.load()
            loaded = true
        }
    }

    /** Carrega os educandos guardados (opcional: as outras funções também o fazem). */
    suspend fun load() = mutex.withLock { ensureLoaded() }

    override suspend fun addAccount(connector: SchoolConnector, credentials: Credentials): ConnectorResult<LoginInfo> {
        val login = connector.login(credentials)
        val info = login.getOrNull() ?: return login
        mutex.withLock {
            ensureLoaded()
            connectors[info.accountKey]?.takeIf { it !== connector }?.logout()
            connectors[info.accountKey] = connector
        }
        refreshAccount(info.accountKey, connector)
        _connectorsVersion.value++ // conector registado e educandos atualizados: os ecrãs voltam a carregar
        return login
    }

    override suspend fun removeAccount(accountKey: String) {
        // Também remove contas que não estão ligadas (ex.: o re-login ao arranque falhou), para limpar educandos e pendentes.
        mutex.withLock { connectors.remove(accountKey) }?.logout()
        mutex.withLock {
            ensureLoaded()
            val updated = _students.value
                .map { st -> st.copy(links = st.links.filterNot { it.accountKey == accountKey }) }
                .filter { it.links.isNotEmpty() }
            commit(updated)
            _pending.value = _pending.value.filterNot { it.candidate.accountKey == accountKey }
        }
        _connectorsVersion.value++
    }

    override fun accounts(): Map<String, Source> = connectors.mapValues { it.value.source }

    override suspend fun refreshStudents(): Map<String, ConnectorError> {
        val snapshot = mutex.withLock { ensureLoaded(); connectors.toMap() }
        val failures = LinkedHashMap<String, ConnectorError>()
        for ((key, connector) in snapshot) {
            refreshAccount(key, connector)?.let { failures[key] = it }
        }
        return failures
    }

    private suspend fun refreshAccount(accountKey: String, connector: SchoolConnector): ConnectorError? {
        val fetched = when (val r = connector.students()) {
            is ConnectorResult.Failure -> return r.error
            is ConnectorResult.Success -> r.value
        }
        mutex.withLock {
            val others = _pending.value.filterNot { it.candidate.accountKey == accountKey }
            // Os pendentes das outras contas entram na reconciliação para poderem juntar-se a estes.
            val result = StudentMatcher.reconcile(_students.value, fetched + others.map { it.candidate }, newId)
            commit(result.students)
            _pending.value = result.pending
            result.merged.forEach { (removed, kept) -> onMerged(removed, kept) }
        }
        return null
    }

    override suspend fun confirmLink(candidateKey: String, studentId: String) = mutex.withLock {
        val pending = _pending.value.firstOrNull { it.candidate.key == candidateKey } ?: return@withLock
        val updated = _students.value.map { if (it.id == studentId) StudentMatcher.link(it, pending.candidate) else it }
        if (updated == _students.value) return@withLock
        commit(updated)
        resuggest(exclude = candidateKey)
    }

    override suspend fun createStudent(candidateKey: String): Student? = mutex.withLock {
        val pending = _pending.value.firstOrNull { it.candidate.key == candidateKey } ?: return@withLock null
        val student = StudentMatcher.createStudent(pending.candidate, newId())
        commit(_students.value + student)
        resuggest(exclude = candidateKey)
        student
    }

    override suspend fun unlink(studentId: String, linkKey: String) = mutex.withLock {
        val student = _students.value.firstOrNull { it.id == studentId } ?: return@withLock
        val link = student.links.firstOrNull { it.key == linkKey } ?: return@withLock
        val remaining = student.withoutLink(linkKey)
        val updated = if (remaining.links.isEmpty()) _students.value.filterNot { it.id == studentId }
        else _students.value.map { if (it.id == studentId) remaining else it }
        commit(updated)
        _pending.value = _pending.value + PendingLink(link, StudentMatcher.suggest(updated, link))
    }

    override suspend fun merge(studentId: String, otherId: String) = mutex.withLock {
        val keep = _students.value.firstOrNull { it.id == studentId } ?: return@withLock
        val other = _students.value.firstOrNull { it.id == otherId } ?: return@withLock
        if (keep.id == other.id) return@withLock
        // Decisão manual: levanta separações anteriores entre os dois.
        val flags = keep.apart + other.apart
        val cleared = flags.filterNot { f -> keep.links.any { x -> other.links.any { y -> pairKey(x.key, y.key) == f } } }.toSet()
        val joined = StudentMatcher.join(keep, other).copy(apart = cleared)
        commit(_students.value.filter { it.id != otherId }.map { if (it.id == studentId) joined else it })
        onMerged(otherId, studentId)
        resuggest(exclude = "")
    }

    override suspend fun split(studentId: String) = mutex.withLock {
        val st = _students.value.firstOrNull { it.id == studentId } ?: return@withLock
        val parts = StudentMatcher.split(st, newId)
        if (parts.size < 2) return@withLock
        commit(_students.value.flatMap { if (it.id == studentId) parts else listOf(it) })
    }

    override suspend fun rename(studentId: String, displayName: String) = mutex.withLock {
        val name = displayName.trim()
        if (name.isEmpty()) return@withLock
        commit(_students.value.map { if (it.id == studentId) it.copy(displayName = name) else it })
    }

    override fun capabilities(studentId: String): Set<Capability> {
        val student = _students.value.firstOrNull { it.id == studentId } ?: return emptySet()
        return student.links.flatMapTo(linkedSetOf()) { connectors[it.accountKey]?.capabilities.orEmpty() }
    }

    private suspend fun commit(updated: List<Student>) {
        _students.value = updated
        store.save(updated)
    }

    private fun resuggest(exclude: String) {
        _pending.value = _pending.value
            .filterNot { it.candidate.key == exclude }
            .map { PendingLink(it.candidate, StudentMatcher.suggest(_students.value, it.candidate)) }
    }

    // --- Dados ---

    /**
     * Pede [fetch] a cada ligação de [studentId] cujo conector seja [P], em paralelo, e junta os resultados.
     * Ligações cujo conector não tem a capacidade contam como `NotAvailableAtSchool(feature)`.
     */
    private suspend inline fun <reified P : SchoolConnector, T> gather(
        studentId: String,
        feature: Feature,
        crossinline fetch: suspend (P, PlatformStudent) -> ConnectorResult<List<T>>,
    ): Aggregate<T> {
        val student = _students.value.firstOrNull { it.id == studentId } ?: return Aggregate.empty()
        val targets = student.links.mapNotNull { link -> connectors[link.accountKey]?.let { link to it } }
        val results = coroutineScope {
            targets.map { (link, connector) ->
                async {
                    link.source to if (connector is P) fetch(connector, link)
                    else ConnectorResult.failure(ConnectorError.NotAvailableAtSchool(feature))
                }
            }.awaitAll()
        }
        val items = results.flatMap { (_, r) -> r.getOrNull().orEmpty() }
        val failures = LinkedHashMap<Source, ConnectorError>()
        for ((source, r) in results) {
            val err = r.errorOrNull() ?: continue
            // Se houver várias contas da mesma fonte, prevalece o erro mais "grave" (não NotAvailable).
            val prev = failures[source]
            if (prev == null || prev is ConnectorError.NotAvailableAtSchool) failures[source] = err
        }
        // Uma fonte que respondeu com sucesso numa conta não conta como "indisponível".
        results.filter { it.second.isSuccess }.forEach { (source, _) ->
            if (failures[source] is ConnectorError.NotAvailableAtSchool) failures.remove(source)
        }
        return Aggregate(items, failures)
    }

    private fun <T> ConnectorResult<T>.asList(): ConnectorResult<List<T>> = when (this) {
        is ConnectorResult.Success -> ConnectorResult.Success(listOf(value))
        is ConnectorResult.Failure -> this
    }

    override suspend fun meals(studentId: String, month: YearMonth) =
        gather<MealsProvider, Meal>(studentId, Feature.MEALS) { c, s -> c.meals(s, month) }
            .sortedBy { it.date }

    override suspend fun menus(studentId: String) =
        gather<MenusProvider, MenuDocument>(studentId, Feature.MENUS) { c, s -> c.menus(s) }
            .sortedByDescending { it.period.start }

    override suspend fun agendaWeek(studentId: String, date: LocalDate?) =
        gather<AgendaProvider, AgendaEvent>(studentId, Feature.AGENDA) { c, s ->
            if (date == null) c.currentWeek(s) else c.week(s, date)
        }.sortedBy { it.start }

    override suspend fun agendaYear(studentId: String): Aggregate<AgendaEvent> {
        val year = gather<AgendaProvider, AgendaEvent>(studentId, Feature.AGENDA) { c, s -> c.schoolYear(s) }
        // Plataformas sem agenda anual (ou com resposta vazia/falhada): cai para a semana corrente.
        if (year.items.isNotEmpty()) return year.copy(items = year.items.sortedBy { it.start })
        val week = agendaWeek(studentId, null)
        return if (week.items.isNotEmpty()) week else year
    }

    override suspend fun absenceSummary(studentId: String) =
        gather<AbsencesProvider, AbsenceSummary>(studentId, Feature.ABSENCES) { c, s -> c.absenceSummary(s) }

    override suspend fun absenceHistory(studentId: String) =
        gather<AbsencesProvider, AbsenceRecord>(studentId, Feature.ABSENCES) { c, s -> c.absenceHistory(s) }
            .sortedByDescending { it.date }

    override suspend fun evaluations(studentId: String) =
        gather<EvaluationsProvider, Evaluation>(studentId, Feature.EVALUATIONS) { c, s -> c.evaluations(s) }

    override suspend fun periodAssessments(studentId: String) =
        gather<PeriodAssessmentsProvider, PeriodAssessment>(studentId, Feature.PERIOD_ASSESSMENTS) { c, s -> c.periodAssessments(s) }
            .sortedByDescending { it.sortKey }

    override suspend fun behavior(studentId: String) =
        gather<EvaluationsProvider, BehaviorRecord>(studentId, Feature.BEHAVIOR) { c, s -> c.behavior(s) }

    override suspend fun importantDates(studentId: String) =
        gather<SchoolInfoProvider, ImportantDate>(studentId, Feature.IMPORTANT_DATES) { c, s -> c.importantDates(s) }
            .sortedBy { it.date }

    override suspend fun messages(studentId: String, since: LocalDate?): Aggregate<Message> {
        val (msgs, notices) = coroutineScope {
            val m = async { gather<MessagesProvider, Message>(studentId, Feature.MESSAGES) { c, s -> c.messages(s, since) } }
            val n = async { gather<SchoolInfoProvider, Message>(studentId, Feature.NOTICES) { c, s -> c.notices(s) } }
            m.await() to n.await()
        }
        val failures = LinkedHashMap(notices.failures)
        for ((source, err) in msgs.failures) {
            val prev = failures[source]
            if (prev == null || prev is ConnectorError.NotAvailableAtSchool) failures[source] = err
        }
        // Uma fonte que deu mensagens OU avisos não conta como indisponível.
        val ok = (msgs.items + notices.items).mapTo(hashSetOf()) { it.source }
        failures.entries.removeIf { it.key in ok && it.value is ConnectorError.NotAvailableAtSchool }
        val items = (msgs.items + notices.items).distinctBy { Triple(it.source, it.kind, it.externalId) }
        return Aggregate(items.sortedByDescending { it.sentAt }, failures)
    }

    override suspend fun balance(studentId: String) =
        gather<FinanceProvider, Balance>(studentId, Feature.BALANCE) { c, s -> c.balance(s).asList() }

    override suspend fun schoolAccess(studentId: String) =
        gather<SchoolAccessProvider, SchoolAccessEvent>(studentId, Feature.SCHOOL_ACCESS) { c, s -> c.schoolAccess(s) }
            .sortedByDescending { it.at }

    override suspend fun cardAccounts(studentId: String) =
        gather<CardBalanceProvider, CardAccount>(studentId, Feature.CARD_BALANCE) { c, s -> c.cardAccounts(s) }

    override suspend fun mealAccount(studentId: String) =
        gather<MealAccountProvider, MealAccount>(studentId, Feature.MEAL_ACCOUNT) { c, s -> c.mealAccount(s).map { listOf(it) } }

    override suspend fun cardStatement(studentId: String, page: Int) =
        gather<CardStatementProvider, CardStatementEntry>(studentId, Feature.CARD_STATEMENT) { c, s -> c.cardStatement(s, page) }
            .sortedByDescending { it.at }

    override suspend fun cardStatementDetails(studentId: String, documentId: Int) =
        gather<CardStatementProvider, CardStatementLine>(studentId, Feature.CARD_STATEMENT) { c, s -> c.cardStatementDetails(s, documentId) }

    override suspend fun cardStatementDocument(studentId: String, documentId: Int): ConnectorResult<InvoiceDocument> {
        val r = gather<CardStatementProvider, InvoiceDocument>(studentId, Feature.CARD_STATEMENT) { c, s ->
            c.cardStatementDocument(s, documentId).map { listOf(it) }
        }
        return r.items.firstOrNull()?.let { ConnectorResult.success(it) }
            ?: ConnectorResult.failure(r.failures.values.firstOrNull() ?: ConnectorError.NotAvailableAtSchool(Feature.CARD_STATEMENT))
    }

    override suspend fun invoiceDocument(studentId: String, receiptId: String): ConnectorResult<InvoiceDocument> {
        val r = gather<InvoiceDocumentProvider, InvoiceDocument>(studentId, Feature.DOCUMENTS) { c, s ->
            c.invoiceDocument(s, receiptId).map { listOf(it) }
        }
        return r.items.firstOrNull()?.let { ConnectorResult.success(it) }
            ?: ConnectorResult.failure(r.failures.values.firstOrNull() ?: ConnectorError.NotAvailableAtSchool(Feature.DOCUMENTS))
    }

    override suspend fun topupReferences(studentId: String) =
        gather<CardTopupProvider, CardTopupReference>(studentId, Feature.CARD_TOPUP) { c, s -> c.topupReferences(s) }

    override suspend fun invoices(studentId: String) =
        gather<FinanceProvider, Invoice>(studentId, Feature.INVOICES) { c, s -> c.invoices(s) }
            .sortedByDescending { it.issueDate }

    override suspend fun setMeal(
        studentId: String, date: LocalDate, booked: Boolean, plateId: String?, acceptFine: Boolean,
    ): ConnectorResult<Meal> {
        val student = _students.value.firstOrNull { it.id == studentId }
            ?: return ConnectorResult.failure(ConnectorError.Unexpected("Educando desconhecido"))
        val targets = student.links.mapNotNull { link -> (connectors[link.accountKey] as? MealBookingProvider)?.let { link to it } }
        return when (targets.size) {
            0 -> ConnectorResult.failure(ConnectorError.NotAvailableAtSchool(Feature.MEALS))
            1 -> targets.single().let { (link, c) -> c.setMeal(link, date, booked, plateId, acceptFine) }
            // Nunca adivinhar em que conta escrever.
            else -> ConnectorResult.failure(
                ConnectorError.Rejected("Este educando está ligado a mais de uma conta SIGA. Altere a refeição no portal da câmara."),
            )
        }
    }

    private inline fun <T, R : Comparable<R>> Aggregate<T>.sortedBy(crossinline key: (T) -> R?) =
        copy(items = items.sortedWith(compareBy(nullsLast()) { key(it) }))

    private inline fun <T, R : Comparable<R>> Aggregate<T>.sortedByDescending(crossinline key: (T) -> R?) =
        copy(items = items.sortedWith(compareByDescending(nullsFirst()) { key(it) }))
}
