package pt.escolapais.connectors.inovar

import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Base64
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/** Chave pública embutida no frontend do Inovar (função `TK()`); não é um segredo. */
private const val FESTMANI_KEY = "0c24b08e-d78b-4d53-96a6-68db2bf2611f"
private val DAY_FORMAT = DateTimeFormatter.ofPattern("yyyyMMdd").withZone(ZoneOffset.UTC)

/** Valor do cabeçalho `X-FESTMANI`: base64(HMAC-SHA256(chave, data UTC "yyyyMMdd")). Muda todos os dias. */
fun inovarFestmani(now: Instant): String {
    val mac = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(FESTMANI_KEY.toByteArray(), "HmacSHA256")) }
    return Base64.getEncoder().encodeToString(mac.doFinal(DAY_FORMAT.format(now).toByteArray()))
}
