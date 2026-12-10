package pt.escolapais.connectors.siga

import pt.escolapais.core.model.Money
import pt.escolapais.core.model.PaymentReference
import java.io.ByteArrayOutputStream
import java.time.LocalDate
import java.util.zip.Inflater

/**
 * PDF da fatura SIGA (relatório `IdReport=403`, `RdlcToOutput.aspx`). As faturas por pagar trazem o bloco
 * "Pagamento na rede de multibancos" com `Entidade:`, entidade, referência, `Montante:`, valor, por esta ordem, como
 * literais `Tj` em streams FlateDecode (fonte WinAnsi). O rótulo "Referência:" vem numa fonte CID e não aparece como
 * texto, por isso a referência é o 2.º número entre `Entidade:` e `Montante:`. Faturas pagas não têm o bloco.
 */
internal object SigaInvoicePdf {

    /** Referência Multibanco da fatura, ou `null` se o PDF não a tiver (fatura paga, formato diferente). */
    fun paymentReference(pdf: ByteArray, dueDate: LocalDate? = null): PaymentReference? {
        val texts = textLiterals(pdf).map { it.trim() }
        val e = texts.indexOfFirst { it.startsWith("Entidade", ignoreCase = true) }.takeIf { it >= 0 } ?: return null
        val m = texts.indexOfFirst { it.startsWith("Montante", ignoreCase = true) }.takeIf { it > e } ?: return null
        // Entre os dois rótulos: entidade e referência (o rótulo "Referência:" vem noutra fonte, nem sempre como texto).
        val numbers = texts.subList(e + 1, m).filter { t -> t.isNotEmpty() && t.all { it.isDigit() || it == ' ' } }
            .map { t -> t.filter(Char::isDigit) }
        val entity = numbers.firstOrNull()?.takeIf { it.length in 5..6 } ?: return null
        val reference = numbers.getOrNull(1)?.takeIf { it.length in 9..15 } ?: return null
        val amount = texts.getOrNull(m + 1)?.let { AMOUNT.find(it)?.value }
            ?.let { runCatching { Money.ofEuros(it) }.getOrNull() }
        return PaymentReference("Multibanco", entity, reference, amount, dueDate)
    }

    /** Literais `( … ) Tj` de todas as streams (descomprimidas quando FlateDecode), pela ordem em que aparecem. */
    fun textLiterals(pdf: ByteArray): List<String> {
        val out = mutableListOf<String>()
        var from = 0
        while (true) {
            val s = indexOf(pdf, STREAM, from).takeIf { it >= 0 } ?: break
            var start = s + STREAM.size
            if (start < pdf.size && pdf[start] == '\r'.code.toByte()) start++
            if (start < pdf.size && pdf[start] == '\n'.code.toByte()) start++
            val end = indexOf(pdf, ENDSTREAM, start).takeIf { it >= 0 } ?: break
            val raw = pdf.copyOfRange(start, end)
            val content = inflate(raw) ?: raw
            tjLiterals(String(content, Charsets.ISO_8859_1), out)
            from = end + ENDSTREAM.size
        }
        return out
    }

    /** `( … ) Tj` sem regex (streams binárias grandes rebentam a pilha do motor de regex). Aceita parênteses aninhados. */
    private fun tjLiterals(t: String, out: MutableList<String>) {
        var i = t.indexOf('(')
        while (i >= 0) {
            var j = i + 1
            var depth = 1
            while (j < t.length && depth > 0) {
                when (t[j]) {
                    '\\' -> j++
                    '(' -> depth++
                    ')' -> depth--
                }
                j++
            }
            if (depth != 0) return
            var k = j
            while (k < t.length && t[k].isWhitespace()) k++
            if (t.startsWith("Tj", k)) out += unescape(t.substring(i + 1, j - 1))
            i = t.indexOf('(', j)
        }
    }

    private fun inflate(data: ByteArray): ByteArray? = runCatching {
        val inf = Inflater()
        inf.setInput(data)
        val buf = ByteArray(8192)
        val bos = ByteArrayOutputStream()
        while (!inf.finished()) {
            val n = inf.inflate(buf)
            if (n == 0 && (inf.needsInput() || inf.needsDictionary())) break
            bos.write(buf, 0, n)
        }
        inf.end()
        bos.toByteArray().takeIf { it.isNotEmpty() }
    }.getOrNull()

    /** Escapes de literais PDF: `\n \r \t \b \f \( \) \\` e octais `\ddd`. */
    private fun unescape(s: String): String {
        val sb = StringBuilder()
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c != '\\' || i + 1 >= s.length) { sb.append(c); i++; continue }
            val n = s[i + 1]
            when {
                n in '0'..'7' -> {
                    var j = i + 1
                    var v = 0
                    while (j < s.length && j < i + 4 && s[j] in '0'..'7') { v = v * 8 + (s[j] - '0'); j++ }
                    sb.append(v.toChar()); i = j; continue
                }
                n == 'n' -> sb.append('\n')
                n == 'r' -> sb.append('\r')
                n == 't' -> sb.append('\t')
                n == 'b' -> sb.append('\b')
                n == 'f' -> sb.append('\u000C')
                else -> sb.append(n)
            }
            i += 2
        }
        return sb.toString()
    }

    private fun indexOf(h: ByteArray, n: ByteArray, from: Int): Int {
        outer@ for (i in from..h.size - n.size) {
            for (j in n.indices) if (h[i + j] != n[j]) continue@outer
            return i
        }
        return -1
    }

    private val STREAM = "stream".toByteArray()
    private val ENDSTREAM = "endstream".toByteArray()
    private val AMOUNT = Regex("""\d{1,3}(?: \d{3})*,\d{2}|\d+\.\d{2}""")
}
