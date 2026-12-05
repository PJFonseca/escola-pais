package pt.escolapais.core.matching

import pt.escolapais.core.model.PlatformStudent
import pt.escolapais.core.model.Student
import java.text.Normalizer
import java.util.UUID

/** Confiança de uma sugestão de associação. A app pede SEMPRE confirmação ao encarregado. */
enum class MatchConfidence { HIGH, MEDIUM, LOW }

/** Sugestão: [candidate] (vindo de uma plataforma) parece ser o mesmo educando que [student]. */
data class MatchSuggestion(
    val candidate: PlatformStudent,
    val student: Student,
    val score: Double,
    val confidence: MatchConfidence,
)

/** Educando novo à espera de decisão: ligar a uma das [suggestions] ou criar um [Student] novo. */
data class PendingLink(
    val candidate: PlatformStudent,
    val suggestions: List<MatchSuggestion>,
)

/**
 * Resultado de [StudentMatcher.reconcile].
 * @property students lista de educandos com as ligações já conhecidas atualizadas (nome, turma, atributos).
 * @property pending educandos vindos da plataforma que ainda não estão ligados a nenhum [Student].
 */
data class ReconcileResult(
    val students: List<Student>,
    val pending: List<PendingLink>,
)

/**
 * Associação do mesmo educando entre plataformas: normalização do nome + escola, com confirmação do utilizador.
 *
 * Fluxo na app:
 * 1. Depois de `students()` de um conector, chamar [reconcile] com os educandos já guardados.
 * 2. Para cada [PendingLink]: se houver sugestões, perguntar "É a mesma pessoa que <nome>?" (pré-selecionar
 *    se `HIGH`); se o utilizador confirmar → [link]; senão → [createStudent].
 * 3. Nunca associar automaticamente sem confirmação.
 */
object StudentMatcher {

    /** Partículas ignoradas na comparação de nomes. */
    private val NAME_PARTICLES = setOf("de", "da", "do", "das", "dos", "e", "d")

    /** Palavras genéricas ignoradas na comparação de escolas. */
    private val SCHOOL_STOPWORDS = setOf(
        "escola", "escolas", "agrupamento", "basica", "secundaria", "eb", "ebi", "eb1", "eb23", "es", "ji",
        "jardim", "infancia", "integrada", "n", "no", "nº", "de", "da", "do", "das", "dos", "e", "com", "ciclo",
        "ciclos", "1", "2", "3", "1º", "2º", "3º", "o", "a",
    )

    /** Minúsculas, sem acentos, só letras/dígitos separados por um espaço. */
    fun normalize(text: String): String =
        Normalizer.normalize(text, Normalizer.Form.NFD)
            .replace(Regex("\\p{M}+"), "")
            .lowercase()
            .replace(Regex("[^a-z0-9]+"), " ")
            .trim()

    /** Tokens do nome sem partículas ("Ana Maria da Silva" → [ana, maria, silva]). */
    fun nameTokens(name: String): List<String> =
        normalize(name).split(' ').filter { it.isNotEmpty() && it !in NAME_PARTICLES }

    fun schoolTokens(school: String): Set<String> =
        normalize(school).split(' ').filter { it.isNotEmpty() && it !in SCHOOL_STOPWORDS }.toSet()

    /** Semelhança de nomes em [0, 1]. */
    fun nameScore(a: String, b: String): Double {
        val ta = nameTokens(a)
        val tb = nameTokens(b)
        if (ta.isEmpty() || tb.isEmpty()) return 0.0
        if (ta == tb) return 1.0
        val sa = ta.toSet()
        val sb = tb.toSet()
        val sameFirst = ta.first() == tb.first()
        val sameLast = ta.last() == tb.last()
        // Um nome é versão abreviada do outro (ex.: "Ana Silva" vs "Ana Maria Exemplo Silva").
        if (sameFirst && sameLast && (sa.containsAll(sb) || sb.containsAll(sa))) return 0.92
        if (sameFirst && sameLast) return 0.85
        val jaccard = sa.intersect(sb).size.toDouble() / sa.union(sb).size
        return if (sameFirst) 0.5 + jaccard * 0.3 else jaccard * 0.6
    }

