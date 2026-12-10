package pt.escolapais.app

import pt.escolapais.app.data.NotificationPrefs
import pt.escolapais.app.notify.NotifKind
import pt.escolapais.app.notify.NotificationPlanner
import pt.escolapais.app.notify.StudentData
import pt.escolapais.app.session.AccountProblem
import pt.escolapais.core.model.AgendaEvent
import pt.escolapais.core.model.AgendaEventKind
import pt.escolapais.core.model.Invoice
import pt.escolapais.core.model.InvoiceStatus
import pt.escolapais.core.model.Meal
import pt.escolapais.core.model.MealStatus
import pt.escolapais.core.model.Message
import pt.escolapais.core.model.MessageKind
import pt.escolapais.core.model.Money
import pt.escolapais.core.model.PlatformStudent
import pt.escolapais.core.model.SCHOOL_ZONE
import pt.escolapais.core.model.Source
import pt.escolapais.core.model.Student
import pt.escolapais.core.result.ConnectorError
import java.time.LocalDate
import java.time.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class NotificationPlannerTest {
    private val ana = Student(
        "s1", "Ana",
        listOf(PlatformStudent(Source.SIGA, "siga:node0", "1", "Ana Exemplo")),
    )
    private val prefs = NotificationPrefs()
    private val day = LocalDate.of(2026, 12, 8)
    private val morning = day.atTime(9, 0)

    private fun msg(id: String, read: Boolean = false) =
        Message(Source.SIGA, MessageKind.NOTIFICATION, id, "Título $id", read = read)

    private fun meal(date: LocalDate = day, deadline: LocalDateTime? = day.atTime(10, 0), status: MealStatus = MealStatus.BOOKED) =
        Meal(Source.SIGA, date, status, bookingDeadline = deadline)

    private fun test(date: LocalDate, id: String = "t1") = AgendaEvent(
        Source.INOVAR, AgendaEventKind.TEST, date.atTime(10, 0).atZone(SCHOOL_ZONE).toInstant(),
        date.atTime(11, 0).atZone(SCHOOL_ZONE).toInstant(), subject = "Matemática", externalId = id,
    )

    private fun invoice(id: String, due: LocalDate?, status: InvoiceStatus = InvoiceStatus.PENDING) =
        Invoice(Source.SIGA, id, "F$id", dueDate = due, total = Money(1000), status = status)

    @Test
    fun `primeira leitura é só linha de base e não avisa do histórico`() {
        val data = listOf(StudentData(ana, messages = listOf(msg("1"), msg("2"))))
        val first = NotificationPlanner.plan(data, prefs, morning, emptySet())
        assertTrue(first.drafts.isEmpty())
        val second = NotificationPlanner.plan(
            listOf(StudentData(ana, messages = listOf(msg("1"), msg("2"), msg("3"), msg("4")))), prefs, morning, first.seen,
        )
        assertEquals(1, second.drafts.size)
        assertEquals(NotifKind.NEW_MESSAGES, second.drafts[0].kind)
        assertEquals(2, second.drafts[0].count)
        // sem duplicados
        val third = NotificationPlanner.plan(
            listOf(StudentData(ana, messages = listOf(msg("1"), msg("2"), msg("3"), msg("4")))), prefs, morning, second.seen,
        )
        assertTrue(third.drafts.isEmpty())
    }

    @Test
    fun `mensagens lidas e preferência desligada não avisam`() {
        val base = NotificationPlanner.plan(listOf(StudentData(ana, messages = emptyList())), prefs, morning, emptySet())
        val withRead = NotificationPlanner.plan(listOf(StudentData(ana, messages = listOf(msg("1", read = true)))), prefs, morning, base.seen)
        assertTrue(withRead.drafts.isEmpty())
        val off = NotificationPlanner.plan(listOf(StudentData(ana, messages = listOf(msg("9")))), prefs.copy(messages = false), morning, base.seen)
        assertTrue(off.drafts.isEmpty())
    }

    @Test
    fun `horas de silêncio adiam o aviso sem o perder`() {
        val base = NotificationPlanner.plan(listOf(StudentData(ana, messages = emptyList())), prefs, morning, emptySet())
        val data = listOf(StudentData(ana, messages = listOf(msg("1"))))
        val night = NotificationPlanner.plan(data, prefs, day.atTime(22, 30), base.seen)
        assertTrue(night.drafts.isEmpty())
        val next = NotificationPlanner.plan(data, prefs, day.plusDays(1).atTime(8, 0), night.seen)
        assertEquals(1, next.drafts.size)
    }

    @Test
    fun `lembrete do almoço dentro da janela e uma só vez`() {
        val data = listOf(StudentData(ana, meals = listOf(meal())))
        // 08:30 -> falta 1h30, antecedência 60 min: ainda não
        assertTrue(NotificationPlanner.plan(data, prefs, day.atTime(8, 30), emptySet()).drafts.isEmpty())
        val at = NotificationPlanner.plan(data, prefs, day.atTime(9, 5), emptySet())
        assertEquals(NotifKind.LUNCH_REMINDER, at.drafts.single().kind)
        assertEquals("10:00", at.drafts.single().detail)
        assertEquals(ana.id, at.drafts.single().studentId) // o aviso abre a folha deste educando
        assertEquals(day, at.drafts.single().date)
        assertTrue(NotificationPlanner.plan(data, prefs, day.atTime(9, 40), at.seen).drafts.isEmpty())
    }

    @Test
    fun `lembrete do almoço respeita prazo passado, não marcado e silêncio não se aplica`() {
        val late = StudentData(ana, meals = listOf(meal()))
        assertTrue(NotificationPlanner.plan(listOf(late), prefs, day.atTime(10, 1), emptySet()).drafts.isEmpty())
        val notBooked = StudentData(ana, meals = listOf(meal(status = MealStatus.NOT_BOOKED)))
        assertTrue(NotificationPlanner.plan(listOf(notBooked), prefs, day.atTime(9, 30), emptySet()).drafts.isEmpty())
        // lembrete às 07:00 (silêncio) para prazo às 07:45 sai na mesma
        val early = StudentData(ana, meals = listOf(meal(deadline = day.atTime(7, 45))))
        assertEquals(1, NotificationPlanner.plan(listOf(early), prefs, day.atTime(7, 0), emptySet()).drafts.size)
    }

    @Test
    fun `próximo lembrete agendado é hora-limite menos antecedência`() {
        val meals = listOf(meal(day.plusDays(1), day.plusDays(1).atTime(10, 0)), meal(day, day.atTime(10, 0)))
        assertEquals(day.atTime(9, 0), NotificationPlanner.nextLunchReminder(meals, 60, day.atTime(7, 0)))
        // já passou o lembrete de hoje: o próximo é o de amanhã
        assertEquals(day.plusDays(1).atTime(9, 0), NotificationPlanner.nextLunchReminder(meals, 60, day.atTime(9, 30)))
        assertNull(NotificationPlanner.nextLunchReminder(emptyList(), 60, morning))
    }

    @Test
    fun `teste amanhã avisa uma vez e só o de amanhã`() {
        val data = listOf(StudentData(ana, agenda = listOf(test(day.plusDays(1)), test(day.plusDays(3), "t2"))))
        val plan = NotificationPlanner.plan(data, prefs, morning, emptySet())
        val d = plan.drafts.single { it.kind == NotifKind.TEST_TOMORROW }
        assertEquals(1, d.count)
        assertEquals("Matemática", d.detail)
        assertTrue(NotificationPlanner.plan(data, prefs, morning.plusHours(3), plan.seen).drafts.none { it.kind == NotifKind.TEST_TOMORROW })
    }

    @Test
    fun `faturas novas e a vencer`() {
        // fatura em aberto avisa logo à primeira (mesmo numa instalação nova com conta por pagar)
        val base = NotificationPlanner.plan(listOf(StudentData(ana, invoices = listOf(invoice("1", day.plusDays(20))))), prefs, morning, emptySet())
        assertEquals(listOf(NotifKind.NEW_INVOICE), base.drafts.map { it.kind })
        val data = listOf(StudentData(ana, invoices = listOf(invoice("1", day.plusDays(20)), invoice("2", day.plusDays(2)))))
        val plan = NotificationPlanner.plan(data, prefs, morning, base.seen)
        assertEquals(setOf(NotifKind.NEW_INVOICE, NotifKind.INVOICE_DUE), plan.drafts.map { it.kind }.toSet())
        assertTrue(NotificationPlanner.plan(data, prefs, morning, plan.seen).drafts.isEmpty())
        // pagas não contam
        val paid = listOf(StudentData(ana, invoices = listOf(invoice("3", day, InvoiceStatus.PAID))))
        assertTrue(NotificationPlanner.plan(paid, prefs, morning, base.seen).drafts.isEmpty())
    }

    @Test
    fun `fatura em aberto sem data-limite avisa à primeira e não repete`() {
        val data = listOf(StudentData(ana, invoices = listOf(invoice("1", due = null))))
        val plan = NotificationPlanner.plan(data, prefs, morning, emptySet())
        assertEquals(listOf(NotifKind.NEW_INVOICE), plan.drafts.map { it.kind })
        assertTrue(NotificationPlanner.plan(data, prefs, morning, plan.seen).drafts.isEmpty())
    }

    @Test
    fun `secção indisponível (null) não é avaliada nem faz linha de base`() {
        val none = NotificationPlanner.plan(listOf(StudentData(ana)), prefs, morning, emptySet())
        assertTrue(none.drafts.isEmpty())
        assertTrue(none.seen.none { it.startsWith("base|msg") })
    }

    @Test
    fun `avisos de conta só para ações do utilizador e sem repetir`() {
        val problems = listOf(
            AccountProblem("a", Source.SIGA, ConnectorError.CaptchaRequired("https://x")),
            AccountProblem("b", Source.INOVAR, ConnectorError.Network()),
            AccountProblem("c", Source.INOVAR, ConnectorError.AuthFailed()),
        )
        val plan = NotificationPlanner.planAccounts(problems, emptySet())
        assertEquals(setOf(NotifKind.ACCOUNT_CAPTCHA, NotifKind.ACCOUNT_AUTH), plan.drafts.map { it.kind }.toSet())
        assertTrue(NotificationPlanner.planAccounts(problems, plan.seen).drafts.isEmpty())
    }

    @Test
    fun `o histórico de avisos vistos é limitado mas mantém linhas de base`() {
        val many = (1..3500).map { "x|$it" }.toSet() + "base|msg|s1"
        val plan = NotificationPlanner.plan(emptyList(), prefs, morning, many)
        assertTrue(plan.seen.size <= 3000)
        assertTrue("base|msg|s1" in plan.seen)
    }

    // ----- Referências Multibanco -----

    private fun refInvoice(id: String, issued: LocalDate?, due: LocalDate?, status: InvoiceStatus = InvoiceStatus.PENDING) = Invoice(
        Source.SIGA, id, "F$id", issueDate = issued, dueDate = due, total = Money(2628), status = status,
        references = listOf(pt.escolapais.core.model.PaymentReference("Multibanco", "12345", "123 456 789", Money(2628), due)),
    )

    private fun plan(prev: Set<String>, now: LocalDateTime, vararg inv: Invoice) =
        NotificationPlanner.plan(listOf(StudentData(ana, invoices = inv.toList())), prefs, now, prev)

    @Test
    fun `referencia emitida hoje avisa com a nota do dia seguinte`() {
        val base = plan(emptySet(), morning, refInvoice("0", day.minusDays(30), day.minusDays(1), InvoiceStatus.PAID))
        val p = plan(base.seen, morning, refInvoice("1", day, day.plusDays(10)))
        val d = p.drafts.single()
        assertEquals(NotifKind.NEW_REFERENCE, d.kind)
        assertEquals("26,28 €", d.amount)
        assertTrue(d.issuedToday)
        assertEquals(day.plusDays(10), d.date)
        assertTrue(plan(p.seen, morning, refInvoice("1", day, day.plusDays(10))).drafts.isEmpty())
    }

    @Test
    fun `referencia emitida antes nao leva a nota de amanha`() {
        val base = plan(emptySet(), morning)
        val d = plan(base.seen, morning, refInvoice("1", day.minusDays(2), day.plusDays(10))).drafts.single()
        assertEquals(NotifKind.NEW_REFERENCE, d.kind)
        assertFalse(d.issuedToday)
    }

    @Test
    fun `na manha seguinte avisa que ja pode pagar, uma vez, e so se por pagar`() {
        val base = plan(emptySet(), morning)
        val today = plan(base.seen, morning, refInvoice("1", day, day.plusDays(10)))
        val nextMorning = day.plusDays(1).atTime(8, 0)
        val inv = refInvoice("1", day, day.plusDays(10))
        val ready = plan(today.seen, nextMorning, inv)
        assertEquals(NotifKind.REFERENCE_READY, ready.drafts.single().kind)
        assertEquals("26,28 €", ready.drafts.single().amount)
        assertTrue(plan(ready.seen, nextMorning.plusHours(6), inv).drafts.isEmpty())
        // paga entretanto: nada
        val paid = plan(today.seen, nextMorning, refInvoice("1", day, day.plusDays(10), InvoiceStatus.PAID))
        assertTrue(paid.drafts.isEmpty())
        // de noite adia, sem perder
        assertTrue(plan(today.seen, day.plusDays(1).atTime(6, 0), inv).drafts.isEmpty())
        assertEquals(NotifKind.REFERENCE_READY, plan(today.seen, day.plusDays(1).atTime(6, 0).plusHours(2), inv).drafts.single().kind)
    }

    @Test
    fun `dois dias antes do prazo lembra se por pagar e nada se paga`() {
        val inv = refInvoice("1", day.minusDays(8), day.plusDays(2))
        val base = plan(emptySet(), morning, refInvoice("0", day.minusDays(40), day.plusDays(30)))
        val due = plan(base.seen, morning, inv)
        assertTrue(due.drafts.any { it.kind == NotifKind.INVOICE_DUE })
        val paid = plan(base.seen, morning, refInvoice("1", day.minusDays(8), day.plusDays(2), InvoiceStatus.PAID))
        assertTrue(paid.drafts.isEmpty())
        val far = plan(base.seen, morning, refInvoice("2", day.minusDays(8), day.plusDays(5)))
        assertTrue(far.drafts.none { it.kind == NotifKind.INVOICE_DUE })
    }

    // ----- Mensagens -----

    @Test
    fun `aviso da escola novo notifica mesmo vindo como lido e abre a mensagem`() {
        val base = NotificationPlanner.plan(listOf(StudentData(ana, messages = emptyList())), prefs, morning, emptySet())
        val notice = Message(Source.INOVAR, MessageKind.NOTICE, "n1", "Reunião", read = true)
        val p = NotificationPlanner.plan(listOf(StudentData(ana, messages = listOf(notice))), prefs, morning, base.seen)
        val d = p.drafts.single()
        assertEquals(NotifKind.NEW_MESSAGES, d.kind)
        assertEquals("s1|INOVAR|NOTICE|n1", d.messageKey)
        // primeira leitura com histórico: silêncio
        val first = NotificationPlanner.plan(listOf(StudentData(ana, messages = listOf(notice, msg("a")))), prefs, morning, emptySet())
        assertTrue(first.drafts.isEmpty())
    }
}

