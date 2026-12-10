package pt.escolapais.connectors.siga

import pt.escolapais.core.model.Money
import java.io.ByteArrayOutputStream
import java.time.LocalDate
import java.util.zip.Deflater
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SigaInvoicePdfTest {
    /** PDF mínimo com uma stream FlateDecode, no formato do relatório SIGA (rótulo e valor em `Tj` seguidos). */
    private fun pdf(content: String, compress: Boolean = true): ByteArray {
        val raw = content.toByteArray(Charsets.ISO_8859_1)
        val body = if (!compress) raw else Deflater().run {
            setInput(raw); finish()
            val buf = ByteArray(4096); val out = ByteArrayOutputStream()
            while (!finished()) out.write(buf, 0, deflate(buf))
            end(); out.toByteArray()
        }
        val out = ByteArrayOutputStream()
        out.write("%PDF-1.4\n1 0 obj << /Length ${body.size} /Filter /FlateDecode >>\nstream\r\n".toByteArray())
        out.write(body)
        out.write("\r\nendstream\nendobj\n%%EOF".toByteArray())
        return out.toByteArray()
    }

    private val mbBlock = """
        BT /F9 9.8 Tf 1 0 0 rg 12.3 TL 40.1 700.2 Td (Pagamento na rede de multibancos ou num dos Postos) Tj T* ET
        Q q 40 690 50 10 re W n BT /F9 9.8 Tf 60.1 690.2 Td (Entidade:) Tj T* ET
        Q q 120 690 50 10 re W n BT /F9 9.8 Tf 120.1 690.2 Td (21000) Tj T* ET
        Q q BT (Refer\352ncia:) Tj T* ET Q q BT (123 456 789) Tj T* ET
        Q q BT (Montante:) Tj T* ET Q q BT (26,28 \200) Tj T* ET
    """.trimIndent()

    @Test fun extraiEntidadeReferenciaEMontante() {
        val due = LocalDate.of(2026, 12, 31)
        val ref = SigaInvoicePdf.paymentReference(pdf(mbBlock), due)!!
        assertEquals("21000", ref.entity)
        assertEquals("123456789", ref.reference)
        assertEquals(Money.ofEuros("26.28"), ref.amount)
        assertEquals(due, ref.dueDate)
        assertEquals("Multibanco", ref.method)
    }

    @Test fun streamNaoComprimidaTambemServe() {
        assertEquals("123456789", SigaInvoicePdf.paymentReference(pdf(mbBlock, compress = false))?.reference)
    }

    @Test fun faturaPagaSemBlocoMb() {
        assertNull(SigaInvoicePdf.paymentReference(pdf("""BT (Fatura FT) Tj T* (V\341lido como recibo) Tj ET""")))
    }

    @Test fun lixoNaoRebenta() {
        assertNull(SigaInvoicePdf.paymentReference("not a pdf".toByteArray()))
        assertNull(SigaInvoicePdf.paymentReference(ByteArray(0)))
    }

    @Test fun datasPortuguesasDoGetFaturas() {
        assertEquals(LocalDate.of(2026, 12, 10), SigaConnector.parsePtDate("10-12-2026"))
        assertEquals(LocalDate.of(2026, 12, 31), SigaConnector.parsePtDate("31/12/2026 00:00:00"))
        assertNull(SigaConnector.parsePtDate("01/01/0001 00:00:00"))
        assertNull(SigaConnector.parsePtDate("lixo"))
    }
}
