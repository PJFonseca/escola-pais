package pt.escolapais.core.model

/**
 * Ficheiro (normalmente PDF) de uma fatura/recibo. Só leitura. [base64] é o conteúdo do ficheiro.
 * Não é guardado em cache nem serializado: só existe o tempo de o abrir.
 */
data class InvoiceDocument(
    val base64: String,
    val fileName: String? = null,
    val mimeType: String? = null,
)