class QuietHoursBoundaryTest {
    @kotlin.test.Test
    fun `limites do silencio 21h00 e 07h30 e meia-noite`() {
        val q = pt.escolapais.app.notify.NotificationPlanner::isQuiet
        kotlin.test.assertFalse(q(java.time.LocalTime.of(20, 59)))
        kotlin.test.assertTrue(q(java.time.LocalTime.of(21, 0)))
        kotlin.test.assertTrue(q(java.time.LocalTime.MIDNIGHT))
        kotlin.test.assertTrue(q(java.time.LocalTime.of(7, 29)))
        kotlin.test.assertFalse(q(java.time.LocalTime.of(7, 30)))
    }
}

class GradesNotificationTest {
    private val ana = Student("s1", "Maria", listOf(PlatformStudent(Source.INOVAR, "inovar:x", "1", "Maria Exemplo")))
    private val day = LocalDate.of(2026, 12, 8)
    private val now = day.atTime(9, 0)
    private val prefs = NotificationPrefs()

    private fun period(id: String, graded: Boolean, kind: pt.escolapais.core.model.AssessmentKind = pt.escolapais.core.model.AssessmentKind.INTERCALAR) =
        pt.escolapais.core.model.PeriodAssessment(
            Source.INOVAR, id, "1.ª Intercalar (1.º Semestre)", kind, 1,
            listOf(pt.escolapais.core.model.SubjectGrade("Português", if (graded) "B" else null, if (graded) "Bom" else null)),
        )

