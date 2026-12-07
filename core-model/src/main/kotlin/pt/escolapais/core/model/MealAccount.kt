package pt.escolapais.core.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import kotlinx.serialization.json.JsonElement

/**
 * Conta das refeições do educando (SIGA `GET_ConsultaMovimentos`): saldo total e uma linha por serviço/unidade.
 * NÃO é o cartão escolar (esse é o [CardAccount]). Valores em cêntimos.
 * @property raw resposta original (diagnóstico); não é guardada em cache.
 */
@Serializable
data class MealAccount(
    val source: Source,
    val totalBalanceCents: Long,
    val units: List<MealAccountUnit> = emptyList(),
    @Transient val raw: JsonElement? = null,
)

/**
 * Serviço da conta das refeições (SIGA `Unidade[]`).
 * @property tier escalão (`Escalao`). @property mealPriceCents preço por refeição. @property monthlyFeeCents mensalidade.
 * @property estimateCents estimativa de custo mensal. @property balanceCents saldo desta unidade. @property enrolled inscrito.
 */
@Serializable
data class MealAccountUnit(
    val id: Int? = null,
    val description: String,
    val tier: String? = null,
    val mealPriceCents: Long? = null,
    val monthlyFeeCents: Long? = null,
    val estimateCents: Long? = null,
    val balanceCents: Long? = null,
    val enrolled: Boolean = false,
)
