package pt.escolapais.app.demo

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import pt.escolapais.core.connector.Capability
import pt.escolapais.core.connector.Credentials
import pt.escolapais.core.connector.LoginInfo
import pt.escolapais.core.connector.SchoolConnector
import pt.escolapais.core.matching.PendingLink
import pt.escolapais.core.model.AbsenceRecord
import pt.escolapais.core.model.AbsenceSummary
import pt.escolapais.core.model.AgendaEvent
import pt.escolapais.core.model.AgendaEventKind
import pt.escolapais.core.model.Balance
import pt.escolapais.core.model.BehaviorRecord
import pt.escolapais.core.model.DateRange
import pt.escolapais.core.model.Evaluation
import pt.escolapais.core.model.Grade
import pt.escolapais.core.model.ImportantDate
import pt.escolapais.core.model.Invoice
import pt.escolapais.core.model.InvoiceStatus
import pt.escolapais.core.model.LessonAbsence
import pt.escolapais.core.model.Meal
import pt.escolapais.core.model.MealStatus
import pt.escolapais.core.model.MenuDocument
import pt.escolapais.core.model.Message
import pt.escolapais.core.model.MessageKind
import pt.escolapais.core.model.Money
import pt.escolapais.core.model.PaymentReference
import pt.escolapais.core.model.PlatformStudent
import pt.escolapais.core.model.SCHOOL_ZONE
import pt.escolapais.core.model.Source
import pt.escolapais.core.model.Student
import pt.escolapais.core.repository.Aggregate
import pt.escolapais.core.repository.SchoolRepository
import pt.escolapais.core.result.ConnectorError
import pt.escolapais.core.result.ConnectorResult
import pt.escolapais.core.result.Feature
import java.time.Clock
import java.time.DayOfWeek
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.YearMonth
import java.time.temporal.TemporalAdjusters

/**
 * Repositório com dados FICTÍCIOS ("Ana Exemplo", "Bruno Exemplo") para previews, testes e modo demonstração.
 * Nenhum pedido de rede. As datas são relativas a [clock].
 *
 * Para simular estados, preencher [errors] (erro por funcionalidade) ou [unavailable] (desativada pela escola).
 */