    private fun plan(periods: List<pt.escolapais.core.model.PeriodAssessment>, seen: Set<String>, p: NotificationPrefs = prefs) =
        NotificationPlanner.plan(listOf(StudentData(ana, periods = periods)), p, now, seen)

    @Test
    fun `primeira leitura e silenciosa, depois avisa quando um periodo passa a ter notas`() {
        val first = plan(listOf(period("379", true)), emptySet())
        assertTrue(first.drafts.isEmpty())
        assertTrue(plan(listOf(period("379", true)), first.seen).drafts.isEmpty())

        val base = plan(listOf(period("379", false)), emptySet())
        val out = plan(listOf(period("379", true)), base.seen)
        assertEquals(1, out.drafts.size)
        assertEquals(NotifKind.NEW_GRADES_INTERCALAR, out.drafts[0].kind)
        assertEquals("1.ª Intercalar (1.º Semestre)", out.drafts[0].detail)
        assertEquals("s1", out.drafts[0].studentId)
        // não repete
        assertTrue(plan(listOf(period("379", true)), out.seen).drafts.isEmpty())
        // período novo já com notas
        val finalOut = plan(listOf(period("379", true), period("391", true, pt.escolapais.core.model.AssessmentKind.FINAL)), out.seen)
        assertEquals(listOf(NotifKind.NEW_GRADES_FINAL), finalOut.drafts.map { it.kind })
    }

