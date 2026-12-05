package pt.escolapais.app.ui.common

import pt.escolapais.core.model.Source
import pt.escolapais.core.repository.Aggregate
import pt.escolapais.core.result.ConnectorError

/**
 * Estado de uma secção de dados (um cartão ou um separador). Cada secção falha de forma independente.
 */
sealed interface Section<out T> {
    data object Loading : Section<Nothing>

    /** Dados (possivelmente vazios) e falhas visíveis de plataformas que não responderam. [stale] = dados antigos. */
    data class Content<T>(
        val items: List<T>,
        val failures: Map<Source, ConnectorError> = emptyMap(),
        val stale: Boolean = false,
    ) : Section<T>

    /** A escola/câmara desativou esta funcionalidade. Não é erro nem pede novo login. */
    data object Unavailable : Section<Nothing>

    /** Sem dados e com erro. */
    data class Failed(val failures: Map<Source, ConnectorError>) : Section<Nothing>
}

fun <T> Aggregate<T>.toSection(): Section<T> = when {
    notAvailableAnywhere -> Section.Unavailable
    items.isEmpty() && visibleFailures.isNotEmpty() -> Section.Failed(visibleFailures)
    else -> Section.Content(items, visibleFailures)
}

/**
 * Atualização que falhou por rede mantém os dados anteriores (marcados como antigos) em vez de os apagar.
 */
fun <T> Section<T>.refreshedWith(fresh: Section<T>): Section<T> =
    if (fresh is Section.Failed && this is Section.Content && fresh.failures.values.all { it.isNetwork() }) {
        copy(failures = fresh.failures, stale = true)
    } else {
        fresh
    }

fun <T> Section<T>.itemsOrEmpty(): List<T> = (this as? Section.Content)?.items.orEmpty()

fun Section<*>.failuresOrEmpty(): Map<Source, ConnectorError> = when (this) {
    is Section.Content -> failures
    is Section.Failed -> failures
    else -> emptyMap()
}

val Section<*>.isLoading: Boolean get() = this is Section.Loading

/** Erro de rede (sem ligação ou portal indisponível), que justifica "tentar de novo" e mostrar dados guardados. */
fun ConnectorError.isNetwork(): Boolean = this is ConnectorError.Network

/** Sem ligação à internet (sem código HTTP), por oposição a "o portal não responde". */
fun ConnectorError.isOffline(): Boolean = this is ConnectorError.Network && httpCode == null
