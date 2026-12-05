package pt.escolapais.app.ui.school

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import pt.escolapais.app.R
import pt.escolapais.app.ui.components.StatusPill
import pt.escolapais.app.ui.components.Tone
import pt.escolapais.app.ui.components.TodayCard
import pt.escolapais.core.model.PeriodAssessment
import pt.escolapais.core.model.Source
import pt.escolapais.core.model.SubjectGrade

/**
 * Tom de uma nota (sempre acompanhado de texto): insuficiente = aviso, suficiente = neutro, bom/muito bom = positivo.
 * Aceita letras ("MB", "B", "S", "I"), descrições ("Muito Bom") e números (1-5 ou 0-20).
 */
internal fun gradeTone(grade: String?, description: String?): Tone {
    val d = description?.trim()?.lowercase().orEmpty()
    val g = grade?.trim()?.uppercase().orEmpty()
    return when {
        d.startsWith("insuf") || d.startsWith("não satisf") || d.startsWith("nao satisf") || g == "I" || g == "NS" || g == "F" -> Tone.Warning
        d.startsWith("muito bom") || d.startsWith("bom") || d.startsWith("excel") || d.startsWith("satisfaz bem") ||
            g == "MB" || g == "B" || g == "E" -> Tone.Success
        d.startsWith("suf") || d.startsWith("satisfaz") || g == "S" -> Tone.Neutral
        else -> {
            val n = g.replace(',', '.').toDoubleOrNull()
            when {
                n == null -> Tone.Neutral
                n <= 5 -> if (n <= 2) Tone.Warning else if (n >= 4) Tone.Success else Tone.Neutral
                else -> if (n < 10) Tone.Warning else if (n >= 14) Tone.Success else Tone.Neutral
            }
        }
    }
}

/** Períodos com pelo menos uma nota, do mais recente para o mais antigo. */
internal fun periodsWithGrades(items: List<PeriodAssessment>): List<PeriodAssessment> =
    items.filter { it.hasGrades }.sortedByDescending { it.sortKey }

@Composable
internal fun PeriodAssessmentCard(p: PeriodAssessment) {
    val graded = p.grades.filter { !it.grade.isNullOrBlank() }
    TodayCard(
        p.periodName, sources = listOf(Source.INOVAR),
        description = p.periodName + ". " + graded.joinToString(". ") { gradeDescription(it) },
    ) {
        graded.forEach { SubjectGradeRow(it) }
        p.appreciation?.let { TextBlock(stringResource(R.string.period_appreciation), it) }
        p.measures?.let { TextBlock(stringResource(R.string.period_measures), it) }
    }
}

private fun gradeDescription(g: SubjectGrade) =
    "${g.subject}: ${listOfNotNull(g.gradeDescription, g.grade?.let { "($it)" }).joinToString(" ")}"

@Composable
private fun SubjectGradeRow(g: SubjectGrade) {
    val note = g.teacherNote
    var open by rememberSaveable(g.subject, note) { mutableStateOf(false) }
    val tone = gradeTone(g.grade, g.gradeDescription)
    val icon = when (tone) {
        Tone.Warning, Tone.Danger -> Icons.Outlined.Warning
        Tone.Success -> Icons.Outlined.CheckCircle
        else -> Icons.Outlined.Info
    }
    Column(
        Modifier.fillMaxWidth()
            .then(if (note != null) Modifier.clickable(role = Role.Button) { open = !open } else Modifier)
            .heightIn(min = 48.dp)
            .semantics(mergeDescendants = true) {
                if (note != null) stateDescription = if (open) "expandido" else "recolhido"
            },
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(g.subject, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            StatusPill(
                icon, listOfNotNull(g.grade, g.gradeDescription).joinToString(" · "), tone,
                description = gradeDescription(g),
            )
        }
        if (note != null) {
            Text(
                if (open) note else stringResource(R.string.period_note_show),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun TextBlock(title: String, text: String) {
    Column(Modifier.padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(title, style = MaterialTheme.typography.titleSmall)
        Text(text, style = MaterialTheme.typography.bodyMedium)
    }
}