class FakeSchoolRepository(
    private val clock: Clock = Clock.system(SCHOOL_ZONE),
    initialStudents: List<Student> = demoStudents(),
    initialPending: List<PendingLink> = emptyList(),
    initialAccounts: Map<String, Source> = mapOf(SIGA_KEY to Source.SIGA, INOVAR_KEY to Source.INOVAR),
) : SchoolRepository {

    /** Erro devolvido pelas plataformas que oferecem a funcionalidade. */
    val errors: MutableMap<Feature, ConnectorError> = mutableMapOf()

    /** Funcionalidades desativadas pela escola (`NotAvailableAtSchool`). */
    val unavailable: MutableSet<Feature> = mutableSetOf()

    /** Candidatos que passam a pendentes quando se acrescenta uma conta da fonte indicada. */
    val pendingOnAdd: MutableMap<Source, List<PlatformStudent>> = mutableMapOf()

    /** Erro devolvido por [setMeal] (para simular recusa da câmara). */
    var setMealError: ConnectorError? = null

    /** Pedidos de [setMeal] recebidos (data, marcar, prato, multa aceite). */
    val setMealCalls = mutableListOf<SetMealCall>()

    data class SetMealCall(val date: LocalDate, val booked: Boolean, val plateId: String?, val acceptFine: Boolean)

    /** Marcações alteradas na demonstração (só em memória). */
    private val mealOverrides = java.util.concurrent.ConcurrentHashMap<LocalDate, Boolean>()

    /** Resultado de [addAccount] (para simular palavra-passe errada, captcha, etc.). */
    var addAccountError: ConnectorError? = null

    private val _students = MutableStateFlow(initialStudents)
    private val _pending = MutableStateFlow(initialPending)
    private val accountMap = initialAccounts.toMutableMap()

    override val students: StateFlow<List<Student>> = _students.asStateFlow()
    override val pendingLinks: StateFlow<List<PendingLink>> = _pending.asStateFlow()

    private val today: LocalDate get() = LocalDate.now(clock)

    // ---- Contas e associação ----

    override suspend fun addAccount(connector: SchoolConnector, credentials: Credentials): ConnectorResult<LoginInfo> {
        addAccountError?.let { return ConnectorResult.failure(it) }
        val key = "demo:${connector.source.name.lowercase()}:${accountMap.size}"
        accountMap[key] = connector.source
        pendingOnAdd[connector.source]?.let { candidates ->
            _pending.update { it + candidates.map { c -> PendingLink(c, emptyList()) } }
        }
        return ConnectorResult.success(LoginInfo(key, "Conta de demonstração"))
    }

    override suspend fun removeAccount(accountKey: String) {
        accountMap.remove(accountKey)
        _students.update { list ->
            list.map { s -> s.copy(links = s.links.filterNot { it.accountKey == accountKey }) }.filter { it.links.isNotEmpty() }
        }
    }

    override fun accounts(): Map<String, Source> = accountMap.toMap()
    override suspend fun refreshStudents(): Map<String, ConnectorError> = emptyMap()

    override suspend fun confirmLink(candidateKey: String, studentId: String) {
        val pending = _pending.value.firstOrNull { it.candidate.key == candidateKey } ?: return
        _students.update { list -> list.map { if (it.id == studentId) it.withLink(pending.candidate) else it } }
        _pending.update { list -> list.filterNot { it.candidate.key == candidateKey } }
    }

    override suspend fun createStudent(candidateKey: String): Student? {
        val pending = _pending.value.firstOrNull { it.candidate.key == candidateKey } ?: return null
        val c = pending.candidate
        val student = Student("demo-${c.externalId}", c.fullName.substringBefore(' '), listOf(c))
        _students.update { it + student }
        _pending.update { list -> list.filterNot { it.candidate.key == candidateKey } }
        return student
    }

    override suspend fun unlink(studentId: String, linkKey: String) {
        val st = _students.value.firstOrNull { it.id == studentId } ?: return
        val link = st.links.firstOrNull { it.key == linkKey } ?: return
        val updated = st.withoutLink(linkKey)
        _students.update { list -> if (updated.links.isEmpty()) list - st else list.map { if (it.id == studentId) updated else it } }
        _pending.update { it + PendingLink(link, emptyList()) }
    }

    override suspend fun merge(studentId: String, otherId: String) {
        val keep = student(studentId) ?: return
        val other = student(otherId) ?: return
        val joined = pt.escolapais.core.matching.StudentMatcher.join(keep, other)
        _students.update { list -> list.filter { it.id != otherId }.map { if (it.id == studentId) joined else it } }
    }

    override suspend fun split(studentId: String) {
        val st = student(studentId) ?: return
        var n = 0
        val parts = pt.escolapais.core.matching.StudentMatcher.split(st) { "$studentId-split${++n}" }
        _students.update { list -> list.flatMap { if (it.id == studentId) parts else listOf(it) } }
    }

    override suspend fun rename(studentId: String, displayName: String) {
        _students.update { list -> list.map { if (it.id == studentId) it.copy(displayName = displayName) else it } }
    }

    override fun capabilities(studentId: String): Set<Capability> =
        student(studentId)?.sources.orEmpty().flatMapTo(mutableSetOf()) { src ->
            when (src) {
                Source.SIGA -> listOf(Capability.MEALS, Capability.MEAL_BOOKING, Capability.MENUS, Capability.MESSAGES, Capability.FINANCE,
                    Capability.MEAL_ACCOUNT, Capability.CARD_TOPUP)
                Source.INOVAR -> listOf(
                    Capability.AGENDA, Capability.ABSENCES, Capability.EVALUATIONS, Capability.PERIOD_ASSESSMENTS, Capability.SCHOOL_INFO, Capability.MESSAGES, Capability.SCHOOL_ACCESS, Capability.CARD_BALANCE, Capability.CARD_STATEMENT,
                )
            }
        }

    // ---- Dados ----

    override suspend fun meals(studentId: String, month: YearMonth): Aggregate<Meal> =
        aggregate(studentId, Feature.MEALS, Source.SIGA) { mealsOf(month) }

    override suspend fun setMeal(
        studentId: String, date: LocalDate, booked: Boolean, plateId: String?, acceptFine: Boolean,
    ): ConnectorResult<Meal> {
        setMealCalls += SetMealCall(date, booked, plateId, acceptFine)
        setMealError?.let { return ConnectorResult.failure(it) }
        val current = mealsOf(YearMonth.from(date)).firstOrNull { it.date == date }
            ?: return ConnectorResult.failure(ConnectorError.Rejected("Este dia não aparece no calendário da câmara."))
        if (current.booked == booked) return ConnectorResult.success(current)
        if (!current.editable || !current.canChange(LocalDateTime.now(clock))) {
            return ConnectorResult.failure(ConnectorError.Rejected("Já passou a hora-limite para alterar este dia."))
        }
        if (booked && current.bookingWithFine && !acceptFine) {
            return ConnectorResult.failure(ConnectorError.Rejected("Esta marcação passou a ter multa. Reveja o valor e confirme de novo."))
        }
        mealOverrides[date] = booked
        return ConnectorResult.success(mealsOf(YearMonth.from(date)).first { it.date == date })
    }

    override suspend fun menus(studentId: String): Aggregate<MenuDocument> =
        aggregate(studentId, Feature.MENUS, Source.SIGA) {
            val monday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
            listOf(
                MenuDocument(
                    Source.SIGA, DateRange(monday, monday.plusDays(4)), "https://exemplo.invalid/ementa.pdf",
                    title = "Ementa da semana", provider = "Refeitório Exemplo", current = true,
                ),
            )
        }

    override suspend fun agendaWeek(studentId: String, date: LocalDate?): Aggregate<AgendaEvent> =
        aggregate(studentId, Feature.AGENDA, Source.INOVAR) { weekOf(date ?: today) }

    override suspend fun agendaYear(studentId: String): Aggregate<AgendaEvent> =
        aggregate(studentId, Feature.AGENDA, Source.INOVAR) {
            (-8..8).flatMap { weekOf(today.plusWeeks(it.toLong())) }
        }

    override suspend fun absenceSummary(studentId: String): Aggregate<AbsenceSummary> =
        aggregate(studentId, Feature.ABSENCES, Source.INOVAR) {
            listOf(
                AbsenceSummary(Source.INOVAR, "Matemática", unjustified = 1, justified = 1, limit = 6),
                AbsenceSummary(Source.INOVAR, "Português", justified = 2, lateness = 1),
                AbsenceSummary(Source.INOVAR, "Ciências Naturais"),
            )
        }

    override suspend fun absenceHistory(studentId: String): Aggregate<AbsenceRecord> =
        aggregate(studentId, Feature.ABSENCES, Source.INOVAR) {
            listOf(
                AbsenceRecord(Source.INOVAR, today.with(DayOfWeek.MONDAY), "Matemática", "Injustificada", justified = false),
                AbsenceRecord(Source.INOVAR, today.minusDays(20), "Matemática", "Justificada", justified = true),
                AbsenceRecord(Source.INOVAR, today.minusDays(27), "Português", "Justificada", justified = true),
            )
        }

    override suspend fun evaluations(studentId: String): Aggregate<Evaluation> =
        aggregate(studentId, Feature.EVALUATIONS, Source.INOVAR) {
            listOf(
                Evaluation(Source.INOVAR, "Português", listOf(Grade("P1", "4"), Grade("P2", "4"))),
                Evaluation(Source.INOVAR, "Matemática", listOf(Grade("P1", "3"), Grade("P2", "4"))),
                Evaluation(Source.INOVAR, "Ciências Naturais", listOf(Grade("P1", "5"))),
            )
        }

    override suspend fun periodAssessments(studentId: String): Aggregate<pt.escolapais.core.model.PeriodAssessment> =
        aggregate(studentId, Feature.PERIOD_ASSESSMENTS, Source.INOVAR) {
            listOf(
                pt.escolapais.core.model.PeriodAssessment(
                    Source.INOVAR, "379", "1.ª Intercalar (1.º Semestre)", pt.escolapais.core.model.AssessmentKind.INTERCALAR, 1,
                    grades = listOf(
                        pt.escolapais.core.model.SubjectGrade("Português", "B", "Bom", "Participa com interesse nas aulas."),
                        pt.escolapais.core.model.SubjectGrade("Matemática", "S", "Suficiente"),
                        pt.escolapais.core.model.SubjectGrade("Ciências Naturais", "MB", "Muito Bom"),
                        pt.escolapais.core.model.SubjectGrade("Inglês", "I", "Insuficiente", "Precisa de estudar o vocabulário."),
                    ),
                ),
                pt.escolapais.core.model.PeriodAssessment(
                    Source.INOVAR, "391", "1.º Semestre", pt.escolapais.core.model.AssessmentKind.FINAL, 1,
                    grades = listOf(pt.escolapais.core.model.SubjectGrade("Português")),
                ),
            )
        }

    override suspend fun behavior(studentId: String): Aggregate<BehaviorRecord> =
        aggregate(studentId, Feature.BEHAVIOR, Source.INOVAR) {
            listOf(
                BehaviorRecord(
                    Source.INOVAR, today.minusDays(9), "Educação Física", "Positivo",
                    "Boa colaboração no trabalho de equipa.", "Prof. Exemplo",
                ),
            )
        }

    override suspend fun importantDates(studentId: String): Aggregate<ImportantDate> =
        aggregate(studentId, Feature.IMPORTANT_DATES, Source.INOVAR) {
            listOf(
                ImportantDate(Source.INOVAR, today.plusDays(10), "Fim do 1.º período"),
                ImportantDate(Source.INOVAR, today.plusDays(11), "Interrupção letiva do Natal"),
                ImportantDate(Source.INOVAR, today.plusDays(35), "Início do 2.º período"),
            )
        }

    override suspend fun messages(studentId: String, since: LocalDate?): Aggregate<Message> {
        val siga = aggregate(studentId, Feature.MESSAGES, Source.SIGA) {
            listOf(
                Message(
                    Source.SIGA, MessageKind.NOTIFICATION, "n1", "Pagamento de novembro",
                    "O pagamento das refeições de novembro foi registado. Obrigado.", "Câmara Municipal Exemplo",
                    clock.instant().minus(Duration.ofDays(5)), read = true,
                ),
            )
        }
        val inovar = aggregate(studentId, Feature.NOTICES, Source.INOVAR) {
            listOf(
                Message(
                    Source.INOVAR, MessageKind.NOTICE, "a1", "Reunião de pais – 1.º período",
                    "Convidamos os encarregados de educação para a reunião de pais.\nData: ver calendário escolar.",
                    "Direção", clock.instant().minus(Duration.ofDays(2)), read = false,
                ),
                Message(
                    Source.INOVAR, MessageKind.NOTICE, "a2", "Visita de estudo",
                    "A visita de estudo ao museu realiza-se no próximo mês. A autorização deve ser entregue até sexta-feira.",
                    "Direção de turma", clock.instant().minus(Duration.ofDays(8)), read = true,
                ),
            )
        }
        return Aggregate(
            (siga.items + inovar.items).sortedByDescending { it.sentAt },
            siga.failures + inovar.failures,
        )
    }

    override suspend fun balance(studentId: String): Aggregate<Balance> =
        aggregate(studentId, Feature.BALANCE, Source.SIGA) {
            listOf(Balance(Source.SIGA, Money.ofEuros("12.40"), available = Money.ofEuros("12.40"), hasWallet = true))
        }

    override suspend fun schoolAccess(studentId: String): Aggregate<pt.escolapais.core.model.SchoolAccessEvent> =
        aggregate(studentId, Feature.SCHOOL_ACCESS, Source.INOVAR) {
            val d = today
            fun at(day: LocalDate, h: Int, m: Int) = day.atTime(h, m).atZone(pt.escolapais.core.model.SCHOOL_ZONE).toInstant()
            listOf(
                pt.escolapais.core.model.SchoolAccessEvent(Source.INOVAR, at(d, 8, 12), pt.escolapais.core.model.AccessKind.IN),
                pt.escolapais.core.model.SchoolAccessEvent(Source.INOVAR, at(d.minusDays(1), 8, 5), pt.escolapais.core.model.AccessKind.IN),
                pt.escolapais.core.model.SchoolAccessEvent(Source.INOVAR, at(d.minusDays(1), 13, 20), pt.escolapais.core.model.AccessKind.OUT),
            )
        }

    override suspend fun cardAccounts(studentId: String): Aggregate<pt.escolapais.core.model.CardAccount> =
        aggregate(studentId, Feature.CARD_BALANCE, Source.INOVAR) {
            listOf(pt.escolapais.core.model.CardAccount(Source.INOVAR, "Normal", 1000, java.time.LocalDate.of(2027, 7, 31)))
        }

    override suspend fun cardStatement(studentId: String, page: Int): Aggregate<pt.escolapais.core.model.CardStatementEntry> =
        aggregate(studentId, Feature.CARD_STATEMENT, Source.INOVAR) {
            fun at(day: LocalDate, h: Int, m: Int) = day.atTime(h, m).atZone(pt.escolapais.core.model.SCHOOL_ZONE).toInstant()
            listOf(
                pt.escolapais.core.model.CardStatementEntry(
                    Source.INOVAR, at(today.minusDays(1), 12, 30), "Factura Simplificada FS2024/000123", "Compra", -200, 1000, 502,
                ),
                pt.escolapais.core.model.CardStatementEntry(
                    Source.INOVAR, at(today.minusDays(8), 10, 0), "Carregamento CARR/000045", "Carregamento", 1000, 1200, 501,
                ),
            )
        }

    override suspend fun cardStatementDetails(studentId: String, documentId: Int): Aggregate<pt.escolapais.core.model.CardStatementLine> =
        aggregate(studentId, Feature.CARD_STATEMENT, Source.INOVAR) {
            listOf(pt.escolapais.core.model.CardStatementLine(Source.INOVAR, "Almoço", 1.0, 200))
        }

    override suspend fun mealAccount(studentId: String): Aggregate<pt.escolapais.core.model.MealAccount> =
        aggregate(studentId, Feature.MEAL_ACCOUNT, Source.SIGA) {
            listOf(
                pt.escolapais.core.model.MealAccount(
                    Source.SIGA, -1000,
                    listOf(
                        pt.escolapais.core.model.MealAccountUnit(
                            1, "Almoço", "Escalão A", mealPriceCents = 200, monthlyFeeCents = 0, estimateCents = 4000,
                            balanceCents = -1000, enrolled = true,
                        ),
                        pt.escolapais.core.model.MealAccountUnit(2, "Prolongamento", enrolled = false),
                    ),
                ),
            )
        }

    override suspend fun topupReferences(studentId: String): Aggregate<pt.escolapais.core.model.CardTopupReference> =
        aggregate(studentId, Feature.CARD_TOPUP, Source.SIGA) {
            listOf(pt.escolapais.core.model.CardTopupReference(Source.SIGA, "21000", "123 456 789", 500, "Multibanco"))
        }

    override suspend fun invoices(studentId: String): Aggregate<Invoice> =
        aggregate(studentId, Feature.INVOICES, Source.SIGA) {
            listOf(
                Invoice(
                    Source.SIGA, "f3", "FT 2026/312", issueDate = today.minusDays(10), dueDate = today.plusDays(3),
                    total = Money.ofEuros("26.28"), amountDue = Money.ofEuros("26.28"), status = InvoiceStatus.PENDING,
                    statusLabel = "Por pagar", paymentMethod = "Multibanco",
                    references = listOf(PaymentReference("Multibanco", "21000", "123456789", Money.ofEuros("26.28"), today.plusDays(3))),
                    lines = listOf("Refeições — dezembro"),
                ),
                Invoice(
                    Source.SIGA, "f2", "FT 2026/287", issueDate = today.minusDays(40), dueDate = today.minusDays(27),
                    paidDate = today.minusDays(30), total = Money.ofEuros("26.28"), status = InvoiceStatus.PAID,
                    lines = listOf("Refeições — novembro"),
                ),
                Invoice(
                    Source.SIGA, "f1", "FT 2026/251", issueDate = today.minusDays(70), dueDate = today.minusDays(57),
                    paidDate = today.minusDays(60), total = Money.ofEuros("24.82"), status = InvoiceStatus.PAID,
                    lines = listOf("Refeições — outubro"),
                ),
            )
        }

    // ---- Geração de dados fictícios ----

    private fun student(id: String): Student? = _students.value.firstOrNull { it.id == id }

    private fun <T> aggregate(
        studentId: String,
        feature: Feature,
        source: Source,
        items: (PlatformStudent) -> List<T>,
    ): Aggregate<T> {
        val link = student(studentId)?.link(source) ?: return Aggregate.empty()
        if (feature in unavailable) return Aggregate(emptyList(), mapOf(source to ConnectorError.NotAvailableAtSchool(feature)))
        errors[feature]?.let { return Aggregate(emptyList(), mapOf(source to it)) }
        return Aggregate(items(link))
    }

    private fun mealsOf(month: YearMonth): List<Meal> = (1..month.lengthOfMonth()).map { day ->
        val date = month.atDay(day)
        when {
            date.dayOfWeek >= DayOfWeek.SATURDAY -> Meal(Source.SIGA, date, MealStatus.UNAVAILABLE)
            else -> {
                val booked = mealOverrides[date] ?: (date.dayOfMonth % 5 != 4)
                val deadline = LocalDateTime.of(date, LocalTime.of(10, 0))
                val open = LocalDateTime.now(clock).isBefore(deadline)
                // Demonstração: marcar no próprio dia tem multa.
                val withFine = !booked && open && date == today
                Meal(
                    Source.SIGA, date,
                    if (booked) MealStatus.BOOKED else MealStatus.NOT_BOOKED,
                    mealType = "Almoço",
                    plate = if (booked) "Normal" else null,
                    price = Money.ofEuros("1.46"),
                    locked = date.isBefore(today) || (!open && date == today),
                    lockReason = if (!open && date == today) pt.escolapais.core.model.MealLockReason.DEADLINE_PASSED else null,
                    bookingDeadline = deadline,
                    fine = if (withFine) Money.ofEuros("0.50") else null,
                    editable = open,
                    bookingWithFine = withFine,
                    plateOptions = if (!booked && open) {
                        listOf(pt.escolapais.core.model.MealPlate("1", "Normal"), pt.escolapais.core.model.MealPlate("2", "Vegetariano"))
                    } else emptyList(),
                )
            }
        }
    }

    private fun weekOf(date: LocalDate): List<AgendaEvent> {
        val monday = date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        fun at(d: LocalDate, h: Int, m: Int) = d.atTime(h, m).atZone(SCHOOL_ZONE).toInstant()
        return (0..4).flatMap { i ->
            val d = monday.plusDays(i.toLong())
            buildList {
                add(AgendaEvent(Source.INOVAR, AgendaEventKind.LESSON, at(d, 8, 0), at(d, 9, 0), "Português", "Prof. Exemplo"))
                add(AgendaEvent(Source.INOVAR, AgendaEventKind.LESSON, at(d, 9, 0), at(d, 10, 0), "Português", "Prof. Exemplo"))
                add(
                    AgendaEvent(
                        Source.INOVAR, AgendaEventKind.LESSON, at(d, 10, 15), at(d, 11, 15), "Matemática", "Prof. Exemplo",
                        absence = if (i == 0) LessonAbsence("Injustificada", justified = false) else null,
                    ),
                )
                add(AgendaEvent(Source.INOVAR, AgendaEventKind.LESSON, at(d, 11, 30), at(d, 12, 30), "Ciências Naturais", "Prof. Exemplo"))
                if (i == 3) {
                    add(
                        AgendaEvent(
                            Source.INOVAR, AgendaEventKind.TEST, at(d, 11, 30), at(d, 12, 30), "Ciências Naturais",
                            title = "Teste de avaliação",
                        ),
                    )
                }
            }
        }.sortedBy { it.start }
    }

    companion object {
        const val SIGA_KEY = "demo:siga:0"
        const val INOVAR_KEY = "demo:inovar:0"
        const val SCHOOL = "Escola Básica Exemplo"

        fun demoStudents(): List<Student> {
            fun siga(id: String, name: String) = PlatformStudent(
                Source.SIGA, SIGA_KEY, id, name, schoolName = SCHOOL, gradeLabel = "6.º ano", className = "6.º B",
            )
            fun inovar(id: String, name: String) = PlatformStudent(
                Source.INOVAR, INOVAR_KEY, id, name, schoolName = SCHOOL, gradeLabel = "6.º ano", className = "6.º B",
            )
            return listOf(
                Student("demo-ana", "Ana", listOf(siga("s-ana", "Ana Exemplo"), inovar("i-ana", "Ana Exemplo"))),
                Student("demo-bruno", "Bruno", listOf(siga("s-bruno", "Bruno Exemplo"))),
            )
        }

        /** Candidato fictício para testar a confirmação de educandos. */
        fun demoCandidate(source: Source = Source.INOVAR, name: String = "Ana Exemplo") = PlatformStudent(
            source, "demo:${source.name.lowercase()}:new", "novo-1", name, schoolName = SCHOOL,
            gradeLabel = "6.º ano", className = "6.º B",
        )
    }
}
