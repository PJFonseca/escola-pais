package pt.escolapais.core.connector

/**
 * Credenciais de uma conta numa plataforma. Vivem só em memória e no Android Keystore (app).
 * [toString] nunca mostra a palavra-passe.
 */
class Credentials(val username: String, val password: String) {
    override fun toString(): String = "Credentials(username=***, password=***)"
    override fun equals(other: Any?): Boolean =
        other is Credentials && other.username == username && other.password == password
    override fun hashCode(): Int = 31 * username.hashCode() + password.hashCode()
}
