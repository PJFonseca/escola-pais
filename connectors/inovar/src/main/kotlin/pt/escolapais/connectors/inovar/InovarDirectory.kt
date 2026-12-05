package pt.escolapais.connectors.inovar

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import pt.escolapais.core.connector.ConnectorEnvironment
import pt.escolapais.core.result.ConnectorError
import pt.escolapais.core.result.ConnectorResult
import java.io.IOException

/** Verificação de um agrupamento Inovar escrito à mão (endpoint público `entidade/escola/nome`, sem login). */
object InovarDirectory {

    /**
     * Pede o nome da escola a `<baseUrl>entidade/escola/nome`. [baseUrl] vem de [InovarConnector.baseUrlFor].
     * Sucesso = nome; falha = [ConnectorError.Unexpected] (não é um Inovar) ou [ConnectorError.Network].
     */
    suspend fun schoolName(env: ConnectorEnvironment, client: OkHttpClient, baseUrl: HttpUrl): ConnectorResult<String> =
        withContext(Dispatchers.IO) {
            val req = Request.Builder()
                .url(baseUrl.newBuilder().addPathSegments("entidade/escola/nome").build())
                .header("User-Agent", env.userAgent)
                .header("Accept", "application/json")
                .header("X-FESTMANI", inovarFestmani(env.clock.instant()))
                .get().build()
            try {
                client.newCall(req).execute().use { r ->
                    if (!r.isSuccessful) {
                        return@use ConnectorResult.failure(
                            if (r.code >= 500 || r.code == 408 || r.code == 429) ConnectorError.Network("Inovar: HTTP ${r.code}", httpCode = r.code)
                            else ConnectorError.Unexpected("Inovar: HTTP ${r.code}"),
                        )
                    }
                    val text = r.body?.string().orEmpty().trim()
                    val name = runCatching { (Json.parseToJsonElement(text) as? JsonPrimitive)?.takeIf { it.isString }?.content }
                        .getOrNull()?.trim()
                    if (name.isNullOrEmpty()) ConnectorResult.failure(ConnectorError.Unexpected("Inovar: resposta inesperada"))
                    else ConnectorResult.success(name)
                }
            } catch (e: IOException) {
                ConnectorResult.failure(ConnectorError.Network(e.message ?: "IO", cause = e))
            }
        }
}
