@file:UseSerializers(LocalDateSerializer::class)

package pt.escolapais.core.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.UseSerializers
import pt.escolapais.core.serialization.LocalDateSerializer
import java.time.LocalDate

/**
 * Classificação numa disciplina num momento de avaliação.
 * @property term rótulo do momento, como a plataforma o dá: "P1".."P3" (períodos), "S1"/"S2" (semestres),
 *   "T1".."T4", "CIF", "Ex1", "Ex2", "NF".
 * @property value valor como texto ("4", "15", "Satisfaz", "B").
 */
@Serializable
data class Grade(val term: String, val value: String)

/** Avaliações de uma disciplina (Inovar `avaliacao/global/{M}/{T}`). Só inclui [grades] com valor. */
@Serializable
data class Evaluation(
    val source: Source,
    val subject: String,
    val grades: List<Grade>,
    /** Situação final (Inovar `Situacao`), ex.: "Aprovado". */
    val status: String? = null,
) {
    fun grade(term: String): String? = grades.firstOrNull { it.term.equals(term, ignoreCase = true) }?.value
}

/** Ocorrência de comportamento (Inovar `comportamento/{M}/{T}`). */
@Serializable
data class BehaviorRecord(
    val source: Source,
    val date: LocalDate? = null,
    val subject: String? = null,
    val category: String? = null,
    val description: String,
    val teacher: String? = null,
)

/** Tipo de avaliação por período (Inovar "Avaliações intercalares" ou "de fim de período"). */
@Serializable
enum class AssessmentKind { INTERCALAR, FINAL }

/**
 * Classificação de uma disciplina num período.
 * @property grade nota como texto ("B", "MB", "S", "I", "4", "15"); `null` se ainda não há nota.
 * @property gradeDescription descrição da nota ("Bom", "Muito Bom").
 * @property teacherNote síntese/observação escrita pelo professor.
 */
@Serializable
data class SubjectGrade(
    val subject: String,
    val grade: String? = null,
    val gradeDescription: String? = null,
    val teacherNote: String? = null,
)

/** Avaliação de um período (Inovar `sintese/...`): intercalar ou de fim de período. */
@Serializable
data class PeriodAssessment(
    val source: Source,
    val periodId: String,
    /** Designação como a escola a dá, ex.: "1.ª Intercalar (1.º Semestre)". */
    val periodName: String,
    val kind: AssessmentKind,
    /** Número do período (`numPeriodo`), para ordenar; 0 se desconhecido. */
    val order: Int = 0,
    val grades: List<SubjectGrade> = emptyList(),
    val appreciation: String? = null,
    val measures: String? = null,
) {
    /** Pelo menos uma disciplina tem nota. */
    val hasGrades: Boolean get() = grades.any { !it.grade.isNullOrBlank() }

    /** Chave cronológica: maior = mais recente (a avaliação final vem depois da intercalar do mesmo período). */
    val sortKey: Int get() = order * 2 + if (kind == AssessmentKind.FINAL) 1 else 0
}
