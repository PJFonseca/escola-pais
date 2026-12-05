@file:UseSerializers(LocalDateSerializer::class)

package pt.escolapais.core.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.UseSerializers
import pt.escolapais.core.serialization.LocalDateSerializer
import java.time.LocalDate

/**
 * Resumo de assiduidade de uma disciplina (Inovar `assiduidade/{M}/{T}`).
 * Campos desconhecidos/específicos vão para [other] (ex.: "TPC", "RI", "RJ").
 */
@Serializable
data class AbsenceSummary(
    val source: Source,
    val subject: String,
    val subjectId: String? = null,
    /** `FI` */ val unjustified: Int = 0,
    /** `FJ` */ val justified: Int = 0,
    /** `FM` — falta de material. */ val missingMaterial: Int = 0,
    /** `FD` — disciplinar. */ val disciplinary: Int = 0,
    /** `FP` — pontualidade. */ val lateness: Int = 0,
    /** Limite de faltas injustificadas, se conhecido (`MI`/`MX`). */ val limit: Int? = null,
    val other: Map<String, Int> = emptyMap(),
) {
    val total: Int get() = unjustified + justified + missingMaterial + disciplinary + lateness
}

/** Falta individual (Inovar `faltas/historico` ou `faltas/{M}/{T}/{DisciplinaId}`). */
@Serializable
data class AbsenceRecord(
    val source: Source,
    val date: LocalDate,
    val subject: String? = null,
    val type: String? = null,
    val description: String? = null,
    val justified: Boolean? = null,
)
