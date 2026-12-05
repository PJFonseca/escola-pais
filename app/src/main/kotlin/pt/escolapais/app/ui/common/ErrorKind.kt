package pt.escolapais.app.ui.common

import pt.escolapais.core.model.Source
import pt.escolapais.core.result.ConnectorError

/** Categorias de erro apresentadas ao utilizador. A UI decide pelo TIPO do erro, nunca pelo texto. */
enum class ErrorKind(val severity: Int) {
    CAPTCHA(6), CREDENTIALS(5), ACTION_ON_SITE(4), PORTAL_DOWN(3), OFFLINE(2), BROKEN(1),
}

fun ConnectorError.kind(): ErrorKind = when (this) {
    is ConnectorError.CaptchaRequired -> ErrorKind.CAPTCHA
    is ConnectorError.AuthFailed, is ConnectorError.SessionExpired -> ErrorKind.CREDENTIALS
    is ConnectorError.ActionRequiredOnWebsite -> ErrorKind.ACTION_ON_SITE
    is ConnectorError.Network -> if (httpCode == null) ErrorKind.OFFLINE else ErrorKind.PORTAL_DOWN
    is ConnectorError.NotAvailableAtSchool, is ConnectorError.Unexpected, is ConnectorError.Rejected -> ErrorKind.BROKEN
}

/** Erro mais grave de um mapa de falhas (para mostrar uma só mensagem por secção). */
fun Map<Source, ConnectorError>.worst(): Pair<Source, ConnectorError>? =
    entries.maxByOrNull { it.value.kind().severity }?.let { it.key to it.value }

/** Erros que pedem uma ação do encarregado na conta (captcha, palavra-passe, confirmar no site). */
fun ConnectorError.needsAccountAction(): Boolean = kind().let {
    it == ErrorKind.CAPTCHA || it == ErrorKind.CREDENTIALS || it == ErrorKind.ACTION_ON_SITE
}
