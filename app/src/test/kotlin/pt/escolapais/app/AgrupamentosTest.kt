package pt.escolapais.app

import pt.escolapais.app.ui.onboarding.Agrupamentos
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AgrupamentosTest {
    private val list = Agrupamentos.parse(
        """[{"host":"aeex","name":"Agrupamento de Escolas Escultor Exemplo","postalCode":"2710-001","locality":"Sintra"},
           {"host":"aealc","name":"Agrupamento de Escolas de Alcobaça","postalCode":"2460-001","locality":"Alcobaça"}]""",
    )

    @Test fun searchIgnoresAccentsAndCase() {
        assertEquals(listOf("aealc"), Agrupamentos.search(list, "ALCOBACA").map { it.host })
        assertEquals(listOf("aeex"), Agrupamentos.search(list, "sintra").map { it.host })
        assertEquals(listOf("aeex"), Agrupamentos.search(list, "escultor").map { it.host })
        assertEquals(2, Agrupamentos.search(list, "").size)
        assertTrue(Agrupamentos.search(list, "xyz").isEmpty())
    }

    @Test fun bundledAssetParses() {
        val text = java.io.File("src/main/assets/inovar-agrupamentos.json").readText()
        assertTrue(Agrupamentos.parse(text).size > 400)
    }
}
