package pt.escolapais.connectors.inovar

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneOffset

// Helpers de leitura tolerante do JSON do Inovar (a API não é documentada: campos podem faltar ou mudar de tipo).

internal fun JsonElement?.obj(): JsonObject? = this as? JsonObject

/** Lista: array direto, ou o primeiro array encontrado em [wrapperKeys] dentro de um objeto; `null`/vazio -> lista vazia. */
internal fun JsonElement?.list(vararg wrapperKeys: String): List<JsonElement> = when (this) {
    is JsonArray -> this
    is JsonObject -> wrapperKeys.firstNotNullOfOrNull { k -> this[k] as? JsonArray } ?: emptyList()
    else -> emptyList()
}

internal fun JsonObject.field(vararg keys: String): JsonElement? =
    keys.firstNotNullOfOrNull { k -> this[k]?.takeIf { it !is JsonNull } }

internal fun JsonObject.str(vararg keys: String): String? =
    (field(*keys) as? JsonPrimitive)?.content?.trim()?.takeIf { it.isNotEmpty() }

internal fun JsonObject.int(vararg keys: String): Int? =
    (field(*keys) as? JsonPrimitive)?.content?.trim()?.let { it.toIntOrNull() ?: it.toDoubleOrNull()?.toInt() }

internal fun JsonObject.bool(vararg keys: String): Boolean? =
    (field(*keys) as? JsonPrimitive)?.content?.trim()?.lowercase()?.let {
        when (it) { "true", "1", "s", "sim" -> true; "false", "0", "n", "nao", "não" -> false; else -> null }
    }

/** Aceita "2026-12-05T09:00:00Z", com offset, ou sem zona (assume UTC, como a API documenta). */
internal fun parseInstant(text: String?): Instant? {
    val t = text?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    return runCatching { Instant.parse(t) }.getOrNull()
        ?: runCatching { OffsetDateTime.parse(t).toInstant() }.getOrNull()
        ?: runCatching { LocalDateTime.parse(t).toInstant(ZoneOffset.UTC) }.getOrNull()
}

/** Data a partir de "2026-12-05", "2026-12-05T00:00:00" ou "05/12/2026". */
internal fun parseDate(text: String?): LocalDate? {
    val t = text?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    runCatching { return LocalDate.parse(t.take(10)) }
    return Regex("^(\\d{2})/(\\d{2})/(\\d{4})").find(t)?.let {
        runCatching { LocalDate.of(it.groupValues[3].toInt(), it.groupValues[2].toInt(), it.groupValues[1].toInt()) }.getOrNull()
    }
}

/** HTML -> texto simples (quebras de linha preservadas). */
internal fun htmlToText(html: String?): String? {
    val h = html ?: return null
    val text = h
        .replace(Regex("(?i)<br\\s*/?>|</p>|</div>|</li>"), "\n")
        .replace(Regex("<[^>]+>"), "")
        .replace("&nbsp;", " ").replace("&lt;", "<")
        .replace("&gt;", ">").replace("&quot;", "\"").replace("&#39;", "'").replace("&amp;", "&")
        .replace(Regex("[ \\t]+"), " ")
        .replace(Regex("\\s*\\n\\s*"), "\n")
        .trim()
    return text.ifEmpty { null }
}
internal fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject
