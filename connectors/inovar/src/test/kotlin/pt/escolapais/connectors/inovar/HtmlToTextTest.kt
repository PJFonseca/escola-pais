package pt.escolapais.connectors.inovar

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class HtmlToTextTest {
    @Test fun `remove etiquetas e preserva quebras`() {
        assertEquals("Olá\nAna", htmlToText("<p>Olá</p><p>Ana</p>"))
    }

    @Test fun `nao desfaz entidades duas vezes`() {
        assertEquals("&lt;b&gt;", htmlToText("&amp;lt;b&amp;gt;"))
    }

    @Test fun `vazio ou so etiquetas dá null`() {
        assertNull(htmlToText(null))
        assertNull(htmlToText("<div> </div>"))
    }
}
