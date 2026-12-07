package pt.escolapais.core.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import kotlinx.serialization.json.JsonElement

/**
 * Referência para carregar o cartão (Multibanco/Payshop) que o encarregado paga FORA da app (SIGA `GET_Referencias`,
 * `GET_WalletAccountCollection`). Só leitura: a app nunca executa pagamentos.
 * Todos os campos são opcionais: o formato da resposta não foi confirmado no dispositivo.
 * @property minAmountCents valor mínimo de carregamento, quando indicado.
 * @property raw linha original da plataforma (para diagnóstico); não é guardada em cache.
 */
@Serializable
data class CardTopupReference(
    val source: Source,
    val entity: String? = null,
    val reference: String? = null,
    val minAmountCents: Long? = null,
    val method: String? = null,
    @Transient val raw: JsonElement? = null,
)
