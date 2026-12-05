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
