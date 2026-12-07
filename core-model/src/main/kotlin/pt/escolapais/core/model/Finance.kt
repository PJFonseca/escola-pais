@file:UseSerializers(LocalDateSerializer::class)

package pt.escolapais.core.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.UseSerializers
import pt.escolapais.core.serialization.LocalDateSerializer
import java.time.LocalDate

/** Saldo do educando (SIGA `GET_UserBalance` / `CalendarGeneric.Balance`). */
@Serializable
data class Balance(
    val source: Source,
    val total: Money,
    val reserved: Money? = null,
    val available: Money? = null,
    val hasWallet: Boolean = false,
)

@Serializable
enum class InvoiceStatus { PAID, PENDING, OVERDUE, CANCELLED, UNKNOWN }

/** Referência de pagamento (Multibanco, Payshop, ...). */
@Serializable
data class PaymentReference(
    val method: String,
    val entity: String? = null,
    val reference: String,
    val amount: Money? = null,
    val dueDate: LocalDate? = null,
)

/** Fatura (SIGA `GET_Faturas` → `Documento[]`). */
@Serializable
data class Invoice(
    val source: Source,
    val externalId: String,
    /** Número/código do documento (SIGA `Codigo`). */
    val number: String,
    val issueDate: LocalDate? = null,
    val dueDate: LocalDate? = null,
    val paidDate: LocalDate? = null,
    val billingPeriod: DateRange? = null,
    val total: Money,
    val amountDue: Money? = null,
    val status: InvoiceStatus = InvoiceStatus.UNKNOWN,
    /** Estado tal como a plataforma o mostra (para a UI quando [status] é UNKNOWN). */
    val statusLabel: String? = null,
    val paymentMethod: String? = null,
    val references: List<PaymentReference> = emptyList(),
    /** Linhas/descrição resumida (ex.: "Refeições — novembro"). */
    val lines: List<String> = emptyList(),
    /** Descrição do documento (SIGA `Descricao`). */
    val description: String? = null,
    /** Identificador do documento (SIGA `IdComprovativoHeader`); ver `SigaConnector.invoiceDocument`. */
    val receiptId: String? = null,
)
