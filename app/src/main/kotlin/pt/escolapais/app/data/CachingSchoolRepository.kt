package pt.escolapais.app.data

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import pt.escolapais.app.session.AccountHealth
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
import pt.escolapais.core.model.InvoiceDocument
import pt.escolapais.core.model.MealAccount
import pt.escolapais.core.model.SchoolAccessEvent
import pt.escolapais.core.model.BehaviorRecord
import pt.escolapais.core.model.Evaluation
import pt.escolapais.core.model.PeriodAssessment
import pt.escolapais.core.model.ImportantDate
import pt.escolapais.core.model.Invoice
import pt.escolapais.core.model.Meal
import pt.escolapais.core.model.MenuDocument
import pt.escolapais.core.model.Message
import pt.escolapais.core.model.SCHOOL_ZONE
import pt.escolapais.core.model.Source
import pt.escolapais.core.model.Student
import pt.escolapais.core.repository.Aggregate
import pt.escolapais.core.repository.SchoolRepository
import pt.escolapais.core.result.ConnectorError
import pt.escolapais.core.result.ConnectorResult
import pt.escolapais.core.result.Feature
import java.time.Clock
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit

/** Repositórios que sabem invalidar a cache (puxar para atualizar). */
interface Invalidatable {
    /** O próximo pedido de cada secção vai à rede, ignorando o prazo da cache. */
    fun invalidate()
}

/** Chamado pelos ViewModels no "puxar para atualizar". Sem efeito em repositórios sem cache (demo, testes). */
fun SchoolRepository.invalidateCache() {
    (this as? Invalidatable)?.invalidate()
}

/**
 * Decorator com cache local e modo offline sobre o repositório real.
 *
 * - Dados recentes (menos de [ttlMillis]) vêm da cache sem tocar na rede; [invalidate] força ir à rede.
 * - Se uma plataforma falhar (sem rede, sessão, captcha...), os dados dela vêm da cache e a falha continua
 *   visível em `failures` (a UI mostra "sem ligação / atualizado há X").
 * - Contas guardadas que não iniciaram sessão ([AccountHealth.problems]) aparecem como falha dessa plataforma.
 * - Só se guardam na cache listas sem falhas visíveis completas (`complete`); parciais são sempre revalidadas.
 *
 * Limitação: se houver duas contas da mesma plataforma e só uma falhar, os itens em cache dessa plataforma
 * podem duplicar os da conta que respondeu, se entretanto mudaram.
 */
