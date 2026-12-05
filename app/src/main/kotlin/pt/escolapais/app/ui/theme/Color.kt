package pt.escolapais.app.ui.theme

import androidx.compose.ui.graphics.Color

// Paleta de docs/design.md §5.2 (azul-petróleo).
internal val PrimaryLight = Color(0xFF00606E)
internal val PrimaryDark = Color(0xFF7DD3E3)

/** Cores semânticas: sempre usadas com ícone e texto, nunca sozinhas. */
data class SemanticColor(val content: Color, val container: Color)

data class SemanticColors(
    val success: SemanticColor,
    val warning: SemanticColor,
    val danger: SemanticColor,
    val info: SemanticColor,
)

internal val LightSemantic = SemanticColors(
    success = SemanticColor(Color(0xFF1B6B3A), Color(0xFFE3F3E7)),
    warning = SemanticColor(Color(0xFF8A5100), Color(0xFFFFEFD5)),
    danger = SemanticColor(Color(0xFFB3261E), Color(0xFFFCE4E2)),
    info = SemanticColor(Color(0xFF4A5568), Color(0xFFE8ECF1)),
)

internal val DarkSemantic = SemanticColors(
    success = SemanticColor(Color(0xFF8FD9A6), Color(0xFF0F3D20)),
    warning = SemanticColor(Color(0xFFFFBE6B), Color(0xFF4A2C00)),
    danger = SemanticColor(Color(0xFFF2B8B5), Color(0xFF5C1713)),
    info = SemanticColor(Color(0xFFB8C0CC), Color(0xFF2B323C)),
)

/** As 8 cores por educando (claro/escuro). Identificam o educando; nunca indicam estado. */
object StudentPalette {
    private val light = listOf(
        0xFF1F5FBF, 0xFF2E6B34, 0xFFA34A00, 0xFF6B3FA0, 0xFFA8326A, 0xFF006A60, 0xFF7A5A00, 0xFF4B5F7A,
    ).map { Color(it) }
    private val dark = listOf(
        0xFFA9C7FF, 0xFFA5D6A7, 0xFFFFB77C, 0xFFD7BAFF, 0xFFFFB0D0, 0xFF6FD9CB, 0xFFF2C94C, 0xFFB6C7E3,
    ).map { Color(it) }

    val size: Int get() = light.size

    fun color(index: Int, darkTheme: Boolean): Color {
        val i = Math.floorMod(index, size)
        return if (darkTheme) dark[i] else light[i]
    }

    /** Cor do texto/iniciais sobre [color(index)]. */
    fun onColor(darkTheme: Boolean): Color = if (darkTheme) Color(0xFF101415) else Color.White

    /** Índice por omissão estável para um educando sem cor escolhida. */
    fun defaultIndex(studentId: String): Int = Math.floorMod(studentId.hashCode(), size)
}
