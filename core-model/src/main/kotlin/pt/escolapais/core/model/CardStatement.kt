package pt.escolapais.core.model

import kotlinx.serialization.Serializable
import java.time.Instant

/**
 * Linha do extrato do cartão NORMAL (Unicard `Movimentos/ByUtilizadorID`), ex.: "Factura Simplificada FS2024/000123",
 * "Carregamento CARR/000045".
 * @property at data e hora do movimento (null se a plataforma não a der).
 * @property operation tipo de operação como vem da plataforma (`Operacao`).
 * @property amountCents valor com sinal (negativo = gasto, positivo = carregamento).
 * @property balanceCents saldo corrido depois do movimento.
 * @property documentId `DocumentoID`: serve para pedir as linhas ([CardStatementLine]) e o PDF.
 */
@Serializable
data class CardStatementEntry(
    val source: Source,
    @Serializable(with = pt.escolapais.core.serialization.InstantSerializer::class)
    val at: Instant? = null,
    val description: String,
    val operation: String? = null,
    val amountCents: Long,
    val balanceCents: Long? = null,
    val documentId: Int? = null,
    val externalId: String? = null,
)

/** Linha de detalhe de um movimento (Unicard `Movimentos/DetalhesByMovimento`): produto, quantidade e valor. */
@Serializable
data class CardStatementLine(
    val source: Source,
    val product: String,
    val quantity: Double? = null,
    val amountCents: Long? = null,
)
