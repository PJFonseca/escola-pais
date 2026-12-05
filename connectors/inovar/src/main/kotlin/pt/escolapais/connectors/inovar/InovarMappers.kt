package pt.escolapais.connectors.inovar

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import pt.escolapais.core.model.AbsenceRecord
import pt.escolapais.core.model.AbsenceSummary
import pt.escolapais.core.model.AgendaEvent
import pt.escolapais.core.model.AgendaEventKind
import pt.escolapais.core.model.BehaviorRecord
import pt.escolapais.core.model.Evaluation
import pt.escolapais.core.model.Grade
import pt.escolapais.core.model.ImportantDate
import pt.escolapais.core.model.LessonAbsence
import pt.escolapais.core.model.Message
import pt.escolapais.core.model.AssessmentKind
import pt.escolapais.core.model.PeriodAssessment
import pt.escolapais.core.model.SubjectGrade
import pt.escolapais.core.model.MessageKind
import pt.escolapais.core.model.Source

// Conversão JSON do Inovar -> modelo do core. Itens que não são objetos são ignorados.

private fun List<JsonElement>.objects(): List<JsonObject> = mapNotNull { it.obj() }

internal fun mapAgenda(json: JsonElement): List<AgendaEvent> = json.list("Eventos", "eventos", "Agenda").objects().mapNotNull { o ->
    val start = parseInstant(o.str("Inicio", "inicio")) ?: return@mapNotNull null
    val end = parseInstant(o.str("Termo", "termo", "Fim")) ?: start
    val kind = when (o.int("Fonte", "fonte")) {
        3 -> AgendaEventKind.LESSON
        1 -> AgendaEventKind.TEST
        else -> AgendaEventKind.OTHER
    }
    val absence = if (o.bool("TemFalta") == true) LessonAbsence(
        type = o.str("TipoFalta"),
        description = o.str("DescricaoFalta", "DetalheFaltas"),
        justified = null,
        unjustifiable = o.bool("TemFaltaInjustificavel") == true,
    ) else null
    AgendaEvent(
        source = Source.INOVAR, kind = kind, start = start, end = end,
        subject = o.str("Disciplina"), teacher = o.str("Professor"),
        title = o.str("Titulo"), details = htmlToText(o.str("Informacao")),
        absence = absence, externalId = o.str("Id", "ID", "EventoId"),
    )
}.sortedBy { it.start }

/**
 * Agenda completa (formato por confirmar). Aceita um array de eventos, `{Eventos:[...]}` ou eventos agrupados por dia
 * (`[{Data, Eventos:[...]}]`): procura, em profundidade, objetos com `Inicio`. Duplicados (mesmo Id/início/disciplina)
 * são fundidos.
 */
internal fun mapAgendaFull(json: JsonElement): List<AgendaEvent> {
    val items = mutableListOf<JsonObject>()
    fun walk(e: JsonElement, depth: Int) {
        if (depth > 6) return
        when (e) {
            is kotlinx.serialization.json.JsonArray -> e.forEach { walk(it, depth + 1) }
            is JsonObject -> if (e.field("Inicio", "inicio") != null) items += e else e.values.forEach { walk(it, depth + 1) }
            else -> Unit
        }
    }
    walk(json, 0)
    return mapAgenda(kotlinx.serialization.json.JsonArray(items))
        .distinctBy { listOf(it.externalId, it.start, it.end, it.subject, it.kind) }
}

internal fun mapAbsenceSummary(json: JsonElement): List<AbsenceSummary> = json.list("Disciplinas").objects().map { o ->
    val other = listOf("TPC", "RI", "RJ").mapNotNull { k -> o.int(k)?.let { k to it } }.toMap()
    AbsenceSummary(
        source = Source.INOVAR,
        subject = o.str("NomeDisciplina", "Disciplina", "Nome") ?: "—",
        subjectId = o.str("DisciplinaId", "IdDisciplina"),
        unjustified = o.int("FI") ?: 0, justified = o.int("FJ") ?: 0,
        missingMaterial = o.int("FM") ?: 0, disciplinary = o.int("FD") ?: 0, lateness = o.int("FP") ?: 0,
        limit = o.int("MI") ?: o.int("MX"),
        other = other,
    )
}

internal fun mapAbsenceHistory(json: JsonElement): List<AbsenceRecord> = json.list("Faltas", "faltas").objects().mapNotNull { o ->
    // "Inicio" vem em UTC: converter para o dia em Lisboa (take(10) daria o dia errado perto da meia-noite).
    val date = parseDate(o.str("Data", "DataFalta"))
        ?: parseInstant(o.str("Inicio"))?.atZone(pt.escolapais.core.model.SCHOOL_ZONE)?.toLocalDate()
        ?: return@mapNotNull null
    AbsenceRecord(
        source = Source.INOVAR, date = date,
        subject = o.str("NomeDisciplina", "Disciplina"),
        type = o.str("TipoFalta", "Tipo"),
        description = o.str("DescricaoFalta", "Descricao", "Motivo"),
        justified = o.bool("Justificada", "Justificado", "EstaJustificada"),
    )
}.sortedByDescending { it.date }

