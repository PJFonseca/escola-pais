package pt.escolapais.app.ui.school

import pt.escolapais.app.ui.common.ScheduleLine
import pt.escolapais.app.ui.common.scheduleOf
import pt.escolapais.core.model.AgendaEvent
import java.time.LocalDate

/** Um dia da agenda com pelo menos uma linha (aula ou teste). */
data class AgendaDay(val date: LocalDate, val lines: List<ScheduleLine>)

/** Dias com aulas/testes, por ordem; fins de semana, feriados e dias vazios não aparecem. */
fun agendaDays(events: List<AgendaEvent>): List<AgendaDay> =
    events.map { it.date }.distinct().sorted()
        .map { AgendaDay(it, scheduleOf(events, it)) }
        .filter { it.lines.isNotEmpty() }

enum class DayRelation { TODAY, TOMORROW, OTHER }

fun dayRelation(date: LocalDate, today: LocalDate): DayRelation = when (date) {
    today -> DayRelation.TODAY
    today.plusDays(1) -> DayRelation.TOMORROW
    else -> DayRelation.OTHER
}

/** Dia onde a agenda abre: hoje se tiver aulas, senão o próximo dia com aulas (fim de semana/feriado); sem futuro, o último. */
fun initialAgendaDay(days: List<AgendaDay>, today: LocalDate): LocalDate? =
    days.firstOrNull { it.date >= today }?.date ?: days.lastOrNull()?.date

/** Dia onde a agenda deve estar: o pedido (toque no mês) se existir, senão o primeiro com aulas desde esse dia. */
fun agendaDayAtOrAfter(days: List<AgendaDay>, day: LocalDate): LocalDate? =
    days.firstOrNull { it.date >= day }?.date ?: days.lastOrNull()?.date

sealed interface AgendaItem {
    data class WeekLabel(val monday: LocalDate) : AgendaItem
    data class Header(val date: LocalDate) : AgendaItem
    data class Lesson(val date: LocalDate, val index: Int, val line: ScheduleLine) : AgendaItem
}

/** Lista plana para a LazyColumn: etiqueta de semana, cabeçalho do dia, aulas. */
fun agendaItems(days: List<AgendaDay>): List<AgendaItem> = buildList {
    var week: LocalDate? = null
    days.forEach { d ->
        val monday = currentWeekStart(d.date)
        if (monday != week) { add(AgendaItem.WeekLabel(monday)); week = monday }
        add(AgendaItem.Header(d.date))
        d.lines.forEachIndexed { i, l -> add(AgendaItem.Lesson(d.date, i, l)) }
    }
}

/**
 * Índice, na lista de [agendaItems], do CABEÇALHO do dia [day] (não da etiqueta da semana: essa pertence à secção do dia
 * anterior e, com cabeçalhos fixos, mostraria o cabeçalho da sexta-feira anterior no topo).
 */
fun agendaHeaderIndex(items: List<AgendaItem>, day: LocalDate?): Int? =
    day?.let { d -> items.indexOfFirst { it is AgendaItem.Header && it.date == d }.takeIf { it >= 0 } }
