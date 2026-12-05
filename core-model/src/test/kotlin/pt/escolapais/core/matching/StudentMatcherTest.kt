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

    @Test fun reconcileUpdatesKnownAndLinksClearMatches() {
        val ana = StudentMatcher.createStudent(siga("Ana Exemplo"), id = "s1")
        val rui = StudentMatcher.createStudent(siga("Rui Exemplo", id = "1000002"), id = "s2")
        val fetched = listOf(inovar("Ana Maria Exemplo", "42"), inovar("Rui Pedro Exemplo", "43"))

        val result = StudentMatcher.reconcile(listOf(ana, rui), fetched)
        assertTrue(result.pending.isEmpty())
        assertEquals(setOf(Source.SIGA, Source.INOVAR), result.students.first { it.id == "s1" }.sources)
        assertEquals("43", result.students.first { it.id == "s2" }.link(Source.INOVAR)?.externalId)

        val again = StudentMatcher.reconcile(result.students, listOf(inovar("Ana Maria Exemplo", "42").copy(className = "6.º B")))
        assertTrue(again.pending.isEmpty())
        assertEquals("6.º B", again.students.first { it.id == "s1" }.link(Source.INOVAR)?.className)
    }

    @Test fun unrelatedCandidateStaysPending() {
        val ana = StudentMatcher.createStudent(siga("Ana Exemplo"), id = "s1")
        val r = StudentMatcher.reconcile(listOf(ana), listOf(inovar("Tiago Outro Nome", "50")))
        assertEquals(1, r.pending.size)
    }

    @Test fun accentsAndMiddleNamesStillMatch() {
        val s = StudentMatcher.score(siga("JOÃO PEDRO DA CONCEIÇÃO LOPES"), inovar("Joao Lopes"))
        assertEquals(MatchConfidence.HIGH, StudentMatcher.confidence(s))
    }

    @Test fun schoolNamesAreComparedBySignificantTokens() {
        val a = siga("X", school = "Escola Básica Escultor Francisco dos Santos")
        val b = inovar("Y", school = "Agrupamento de Escolas Escultor Francisco dos Santos")
        assertTrue(StudentMatcher.schoolsMatch(a, b))
        assertTrue(!StudentMatcher.schoolsMatch(a, b.copy(schoolName = "Agrupamento de Escolas Outra Terra")))
    }

    @Test fun differentGradeLowersScore() {
        val same = StudentMatcher.score(siga("Ana Exemplo").copy(gradeLabel = "6.º Ano"), inovar("Ana Exemplo").copy(className = "6.º B"))
        val other = StudentMatcher.score(siga("Ana Exemplo").copy(gradeLabel = "6.º Ano"), inovar("Ana Exemplo").copy(className = "8.º B"))
        assertTrue(other < same)
    }

    @Test fun placeholderNamesNeverMatchByName() {
        assertEquals(0.0, StudentMatcher.nameScore("Educando 1", "Educando 1"))
    }

    @Test fun placeholderSigaMergesWithInovarWhenSchoolsMatchAndAloneOnEachSide() {
        val sigaSt = Student("a", "Educando 1", listOf(siga("Educando 1", school = "Escola Básica Escultor Francisco dos Santos")))
        val ino = Student("b", "Ana Exemplo", listOf(inovar("Ana Maria Exemplo", school = "Agrupamento de Escolas Escultor Francisco dos Santos")))
        val r = StudentMatcher.mergeStudents(listOf(sigaSt, ino))
        assertEquals(1, r.students.size)
        assertEquals("Ana Exemplo", r.students[0].displayName)
        assertEquals(listOf("b" to "a"), r.merged)
    }

    @Test fun heuristicDoesNotFireWithTwoCandidatesOnOneSide() {
        val s1 = Student("a", "Educando 1", listOf(siga("Educando 1", "1")))
        val s2 = Student("c", "Educando 2", listOf(siga("Educando 2", "2")))
        val ino = Student("b", "Ana Exemplo", listOf(inovar("Ana Maria Exemplo")))
        assertEquals(3, StudentMatcher.mergeStudents(listOf(s1, s2, ino)).students.size)
    }

    @Test fun migratesTwoExistingSeparateProfilesKeepingCustomNameAndPhoto() {
        val sigaSt = Student("a", "Aninha", listOf(siga("ANA MARIA EXEMPLO")))
        val ino = Student("b", "Ana Exemplo", listOf(inovar("Ana Maria Exemplo").copy(photoBase64 = "FOTO")))
        val r = StudentMatcher.reconcile(listOf(sigaSt, ino), emptyList())
        assertEquals(1, r.students.size)
        assertEquals("Aninha", r.students[0].displayName)
        assertEquals("FOTO", r.students[0].photoBase64)
        assertEquals(listOf("b" to "a"), r.merged)
    }

    @Test fun splitMarksPairsApartAndIsNotReMerged() {
        val merged = Student("a", "Ana Exemplo", listOf(siga("Ana Exemplo"), inovar("Ana Maria Exemplo")))
        var n = 0
        val parts = StudentMatcher.split(merged) { "n${++n}" }
        assertEquals(2, parts.size)
        assertEquals("a", parts[0].id)
        val r = StudentMatcher.reconcile(parts, emptyList())
        assertEquals(2, r.students.size)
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