private val GRADE_TERMS = listOf("P1", "P2", "P3", "S1", "S2", "T1", "T2", "T3", "T4", "CIF", "Ex1", "Ex2", "NF")

internal fun mapEvaluations(json: JsonElement): List<Evaluation> = json.list("Disciplinas", "Avaliacoes").objects().map { o ->
    Evaluation(
        source = Source.INOVAR,
        subject = o.str("NomeDisciplina", "Disciplina", "Nome") ?: "—",
        grades = GRADE_TERMS.mapNotNull { t -> o.str(t)?.let { Grade(t, it) } },
        status = o.str("Situacao"),
    )
}

internal fun mapBehavior(json: JsonElement): List<BehaviorRecord> = json.list("Comportamentos").objects().map { o ->
    BehaviorRecord(
        source = Source.INOVAR,
        date = parseDate(o.str("Data", "DataOcorrencia")),
        subject = o.str("NomeDisciplina", "Disciplina"),
        category = o.str("Tipo", "TipoOcorrencia", "Categoria"),
        description = htmlToText(o.str("Descricao", "Observacoes", "Ocorrencia")) ?: "—",
        teacher = o.str("Professor", "NomeProfessor"),
    )
}.sortedByDescending { it.date }

internal fun mapDates(json: JsonElement): List<ImportantDate> = json.list("Datas").objects().mapNotNull { o ->
    val date = parseDate(o.str("Data")) ?: return@mapNotNull null
    ImportantDate(Source.INOVAR, date, o.str("Descricao") ?: return@mapNotNull null, o.str("GroupId"))
}.sortedBy { it.date }

internal fun mapNotices(json: JsonElement): List<Message> = mapMessages(json, MessageKind.NOTICE)

internal fun mapMessages(json: JsonElement, kind: MessageKind): List<Message> = json.list("Mensagens", "Avisos").objects().mapIndexed { i, o ->
    val title = o.str("Assunto", "Titulo", "Titulo_Aviso")
    val body = htmlToText(o.str("Texto", "Mensagem", "Descricao", "Conteudo", "Corpo"))
    Message(
        source = Source.INOVAR, kind = kind,
        externalId = o.str("Id", "ID", "MensagemId", "AvisoId") ?: "${kind.name}-$i",
        title = title ?: body?.lineSequence()?.first()?.take(80) ?: "(sem assunto)",
        body = body,
        sender = o.str("Remetente", "De", "Autor", "NomeRemetente"),
        sentAt = parseInstant(o.str("Data", "DataEnvio", "DataHora")) ?: parseDate(o.str("Data", "DataEnvio"))
            ?.atStartOfDay(pt.escolapais.core.model.SCHOOL_ZONE)?.toInstant(),
        read = o.bool("Lida", "Lido", "Vista") ?: (kind == MessageKind.NOTICE),
    )
}.sortedByDescending { it.sentAt }

internal data class PeriodRef(val id: String, val name: String, val order: Int)

/** `[{Id:"379", numPeriodo:"1", Designacao:"1.ª Intercalar (1.º Semestre)"}]` (valores como texto). */
internal fun mapPeriods(json: JsonElement): List<PeriodRef> = json.list("Periodos", "periodos").objects().mapNotNull { o ->
    val id = o.str("Id", "id") ?: return@mapNotNull null
    PeriodRef(id, o.str("Designacao", "designacao") ?: "Período $id", o.int("numPeriodo", "NumPeriodo") ?: 0)
}

/** `{Disciplinas:[{Nome, Nota, DescricaoNota, Sintese, ...}], Apreciacao, Medidas}`; disciplinas sem nota ficam com `grade = null`. */
internal fun mapPeriodAssessment(json: JsonElement, period: PeriodRef, kind: AssessmentKind): PeriodAssessment {
    val obj = json as? JsonObject
    return PeriodAssessment(
        source = Source.INOVAR, periodId = period.id, periodName = period.name, kind = kind, order = period.order,
        grades = json.list("Disciplinas").objects().map { o ->
            SubjectGrade(
                subject = o.str("Nome", "NomeDisciplina", "Disciplina") ?: "—",
                grade = o.str("Nota"), gradeDescription = o.str("DescricaoNota"),
                teacherNote = htmlToText(o.str("Sintese")),
            )
        },
        appreciation = htmlToText(obj?.str("Apreciacao")), measures = htmlToText(obj?.str("Medidas")),
    )
}
