package pt.escolapais.app.ui.common

import pt.escolapais.core.model.AgendaEvent
import pt.escolapais.core.model.LessonAbsence
import java.time.Instant
import java.time.LocalDate

/** Uma linha do horário: tempo letivo, com o teste e a falta que lhe correspondem (se houver). */
data class ScheduleLine(
    val start: Instant,
    val end: Instant,
    val subject: String?,
    val teacher: String?,
    val test: AgendaEvent?,
    val absence: LessonAbsence?,
    val isLesson: Boolean,
) {
    val hasTest: Boolean get() = test != null
}

/**
 * Junta aulas e testes de um dia: um teste que coincide no tempo com uma aula passa a ser uma marca nessa aula;
 * os outros testes/eventos aparecem como linhas próprias. Ordenado por início.
 */
fun scheduleOf(events: List<AgendaEvent>, date: LocalDate): List<ScheduleLine> {
    val day = events.filter { it.date == date }
    val lessons = day.filter { it.isLesson }
    val others = day.filterNot { it.isLesson }
    val usedTests = mutableSetOf<AgendaEvent>()
    val lessonLines = lessons
        .filter { it.subject != null || it.teacher != null || it.absence != null || others.any { t -> it.start < t.end && it.end > t.start } }
        .map { lesson ->
        val test = others.firstOrNull { it.isTest && it.start < lesson.end && it.end > lesson.start }
        if (test != null) usedTests += test
        ScheduleLine(lesson.start, lesson.end, lesson.subject, lesson.teacher, test, lesson.absence, true)
    }
    val extra = others.filterNot { it in usedTests }.map {
        ScheduleLine(
            it.start, it.end, it.subject ?: it.title, it.teacher,
            test = if (it.isTest) it else null, absence = it.absence, isLesson = false,
        )
    }
    return (lessonLines + extra).sortedBy { it.start }
}
