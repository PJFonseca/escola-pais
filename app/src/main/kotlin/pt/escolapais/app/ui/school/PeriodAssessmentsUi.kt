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
import pt.escolapais.core.model.AssessmentKind
import pt.escolapais.core.model.Evaluation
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

@Composable
private fun TextBlock(title: String, text: String) {
    Column(Modifier.padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(title, style = MaterialTheme.typography.titleSmall)
        Text(text, style = MaterialTheme.typography.bodyMedium)
    }
}

// ---------- Por disciplina ----------

/**
 * Uma nota de uma disciplina: de um período ([kind] e [periodName]) ou do resumo do ano ([term], ex.: "S1", "CIF").
 * [sortKey]: períodos pela ordem cronológica; as do resumo do ano vêm depois.
 */
internal data class SubjectEntry(
    val kind: AssessmentKind?,
    val periodName: String?,
    val term: String?,
    val grade: String?,
    val gradeDescription: String?,
    val teacherNote: String?,
    val sortKey: Int,
)

internal data class SubjectCardData(val subject: String, val entries: List<SubjectEntry>)

private fun subjectKey(s: String) =
    java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "").trim().lowercase()

/**
 * Pivot período -> disciplina. Só entram termos com valor. As classificações de [evaluations] (resumo do ano) juntam-se à
 * mesma disciplina, exceto se o valor já aparecer numa nota de período (não duplicar). Disciplinas por ordem alfabética.
 */
internal fun gradesBySubject(periods: List<PeriodAssessment>, evaluations: List<Evaluation>): List<SubjectCardData> {
    val names = linkedMapOf<String, String>()
    val entries = linkedMapOf<String, MutableList<SubjectEntry>>()
    fun add(subject: String, e: SubjectEntry) {
        val k = subjectKey(subject)
        names.getOrPut(k) { subject.trim() }
        entries.getOrPut(k) { mutableListOf() } += e
    }
    periods.forEach { p ->
        p.grades.filter { !it.grade.isNullOrBlank() }.forEach { g ->
            add(g.subject, SubjectEntry(p.kind, p.periodName, null, g.grade, g.gradeDescription, g.teacherNote, p.sortKey))
        }
    }
    evaluations.forEach { ev ->
        val k = subjectKey(ev.subject)
        val known = entries[k].orEmpty().flatMap { listOfNotNull(it.grade?.trim()?.lowercase(), it.gradeDescription?.trim()?.lowercase()) }.toSet()
        ev.grades.forEachIndexed { i, g ->
            if (g.value.isBlank() || g.value.trim().lowercase() in known) return@forEachIndexed
            add(ev.subject, SubjectEntry(null, null, g.term, g.value, null, null, 10_000 + i))
        }
    }
    return entries.map { (k, list) -> SubjectCardData(names.getValue(k), list.sortedBy { it.sortKey }) }
        .sortedBy { subjectKey(it.subject) }
}

@Composable
internal fun SubjectCard(c: SubjectCardData) {
    val descriptions = c.entries.map { e -> "${entryLabel(e)}: " + listOfNotNull(e.gradeDescription, e.grade?.let { "($it)" }).joinToString(" ") }
    TodayCard(c.subject, sources = listOf(Source.INOVAR), description = c.subject + ". " + descriptions.joinToString(". ")) {
        c.entries.forEach { SubjectEntryRow(it) }
    }
}

/** Rótulo do termo: período com o tipo (Intercalar/Final) se o nome não o disser, ou o termo do resumo do ano. */
@Composable
private fun entryLabel(e: SubjectEntry): String {
    if (e.term != null) return termLabel(e.term)
    val kindWord = stringResource(if (e.kind == AssessmentKind.FINAL) R.string.assessment_final else R.string.assessment_intercalar)
    val name = e.periodName.orEmpty()
    return if (name.contains(kindWord, ignoreCase = true)) name else if (name.isBlank()) kindWord else "$kindWord · $name"
}

@Composable
private fun SubjectEntryRow(e: SubjectEntry) {
    val note = e.teacherNote
    var open by rememberSaveable(e.sortKey, e.grade, note) { mutableStateOf(false) }
    val tone = gradeTone(e.grade, e.gradeDescription)
    val icon = when (tone) {
        Tone.Warning, Tone.Danger -> Icons.Outlined.Warning
        Tone.Success -> Icons.Outlined.CheckCircle
        else -> Icons.Outlined.Info
    }
    val label = entryLabel(e)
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
            Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            StatusPill(
                icon, listOfNotNull(e.grade, e.gradeDescription).joinToString(" · "), tone,
                description = "$label: " + listOfNotNull(e.gradeDescription, e.grade?.let { "($it)" }).joinToString(" "),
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

/** "Apreciação global" de um período: a apreciação e as medidas são do período, não de uma disciplina. */
@Composable
internal fun PeriodTextCard(p: PeriodAssessment) {
    TodayCard(
        p.periodName, sources = listOf(Source.INOVAR),
        description = listOfNotNull(p.periodName, p.appreciation, p.measures).joinToString(". "),
    ) {
        p.appreciation?.takeIf { it.isNotBlank() }?.let { TextBlock(stringResource(R.string.period_appreciation), it) }
        p.measures?.takeIf { it.isNotBlank() }?.let { TextBlock(stringResource(R.string.period_measures), it) }
    }
}
