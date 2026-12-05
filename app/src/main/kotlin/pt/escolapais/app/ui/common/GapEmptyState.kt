package pt.escolapais.app.ui.common

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import pt.escolapais.app.R
import pt.escolapais.app.ui.components.EmptyState
import pt.escolapais.core.model.Source

/** Estado vazio de uma plataforma: "adicionar conta" só se não existir conta; senão "ligar" ao perfil certo. */
@Composable
fun GapEmptyState(
    gap: PlatformGap,
    source: Source,
    icon: ImageVector,
    noAccountTitle: Int,
    noAccountText: Int,
    onAddAccount: () -> Unit,
    onLink: (Source) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (gap == PlatformGap.NOT_LINKED) {
        EmptyState(
            icon, stringResource(if (source == Source.SIGA) R.string.not_linked_siga else R.string.not_linked_inovar), modifier,
            text = stringResource(R.string.not_linked_text),
            actionLabel = stringResource(R.string.action_link), onAction = { onLink(source) },
        )
    } else {
        EmptyState(
            icon, stringResource(noAccountTitle), modifier, text = stringResource(noAccountText),
            actionLabel = stringResource(R.string.action_add_account), onAction = onAddAccount,
        )
    }
}
