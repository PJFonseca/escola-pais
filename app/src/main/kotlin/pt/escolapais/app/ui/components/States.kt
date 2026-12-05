package pt.escolapais.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.outlined.SmartToy
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.material.icons.outlined.OpenInBrowser
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import pt.escolapais.app.R
import pt.escolapais.app.ui.common.ErrorKind
import pt.escolapais.app.ui.common.Section
import pt.escolapais.app.ui.common.agoText
import pt.escolapais.app.ui.common.failuresOrEmpty
import pt.escolapais.app.ui.common.kind
import pt.escolapais.app.ui.common.portalRes
import pt.escolapais.app.ui.common.worst
import pt.escolapais.core.model.Source
import pt.escolapais.core.result.ConnectorError
import java.time.Instant

/**
 * Estado vazio/erro com o padrão da app: ícone + título + uma frase + uma ação.
 * Nunca é um ecrã em branco. [compact] = dentro de um cartão (menos espaço).
 */
@Composable
fun EmptyState(
    icon: ImageVector,
    title: String,
    modifier: Modifier = Modifier,
    text: String? = null,
    tone: Tone = Tone.Neutral,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    secondaryLabel: String? = null,
    onSecondary: (() -> Unit)? = null,
    compact: Boolean = false,
) {
    val c = tone.colors()
    Column(
        modifier
            .fillMaxWidth()
            .padding(if (compact) 8.dp else 24.dp)
            .semantics(mergeDescendants = false) { },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(icon, contentDescription = null, Modifier.size(if (compact) 32.dp else 48.dp), tint = if (tone == Tone.Neutral) MaterialTheme.colorScheme.primary else c.content)
        Text(
            title, style = if (compact) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge,
            textAlign = TextAlign.Center, modifier = Modifier.semantics { heading() },
        )
        if (text != null) {
            Text(text, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (actionLabel != null && onAction != null) Button(onClick = onAction) { Text(actionLabel) }
        if (secondaryLabel != null && onSecondary != null) TextButton(onClick = onSecondary) { Text(secondaryLabel) }
    }
}

/** Faixa de estado persistente no topo (sem rede, captcha pendente, ...). Anunciada por região viva. */
@Composable
fun StatusBanner(
    icon: ImageVector,
    text: String,
    modifier: Modifier = Modifier,
    tone: Tone = Tone.Info,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    val c = tone.colors()
    Row(
        modifier
            .fillMaxWidth()
            .background(c.container, RoundedCornerShape(12.dp))
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .semantics { liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(icon, contentDescription = null, Modifier.size(24.dp), tint = c.content)
        Text(text, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = c.content)
        if (actionLabel != null && onAction != null) TextButton(onClick = onAction) { Text(actionLabel, color = c.content) }
    }
}

/** Esqueleto de carregamento (sem animação: respeita "remover animações"). */
@Composable
fun SkeletonCard(modifier: Modifier = Modifier, lines: Int = 2) {
    val bar = MaterialTheme.colorScheme.surfaceContainerHighest
    val loading = stringResource(R.string.loading)
    Column(
        modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceContainerLow, MaterialTheme.shapes.large)
            .padding(16.dp)
            .semantics(mergeDescendants = true) { contentDescription = loading },
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(Modifier.fillMaxWidth(0.4f).height(16.dp).background(bar, RoundedCornerShape(4.dp))) {}
        repeat(lines) { i ->
            Row(Modifier.fillMaxWidth(if (i == lines - 1) 0.6f else 0.9f).height(14.dp).background(bar, RoundedCornerShape(4.dp))) {}
        }
    }
}

/** Ações disponíveis nos estados de erro. A navegação fornece as implementações reais. */
data class ErrorActions(
    val onCaptcha: (url: String?, source: Source) -> Unit = { _, _ -> },
    val onUpdateAccount: (Source) -> Unit = {},
    val onOpenUrl: (String) -> Unit = {},
    val onReport: (section: String, kind: ErrorKind) -> Unit = { _, _ -> },
)

val LocalErrorActions = compositionLocalOf { ErrorActions() }

@Composable
fun ProvideErrorActions(actions: ErrorActions, content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalErrorActions provides actions, content = content)
}

/**
 * Erro localizado de uma secção: diz o que aconteceu e o que fazer a seguir, sem culpar o utilizador.
 * O tipo do erro decide a mensagem e a ação (docs/design.md §4.5-4.8).
 */
@Composable
fun ErrorState(
    failures: Map<Source, ConnectorError>,
    sectionName: String,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
) {
    val (source, error) = failures.worst() ?: return
    val actions = LocalErrorActions.current
    val portal = stringResource(source.portalRes())
    when (error.kind()) {
        ErrorKind.CAPTCHA -> EmptyState(
            Icons.Outlined.SmartToy, stringResource(R.string.error_captcha_title), modifier, compact = compact,
            text = stringResource(R.string.error_captcha_text),
            tone = Tone.Warning,
            actionLabel = stringResource(R.string.error_captcha_action),
            onAction = { actions.onCaptcha((error as? ConnectorError.CaptchaRequired)?.webLoginUrl, source) },
        )
        ErrorKind.CREDENTIALS -> EmptyState(
            Icons.Outlined.Key, stringResource(R.string.error_credentials_title, portal), modifier, compact = compact,
            text = stringResource(R.string.error_credentials_text),
            tone = Tone.Warning,
            actionLabel = stringResource(R.string.error_credentials_action),
            onAction = { actions.onUpdateAccount(source) },
        )
        ErrorKind.ACTION_ON_SITE -> {
            val url = (error as? ConnectorError.ActionRequiredOnWebsite)?.url
            EmptyState(
                Icons.Outlined.OpenInBrowser, stringResource(R.string.error_site_title, portal), modifier, compact = compact,
                text = stringResource(R.string.error_site_text),
                tone = Tone.Warning,
                actionLabel = if (url != null) stringResource(R.string.error_site_action) else null,
                onAction = url?.let { { actions.onOpenUrl(it) } },
            )
        }
        ErrorKind.PORTAL_DOWN -> EmptyState(
            Icons.Outlined.Warning, stringResource(R.string.error_portal_title, portal), modifier, compact = compact,
            text = stringResource(R.string.error_portal_text),
            tone = Tone.Warning,
            actionLabel = stringResource(R.string.action_try_now), onAction = onRetry,
        )
        ErrorKind.OFFLINE -> EmptyState(
            Icons.Outlined.CloudOff, stringResource(R.string.error_offline_title), modifier, compact = compact,
            text = stringResource(R.string.error_offline_text),
            tone = Tone.Info,
            actionLabel = stringResource(R.string.action_try_again), onAction = onRetry,
        )
        ErrorKind.BROKEN -> EmptyState(
            Icons.Outlined.Build, stringResource(R.string.error_broken_title), modifier, compact = compact,
            text = stringResource(R.string.error_broken_text),
            tone = Tone.Danger,
            actionLabel = stringResource(R.string.action_report), onAction = { actions.onReport(sectionName, ErrorKind.BROKEN) },
            secondaryLabel = stringResource(R.string.action_try_again), onSecondary = onRetry,
        )
    }
}

/**
 * Secção desativada pela escola/câmara. NÃO é um erro: estilo neutro, sem botão e sem pedir novo login.
 */
@Composable
fun UnavailableState(source: Source?, modifier: Modifier = Modifier, compact: Boolean = false) {
    EmptyState(
        Icons.Outlined.School,
        stringResource(if (source == Source.SIGA) R.string.unavailable_title_siga else R.string.unavailable_title),
        modifier, compact = compact, tone = Tone.Info,
        text = stringResource(R.string.unavailable_text),
    )
}

/** Nota discreta quando só uma das plataformas falhou e há dados das outras. */
@Composable
fun PartialFailureNote(failures: Map<Source, ConnectorError>, modifier: Modifier = Modifier) {
    val (source, error) = failures.worst() ?: return
    val portal = stringResource(source.portalRes())
    val text = when (error.kind()) {
        ErrorKind.CAPTCHA, ErrorKind.CREDENTIALS, ErrorKind.ACTION_ON_SITE -> stringResource(R.string.partial_account, portal)
        ErrorKind.OFFLINE -> stringResource(R.string.partial_offline, portal)
        ErrorKind.PORTAL_DOWN -> stringResource(R.string.partial_portal, portal)
        ErrorKind.BROKEN -> stringResource(R.string.partial_broken, portal)
    }
    StatusBanner(Icons.Outlined.Info, text, modifier, Tone.Info)
}

/**
 * Renderiza uma [Section] com todos os estados: a carregar, não disponível, erro, vazio e dados.
 * Cada secção é independente: um erro aqui não afeta o resto do ecrã.
 */
@Composable
fun <T> SectionBody(
    section: Section<T>,
    sectionName: String,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    unavailableSource: Source? = null,
    compact: Boolean = false,
    empty: @Composable () -> Unit,
    content: @Composable (List<T>) -> Unit,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        when (section) {
            Section.Loading -> SkeletonCard()
            Section.Unavailable -> UnavailableState(unavailableSource, compact = compact)
            is Section.Failed -> ErrorState(section.failures, sectionName, onRetry, compact = compact)
            is Section.Content -> {
                if (section.failures.isNotEmpty() && !section.stale) PartialFailureNote(section.failures)
                if (section.items.isEmpty()) empty() else content(section.items)
            }
        }
    }
}