    /**
     * Pontuação final em [0, 1]: nome, ajustado pela escola quando ambas as plataformas a indicam.
     * Escolas diferentes penalizam (podem ser irmãos com nomes parecidos noutra escola).
     */
    fun score(a: PlatformStudent, b: PlatformStudent): Double {
        var s = nameScore(a.fullName, b.fullName)
        val sa = a.schoolName?.let(::schoolTokens).orEmpty()
        val sb = b.schoolName?.let(::schoolTokens).orEmpty()
        if (sa.isNotEmpty() && sb.isNotEmpty()) {
            val overlap = sa.intersect(sb).size.toDouble() / minOf(sa.size, sb.size)
            s += if (overlap >= 0.5) 0.05 else -0.15
        }
        return s.coerceIn(0.0, 1.0)
    }

    fun confidence(score: Double): MatchConfidence? = when {
        score >= 0.9 -> MatchConfidence.HIGH
        score >= 0.7 -> MatchConfidence.MEDIUM
        score >= 0.5 -> MatchConfidence.LOW
        else -> null
    }

    /**
     * Sugestões para [candidate] entre [students], melhor primeiro. Exclui educandos que já têm uma ligação
     * da mesma conta (mesma `source` + `accountKey`) — uma conta não tem o mesmo educando duas vezes.
     */
    fun suggest(students: List<Student>, candidate: PlatformStudent): List<MatchSuggestion> =
        students
            .filter { st -> st.links.none { it.source == candidate.source && it.accountKey == candidate.accountKey } }
            .mapNotNull { st ->
                val best = st.links.maxOfOrNull { score(it, candidate) } ?: return@mapNotNull null
                confidence(best)?.let { MatchSuggestion(candidate, st, best, it) }
            }
            .sortedByDescending { it.score }

    /**
     * Atualiza ligações já conhecidas (mesma [PlatformStudent.key]) e devolve os educandos novos como [PendingLink].
     */
    fun reconcile(students: List<Student>, fetched: List<PlatformStudent>): ReconcileResult {
        val byKey = fetched.associateBy { it.key }
        val updated = students.map { st ->
            upgradePlaceholder(st.copy(links = st.links.map { byKey[it.key] ?: it }))
        }
        val known = updated.flatMapTo(hashSetOf()) { st -> st.links.map { it.key } }
        val pending = fetched.filter { it.key !in known }.map { PendingLink(it, suggest(updated, it)) }
        return ReconcileResult(updated, pending)
    }

    /** O utilizador confirmou: [candidate] é o mesmo educando que [student]. */
    fun link(student: Student, candidate: PlatformStudent): Student = upgradePlaceholder(student.withLink(candidate))

    /** O utilizador disse que é um educando novo. */
    fun createStudent(
        candidate: PlatformStudent,
        id: String = UUID.randomUUID().toString(),
    ): Student = Student(id = id, displayName = defaultDisplayName(candidate.fullName), links = listOf(candidate))

    private val PLACEHOLDER = Regex("^Educando( \\d+)?$")

    /** "Educando", "Educando 2": nome provisório usado quando a plataforma não dá o nome real. */
    fun isPlaceholderName(name: String): Boolean = PLACEHOLDER.matches(name.trim())

    /** Primeiro + último nome, com a capitalização normalizada ("ANA MARIA EXEMPLO" → "Ana Exemplo"). */
    fun defaultDisplayName(fullName: String): String {
        val parts = fullName.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (parts.isEmpty()) return fullName
        if (isPlaceholderName(fullName)) return fullName.trim()
        val picked = if (parts.size > 1) listOf(parts.first(), parts.last()) else parts
        return picked.joinToString(" ") { w -> w.lowercase().replaceFirstChar { it.titlecase() } }
    }

    /** Se o nome mostrado é provisório e há um nome real numa ligação, usa-o (nunca mexe em nomes personalizados). */
    private fun upgradePlaceholder(st: Student): Student {
        if (!isPlaceholderName(st.displayName)) return st
        val real = st.links.firstOrNull { !isPlaceholderName(it.fullName) && it.fullName.isNotBlank() } ?: return st
        return st.copy(displayName = defaultDisplayName(real.fullName))
    }
}
