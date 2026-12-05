package pt.escolapais.connectors.inovar

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Diagnóstico estrutural do SIGE: só NOMES de campos e TIPOS (nunca valores). A app liga [sink] ao `Log.i("SigeShape", ...)`;
 * em testes fica desligado.
 */
object SigeShapeLog {
    @Volatile var sink: ((String) -> Unit)? = null

    internal fun log(message: String) { runCatching { sink?.invoke(message) } }

    private fun type(e: JsonElement) = when (e) {
        is JsonNull -> "Null"
        is JsonArray -> "Array"
        is JsonObject -> "Object"
        is JsonPrimitive -> if (e.isString) "String" else if (e.content == "true" || e.content == "false") "Bool" else "Number"
    }

    /** Ex.: `Object{Data:String, Items:Array[3]<Object{Tipo:Number}>}`. Recursão limitada a 3 níveis. */
    internal fun shape(e: JsonElement, depth: Int = 3): String = when (e) {
        is JsonObject ->
            if (depth <= 0) "Object{...}"
            else "Object{" + e.entries.joinToString(", ") { (k, v) -> "$k:" + shape(v, depth - 1) } + "}"
        is JsonArray ->
            "Array[${e.size}]" + (e.firstOrNull()?.let { "<" + shape(it, depth - 1) + ">" } ?: "")
        else -> type(e)
    }
}
