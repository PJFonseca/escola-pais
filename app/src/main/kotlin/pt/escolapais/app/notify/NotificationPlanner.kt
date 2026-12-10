package pt.escolapais.app.notify

import pt.escolapais.app.data.NotificationPrefs
import pt.escolapais.app.session.AccountProblem
import pt.escolapais.core.model.AgendaEvent
import pt.escolapais.core.model.Invoice
import pt.escolapais.core.model.InvoiceStatus
import pt.escolapais.core.model.Meal
import pt.escolapais.core.model.Message
import pt.escolapais.core.model.MessageKind
import pt.escolapais.core.model.Money
import pt.escolapais.core.model.AssessmentKind
import pt.escolapais.core.model.PeriodAssessment
import pt.escolapais.app.ui.inbox.inboxKey
import pt.escolapais.core.model.AccessKind
import pt.escolapais.core.model.CardAccount
import pt.escolapais.core.model.SchoolAccessEvent
import pt.escolapais.core.model.SCHOOL_ZONE
import pt.escolapais.core.model.Source
import pt.escolapais.core.model.Student
import pt.escolapais.core.result.ConnectorError
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.temporal.ChronoUnit

enum class NotifChannel(val id: String) {
    LUNCH("lunch"), TESTS("tests"), ABSENCES("absences"), PAYMENTS("payments"), GRADES("grades"), NOTICES("notices"), ACCOUNT("account"), UPDATES("updates"), ACCESS("access"), CARD("card"),
}

enum class NotifKind {
    LUNCH_REMINDER, TEST_TOMORROW, NEW_ABSENCE, NEW_INVOICE, NEW_REFERENCE, REFERENCE_READY, INVOICE_DUE, NEW_MESSAGES, NEW_GRADES_INTERCALAR, NEW_GRADES_FINAL,
    ACCOUNT_AUTH, ACCOUNT_CAPTCHA, ACCOUNT_ACTION, ACCESS_IN, ACCESS_OUT, LOW_BALANCE,
}

/**
 * Aviso a emitir. Sem texto: a formatação (pt-PT, plurais) é feita com recursos em [Notifier].
 * @property detail LUNCH_REMINDER = hora-limite "HH:mm"; TEST_TOMORROW = disciplinas; INVOICE_DUE = data limite ISO.
 * @property date LUNCH_REMINDER = dia da refeição.
 */
data class NotifDraft(
    val channel: NotifChannel,
    val kind: NotifKind,
    val groupKey: String,
    val studentName: String? = null,
    val count: Int = 1,
    val detail: String? = null,
    val date: LocalDate? = null,
    val source: Source? = null,
    /** Educando (id interno) para abrir o ecrã certo ao tocar no aviso. */
    val studentId: String? = null,
    /** NEW_REFERENCE / REFERENCE_READY: valor já formatado ("26,28 €"). */
    val amount: String? = null,
    /** NEW_REFERENCE: emitida hoje, por isso o banco pode só a aceitar a partir de amanhã. */
    val issuedToday: Boolean = false,
    /** NEW_MESSAGES com uma só mensagem: chave para a abrir ao tocar no aviso. */
    val messageKey: String? = null,
)

/** Dados de um educando para decidir avisos. `null` numa lista = secção indisponível ou falhou (não avaliar). */
data class StudentData(
    val student: Student,
    val meals: List<Meal>? = null,
    val agenda: List<AgendaEvent>? = null,
    val messages: List<Message>? = null,
    val invoices: List<Invoice>? = null,
    val periods: List<PeriodAssessment>? = null,
    val access: List<SchoolAccessEvent>? = null,
    val cardAccounts: List<CardAccount>? = null,
)

data class Plan(val drafts: List<NotifDraft>, val seen: Set<String>)

/**
 * Decide, de forma pura e testável, que avisos emitir. Princípios: poucos, sem duplicados (cada facto avisa uma só vez,
 * guardado em `seen`), sem avisar do histórico na primeira leitura (linha de base), e em silêncio entre as
 * [QUIET_START] e [QUIET_END] (exceto lembrete do almoço e estado da conta). Avisos adiados por silêncio
 * não ficam em `seen`: saem na primeira sincronização depois.
 */
