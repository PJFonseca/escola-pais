package pt.escolapais.app

import pt.escolapais.app.ui.school.gradesBySubject
import pt.escolapais.core.model.AssessmentKind
import pt.escolapais.core.model.Evaluation
import pt.escolapais.core.model.Grade
import pt.escolapais.core.model.PeriodAssessment
import pt.escolapais.core.model.Source
import pt.escolapais.core.model.SubjectGrade
import kotlin.test.Test
import kotlin.test.assertEquals

class SubjectGradesTest {
    private fun period(id: String, kind: AssessmentKind, order: Int, vararg g: SubjectGrade) =
        PeriodAssessment(Source.INOVAR, id, "P$id", kind, order, g.toList())

    @Test fun pivotsByDisciplinaChronologicallyAndFoldsYearSummaryWithoutDuplicates() {
        val periods = listOf(
            period("2", AssessmentKind.FINAL, 1, SubjectGrade("Português", "4", "Bom", "nota"), SubjectGrade("Matemática", "3")),
            period("1", AssessmentKind.INTERCALAR, 1, SubjectGrade("Português", "B"), SubjectGrade("Inglês", null)),
        )
        val evals = listOf(Evaluation(Source.INOVAR, "portugues", listOf(Grade("S1", "4"), Grade("CIF", "17"))))
        val cards = gradesBySubject(periods, evals)
        assertEquals(listOf("Matemática", "Português"), cards.map { it.subject }) // alfabética; Inglês sem nota fica de fora
        val pt = cards.first { it.subject == "Português" }
        // intercalar antes da final; "4" do resumo já existe na final (sem duplicar); CIF entra no fim
        assertEquals(listOf("B", "4", "17"), pt.entries.map { it.grade })
        assertEquals("nota", pt.entries[1].teacherNote)
    }
}
