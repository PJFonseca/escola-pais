package pt.escolapais.app.ui.components

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Quiz
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import pt.escolapais.app.R

/** Badge de teste: ícone + texto. [description] = descrição completa para TalkBack. */
@Composable
fun TestBadge(modifier: Modifier = Modifier, description: String? = null) {
    StatusPill(Icons.Outlined.Quiz, stringResource(R.string.badge_test), Tone.Info, modifier, description)
}

/** Falta: âmbar se por justificar; neutra com visto se justificada. */
@Composable
fun AbsenceBadge(justified: Boolean?, modifier: Modifier = Modifier, description: String? = null) {
    if (justified == true) {
        StatusPill(Icons.Outlined.CheckCircle, stringResource(R.string.badge_absence_justified), Tone.Neutral, modifier, description)
    } else {
        StatusPill(Icons.Outlined.Warning, stringResource(R.string.badge_absence_unjustified), Tone.Warning, modifier, description)
    }
}

@Composable
fun OverdueBadge(modifier: Modifier = Modifier) {
    StatusPill(Icons.Outlined.ErrorOutline, stringResource(R.string.badge_overdue), Tone.Danger, modifier)
}

@Composable
fun PaidBadge(modifier: Modifier = Modifier) {
    StatusPill(Icons.Outlined.CheckCircle, stringResource(R.string.badge_paid), Tone.Success, modifier)
}
