package pt.escolapais.core.model

import kotlinx.serialization.Serializable
import java.time.Instant

@Serializable
enum class AccessKind { IN, OUT }

/**
 * Entrada ou saída da escola (torniquete/porta; SIGE `magic/Acessos/ByUtilizadorID`).
 * @property place texto da porta/local quando a escola o indica.
 */
@Serializable
data class SchoolAccessEvent(
    val source: Source,
    @Serializable(with = pt.escolapais.core.serialization.InstantSerializer::class)
    val at: Instant,
    val kind: AccessKind,
    val place: String? = null,
)

/**
 * Conta do cartão escolar (SIGE `GetContasByUtilizadorID`), ex.: "Normal", "SIGA".
 * @property validUntil validade do cartão (SIGE `validadeCartao`), quando a escola a indica.
 */
@Serializable
data class CardAccount(
    val source: Source,
    val name: String,
    val balanceCents: Long,
    @Serializable(with = pt.escolapais.core.serialization.LocalDateSerializer::class)
    val validUntil: java.time.LocalDate? = null,
)
