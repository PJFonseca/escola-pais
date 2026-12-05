package pt.escolapais.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.material3.Shapes
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import pt.escolapais.app.data.ThemeMode

private val LightScheme = lightColorScheme(
    primary = PrimaryLight, onPrimary = Color.White,
    primaryContainer = Color(0xFFBDEBF3), onPrimaryContainer = Color(0xFF001F25),
    secondary = Color(0xFF4B6268), onSecondary = Color.White,
    secondaryContainer = Color(0xFFCEE7ED), onSecondaryContainer = Color(0xFF051F23),
    background = Color(0xFFF9FAFA), onBackground = Color(0xFF191C1D),
    surface = Color(0xFFF9FAFA), onSurface = Color(0xFF191C1D),
    surfaceVariant = Color(0xFFDBE4E6), onSurfaceVariant = Color(0xFF3F484A),
    outline = Color(0xFF70797B), outlineVariant = Color(0xFFBFC8CA),
    error = Color(0xFFB3261E), onError = Color.White,
    errorContainer = Color(0xFFFCE4E2), onErrorContainer = Color(0xFF410002),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFF3F5F5),
    surfaceContainer = Color(0xFFEDF0F0), surfaceContainerHigh = Color(0xFFE7EAEA),
    surfaceContainerHighest = Color(0xFFE1E4E4),
)

private val DarkScheme = darkColorScheme(
    primary = PrimaryDark, onPrimary = Color(0xFF00363E),
    primaryContainer = Color(0xFF004D58), onPrimaryContainer = Color(0xFFBDEBF3),
    secondary = Color(0xFFB2CBD1), onSecondary = Color(0xFF1C3439),
    secondaryContainer = Color(0xFF334B50), onSecondaryContainer = Color(0xFFCEE7ED),
    background = Color(0xFF101415), onBackground = Color(0xFFE1E3E3),
    surface = Color(0xFF101415), onSurface = Color(0xFFE1E3E3),
    surfaceVariant = Color(0xFF3F484A), onSurfaceVariant = Color(0xFFBFC8CA),
    outline = Color(0xFF8A9294), outlineVariant = Color(0xFF3F484A),
    error = Color(0xFFF2B8B5), onError = Color(0xFF601410),
    errorContainer = Color(0xFF5C1713), onErrorContainer = Color(0xFFFFDAD6),
    surfaceContainerLowest = Color(0xFF0B0F10), surfaceContainerLow = Color(0xFF191C1D),
    surfaceContainer = Color(0xFF1D2021), surfaceContainerHigh = Color(0xFF272B2B),
    surfaceContainerHighest = Color(0xFF323536),
)

/** Alto contraste: texto e contornos mais fortes (docs/design.md §5.1). */
private fun ColorScheme.highContrast(dark: Boolean): ColorScheme =
    if (dark) copy(
        onSurface = Color.White, onBackground = Color.White, onSurfaceVariant = Color.White,
        outline = Color(0xFFD0D8DA), outlineVariant = Color(0xFFB0B8BA), primary = Color(0xFFA8E6F2),
    ) else copy(
        onSurface = Color.Black, onBackground = Color.Black, onSurfaceVariant = Color(0xFF1B2224),
        outline = Color(0xFF3F484A), outlineVariant = Color(0xFF3F484A), primary = Color(0xFF004650),
    )

val LocalSemanticColors = staticCompositionLocalOf { LightSemantic }
val LocalDarkTheme = staticCompositionLocalOf { false }

object AppTheme {
    val semantic: SemanticColors
        @Composable @ReadOnlyComposable get() = LocalSemanticColors.current
}

private val AppShapes = Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(16.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

/**
 * Tema da app. Cor dinâmica desligada: a cor por educando tem de ser consistente (docs/design.md §5.1).
 */
@Composable
fun EscolaPaisTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    highContrast: Boolean = false,
    content: @Composable () -> Unit,
) {
    val dark = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    var scheme = if (dark) DarkScheme else LightScheme
    if (highContrast) scheme = scheme.highContrast(dark)
    CompositionLocalProvider(
        LocalSemanticColors provides (if (dark) DarkSemantic else LightSemantic),
        LocalDarkTheme provides dark,
    ) {
        MaterialTheme(colorScheme = scheme, typography = AppTypography, shapes = AppShapes, content = content)
    }
}