class CachingSchoolRepository(
    private val delegate: SchoolRepository,
    private val cache: DataCache,
    private val health: AccountHealth,
    private val clock: Clock,
    private val ttlMillis: Long = 20 * 60_000L,
    private val cacheOnly: Boolean = false,
) : SchoolRepository, Invalidatable {
    private val json = Json { ignoreUnknownKeys = true }
    @Volatile private var invalidatedAt = 0L
    // Arranque do processo: entradas gravadas numa sessão anterior (em disco) contam como obsoletas,
    // por isso a primeira abertura de cada secção vai à rede (pull-to-refresh automático ao abrir).
    // A navegação dentro da mesma sessão continua a usar a cache.
    private val startedAt = clock.millis()

    /** Vista que só lê a cache (sem rede), para lembretes e widget. */
    fun cacheOnlyView(): SchoolRepository = CachingSchoolRepository(delegate, cache, health, clock, ttlMillis, cacheOnly = true)

    override fun invalidate() { invalidatedAt = clock.millis() }

    override val students: StateFlow<List<Student>> get() = delegate.students
    override val pendingLinks: StateFlow<List<PendingLink>> get() = delegate.pendingLinks
    override val connectorsVersion: StateFlow<Int> get() = delegate.connectorsVersion

    override suspend fun addAccount(connector: SchoolConnector, credentials: Credentials): ConnectorResult<LoginInfo> {
        val r = delegate.addAccount(connector, credentials)
        if (r is ConnectorResult.Success) {
            health.onAccountAdded(r.value.accountKey)
            invalidate()
        }
        return r
    }

    override suspend fun removeAccount(accountKey: String) {
        delegate.removeAccount(accountKey)
        health.onAccountRemoved(accountKey)
        withContext(Dispatchers.IO) { cache.clear() }
    }

    override fun accounts(): Map<String, Source> = delegate.accounts() + health.problems.mapValues { it.value.source }

    override suspend fun refreshStudents(): Map<String, ConnectorError> {
        health.beforeFetch()
        return health.problems.mapValues { it.value.error } + delegate.refreshStudents()
    }

    override suspend fun confirmLink(candidateKey: String, studentId: String) = delegate.confirmLink(candidateKey, studentId)
    override suspend fun createStudent(candidateKey: String): Student? = delegate.createStudent(candidateKey)
    override suspend fun unlink(studentId: String, linkKey: String) = delegate.unlink(studentId, linkKey)
    override suspend fun merge(studentId: String, otherId: String) { delegate.merge(studentId, otherId); invalidate() }
    override suspend fun split(studentId: String) { delegate.split(studentId); invalidate() }
    override suspend fun rename(studentId: String, displayName: String) = delegate.rename(studentId, displayName)

    // --- Capacidades (guardadas, para o modo offline) ---

    /** Capacidades em memória: a leitura/escrita em ficheiro só acontece uma vez por educando e fora da thread principal. */
    private val capsMemory = java.util.concurrent.ConcurrentHashMap<String, Set<Capability>>()
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun capabilities(studentId: String): Set<Capability> {
        val live = delegate.capabilities(studentId)
        val student = delegate.students.value.firstOrNull { it.id == studentId }
        val hasProblem = student?.links?.any { it.accountKey in health.problems } == true
        if (!hasProblem && live.isNotEmpty()) {
            if (!cacheOnly && capsMemory.put(studentId, live) != live) {
                ioScope.launch { cache.put("caps|$studentId", CacheEntry(clock.millis(), true, live.joinToString(",") { it.name })) }
            }
            return live
        }
        val saved = capsMemory[studentId] ?: loadSavedCapabilities(studentId)
        return live + saved
    }

    private fun loadSavedCapabilities(studentId: String): Set<Capability> {
        val names = cache.get("caps|$studentId")?.json?.split(',').orEmpty()
        return names.mapNotNull { n -> Capability.entries.firstOrNull { it.name == n } }.toSet()
            .also { if (it.isNotEmpty()) capsMemory[studentId] = it }
    }

    // --- Dados ---

    override suspend fun meals(studentId: String, month: YearMonth) =
        cached("meals", studentId, month.toString(), Meal.serializer(), { it.source }, { l -> l.sortedBy { it.date } }) {
            delegate.meals(studentId, month)
        }

    override suspend fun menus(studentId: String) =
        cached("menus", studentId, "", MenuDocument.serializer(), { it.source }, { l -> l.sortedByDescending { it.period.start } }) {
            delegate.menus(studentId)
        }

    override suspend fun agendaWeek(studentId: String, date: LocalDate?) =
        cached("agenda", studentId, date?.toString() ?: "current", AgendaEvent.serializer(), { it.source }, { l -> l.sortedBy { it.start } }) {
            delegate.agendaWeek(studentId, date)
        }

    /** Agenda anual: é grande, por isso a cache dura várias horas (o recarregar manual invalida-a na mesma). */
    override suspend fun agendaYear(studentId: String) =
        cached("agendaYear", studentId, "", AgendaEvent.serializer(), { it.source }, { l -> l.sortedBy { it.start } }, ttl = YEAR_TTL_MILLIS) {
            delegate.agendaYear(studentId)
        }

    override suspend fun absenceSummary(studentId: String) =
        cached("absSummary", studentId, "", AbsenceSummary.serializer(), { it.source }) { delegate.absenceSummary(studentId) }

    override suspend fun absenceHistory(studentId: String) =
        cached("absHistory", studentId, "", AbsenceRecord.serializer(), { it.source }, { l -> l.sortedByDescending { it.date } }) {
            delegate.absenceHistory(studentId)
        }

    override suspend fun evaluations(studentId: String) =
        cached("evals", studentId, "", Evaluation.serializer(), { it.source }) { delegate.evaluations(studentId) }

    override suspend fun periodAssessments(studentId: String) =
        cached("periodAssess", studentId, "", PeriodAssessment.serializer(), { it.source }, { l -> l.sortedByDescending { it.sortKey } }) {
            delegate.periodAssessments(studentId)
        }

    override suspend fun behavior(studentId: String) =
        cached("behavior", studentId, "", BehaviorRecord.serializer(), { it.source }) { delegate.behavior(studentId) }

    override suspend fun importantDates(studentId: String) =
        cached("dates", studentId, "", ImportantDate.serializer(), { it.source }, { l -> l.sortedBy { it.date } }) {
            delegate.importantDates(studentId)
        }

    override suspend fun messages(studentId: String, since: LocalDate?): Aggregate<Message> {
        // A janela (`since`) entra na chave em blocos de 10 dias, para a cache não ser invalidada todos os dias.
        val window = since?.let { (ChronoUnit.DAYS.between(it, LocalDate.now(clock.withZone(SCHOOL_ZONE))) / 10 * 10).toString() } ?: "all"
        return cached("messages", studentId, window, Message.serializer(), { it.source }, { l -> l.sortedByDescending { it.sentAt } }) {
            delegate.messages(studentId, since)
        }
    }

    override suspend fun balance(studentId: String) =
        cached("balance", studentId, "", Balance.serializer(), { it.source }) { delegate.balance(studentId) }

    override suspend fun schoolAccess(studentId: String) =
        cached("access", studentId, "", SchoolAccessEvent.serializer(), { it.source }, { l -> l.sortedByDescending { it.at } }, ttl = ACCESS_TTL_MILLIS) {
            delegate.schoolAccess(studentId)
        }

    override suspend fun cardAccounts(studentId: String) =
        cached("cardAcc", studentId, "", CardAccount.serializer(), { it.source }, ttl = ACCESS_TTL_MILLIS) { delegate.cardAccounts(studentId) }

    override suspend fun mealAccount(studentId: String) =
        cached("mealAcc", studentId, "", MealAccount.serializer(), { it.source }) { delegate.mealAccount(studentId) }

    override suspend fun cardStatement(studentId: String, page: Int) =
        cached("cardStmt", studentId, page.toString(), CardStatementEntry.serializer(), { it.source }, { l -> l.sortedByDescending { it.at } }) {
            delegate.cardStatement(studentId, page)
        }

    override suspend fun cardStatementDetails(studentId: String, documentId: Int) =
        cached("cardStmtLines", studentId, documentId.toString(), CardStatementLine.serializer(), { it.source }) {
            delegate.cardStatementDetails(studentId, documentId)
        }

    override suspend fun cardStatementDocument(studentId: String, documentId: Int): ConnectorResult<InvoiceDocument> =
        delegate.cardStatementDocument(studentId, documentId)

    /** Ficheiros não se guardam em cache: vai sempre à rede. */
    override suspend fun invoiceDocument(studentId: String, receiptId: String): ConnectorResult<InvoiceDocument> =
        delegate.invoiceDocument(studentId, receiptId)

    override suspend fun topupReferences(studentId: String) =
        cached("topup", studentId, "", CardTopupReference.serializer(), { it.source }, ttl = ACCESS_TTL_MILLIS) {
            delegate.topupReferences(studentId)
        }

    override suspend fun invoices(studentId: String) =
        cached("invoices", studentId, "", Invoice.serializer(), { it.source }, { l -> l.sortedByDescending { it.issueDate } }) {
            delegate.invoices(studentId)
        }

    // --- Escrita ---

    /**
     * Marca/desmarca (só pela UI, por ação confirmada). A vista só-cache ([cacheOnlyView], usada por lembretes e widget em
     * segundo plano) nunca escreve. Depois da escrita a cache é invalidada e o dia relido pelo conector substitui o antigo,
     * para o widget e os lembretes ficarem coerentes mesmo sem rede.
     */
    override suspend fun setMeal(
        studentId: String, date: LocalDate, booked: Boolean, plateId: String?, acceptFine: Boolean,
    ): ConnectorResult<Meal> {
        if (cacheOnly) return ConnectorResult.failure(ConnectorError.Unexpected("Escrita não permitida em segundo plano"))
        val r = delegate.setMeal(studentId, date, booked, plateId, acceptFine)
        invalidate() // qualquer que seja o resultado, o estado no servidor pode ter mudado
        if (r is ConnectorResult.Success) patchCachedMeal(studentId, r.value)
        return r
    }

    private suspend fun patchCachedMeal(studentId: String, meal: Meal) = withContext(Dispatchers.IO) {
        val key = "meals|$studentId|${YearMonth.from(meal.date)}"
        val entry = cache.get(key) ?: return@withContext
        val serializer = ListSerializer(Meal.serializer())
        val items = runCatching { json.decodeFromString(serializer, entry.json) }.getOrNull() ?: return@withContext
        val patched = items.filterNot { it.date == meal.date && it.source == meal.source } + meal
        cache.put(key, entry.copy(json = json.encodeToString(serializer, patched.sortedBy { it.date })))
    }

    // --- Mecânica ---

    private suspend fun <T> cached(
        kind: String,
        studentId: String,
        param: String,
        serializer: KSerializer<T>,
        sourceOf: (T) -> Source,
        order: (List<T>) -> List<T> = { it },
        ttl: Long = ttlMillis,
        fetch: suspend () -> Aggregate<T>,
    ): Aggregate<T> {
        val key = "$kind|$studentId|$param"
        val listSerializer = ListSerializer(serializer)
        val entry = withContext(Dispatchers.IO) { cache.get(key) }
        val items = entry?.let { runCatching { json.decodeFromString(listSerializer, it.json) }.getOrNull() }
        if (cacheOnly) return Aggregate(items.orEmpty(), entry?.let(::decodeNotAvailable).orEmpty())

        health.beforeFetch()
        val problems = problemFailures(studentId)
        val now = clock.millis()
        if (entry != null && items != null && entry.complete && problems.isEmpty() &&
            now - entry.fetchedAtMillis < ttl && entry.fetchedAtMillis > invalidatedAt && entry.fetchedAtMillis >= startedAt
        ) {
            return Aggregate(items, decodeNotAvailable(entry))
        }

        val fresh = fetch()
        val failures = problems + fresh.failures // falhas reais do conector prevalecem sobre o problema da conta
        val failedSources = failures.filterValues { it !is ConnectorError.NotAvailableAtSchool }.keys
        val merged = if (failedSources.isEmpty() || items == null) fresh.items
        else order((fresh.items + items.filter { sourceOf(it) in failedSources }).distinct())

        if (failedSources.isEmpty()) {
            // Também guarda quando só há NotAvailableAtSchool (funcionalidade desativada pela escola): respeita o prazo da cache.
            val notAvailable = encodeNotAvailable(failures)
            withContext(Dispatchers.IO) { cache.put(key, CacheEntry(now, true, json.encodeToString(listSerializer, merged), notAvailable)) }
        } else if (failedSources.isNotEmpty() && merged.isNotEmpty()) {
            withContext(Dispatchers.IO) { cache.put(key, CacheEntry(now, false, json.encodeToString(listSerializer, merged))) }
        }
        return Aggregate(merged, failures)
    }

    private fun encodeNotAvailable(failures: Map<Source, ConnectorError>): String =
        failures.mapNotNull { (src, e) -> (e as? ConnectorError.NotAvailableAtSchool)?.let { "${src.name}:${it.feature.name}" } }.joinToString(",")

    private fun decodeNotAvailable(entry: CacheEntry): Map<Source, ConnectorError> =
        entry.notAvailable.split(',').filter { it.isNotBlank() }.mapNotNull { part ->
            val (s, f) = part.split(':').takeIf { it.size == 2 } ?: return@mapNotNull null
            val source = Source.entries.firstOrNull { it.name == s } ?: return@mapNotNull null
            val feature = Feature.entries.firstOrNull { it.name == f } ?: return@mapNotNull null
            source to ConnectorError.NotAvailableAtSchool(feature)
        }.toMap()

    /** Falhas por plataforma das contas guardadas deste educando que não têm sessão. */
    private fun problemFailures(studentId: String): Map<Source, ConnectorError> {
        val problems = health.problems
        if (problems.isEmpty()) return emptyMap()
        val student = delegate.students.value.firstOrNull { it.id == studentId } ?: return emptyMap()
        val out = LinkedHashMap<Source, ConnectorError>()
        for (link in student.links) {
            val p = problems[link.accountKey] ?: continue
            out.putIfAbsent(p.source, p.error)
        }
        return out
    }

    private companion object {
        /** Prazo da cache da agenda anual (grande): poucas atualizações por dia. */
        /** Acessos e saldo do cartão: prazo curto (as entradas/saídas mudam várias vezes ao dia). */
        const val ACCESS_TTL_MILLIS = 5 * 60_000L
        const val YEAR_TTL_MILLIS = 6 * 3_600_000L
    }
}
