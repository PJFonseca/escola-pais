package pt.escolapais.app.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import pt.escolapais.app.ui.theme.LocalDarkTheme
import pt.escolapais.app.ui.theme.StudentPalette

fun initialsOf(name: String): String {
    val parts = name.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
    return when {
        parts.isEmpty() -> "?"
        parts.size == 1 -> parts[0].take(2).uppercase()
        else -> "${parts.first().first()}${parts.last().first()}".uppercase()
    }
}

/** Avatar circular com as iniciais na cor do educando. Decorativo: o nome aparece sempre junto. */
@Composable
fun StudentAvatar(
    name: String, colorIndex: Int, modifier: Modifier = Modifier, size: Dp = 40.dp, photoBase64: String? = null,
) {
    val dark = LocalDarkTheme.current
    val px = with(LocalDensity.current) { size.roundToPx() }
    val photo by produceState<ImageBitmap?>(AvatarPhotos.cached(photoBase64, px), photoBase64, px) {
        value = AvatarPhotos.load(photoBase64, px)
    }
    Box(
        modifier
            .size(size)
            .clip(CircleShape)
            .background(StudentPalette.color(colorIndex, dark))
            .clearAndSetSemantics { },
        contentAlignment = Alignment.Center,
    ) {
        val bmp = photo
        if (bmp != null) {
            Image(bmp, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        } else {
            Text(initialsOf(name), style = MaterialTheme.typography.labelLarge, color = StudentPalette.onColor(dark))
        }
    }
}
