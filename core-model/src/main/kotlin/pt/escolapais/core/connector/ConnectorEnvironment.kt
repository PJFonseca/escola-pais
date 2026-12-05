package pt.escolapais.core.connector

import pt.escolapais.core.model.SCHOOL_ZONE
import java.time.Clock

/**
 * Contexto comum passado a todos os conectores pela app.
 *
 * @property appVersion versão da app (ex.: "0.1.0"), usada no User-Agent.
 * @property clock relógio injetável (testes: `Clock.fixed(...)`).
 */
data class ConnectorEnvironment(
    val appVersion: String,
    val clock: Clock = Clock.system(SCHOOL_ZONE),
) {
    /** `escola-pais/<versão> (+https://github.com/PJFonseca/escola-pais)` — obrigatório em todos os pedidos HTTP. */
    val userAgent: String get() = userAgent(appVersion)

    companion object {
        const val PROJECT_URL = "https://github.com/PJFonseca/escola-pais"
        fun userAgent(appVersion: String): String = "escola-pais/$appVersion (+$PROJECT_URL)"
    }
}
