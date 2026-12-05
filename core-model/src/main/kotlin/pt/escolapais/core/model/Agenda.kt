@file:UseSerializers(InstantSerializer::class)

package pt.escolapais.core.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.UseSerializers
import pt.escolapais.core.serialization.InstantSerializer
import java.time.Instant
import java.time.LocalDate

@Serializable
enum class AgendaEventKind {
    /** Tempo letivo do horário (Inovar `Fonte = 3`). */
    LESSON,

    /** Teste / momento de avaliação marcado (Inovar `Fonte = 1`). */
    TEST,

    /** Outro tipo de evento (visita de estudo, reunião, ...) ou `Fonte` desconhecida. */
    OTHER,
}

/** Falta registada num tempo letivo. */
@Serializable
data class LessonAbsence(
    /** Código/tipo da falta tal como a plataforma o dá (ex.: "FI", "Injustificada"). */
    val type: String? = null,
    val description: String? = null,
    val justified: Boolean? = null,
    /** A plataforma indica que esta falta não pode ser justificada. */
    val unjustifiable: Boolean = false,
)

/**
 * Evento da agenda/horário: uma aula ([AgendaEventKind.LESSON]) ou um teste ([AgendaEventKind.TEST]).
 * Horas em [Instant] (UTC); converter com [SCHOOL_ZONE] para mostrar.
 */
@Serializable
data class AgendaEvent(
    val source: Source,
    val kind: AgendaEventKind,
    val start: Instant,
    val end: Instant,
    val subject: String? = null,
    val teacher: String? = null,
    val title: String? = null,
    val details: String? = null,
    /** Falta marcada neste tempo, se houver. */
    val absence: LessonAbsence? = null,
    /** Id do evento na plataforma, se existir (para deduplicação). */
    val externalId: String? = null,
) {
    val isLesson: Boolean get() = kind == AgendaEventKind.LESSON
    val isTest: Boolean get() = kind == AgendaEventKind.TEST
    val hasAbsence: Boolean get() = absence != null
    val date: LocalDate get() = start.atZone(SCHOOL_ZONE).toLocalDate()
}

/** Alias semântico: uma aula é um [AgendaEvent] com `kind == LESSON`. */
typealias Lesson = AgendaEvent

/** Data importante do calendário escolar (início/fim de período, interrupções, ...). Inovar `infos/datas`. */
@Serializable
data class ImportantDate(
    val source: Source,
    @Serializable(with = pt.escolapais.core.serialization.LocalDateSerializer::class)
    val date: LocalDate,
    val description: String,
    /** Agrupamento opcional (Inovar `GroupId`). */
    val group: String? = null,
)