    @Test
    fun `registo para o cartao do Hoje dura 7 dias e funciona com avisos desligados`() {
        val base = plan(listOf(period("379", false)), emptySet(), prefs.copy(grades = false))
        val out = plan(listOf(period("379", true)), base.seen, prefs.copy(grades = false))
        assertTrue(out.drafts.isEmpty())
        assertEquals(setOf("INTERCALAR|379"), NotificationPlanner.recentGrades(out.seen, "s1", day))
        assertEquals(setOf("INTERCALAR|379"), NotificationPlanner.recentGrades(out.seen, "s1", day.plusDays(6)))
        assertTrue(NotificationPlanner.recentGrades(out.seen, "s1", day.plusDays(7)).isEmpty())
        assertTrue(NotificationPlanner.recentGrades(out.seen, "s2", day).isEmpty())
    }

    private fun access(h: Int, m: Int, kind: pt.escolapais.core.model.AccessKind) = pt.escolapais.core.model.SchoolAccessEvent(
        Source.INOVAR, day.atTime(h, m).atZone(SCHOOL_ZONE).toInstant(), kind,
    )

    @Test fun `access notifies only new events after silent baseline and only when enabled`() {
        val on = prefs.copy(accessStudents = setOf("s1"))
        val IN = pt.escolapais.core.model.AccessKind.IN
        val OUT = pt.escolapais.core.model.AccessKind.OUT
        val base = NotificationPlanner.plan(listOf(StudentData(ana, access = listOf(access(8, 12, IN)))), on, day.atTime(9, 0), emptySet())
        assertTrue(base.drafts.isEmpty())
        val next = NotificationPlanner.plan(
            listOf(StudentData(ana, access = listOf(access(8, 12, IN), access(13, 20, OUT)))), on, day.atTime(14, 0), base.seen,
        )
        val d = next.drafts.single()
        assertEquals(NotifKind.ACCESS_OUT, d.kind)
        assertEquals("13:20", d.detail)
        val off = NotificationPlanner.plan(listOf(StudentData(ana, access = listOf(access(13, 20, OUT)))), prefs, day.atTime(14, 0), base.seen)
        assertTrue(off.drafts.isEmpty())
    }

    @Test fun `low balance notifies once and re-arms`() {
        val on = prefs.copy(lowBalance = true)
        fun acc(c: Long) = listOf(pt.escolapais.core.model.CardAccount(Source.INOVAR, "Normal", c))
        val low = NotificationPlanner.plan(listOf(StudentData(ana, cardAccounts = acc(250))), on, day.atTime(9, 0), emptySet())
        assertEquals(NotifKind.LOW_BALANCE, low.drafts.single().kind)
        assertTrue(NotificationPlanner.plan(listOf(StudentData(ana, cardAccounts = acc(200))), on, day.atTime(9, 0), low.seen).drafts.isEmpty())
        val ok = NotificationPlanner.plan(listOf(StudentData(ana, cardAccounts = acc(900))), on, day.atTime(9, 0), low.seen)
        assertEquals(1, NotificationPlanner.plan(listOf(StudentData(ana, cardAccounts = acc(100))), on, day.atTime(9, 0), ok.seen).drafts.size)
    }
}
