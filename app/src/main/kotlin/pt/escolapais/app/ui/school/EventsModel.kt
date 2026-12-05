package pt.escolapais.app.ui.school

import pt.escolapais.core.model.AgendaEvent
import pt.escolapais.core.model.ImportantDate
import java.time.Instant
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** Tipo de evento mostrado no separador Eventos. */
enum class EventType { TEST, ACTIVITY, DATE, OTHER }

/**
 * Um evento: tudo o que está na agenda e não é uma aula, mais as datas importantes da escola.
 * [start]/[end] `null` = dia inteiro. [test] = o teste (primeiro tempo, se vários foram juntos) para pôr no calendário.
 */
data class SchoolEvent(
    val type: EventType,
    val date: LocalDate,
    val start: Instant?,
    val end: Instant?,
    val title: String?,
    val info: String?,
    val test: AgendaEvent? = null,
)

private fun AgendaEvent.eventTitle(): String? = (subject ?: title)?.takeIf { it.isNotBlank() }

/** Texto extra: o título quando o assunto é a disciplina (ex.: «Teste de Matemática, prof.»), senão os detalhes. */
private fun AgendaEvent.eventInfo(): String? =
    listOfNotNull(title?.takeIf { subject != null && it != subject }, teacher?.takeIf { subject != null }, details)
        .filter { it.isNotBlank() }.distinct().joinToString(" · ").ifBlank { null }

/**
 * Eventos de todas as fontes por ordem de data e hora (dias inteiros primeiro).
 * Tempos seguidos do mesmo teste (mesma disciplina, mesmo dia, fim = início do seguinte) juntam-se num só, com o intervalo todo;
 * só se juntam tempos marcados como teste.
 */
fun schoolEvents(agenda: List<AgendaEvent>, dates: List<ImportantDate>): List<SchoolEvent> {
    val fromAgenda = agenda.filterNot { it.isLesson }.sortedBy { it.start }.map {
        val type = when {
            it.isTest -> EventType.TEST
            it.eventTitle() != null -> EventType.ACTIVITY
            else -> EventType.OTHER
        }
        SchoolEvent(type, it.date, it.start, it.end, it.eventTitle(), it.eventInfo(), if (it.isTest) it else null)
    }
    val merged = buildList<SchoolEvent> {
        fromAgenda.forEach { e ->
            val prev = lastOrNull()
            if (prev != null && e.type == EventType.TEST && prev.type == EventType.TEST && prev.date == e.date &&
                prev.title == e.title && prev.end != null && e.start != null && !e.start.isAfter(prev.end)
            ) {
                set(lastIndex, prev.copy(end = maxOf(prev.end, e.end!!), info = prev.info ?: e.info))
            } else add(e)
        }
    }
    val fromDates = dates.map { SchoolEvent(EventType.DATE, it.date, null, null, it.description, null) }
    return (merged + fromDates).sortedWith(compareBy<SchoolEvent> { it.date }.thenBy { it.start ?: Instant.MIN })
}

/** Futuros (hoje incluído) por ordem; os anteriores, do mais recente para o mais antigo. */
fun splitEvents(events: List<SchoolEvent>, today: LocalDate): Pair<List<SchoolEvent>, List<SchoolEvent>> {
    val (up, past) = events.partition { !it.date.isBefore(today) }
    return up to past.asReversed()
}

/** Quantos eventos há de hoje até daqui a [days] - 1 dias (inclusive). */
fun eventsWithin(events: List<SchoolEvent>, today: LocalDate, days: Int = 7): Int =
    events.count { !it.date.isBefore(today) && it.date.isBefore(today.plusDays(days.toLong())) }

/** Semana (segunda-feira) e os eventos dela, por ordem. */
data class EventWeek(val monday: LocalDate, val events: List<SchoolEvent>) {
    fun relation(today: LocalDate): WeekRelation = when (ChronoUnit.DAYS.between(currentWeekStart(today), monday)) {
        0L -> WeekRelation.THIS
        7L -> WeekRelation.NEXT
        else -> WeekRelation.OTHER
    }
}

enum class WeekRelation { THIS, NEXT, OTHER }

fun groupByWeek(events: List<SchoolEvent>): List<EventWeek> =
    events.groupBy { currentWeekStart(it.date) }.map { (m, l) -> EventWeek(m, l) }.sortedBy { it.monday }

/** Etiqueta relativa de uma data futura: hoje, amanhã, daqui a N dias (até 6) ou N semanas. `null` se já passou. */
sealed interface RelativeLabel {
    data object Today : RelativeLabel
    data object Tomorrow : RelativeLabel
    data class Days(val n: Int) : RelativeLabel
    data class Weeks(val n: Int) : RelativeLabel
}

fun relativeLabel(date: LocalDate, today: LocalDate): RelativeLabel? {
    val d = ChronoUnit.DAYS.between(today, date).toInt()
    return when {
        d < 0 -> null
        d == 0 -> RelativeLabel.Today
        d == 1 -> RelativeLabel.Tomorrow
        d < 7 -> RelativeLabel.Days(d)
        else -> RelativeLabel.Weeks(d / 7)
    }
}
