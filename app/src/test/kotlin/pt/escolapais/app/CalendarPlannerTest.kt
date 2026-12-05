package pt.escolapais.app

import pt.escolapais.app.calendar.APP_MARKER
import pt.escolapais.app.calendar.CalendarAction
import pt.escolapais.app.calendar.ExistingEvent
import pt.escolapais.app.calendar.TestEventSpec
import pt.escolapais.app.calendar.TrackKind
import pt.escolapais.app.calendar.Tracked
import pt.escolapais.app.calendar.isEquivalentTest
import pt.escolapais.app.calendar.normalizeText
import pt.escolapais.app.calendar.planCalendarSync
import pt.escolapais.app.calendar.testSpec
import pt.escolapais.core.model.AgendaEvent
import pt.escolapais.core.model.AgendaEventKind
import pt.escolapais.core.model.SCHOOL_ZONE
import pt.escolapais.core.model.Source
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CalendarPlannerTest {
    private val today = LocalDate.of(2026, 12, 7)
    private val day = LocalDate.of(2026, 12, 10)

    private fun at(d: LocalDate, h: Int, m: Int = 0) = d.atTime(h, m).atZone(SCHOOL_ZONE).toInstant()
    private fun ev(kind: AgendaEventKind, d: LocalDate, subject: String?, h: Int = 10, id: String? = null) =
        AgendaEvent(Source.INOVAR, kind, at(d, h), at(d, h + 1), subject = subject, externalId = id)

    private fun spec(key: String = "test|s1|t1", date: LocalDate = day, subject: String? = "Matemática", title: String = "Teste de Matemática — Ana") =
        TestEventSpec(key, "s1", date, title, subject, "d", null, null)

    private fun ours(s: TestEventSpec, id: Long = 7, fp: String = s.fingerprint) =
        Tracked(s.key, s.studentId, s.date.toString(), TrackKind.OURS, id, fp)

    private fun plan(
        desired: List<TestEventSpec>, tracked: List<Tracked> = emptyList(), alive: Set<Long> = emptySet(),
        existing: Map<LocalDate, List<ExistingEvent>> = emptyMap(),
        coverage: Map<String, ClosedRange<LocalDate>> = mapOf("s1" to today.minusDays(60)..today.plusDays(200)),
    ) = planCalendarSync(desired, tracked, coverage, alive, today) { existing[it].orEmpty() }

    // ----- Correspondência -----

    @Test
    fun `normaliza acentos, maiusculas e pontuacao`() {
        assertEquals("avaliacao de matematica", normalizeText("  Avaliação, de MATEMÁTICA! "))
    }

    @Test
    fun `evento equivalente precisa de disciplina e palavra de avaliacao`() {
        assertTrue(isEquivalentTest("Teste de matematica", "Matemática"))
        assertTrue(isEquivalentTest("FICHA DE AVALIAÇÃO - Matemática 7ºA", "Matemática"))
        assertTrue(isEquivalentTest("Avaliação Matemática", "Matemática"))
        assertFalse(isEquivalentTest("Teste de Português", "Matemática"))
        assertFalse(isEquivalentTest("Aniversário da Matemática", "Matemática"))
        assertTrue(isEquivalentTest("Teste", null)) // sem disciplina conhecida basta a palavra
    }

    // ----- Evento a partir do teste -----

    @Test
    fun `titulo com disciplina e primeiro nome e hora da aula quando existe`() {
        val test = ev(AgendaEventKind.TEST, day, "Matemática", id = "t1")
        val lesson = ev(AgendaEventKind.LESSON, day, "Matemática", h = 10)
        val s = testSpec("s1", "Maria Exemplo Silva", test, listOf(test, lesson))
        assertEquals("Teste de Matemática — Maria", s.title)
        assertFalse(s.allDay)
        assertEquals(lesson.start, s.start)
        assertTrue(s.description.contains(APP_MARKER))
        assertTrue(s.description.contains("Inovar"))
    }

    @Test
    fun `sem aula conhecida o evento e de dia inteiro`() {
        val test = ev(AgendaEventKind.TEST, day, "Matemática", id = "t1")
        val s = testSpec("s1", "Maria", test, listOf(test))
        assertTrue(s.allDay)
        assertNull(s.start)
    }

    // ----- Plano -----

    @Test
    fun `teste novo insere`() {
        val a = plan(listOf(spec()))
        assertIs<CalendarAction.Insert>(a.single())
    }

    @Test
    fun `equivalente de outra origem regista e nunca insere nem altera`() {
        val s = spec()
        val a = plan(listOf(s), existing = mapOf(day to listOf(ExistingEvent(99, "Teste matematica 7A"))))
        val r = assertIs<CalendarAction.Record>(a.single())
        assertEquals(TrackKind.FOREIGN, r.tracked.kind)
        // no ciclo seguinte (registado como alheio) nada acontece, mesmo se o título do teste mudar
        val again = plan(listOf(s.copy(title = "outro")), tracked = listOf(r.tracked))
        assertTrue(again.isEmpty())
    }

    @Test
    fun `os nossos eventos nao contam como equivalentes`() {
        val s = spec()
        val a = plan(listOf(s), existing = mapOf(day to listOf(ExistingEvent(5, "Teste de Matemática — Ana", ours = true))))
        assertIs<CalendarAction.Insert>(a.single())
    }

    @Test
    fun `alterado atualiza, igual nao faz nada`() {
        val s = spec()
        assertTrue(plan(listOf(s), listOf(ours(s)), alive = setOf(7)).isEmpty())
        val changed = s.copy(title = "Teste de Matemática — Ana (novo)")
        val u = assertIs<CalendarAction.Update>(plan(listOf(changed), listOf(ours(s)), alive = setOf(7)).single())
        assertEquals(7, u.eventId)
    }

    @Test
    fun `teste desaparecido apaga so o nosso e futuro`() {
        val s = spec()
        val d = assertIs<CalendarAction.Delete>(plan(emptyList(), listOf(ours(s)), alive = setOf(7)).single())
        assertEquals(7L, d.tracked.eventId)
        // passado: fica
        val past = spec("test|s1|old", today.minusDays(5))
        assertTrue(plan(emptyList(), listOf(ours(past, 8)), alive = setOf(8)).isEmpty())
        // alheio desaparecido: só esquece o registo
        val foreign = Tracked("k", "s1", day.toString(), TrackKind.FOREIGN, 99)
        assertIs<CalendarAction.Forget>(plan(emptyList(), listOf(foreign)).single())
    }

    @Test
    fun `agenda nao lida ou fora da cobertura nao apaga nada`() {
        val s = spec()
        assertTrue(plan(emptyList(), listOf(ours(s)), alive = setOf(7), coverage = emptyMap()).isEmpty())
        assertTrue(plan(emptyList(), listOf(ours(s)), alive = setOf(7), coverage = mapOf("s1" to today..today.plusDays(1))).isEmpty())
    }

    @Test
    fun `evento nosso apagado pelo utilizador nao e recriado`() {
        val s = spec()
        val r = assertIs<CalendarAction.Record>(plan(listOf(s), listOf(ours(s)), alive = emptySet()).single())
        assertEquals(TrackKind.DISMISSED, r.tracked.kind)
        assertTrue(plan(listOf(s), listOf(r.tracked)).isEmpty())
    }

    @Test
    fun `tempo sem disciplina e escondido do horario`() {
        val empty = ev(AgendaEventKind.LESSON, day, null, h = 12)
        val math = ev(AgendaEventKind.LESSON, day, "Matemática", h = 10)
        val lines = pt.escolapais.app.ui.common.scheduleOf(listOf(empty, math), day)
        assertEquals(listOf("Matemática"), lines.map { it.subject })
    }
}