object NotificationPlanner {
    val QUIET_START: LocalTime = LocalTime.of(21, 0)
    val QUIET_END: LocalTime = LocalTime.of(7, 30)

    fun isQuiet(time: LocalTime): Boolean = time >= QUIET_START || time < QUIET_END

    fun plan(data: List<StudentData>, prefs: NotificationPrefs, now: LocalDateTime, seen: Set<String>): Plan {
        val out = LinkedHashSet(seen)
        val drafts = mutableListOf<NotifDraft>()
        val quiet = isQuiet(now.toLocalTime())
        val today = now.toLocalDate()
        for (d in data) {
            val sid = d.student.id
            val name = d.student.displayName

            if (prefs.lunch && d.meals != null) lunch(d, prefs.lunchLeadMinutes, now, out)?.let { drafts += it }

            if (d.agenda != null) {
                if (prefs.tests) {
                    val tests = d.agenda.filter { it.isTest && it.date == today.plusDays(1) }
                        .filter { "test|$sid|${it.externalId ?: it.start}" !in out }
                    if (tests.isNotEmpty() && !quiet) {
                        tests.forEach { out += "test|$sid|${it.externalId ?: it.start}" }
                        drafts += NotifDraft(
                            NotifChannel.TESTS, NotifKind.TEST_TOMORROW, "tests|$sid", name, tests.size,
                            tests.mapNotNull { it.subject ?: it.title }.distinct().joinToString(", ").ifBlank { null },
                        )
                    }
                }
                if (prefs.absences) {
                    val keys = d.agenda.filter { it.hasAbsence }.associateBy { "abs|$sid|${it.externalId ?: it.start}" }
                    newItems(keys.keys, "abs", sid, out, quiet)?.let { fresh ->
                        drafts += NotifDraft(NotifChannel.ABSENCES, NotifKind.NEW_ABSENCE, "abs|$sid", name, fresh.size)
                    }
                }
            }

            if (prefs.payments && d.invoices != null) {
                val open = d.invoices.filter { it.status == InvoiceStatus.PENDING || it.status == InvoiceStatus.OVERDUE }
                fun invKey(i: Invoice) = "inv|$sid|${i.source}|${i.externalId}"
                val byKey = open.associateBy(::invKey)
                // Faturas em aberto são sempre acionáveis: avisam à primeira vez que se veem (mesmo numa instalação
                // nova com conta por pagar), ao contrário das outras categorias, que têm linha de base silenciosa.
                val fresh = byKey.keys.filterNot { it in out }
                if (fresh.isNotEmpty() && !quiet) {
                    out += fresh
                    val single = fresh.singleOrNull()?.let { byKey[it] }
                    val ref = single?.takeIf { it.references.isNotEmpty() }
                    if (single != null && ref != null) {
                        val issuedToday = (single.issueDate ?: today) == today
                        if (issuedToday) out += "refday|$sid|${single.source}|${single.externalId}|$today"
                        drafts += NotifDraft(
                            NotifChannel.PAYMENTS, NotifKind.NEW_REFERENCE, "inv|$sid", name,
                            detail = single.dueDate?.toString(), date = single.dueDate, amount = referenceAmount(single).format(),
                            issuedToday = issuedToday, studentId = sid,
                        )
                    } else {
                        drafts += NotifDraft(NotifChannel.PAYMENTS, NotifKind.NEW_INVOICE, "inv|$sid", name, fresh.size)
                    }
                }
                // Na manhã seguinte: "já pode pagar" (só se continua por pagar); paga entretanto = nada.
                for (inv in d.invoices) {
                    val prefix = "refday|$sid|${inv.source}|${inv.externalId}|"
                    val issued = out.firstOrNull { it.startsWith(prefix) }?.removePrefix(prefix)?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: continue
                    val ready = "refready|$sid|${inv.source}|${inv.externalId}"
                    if (ready in out) continue
                    val stillOpen = inv.status == InvoiceStatus.PENDING || inv.status == InvoiceStatus.OVERDUE
                    if (!stillOpen) { out += ready; continue }
                    if (issued.isBefore(today) && !quiet) {
                        out += ready
                        drafts += NotifDraft(
                            NotifChannel.PAYMENTS, NotifKind.REFERENCE_READY, "ready|$sid|${inv.externalId}", name,
                            amount = referenceAmount(inv).format(), studentId = sid,
                        )
                    }
                }
                if (!quiet) {
                    open.forEach { inv ->
                        val due = inv.dueDate ?: return@forEach
                        val days = ChronoUnit.DAYS.between(today, due)
                        val key = "due|$sid|${inv.source}|${inv.externalId}|" + if (days < 0) "late" else "soon"
                        if (days <= 2 && key !in out) {
                            out += key
                            drafts += NotifDraft(
                                NotifChannel.PAYMENTS, NotifKind.INVOICE_DUE, "due|$sid|${inv.externalId}", name,
                                detail = due.toString(), date = due,
                            )
                        }
                    }
                }
            }

            if (d.periods != null) {
                // Períodos que passam a ter notas (ou períodos novos já com notas). Regista sempre (o cartão do Hoje usa
                // "gradesat"); só emite aviso se ativado.
                val graded = d.periods.filter { it.hasGrades }.associateBy { "grades|$sid|${it.kind}|${it.periodId}" }
                newItems(graded.keys, "grades", sid, out, quiet)?.let { fresh ->
                    fresh.forEach { k ->
                        out += "gradesat|$sid|${graded.getValue(k).let { "${it.kind}|${it.periodId}" }}|$today"
                        if (prefs.grades) {
                            val p = graded.getValue(k)
                            drafts += NotifDraft(
                                NotifChannel.GRADES,
                                if (p.kind == AssessmentKind.FINAL) NotifKind.NEW_GRADES_FINAL else NotifKind.NEW_GRADES_INTERCALAR,
                                k, name, detail = p.periodName, studentId = sid,
                            )
                        }
                    }
                }
            }

            if (sid in prefs.accessStudents && d.access != null) {
                // Só avisa do acesso mais recente de entre os novos (a primeira leitura é linha de base silenciosa).
                val keyed = d.access.associateBy { "acc|$sid|${it.at.epochSecond}|${it.kind}" }
                newItems(keyed.keys, "acc", sid, out, quiet)?.let { fresh ->
                    val latest = fresh.mapNotNull { keyed[it] }.maxByOrNull { it.at }
                    if (latest != null) {
                        drafts += NotifDraft(
                            NotifChannel.ACCESS, if (latest.kind == AccessKind.IN) NotifKind.ACCESS_IN else NotifKind.ACCESS_OUT,
                            "acc|$sid", name, detail = latest.at.atZone(SCHOOL_ZONE).toLocalTime().withSecond(0).withNano(0).toString(),
                            studentId = sid,
                        )
                    }
                }
            }

            if (prefs.lowBalance && !d.cardAccounts.isNullOrEmpty()) {
                val total = d.cardAccounts.sumOf { it.balanceCents }
                val key = "lowbal|$sid"
                if (total >= NotificationPrefs.LOW_BALANCE_CENTS) out -= key
                else if (key !in out && !quiet) {
                    out += key
                    drafts += NotifDraft(NotifChannel.CARD, NotifKind.LOW_BALANCE, key, name, amount = Money(total).format(), studentId = sid)
                }
            }

            if (prefs.messages && d.messages != null) {
                // Avisos da escola (Inovar) chegam marcados como lidos: contam sempre; o resto só se por ler.
                val candidates = d.messages.filter { it.kind == MessageKind.NOTICE || !it.read }
                    .associateBy { "msg|$sid|${it.source}|${it.kind}|${it.externalId}" }
                newItems(candidates.keys, "msg", sid, out, quiet)?.let { fresh ->
                    val only = fresh.singleOrNull()?.let { candidates[it] }
                    drafts += NotifDraft(
                        NotifChannel.NOTICES, NotifKind.NEW_MESSAGES, "msg|$sid", name, fresh.size,
                        studentId = sid, messageKey = only?.let { inboxKey(sid, it) },
                    )
                }
            }
        }
        return Plan(drafts, trimmed(out))
    }

