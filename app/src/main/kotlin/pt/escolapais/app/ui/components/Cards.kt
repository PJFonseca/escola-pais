package pt.escolapais.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import pt.escolapais.app.R
import pt.escolapais.app.ui.common.explainRes
import pt.escolapais.app.ui.common.labelRes
import pt.escolapais.core.model.Source

/**
 * Chip neutro de origem ("SIGA · Câmara"). Pequeno (24 dp) mas com área de toque de 48 dp;
 * tocar explica de onde vêm os dados. Não usa cor própria para não competir com a cor do educando.
 */
@Composable
fun SourceChip(source: Source, modifier: Modifier = Modifier) {
    var showInfo by remember { mutableStateOf(false) }
    val label = stringResource(source.labelRes())
    Box(
        modifier
            .minimumInteractiveComponentSize()
            .clickable(role = Role.Button, onClickLabel = stringResource(R.string.source_chip_action)) { showInfo = true },
        contentAlignment = Alignment.Center,
    ) {
        Row(
            Modifier
                .heightIn(min = 24.dp)
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(8.dp))
                .padding(horizontal = 8.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(Icons.Outlined.Cloud, contentDescription = null, Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    if (showInfo) {
        AlertDialog(
            onDismissRequest = { showInfo = false },
            title = { Text(label) },
            text = { Text(stringResource(source.explainRes())) },
            confirmButton = { TextButton(onClick = { showInfo = false }) { Text(stringResource(R.string.action_ok)) } },
        )
    }
}

/**
 * Etiqueta com ícone + texto (teste, falta, em atraso, ...). Nunca só cor.
 * [description] é a descrição completa para o TalkBack.
 */
@Composable
fun StatusPill(
    icon: ImageVector,
    text: String,
    tone: Tone,
    modifier: Modifier = Modifier,
    description: String? = null,
) {
    val c = tone.colors()
    Row(
        modifier
            .background(c.container, RoundedCornerShape(8.dp))
            .padding(horizontal = 8.dp, vertical = 2.dp)
            .semantics(mergeDescendants = true) { if (description != null) contentDescription = description },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(icon, contentDescription = null, Modifier.size(16.dp), tint = c.content)
        Text(text, style = MaterialTheme.typography.labelMedium, color = c.content)
    }
}

/**
 * Cartão do ecrã Hoje (e de outros ecrãs): título → conteúdo (resposta, detalhe) → ação opcional.
 * É um único elemento para o TalkBack, lido com [description]. Toda a área é tocável se [onClick] existir.
 *
 * @param sideColor barra lateral de 4 dp na cor do educando (modo "Todos").
 * @param sources ignorado: os cartões já não mostram a origem (nomes técnicos que os pais não conhecem); fica para não mexer nos chamadores.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TodayCard(
    title: String,
    modifier: Modifier = Modifier,
    tone: Tone = Tone.Neutral,
    sideColor: Color? = null,
    sources: Collection<Source> = emptyList(),
    description: String? = null,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val c = tone.colors()
    val colors = CardDefaults.cardColors(containerColor = c.container)
    val border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    val semanticsMod = Modifier.semantics(mergeDescendants = true) {
        if (description != null) contentDescription = description
    }
    val body: @Composable () -> Unit = {
        Row(Modifier.height(IntrinsicSize.Min)) {
            if (sideColor != null) {
                Box(Modifier.width(4.dp).fillMaxHeight().background(sideColor))
            }
            Column(
                Modifier.weight(1f).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                FlowRow(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text(
                        title,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(top = 4.dp).semantics { heading() },
                    )
                }
                content()
            }
            if (onClick != null) {
                Icon(
                    Icons.AutoMirrored.Outlined.KeyboardArrowRight, contentDescription = null,
                    Modifier.align(Alignment.CenterVertically).padding(end = 8.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
    if (onClick != null) {
        Card(onClick = onClick, modifier = modifier.fillMaxWidth().then(semanticsMod), shape = MaterialTheme.shapes.large, colors = colors, border = border) { body() }
    } else {
        Card(modifier = modifier.fillMaxWidth().then(semanticsMod), shape = MaterialTheme.shapes.large, colors = colors, border = border) { body() }
    }
}
