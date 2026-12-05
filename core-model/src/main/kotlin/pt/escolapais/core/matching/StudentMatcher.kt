package pt.escolapais.core.matching

import pt.escolapais.core.model.PlatformStudent
import pt.escolapais.core.model.Source
import pt.escolapais.core.model.Student
import pt.escolapais.core.model.pairKey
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
    /** Educandos já guardados que foram fundidos: (id removido, id que ficou). */
    val merged: List<Pair<String, String>> = emptyList(),
)

/**
 * Associação do mesmo educando entre plataformas: normalização do nome + escola, com confirmação do utilizador.
 *
 * Fluxo na app:
 * 1. Depois de `students()` de um conector, chamar [reconcile] com os educandos já guardados.
 * 2. Para cada [PendingLink]: se houver sugestões, perguntar "É a mesma pessoa que <nome>?" (pré-selecionar
 *    se `HIGH`); se o utilizador confirmar → [link]; senão → [createStudent].
 * 3. Casos claros (nome compatível + escola/ano sem contradição, sem ambiguidade) são ligados/fundidos logo em
 *    [reconcile]/[mergeStudents]; o encarregado pode juntar ou separar à mão (separações nunca são refeitas).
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
        if (isPlaceholderName(a) || isPlaceholderName(b)) return 0.0
        if (ta == tb) return 1.0
        val sa = ta.toSet()
        val sb = tb.toSet()
        val sameFirst = ta.first() == tb.first()
        val sameLast = ta.last() == tb.last()
        // Um nome é versão abreviada do outro (ex.: "Ana Silva" vs "Ana Maria Exemplo Silva").
        if (sameFirst && sameLast && (sa.containsAll(sb) || sb.containsAll(sa))) return 0.92
        // Primeiro e último nome do mais curto estão contidos no mais longo (nomes do meio a mais/menos).
        val (short, long) = if (ta.size <= tb.size) ta to sb else tb to sa
        if (short.size >= 2 && short.first() in long && short.last() in long) return 0.9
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
        if (s > 0.0) {
            val ga = gradeNumber(a)
            val gb = gradeNumber(b)
            if (ga != null && gb != null) s += if (ga == gb) 0.03 else -0.15
        }
        return s.coerceIn(0.0, 1.0)
    }

    /** Ano de escolaridade (primeiro número de "6.º Ano" / "6.º B"), se existir. */
    fun gradeNumber(p: PlatformStudent): Int? =
        listOfNotNull(p.gradeLabel, p.className).firstNotNullOfOrNull { Regex("\\d+").find(it)?.value?.toIntOrNull() }

    /** Escolas compatíveis: ambas conhecidas e com tokens significativos em comum (>= 50% do menor conjunto). */
    fun schoolsMatch(a: PlatformStudent, b: PlatformStudent): Boolean {
        val sa = a.schoolName?.let(::schoolTokens).orEmpty()
        val sb = b.schoolName?.let(::schoolTokens).orEmpty()
        if (sa.isEmpty() || sb.isEmpty()) return false
        return sa.intersect(sb).size.toDouble() / minOf(sa.size, sb.size) >= 0.5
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

    private fun hasName(p: PlatformStudent) = p.fullName.isNotBlank() && !isPlaceholderName(p.fullName)

    private fun accountsOf(st: Student) = st.links.mapTo(hashSetOf()) { it.source to it.accountKey }

    private fun isApart(a: Student, b: Student): Boolean {
        val flags = a.apart + b.apart
        return flags.isNotEmpty() && a.links.any { x -> b.links.any { y -> pairKey(x.key, y.key) in flags } }
    }

    /** [a] e [b] podem ser fundidos: contas distintas e nunca separados pelo encarregado. */
    private fun mergeable(a: Student, b: Student) =
        a.id != b.id && accountsOf(a).intersect(accountsOf(b)).isEmpty() && !isApart(a, b)

    private fun nameMatch(a: Student, b: Student): Boolean =
        a.links.any { x -> b.links.any { y -> x.source != y.source && confidence(score(x, y)) == MatchConfidence.HIGH } }

    /** Heurística sem nomes: um só educando só-SIGA e um só só-Inovar, escola compatível (e ano, se ambos o indicarem). */
    private fun schoolHeuristic(students: List<Student>): Pair<Student, Student>? {
        val siga = students.filter { st -> st.links.all { it.source == Source.SIGA } }
        val inovar = students.filter { st -> st.links.all { it.source == Source.INOVAR } }
        if (siga.size != 1 || inovar.size != 1) return null
        val a = siga[0]
        val b = inovar[0]
        if (!mergeable(a, b)) return null
        // Só quando falta o nome real de um dos lados (senão a comparação de nomes é que decide).
        if (a.links.all(::hasName) && b.links.all(::hasName)) return null
        val ok = a.links.any { x ->
            b.links.any { y ->
                schoolsMatch(x, y) && (gradeNumber(x)?.let { gx -> gradeNumber(y)?.let { it == gx } } ?: true)
            }
        }
        return if (ok) a to b else null
    }

    /** Resultado de [mergeStudents]: nova lista e pares (removido → sobrevivente) para migrar chaves locais. */
    data class MergeOutcome(val students: List<Student>, val merged: List<Pair<String, String>>)

    /**
     * Junta automaticamente educandos que são claramente a mesma pessoa (nome compatível + escola/ano não
     * contraditórios, par sem ambiguidade) ou, sem nomes, pela escola. Fica o que vem primeiro na lista.
     * Respeita [Student.apart]. Nunca separa nada.
     */
    fun mergeStudents(students: List<Student>): MergeOutcome {
        var list = students
        val merged = mutableListOf<Pair<String, String>>()
        while (true) {
            val pairs = mutableListOf<Pair<Student, Student>>()
            for (i in list.indices) for (j in i + 1 until list.size) {
                if (mergeable(list[i], list[j]) && nameMatch(list[i], list[j])) pairs += list[i] to list[j]
            }
            // Só pares sem ambiguidade: cada educando aparece num único par.
            val pick = pairs.firstOrNull { (a, b) ->
                pairs.count { it.first.id == a.id || it.second.id == a.id } == 1 &&
                    pairs.count { it.first.id == b.id || it.second.id == b.id } == 1
            } ?: schoolHeuristic(list)
            if (pick == null) return MergeOutcome(list, merged)
            val (keep, drop) = pick
            val joined = join(keep, drop)
            list = list.filter { it.id != drop.id }.map { if (it.id == keep.id) joined else it }
            merged += drop.id to keep.id
        }
    }

    /** Nome escolhido pelo encarregado (não provisório e diferente do nome por omissão de qualquer ligação). */
    fun hasCustomName(st: Student): Boolean =
        !isPlaceholderName(st.displayName) && st.links.none { defaultDisplayName(it.fullName) == st.displayName }

    /**
     * Junta [other] em [keep] (mantém o id de [keep]). Nome: o personalizado (de [keep], senão de [other]), senão o
     * nome real (Inovar primeiro). A foto vem de [Student.photoBase64] (Inovar primeiro).
     */
    fun join(keep: Student, other: Student): Student {
        val links = (keep.links + other.links).distinctBy { it.key }
        val name = when {
            hasCustomName(keep) -> keep.displayName
            hasCustomName(other) -> other.displayName
            else -> links.sortedBy { if (it.source == Source.INOVAR) 0 else 1 }.firstOrNull(::hasName)
                ?.let { defaultDisplayName(it.fullName) } ?: keep.displayName
        }
        return Student(keep.id, name, links, keep.apart + other.apart)
    }

    /**
     * Separa [st] numa ligação por educando. O primeiro mantém o id e o nome; os restantes recebem [newId] e o nome
     * da respetiva ligação. Todos ficam marcados para nunca serem juntados automaticamente.
     */
    fun split(st: Student, newId: () -> String): List<Student> {
        if (st.links.size < 2) return listOf(st)
        val flags = st.apart + st.links.flatMapIndexed { i, x -> st.links.drop(i + 1).map { y -> pairKey(x.key, y.key) } }
        return st.links.mapIndexed { i, l ->
            if (i == 0) st.copy(links = listOf(l), apart = flags)
            else Student(newId(), if (hasName(l)) defaultDisplayName(l.fullName) else st.displayName, listOf(l), flags)
        }
    }

    /**
     * Atualiza ligações já conhecidas (mesma [PlatformStudent.key]); os restantes ficam como pendentes, exceto os
     * que se reconhecem sem dúvida como um educando existente (ou um com o outro), que são ligados/criados logo.
     * Também funde educandos já guardados que passaram a coincidir. [MergeOutcome.merged] devolve os ids removidos.
     */
    fun reconcile(
        students: List<Student>,
        fetched: List<PlatformStudent>,
        newId: () -> String = { UUID.randomUUID().toString() },
    ): ReconcileResult {
        val byKey = fetched.associateBy { it.key }
        val updated = students.map { st ->
            upgradePlaceholder(st.copy(links = st.links.map { byKey[it.key] ?: it }))
        }
        val known = updated.flatMapTo(hashSetOf()) { st -> st.links.map { it.key } }
        val fresh = fetched.filter { it.key !in known }
        // Candidatos novos entram como educandos provisórios para o mesmo algoritmo de fusão.
        val temps = fresh.map { Student("pending:${it.key}", defaultDisplayName(it.fullName), listOf(it)) }
        val outcome = mergeStudents(updated + temps)
        val result = outcome.students.mapNotNull { st ->
            when {
                !st.id.startsWith("pending:") -> upgradePlaceholder(st)
                st.links.size > 1 -> upgradePlaceholder(st.copy(id = newId()))
                else -> null // continua pendente
            }
        }
        val stillPending = outcome.students.filter { it.id.startsWith("pending:") && it.links.size == 1 }
            .map { it.links.single() }
        val pending = stillPending.map { PendingLink(it, suggest(result, it)) }
        val removed = outcome.merged.filter { !it.first.startsWith("pending:") }
        return ReconcileResult(result, pending, removed)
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
