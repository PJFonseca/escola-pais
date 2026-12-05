package pt.escolapais.connectors.inovar

import kotlinx.serialization.json.Json
import pt.escolapais.core.model.AgendaEventKind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Agenda completa (`agenda/{M}/{T}`): formato por confirmar, por isso aceita as formas plausíveis. Dados fictícios. */
class AgendaFullTest {
    private fun ev(id: String, fonte: Int, inicio: String, fim: String, disc: String?) =
        """{"Id":"$id","Fonte":$fonte,"Inicio":"$inicio","Termo":"$fim","Disciplina":${disc?.let { "\"$it\"" } ?: "null"}}"""

    @Test
    fun `lista plana de eventos`() {
        val json = Json.parseToJsonElement(
            "[" + ev("1", 3, "2026-09-15T08:00:00Z", "2026-09-15T08:45:00Z", "Matemática") + "," +
                ev("2", 1, "2026-10-02T10:00:00Z", "2026-10-02T10:45:00Z", "Matemática") + "]",
        )
        val events = mapAgendaFull(json)
        assertEquals(2, events.size)
        assertEquals(listOf(AgendaEventKind.LESSON, AgendaEventKind.TEST), events.map { it.kind })
    }

    @Test
    fun `eventos agrupados por dia e duplicados fundidos`() {
        val json = Json.parseToJsonElement(
            """{"Dias":[{"Data":"2026-09-15","Eventos":[${ev("1", 3, "2026-09-15T08:00:00Z", "2026-09-15T08:45:00Z", "Português")}]},
               {"Data":"2026-09-16","Eventos":[${ev("1", 3, "2026-09-15T08:00:00Z", "2026-09-15T08:45:00Z", "Português")},
               ${ev("3", 3, "2026-09-16T12:30:00Z", "2026-09-16T13:15:00Z", null)}]}]}""",
        )
        val events = mapAgendaFull(json)
        assertEquals(2, events.size) // o repetido funde-se
        assertTrue(events.any { it.subject == null }) // tempo sem disciplina mantém-se no modelo (a UI decide)
    }

    @Test
    fun `resposta sem eventos ou invalida devolve vazio`() {
        assertTrue(mapAgendaFull(Json.parseToJsonElement("{}")).isEmpty())
        assertTrue(mapAgendaFull(Json.parseToJsonElement("[1,\"x\",null]")).isEmpty())
    }
}