    /**
     * Períodos (`"KIND|periodId"`) cujas notas foram detetadas nos últimos [days] dias para o educando [sid]
     * (cartão "Novas avaliações" do Hoje).
     */
    fun recentGrades(seen: Set<String>, sid: String, today: LocalDate, days: Long = 7): Set<String> {
        val prefix = "gradesat|$sid|"
        return seen.mapNotNull { k ->
            if (!k.startsWith(prefix)) return@mapNotNull null
            val rest = k.removePrefix(prefix)
            val at = runCatching { LocalDate.parse(rest.substringAfterLast('|')) }.getOrNull() ?: return@mapNotNull null
            if (at.isAfter(today) || ChronoUnit.DAYS.between(at, today) >= days) null else rest.substringBeforeLast('|')
        }.toSet()
    }

    /** Contas que precisam de o encarregado (palavra-passe, captcha, passo no site). Um aviso por problema. */
    fun planAccounts(problems: Collection<AccountProblem>, seen: Set<String>): Plan {
        val out = LinkedHashSet(seen)
        val drafts = mutableListOf<NotifDraft>()
        for (p in problems) {
            val kind = when (p.error) {
                is ConnectorError.AuthFailed -> NotifKind.ACCOUNT_AUTH
                is ConnectorError.CaptchaRequired -> NotifKind.ACCOUNT_CAPTCHA
                is ConnectorError.ActionRequiredOnWebsite -> NotifKind.ACCOUNT_ACTION
                else -> continue
            }
            val key = "acct|${p.accountKey}|$kind"
            if (out.add(key)) drafts += NotifDraft(NotifChannel.ACCOUNT, kind, key, source = p.source)
        }
        return Plan(drafts, out)
    }

