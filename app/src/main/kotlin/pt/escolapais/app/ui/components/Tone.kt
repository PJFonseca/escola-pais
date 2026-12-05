package pt.escolapais.app.ui.components

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import pt.escolapais.app.ui.theme.AppTheme

/** Tom visual semântico. Nunca é usado sozinho: leva sempre ícone e texto. */
enum class Tone { Neutral, Info, Success, Warning, Danger }

data class ToneColors(val content: Color, val container: Color)

@Composable
fun Tone.colors(): ToneColors {
    val s = AppTheme.semantic
    return when (this) {
        Tone.Neutral -> ToneColors(MaterialTheme.colorScheme.onSurfaceVariant, MaterialTheme.colorScheme.surfaceContainerLow)
        Tone.Info -> ToneColors(s.info.content, s.info.container)
        Tone.Success -> ToneColors(s.success.content, s.success.container)
        Tone.Warning -> ToneColors(s.warning.content, s.warning.container)
        Tone.Danger -> ToneColors(s.danger.content, s.danger.container)
    }
}
