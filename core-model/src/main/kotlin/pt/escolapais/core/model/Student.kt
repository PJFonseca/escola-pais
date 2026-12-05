package pt.escolapais.core.model

import kotlinx.serialization.Serializable

/**
 * Educando tal como uma plataforma o vê. Devolvido por [pt.escolapais.core.connector.SchoolConnector.students]
 * e passado de volta ao mesmo conector em todos os pedidos de dados.
 *
 * @property externalId id do educando na plataforma (SIGA: `IdUserChilds[i]`; Inovar: `idAluno`).
 * @property accountKey identifica a conta/instância (ex.: "siga:node2", "inovar:agr-exemplo.inovarmais.com").
 *   Juntamente com [source] e [externalId] identifica univocamente o registo.
 * @property attributes dados privados do conector necessários para pedidos posteriores
 *   (ex.: SIGA `IdUserChildsEncrypted`, Inovar `MatriculaId`/`TipoEnsino`). A app trata-os como opacos,
 *   persiste-os e devolve-os intactos. Chaves recomendadas em [PlatformStudent.Keys].
 */
@Serializable
data class PlatformStudent(
    val source: Source,
    val accountKey: String,
    val externalId: String,
    val fullName: String,
    val schoolName: String? = null,
    /** Ano letivo, ex.: "2026/2027". */
    val schoolYear: String? = null,
    /** Ano de escolaridade legível, ex.: "6.º ano". */
    val gradeLabel: String? = null,
    /** Turma, ex.: "6.º B". */
    val className: String? = null,
    /** Fotografia (JPEG em base64) quando a plataforma a fornece. Não persistir em claro fora do armazenamento da app. */
    val photoBase64: String? = null,
    val attributes: Map<String, String> = emptyMap(),
) {
    /** Chave estável para mapas/BD: "SIGA|<accountKey>|<externalId>". */
    val key: String get() = "${source.name}|$accountKey|$externalId"

    override fun toString(): String =
        "PlatformStudent(source=$source, accountKey=$accountKey, externalId=$externalId, school=$schoolName)"

    /** Chaves recomendadas para [attributes]. Cada conector pode acrescentar as suas (prefixadas). */
    object Keys {
        const val SIGA_ENCRYPTED_ID = "siga.idUserEncrypted"
        const val SIGA_SCHOOL_ID = "siga.idSchool"
        const val SIGA_SCHOOL_YEAR_ID = "siga.idSchoolYear"
        const val SIGA_PROJECT_ID = "siga.idProject"
        const val INOVAR_ENROLLMENT_ID = "inovar.matriculaId"
        const val INOVAR_TEACHING_TYPE = "inovar.tipoEnsino"
        const val INOVAR_CLASS_ID = "inovar.turmaId"
    }
}

/**
 * Educando na app: uma pessoa, possivelmente presente em várias plataformas.
 * As ligações entre plataformas são propostas por [pt.escolapais.core.matching.StudentMatcher]
 * e confirmadas pelo encarregado.
 *
 * @property id id local gerado pela app (UUID).
 * @property displayName nome curto a mostrar (por omissão o primeiro nome; editável).
 */
@Serializable
data class Student(
    val id: String,
    val displayName: String,
    val links: List<PlatformStudent>,
    /**
     * Pares de ligações (chaves [PlatformStudent.key] ordenadas, ver [pairKey]) que o encarregado separou à mão:
     * a app nunca os volta a juntar automaticamente.
     */
    val apart: Set<String> = emptySet(),
) {
    /** Fotografia a mostrar: a do Inovar, senão a do SIGA (base64). */
    val photoBase64: String?
        get() = links(Source.INOVAR).firstNotNullOfOrNull { it.photoBase64?.takeIf(String::isNotBlank) }
            ?: links.firstNotNullOfOrNull { it.photoBase64?.takeIf(String::isNotBlank) }

    fun link(source: Source): PlatformStudent? = links.firstOrNull { it.source == source }
    fun links(source: Source): List<PlatformStudent> = links.filter { it.source == source }
    val sources: Set<Source> get() = links.mapTo(linkedSetOf()) { it.source }

    /** Acrescenta uma ligação (substitui se já existir com a mesma [PlatformStudent.key]). */
    fun withLink(link: PlatformStudent): Student =
        copy(links = links.filterNot { it.key == link.key } + link)

    fun withoutLink(key: String): Student = copy(links = links.filterNot { it.key == key })
}

/** Chave estável de um par de ligações (independente da ordem). */
fun pairKey(a: String, b: String): String = if (a <= b) "$a~$b" else "$b~$a"
