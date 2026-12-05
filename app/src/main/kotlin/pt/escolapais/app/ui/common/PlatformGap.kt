package pt.escolapais.app.ui.common

import pt.escolapais.core.model.Source
import pt.escolapais.core.model.Student

/** Porque é que um separador de uma plataforma não tem dados para o educando. */
enum class PlatformGap {
    /** Tem dados (ou a conta está ligada ao educando): mostrar o conteúdo. */
    NONE,

    /** Não existe nenhuma conta desta plataforma: convidar a adicionar. */
    NO_ACCOUNT,

    /** Há conta desta plataforma, mas este educando não está ligado a ela: convidar a ligar perfis. */
    NOT_LINKED,
}

/**
 * Escolhe o estado vazio de uma secção da [source].
 * [accounts] = contas registadas (accountKey → plataforma); [hasCapability] = o educando tem a funcionalidade.
 */
fun platformGap(source: Source, hasCapability: Boolean, accounts: Map<String, Source>, student: Student?): PlatformGap = when {
    hasCapability -> PlatformGap.NONE
    accounts.values.none { it == source } -> PlatformGap.NO_ACCOUNT
    student != null && student.links.none { it.source == source } -> PlatformGap.NOT_LINKED
    else -> PlatformGap.NONE
}
