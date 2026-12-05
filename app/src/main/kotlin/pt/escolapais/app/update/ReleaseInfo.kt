package pt.escolapais.app.update

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** O que o `latest.json` do GitHub Releases diz sobre a versão mais recente. */
@Serializable
data class ReleaseInfo(
    @SerialName("version_code") val versionCode: Int = 0,
    @SerialName("version_name") val versionName: String = "",
    val url: String = "",
    val sha256: String = "",
    val notes: String? = null,
)

/**
 * Regras de aceitação de uma versão publicada. Lógica pura (testável sem Android):
 * um `latest.json` adulterado não consegue mandar descarregar nada que não seja
 * um artefacto de um release do próprio repositório, nem uma versão que não seja mais nova.
 */
object ReleaseRules {
    const val LATEST_URL = "https://github.com/PJFonseca/escola-pais/releases/latest/download/latest.json"
    const val DOWNLOAD_PREFIX = "https://github.com/PJFonseca/escola-pais/releases/download/"
    private val SHA256 = Regex("^[0-9a-f]{64}$")
    private val json = Json { ignoreUnknownKeys = true }

    fun isValidSha256(s: String) = SHA256.matches(s)

    fun isValidUrl(s: String) = s.startsWith(DOWNLOAD_PREFIX) && s.length > DOWNLOAD_PREFIX.length

    /** A versão publicada, se for válida e mais recente que [currentCode]; `null` em tudo o resto (incluindo JSON inválido). */
    fun accept(body: String, currentCode: Int): ReleaseInfo? {
        val rel = runCatching { json.decodeFromString(ReleaseInfo.serializer(), body) }.getOrNull() ?: return null
        return rel.takeIf { it.versionCode > currentCode && isValidUrl(it.url) && isValidSha256(it.sha256) }
    }
}