    /**
     * Instante do próximo lembrete de almoço (hora-limite menos antecedência) posterior a [now], para agendar.
     * `null` se não houver almoços marcados que ainda se possam desmarcar.
     */
    fun nextLunchReminder(meals: List<Meal>, leadMinutes: Int, now: LocalDateTime): LocalDateTime? =
        meals.filter { it.booked && it.canChange(now) }
            .mapNotNull { it.bookingDeadline?.minusMinutes(leadMinutes.toLong()) }
            .filter { it.isAfter(now) }
            .minOrNull()

    /**
     * Lembrete: almoço marcado que ainda se pode desmarcar e cuja hora-limite está a menos de [lead] minutos.
     * Sai um aviso por educando (o dia mais próximo); todos os dias nessa janela ficam registados como avisados.
     */
    private fun lunch(d: StudentData, lead: Int, now: LocalDateTime, seen: MutableSet<String>): NotifDraft? {
        val due = d.meals.orEmpty()
            .filter { it.booked && it.canChange(now) && it.bookingDeadline != null }
            .filter { !now.isBefore(it.bookingDeadline!!.minusMinutes(lead.toLong())) }
            .sortedBy { it.date }
        val fresh = due.filter { "lunch|${d.student.id}|${it.date}|${it.bookingDeadline}" !in seen }
        if (fresh.isEmpty()) return null
        due.forEach { seen += "lunch|${d.student.id}|${it.date}|${it.bookingDeadline}" }
        val first = fresh.first()
        return NotifDraft(
            NotifChannel.LUNCH, NotifKind.LUNCH_REMINDER, "lunch|${d.student.id}", d.student.displayName,
            detail = first.bookingDeadline!!.toLocalTime().toString(), date = first.date, studentId = d.student.id,
        )
    }

    /** Valor da referência a pagar: o da primeira referência com valor, senão o em dívida/total. */
    private fun referenceAmount(inv: Invoice): Money =
        inv.references.firstNotNullOfOrNull { it.amount } ?: inv.amountDue ?: inv.total

    /** Chaves novas (ainda não vistas). Na primeira leitura de uma categoria só se regista (linha de base). */
    private fun newItems(keys: Collection<String>, category: String, sid: String, seen: MutableSet<String>, quiet: Boolean): List<String>? {
        val marker = "base|$category|$sid"
        if (seen.add(marker)) {
            seen += keys
            return null
        }
        val fresh = keys.filter { it !in seen }
        if (fresh.isEmpty() || quiet) return null
        seen += fresh
        return fresh
    }

    private const val MAX_SEEN = 3000

    /** Limita o histórico (apaga os mais antigos), mas nunca as linhas de base. */
    private fun trimmed(seen: LinkedHashSet<String>): Set<String> {
        if (seen.size <= MAX_SEEN) return seen
        val (base, rest) = seen.partition { it.startsWith("base|") }
        return (base + rest.takeLast(MAX_SEEN - base.size)).toCollection(LinkedHashSet())
    }
}
