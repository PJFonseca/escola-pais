package pt.escolapais.app.ui.common

import android.net.Uri
import pt.escolapais.app.BuildConfig

/**
 * Endereço do GitHub com um relatório pré-preenchido (versão, secção e tipo de erro). Nada é enviado
 * automaticamente: abre-se no navegador e o utilizador decide. Sem dados pessoais.
 */
fun reportProblemUrl(section: String? = null, kind: ErrorKind? = null): String {
    val body = buildString {
        appendLine("Versão da app: ${BuildConfig.VERSION_NAME}")
        if (section != null) appendLine("Secção: $section")
        if (kind != null) appendLine("Tipo de erro: ${kind.name}")
        appendLine()
        appendLine("O que aconteceu? (não inclua nomes, palavras-passe nem dados dos educandos)")
    }
    return "https://github.com/PJFonseca/escola-pais/issues/new?title=" + Uri.encode("Problema numa secção") + "&body=" + Uri.encode(body)
}
