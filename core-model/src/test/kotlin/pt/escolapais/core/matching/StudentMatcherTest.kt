package pt.escolapais.core.matching

import pt.escolapais.core.model.PlatformStudent
import pt.escolapais.core.model.Source
import pt.escolapais.core.model.Student
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class StudentMatcherTest {
    private fun siga(name: String, id: String = "1000001", school: String? = "EB Exemplo de Vila Fictícia") =
        PlatformStudent(Source.SIGA, "siga:node9", id, name, schoolName = school)

    private fun inovar(name: String, id: String = "42", school: String? = "Escola Básica Exemplo, Vila Ficticia") =
        PlatformStudent(Source.INOVAR, "inovar:agr-exemplo", id, name, schoolName = school)

    @Test fun normalizeRemovesAccentsAndCase() {
        assertEquals("joao conceicao", StudentMatcher.normalize("  JOÃO   Conceição "))
        assertEquals(listOf("ana", "maria", "exemplo"), StudentMatcher.nameTokens("Ana Maria de Exemplo"))
    }

    @Test fun sameNameDifferentCaseIsHigh() {
        val s = StudentMatcher.score(siga("ANA MARIA EXEMPLO"), inovar("Ana Maria Exemplo"))
        assertEquals(MatchConfidence.HIGH, StudentMatcher.confidence(s))
    }

    @Test fun abbreviatedNameIsHigh() {
        val s = StudentMatcher.score(siga("Ana Exemplo"), inovar("Ana Maria Teste Exemplo"))
        assertEquals(MatchConfidence.HIGH, StudentMatcher.confidence(s))
    }

    @Test fun differentSchoolLowersConfidence() {
        val same = StudentMatcher.score(siga("Ana Exemplo"), inovar("Ana Maria Exemplo"))
        val other = StudentMatcher.score(siga("Ana Exemplo", school = "EB Outra Terra"), inovar("Ana Maria Exemplo"))
        assertTrue(other < same)
    }

    @Test fun siblingIsNotSuggestedAsHigh() {
        val s = StudentMatcher.score(siga("Rui Exemplo"), inovar("Ana Maria Exemplo"))
        val c = StudentMatcher.confidence(s)
        assertTrue(c == null || c == MatchConfidence.LOW, "irmão não deve ter confiança alta: $s")
    }

    @Test fun reconcileUpdatesKnownAndProposesNew() {
        val ana = StudentMatcher.createStudent(siga("Ana Exemplo"), id = "s1")
        val rui = StudentMatcher.createStudent(siga("Rui Exemplo", id = "1000002"), id = "s2")
        val fetched = listOf(inovar("Ana Maria Exemplo", "42"), inovar("Rui Pedro Exemplo", "43"))

        val result = StudentMatcher.reconcile(listOf(ana, rui), fetched)
        assertEquals(2, result.pending.size)
        val anaPending = result.pending.first { it.candidate.externalId == "42" }
        assertEquals("s1", anaPending.suggestions.first().student.id)
        val ruiPending = result.pending.first { it.candidate.externalId == "43" }
        assertEquals("s2", ruiPending.suggestions.first().student.id)

        // depois de ligar, uma nova reconciliação já não tem pendentes e atualiza dados
        val linked = listOf(StudentMatcher.link(ana, fetched[0]), StudentMatcher.link(rui, fetched[1]))
        val again = StudentMatcher.reconcile(linked, listOf(inovar("Ana Maria Exemplo", "42").copy(className = "6.º B")))
        assertTrue(again.pending.isEmpty())
        assertEquals("6.º B", again.students.first { it.id == "s1" }.link(Source.INOVAR)?.className)
    }

    @Test fun doesNotSuggestStudentAlreadyLinkedToSameAccount() {
        val ana = Student("s1", "Ana", listOf(siga("Ana Exemplo"), inovar("Ana Exemplo", "42")))
        val suggestions = StudentMatcher.suggest(listOf(ana), inovar("Ana Exemplo", "99"))
        assertTrue(suggestions.isEmpty())
    }

    @Test fun defaultDisplayNameIsFirstAndLast() {
        assertEquals("Ana Exemplo", StudentMatcher.defaultDisplayName("ANA MARIA EXEMPLO"))
        assertEquals("Educando 2", StudentMatcher.defaultDisplayName("Educando 2"))
    }

    @Test fun reconcileReplacesPlaceholderButKeepsCustomName() {
        val placeholder = Student("s1", "Educando 1", listOf(siga("Educando 1")))
        val custom = Student("s2", "Aninha", listOf(siga("Educando 2", id = "1000002")))
        val fetched = listOf(siga("ANA MARIA EXEMPLO"), siga("RUI TESTE", id = "1000002"))
        val r = StudentMatcher.reconcile(listOf(placeholder, custom), fetched)
        assertEquals("Ana Exemplo", r.students[0].displayName)
        assertEquals("Aninha", r.students[1].displayName)
    }

    @Test fun linkingRealNameReplacesPlaceholderDisplay() {
        val st = Student("s1", "Educando 1", listOf(siga("Educando 1")))
        val linked = StudentMatcher.link(st, inovar("Ana Maria Exemplo"))
        assertEquals("Ana Exemplo", linked.displayName)
    }
}
