package pt.escolapais.app.calendar

import kotlinx.serialization.Serializable
import pt.escolapais.core.model.AgendaEvent
import pt.escolapais.core.model.SCHOOL_ZONE
import java.text.Normalizer
import java.time.Instant
import java.time.LocalDate

/** Marca escrita na descrição dos eventos criados pela app (só eventos com esta marca E registados são alterados). */
const val APP_MARKER = "Criado pela app Escola Pais. Atualiza-se sozinho; as alterações feitas aqui perdem-se."

/** Minúsculas, sem acentos nem pontuação, espaços únicos: "Avaliação de Matemática!" -> "avaliacao de matematica". */
fun normalizeText(text: String): String =
    Normalizer.normalize(text, Normalizer.Form.NFD)
        .replace(Regex("\\p{M}+"), "")
        .lowercase()
        .replace(Regex("[^a-z0-9]+"), " ")
        .trim()

private val TEST_WORDS = listOf("teste", "ficha", "avaliacao", "prova")

/**
 * O evento já existente no calendário é equivalente a este teste? Título (sem acentos/maiúsculas) com a disciplina
 * e uma palavra de avaliação ("teste", "ficha", "avaliação", "prova"). Sem disciplina conhecida, basta a palavra.
 */
fun isEquivalentTest(existingTitle: String, subject: String?): Boolean {
    val t = normalizeText(existingTitle)
    if (TEST_WORDS.none { Regex("\\b$it").containsMatchIn(t) }) return false
    val s = subject?.let(::normalizeText).orEmpty()
    return s.isEmpty() || t.contains(s)
}

/** Teste a pôr no calendário. [start]/[end] `null` = dia inteiro. */
data class TestEventSpec(
    val key: String,
    val studentId: String,
    val date: LocalDate,
    val title: String,
    val subject: String?,
    val description: String,
    val start: Instant?,
    val end: Instant?,
) {
    val allDay: Boolean get() = start == null || end == null

    /** Muda quando algo visível muda (para saber se há que atualizar o evento). */
    val fingerprint: String get() = listOf(title, description, start, end).joinToString("|").hashCode().toString()
}

/** Constrói o evento de um teste: hora da aula da mesma disciplina nesse dia, se existir; senão dia inteiro. */
fun testSpec(studentId: String, studentName: String, test: AgendaEvent, dayEvents: List<AgendaEvent>): TestEventSpec {
    val subject = test.subject ?: test.title
    val first = studentName.trim().substringBefore(' ')
    val title = buildString {
        append(if (subject.isNullOrBlank()) "Teste" else "Teste de $subject")
        if (first.isNotBlank()) append(" — ").append(first)
    }
    val lesson = dayEvents.filter { it.isLesson && it.date == test.date }.let { lessons ->
        lessons.firstOrNull { it.start < test.end && it.end > test.start }
            ?: lessons.firstOrNull { test.subject != null && it.subject?.let(::normalizeText) == normalizeText(test.subject!!) }
    }
    val description = listOfNotNull(
        "Fonte: ${test.source.displayName} (agenda da escola)",
        test.title?.takeIf { it != subject },
        test.details,
        APP_MARKER,
    ).joinToString("\n")
    val key = "test|$studentId|${test.externalId ?: test.start}"
    return TestEventSpec(key, studentId, test.date, title, subject, description, lesson?.start, lesson?.end)
}

@Serializable
enum class TrackKind {
    /** Evento criado pela app: pode ser atualizado e apagado. */
    OURS,

    /** Já existia um equivalente no calendário: nunca se toca nele. */
    FOREIGN,

    /** Evento nosso que o utilizador apagou: não se volta a criar. */
    DISMISSED,
}

@Serializable
data class Tracked(
    val key: String,
    val studentId: String,
    val dateIso: String,
    val kind: TrackKind,
    val eventId: Long? = null,
    val fingerprint: String = "",
) {
    val date: LocalDate get() = LocalDate.parse(dateIso)
}

/** Evento que já está no calendário escolhido. [ours] = criado pela app (registado e com a marca). */
data class ExistingEvent(val id: Long, val title: String, val ours: Boolean = false)

sealed interface CalendarAction {
    data class Insert(val spec: TestEventSpec) : CalendarAction
    data class Update(val spec: TestEventSpec, val eventId: Long) : CalendarAction
    data class Delete(val tracked: Tracked) : CalendarAction

    /** Regista (sem tocar no calendário) que existe um equivalente de outra origem, ou que o utilizador apagou o nosso. */
    data class Record(val tracked: Tracked) : CalendarAction

    /** Esquece um registo (já não há teste). */
    data class Forget(val key: String) : CalendarAction
}

/**
 * Decide, sem tocar no calendário, o que fazer para o calendário refletir os testes.
 * @param desired testes atuais (só dos educandos cuja agenda foi lida com sucesso).
 * @param tracked o que a app já registou.
 * @param coverage por educando, o intervalo de datas que a agenda lida cobre: só aí se pode concluir que um teste desapareceu.
 * @param existingIds ids dos eventos nossos que ainda existem no calendário.
 * @param eventsOn eventos do calendário escolhido num dia (para evitar duplicados).
 */
fun planCalendarSync(
    desired: List<TestEventSpec>,
    tracked: Collection<Tracked>,
    coverage: Map<String, ClosedRange<LocalDate>>,
    existingIds: Set<Long>,
    today: LocalDate,
    eventsOn: (LocalDate) -> List<ExistingEvent>,
): List<CalendarAction> {
    val byKey = tracked.associateBy { it.key }
    val actions = mutableListOf<CalendarAction>()
    for (d in desired) {
        val t = byKey[d.key]
        when {
            t == null -> {
                val twin = eventsOn(d.date).firstOrNull { !it.ours && isEquivalentTest(it.title, d.subject) }
                actions += if (twin != null) {
                    CalendarAction.Record(Tracked(d.key, d.studentId, d.date.toString(), TrackKind.FOREIGN, twin.id))
                } else CalendarAction.Insert(d)
            }
            t.kind != TrackKind.OURS -> Unit
            t.eventId == null || t.eventId !in existingIds ->
                actions += CalendarAction.Record(t.copy(kind = TrackKind.DISMISSED, eventId = null))
            t.fingerprint != d.fingerprint -> actions += CalendarAction.Update(d, t.eventId)
        }
    }
    val wanted = desired.mapTo(HashSet()) { it.key }
    for (t in tracked) {
        if (t.key in wanted) continue
        val range = coverage[t.studentId] ?: continue // agenda não lida: não concluir nada
        if (t.date !in range) continue
        when {
            t.kind == TrackKind.OURS && t.eventId != null && t.date >= today -> actions += CalendarAction.Delete(t)
            t.kind == TrackKind.OURS && t.date >= today -> actions += CalendarAction.Forget(t.key)
            t.kind != TrackKind.OURS -> actions += CalendarAction.Forget(t.key)
        }
    }
    return actions
}

internal val CALENDAR_ZONE = SCHOOL_ZONE
