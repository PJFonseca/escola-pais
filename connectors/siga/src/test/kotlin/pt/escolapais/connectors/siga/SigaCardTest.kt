package pt.escolapais.connectors.siga

import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SigaCardTest {
    @Test fun mealAccountMapsRealShape() {
        val json = Json.parseToJsonElement(
            """{"IsFaturas":false,"SaldoTotal":"-10.00","SaldoTotalCreditoDebito":null,"Unidade":[
              {"Id":3,"Descricao":"Almoço","Escalao":"Escalão A","ValorRefeicao":"2.00","Mensalidade":"0.00","Estimativa":"40.00","Saldo":"-10.00",
               "IsInscrito":true,"DiasUteisMes":true,"IsFaturaOnDemand":false,"PermitirAcerto":false,
               "Config":{"MesSelected":11,"MesTypeTarget":1,"ValorOnDemand":null,"ValorTypeTarget":0}},
              {"Descricao":"Prolongamento","IsInscrito":false}]}""",
        )
        val a = SigaCard.mealAccount(json)!!
        assertEquals(-1000L, a.totalBalanceCents)
        assertEquals(2, a.units.size)
        val u = a.units[0]
        assertEquals(3, u.id)
        assertEquals("Almoço", u.description)
        assertEquals("Escalão A", u.tier)
        assertEquals(200L, u.mealPriceCents)
        assertEquals(0L, u.monthlyFeeCents)
        assertEquals(4000L, u.estimateCents)
        assertEquals(-1000L, u.balanceCents)
        assertEquals(true, u.enrolled)
        assertNull(a.units[1].mealPriceCents)
        assertEquals(false, a.units[1].enrolled)
        assertNull(SigaCard.mealAccount(null))
    }

    @Test fun mealAccountTotalFallsBackToUnitSum() {
        val a = SigaCard.mealAccount(Json.parseToJsonElement("""{"Unidade":[{"Descricao":"A","Saldo":"1.00"},{"Descricao":"B","Saldo":"2.50"}]}"""))!!
        assertEquals(350L, a.totalBalanceCents)
    }

    @Test fun documentAcceptsPlainStringOrDocumentoArray() {
        val b64 = "A".repeat(300)
        assertEquals(b64, SigaCard.document(Json.parseToJsonElement("\"$b64\"")).base64)
        val d = SigaCard.document(Json.parseToJsonElement("""{"Documento":[{"Nome":"f.pdf","Ficheiro":"data:application/pdf;base64,$b64"}]}"""))
        assertEquals(b64, d.base64)
        assertEquals("f.pdf", d.fileName)
        assertNull(SigaCard.document(null).base64)
    }

    @Test fun topupReferencesAreTolerant() {
        val rows = SigaCard.topupReferences(
            Json.parseToJsonElement("""[{"Entidade":"21000","Referencia":"123456789","ValorMinimo":"5,00"},{"foo":1}]"""),
        )
        assertEquals(1, rows.size)
        assertEquals("21000", rows[0].entity)
        assertEquals(500L, rows[0].minAmountCents)
        val wallet = SigaCard.topupReferences(Json.parseToJsonElement("""{"PayShopReference":"999","MinimumPayshopLoad":10}"""), "Payshop")
        assertEquals("999", wallet.single().reference)
        assertEquals("Payshop", wallet.single().method)
        assertEquals(emptyList(), SigaCard.topupReferences(null))
    }
}
