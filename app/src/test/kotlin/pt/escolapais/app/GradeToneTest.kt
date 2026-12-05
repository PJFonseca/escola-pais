package pt.escolapais.app

import pt.escolapais.app.ui.components.Tone
import pt.escolapais.app.ui.school.gradeTone
import kotlin.test.Test
import kotlin.test.assertEquals

class GradeToneTest {
    @Test
    fun `escala de tons por letra, descricao e numero`() {
        assertEquals(Tone.Warning, gradeTone("I", "Insuficiente"))
        assertEquals(Tone.Neutral, gradeTone("S", "Suficiente"))
        assertEquals(Tone.Success, gradeTone("B", "Bom"))
        assertEquals(Tone.Success, gradeTone("MB", "Muito Bom"))
        assertEquals(Tone.Warning, gradeTone("2", null))
        assertEquals(Tone.Neutral, gradeTone("3", null))
        assertEquals(Tone.Success, gradeTone("5", null))
        assertEquals(Tone.Warning, gradeTone("8", null))
        assertEquals(Tone.Neutral, gradeTone("12", null))
        assertEquals(Tone.Success, gradeTone("17", null))
    }
}