/**
 * Banner "Sem ligação" mostrado quando há dados antigos (atualização falhou por rede) em alguma secção.
 */
@Composable
fun StaleBanner(sections: List<Section<*>>, loadedAt: Instant?, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    val stale = sections.filterIsInstance<Section.Content<*>>().firstOrNull { it.stale } ?: return
    val offline = stale.failures.values.any { it is ConnectorError.Network && it.httpCode == null }
    val ago = if (loadedAt != null) agoText(loadedAt) else null
    val text = when {
        offline && ago != null -> stringResource(R.string.banner_offline_with_age, ago)
        offline -> stringResource(R.string.banner_offline)
        else -> stringResource(R.string.banner_portal_down)
    }
    StatusBanner(Icons.Outlined.CloudOff, text, modifier, Tone.Info, stringResource(R.string.action_try_again), onRetry)
}

/** Para ícones no tom certo em listas simples. */
@Composable
fun ToneIcon(icon: ImageVector, tone: Tone, modifier: Modifier = Modifier, size: Int = 20) {
    Icon(icon, contentDescription = null, modifier.size(size.dp), tint = tone.colors().content)
}

/** Usa [failuresOrEmpty] para saber se há erro de rede em qualquer das secções. */
fun List<Section<*>>.hasNetworkFailure(): Boolean =
    any { s -> s.failuresOrEmpty().values.any { it is ConnectorError.Network } }
