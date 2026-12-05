package pt.escolapais.app.share

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import pt.escolapais.core.model.Source

/**
 * O que vai dentro do QR2 (JSON compacto, nomes curtos para caber num QR). Contém palavras-passe:
 * nunca é escrito em disco, em logs nem no estado guardado do Compose; [toString] esconde tudo.
 */
@Serializable
data class SharePayload(
    @SerialName("v") val version: Int = 1,
    /** Sessão do QR1 (base64url); o recetor compara com a sua em tempo constante. */
    @SerialName("sid") val sessionId: String,
    @SerialName("t") val createdAtEpochSeconds: Long,
    @SerialName("a") val accounts: List<SharedAccount> = emptyList(),
    @SerialName("st") val students: List<SharedStudent> = emptyList(),
) {
    override fun toString() = "SharePayload(accounts=${accounts.size}, students=${students.size})"
}

@Serializable
data class SharedAccount(
    @SerialName("s") val source: Source,
    /** Inovar: agrupamento como foi escrito. SIGA: `null`. */
    @SerialName("p") val portal: String? = null,
    @SerialName("u") val username: String,
    @SerialName("w") val password: String,
) {
    override fun toString() = "SharedAccount(source=$source)"
}

/** Um educando do emissor: nome escolhido, cor e as ligações às plataformas (por id externo, independente da conta). */
@Serializable
data class SharedStudent(
    @SerialName("n") val displayName: String? = null,
    @SerialName("c") val colorIndex: Int? = null,
    @SerialName("l") val links: List<SharedLink>,
) {
    override fun toString() = "SharedStudent(links=${links.size})"
}

@Serializable
data class SharedLink(@SerialName("s") val source: Source, @SerialName("e") val externalId: String)

object SharePayloadCodec {
    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false; encodeDefaults = false }

    fun encode(payload: SharePayload): ByteArray = json.encodeToString(SharePayload.serializer(), payload).toByteArray()

    fun decode(bytes: ByteArray): SharePayload? =
        runCatching { json.decodeFromString(SharePayload.serializer(), String(bytes)) }.getOrNull()
            ?.takeIf { p -> p.version == 1 && p.accounts.all { it.username.isNotBlank() && it.password.isNotEmpty() } }
}
