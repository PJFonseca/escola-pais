package pt.escolapais.app

import pt.escolapais.app.ui.school.*
import pt.escolapais.core.model.*
import java.time.LocalDate
import java.time.ZonedDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class EventsModelTest {
    private fun at(d: String, h: Int, m: Int) = ZonedDateTime.of(LocalDate.parse(d).atTime(h, m), SCHOOL_ZONE).toInstant()
    private fun ev(kind: AgendaEventKind, d: String, h1: Int, m1: Int, h2: Int, m2: Int, subject: String? = null, title: String? = null) =
        AgendaEvent(Source.INOVAR, kind, at(d, h1, m1), at(d, h2, m2), subject = subject, title = title)

    @Test
    fun `junta tempos seguidos do mesmo teste e so os marcados`() {
        val agenda = listOf(
            ev(AgendaEventKind.LESSON, "2026-12-14", 8, 0, 8, 45, "Matemática"),
            ev(AgendaEventKind.TEST, "2026-12-14", 10, 5, 10, 50, "Matemática"),
            ev(AgendaEventKind.TEST, "2026-12-14", 10, 50, 11, 35, "Matemática"),
            ev(AgendaEventKind.TEST, "2026-12-15", 10, 5, 10, 50, "Inglês"),
            ev(AgendaEventKind.TEST, "2026-12-15", 11, 35, 12, 20, "Inglês"),
        )
        val r = schoolEvents(agenda, emptyList())
        assertEquals(3, r.size)
        assertEquals(at("2026-12-14", 11, 35), r[0].end)
        assertEquals(at("2026-12-14", 10, 5), r[0].start)
        assertEquals(at("2026-12-15", 10, 50), r[1].end)
    }

    @Test
    fun `mistura fontes por ordem e tipos`() {
        val agenda = listOf(
            ev(AgendaEventKind.OTHER, "2026-12-20", 9, 0, 17, 0, title = "Visita de estudo"),
            ev(AgendaEventKind.OTHER, "2026-12-21", 9, 0, 10, 0),
            ev(AgendaEventKind.TEST, "2026-12-18", 9, 0, 9, 45, "Física"),
        )
        val dates = listOf(ImportantDate(Source.INOVAR, LocalDate.parse("2026-12-19"), "Fim do 1.º período"))
        val r = schoolEvents(agenda, dates)
        assertEquals(listOf(EventType.TEST, EventType.DATE, EventType.ACTIVITY, EventType.OTHER), r.map { it.type })
        assertEquals("Visita de estudo", r[2].title)
        assertNull(r[1].start)
    }

    @Test
    fun `passados mais recentes primeiro e contagem a 7 dias`() {
        val today = LocalDate.parse("2026-12-10")
        val dates = listOf("2026-12-01", "2026-12-05", "2026-12-10", "2026-12-16", "2026-12-17")
            .map { ImportantDate(Source.INOVAR, LocalDate.parse(it), "x") }
        val all = schoolEvents(emptyList(), dates)
        val (up, past) = splitEvents(all, today)
        assertEquals(3, up.size)
        assertEquals(LocalDate.parse("2026-12-05"), past.first().date)
        assertEquals(2, eventsWithin(all, today))
    }

    @Test
    fun `semanas e etiquetas relativas`() {
        val today = LocalDate.parse("2026-12-10") // quinta
        val dates = listOf("2026-12-11", "2026-12-14", "2027-01-05").map { ImportantDate(Source.INOVAR, LocalDate.parse(it), "x") }
        val weeks = groupByWeek(schoolEvents(emptyList(), dates))
        assertEquals(listOf(WeekRelation.THIS, WeekRelation.NEXT, WeekRelation.OTHER), weeks.map { it.relation(today) })
        assertEquals(RelativeLabel.Today, relativeLabel(today, today))
        assertEquals(RelativeLabel.Tomorrow, relativeLabel(today.plusDays(1), today))
        assertEquals(RelativeLabel.Days(3), relativeLabel(today.plusDays(3), today))
        assertEquals(RelativeLabel.Weeks(2), relativeLabel(today.plusDays(14), today))
        assertNull(relativeLabel(today.minusDays(1), today))
    }
}
