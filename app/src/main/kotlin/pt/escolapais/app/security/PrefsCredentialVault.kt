package pt.escolapais.app.security

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import pt.escolapais.app.di.Block
import pt.escolapais.app.di.CredentialVault
import pt.escolapais.app.di.StoredAccount
import pt.escolapais.core.connector.Credentials
import pt.escolapais.core.model.Source

/**
 * Cofre de credenciais sobre [SharedPreferences]. Em produção as preferências são cifradas com uma chave do
 * Android Keystore ([create]); nos testes usa-se uma implementação em memória.
 * Cada conta é um valor JSON na chave `acc:<accountKey>`. Nunca regista credenciais em logs.
 */
class PrefsCredentialVault(private val prefs: SharedPreferences) : CredentialVault {
    private val json = Json { ignoreUnknownKeys = true }

    override suspend fun save(accountKey: String, source: Source, portal: String?, credentials: Credentials) =
        withContext(Dispatchers.IO) {
            // Um novo login bem-sucedido limpa qualquer bloqueio anterior.
            put(StoredAccount(accountKey, source, portal, credentials.username, credentials.password))
        }

    override suspend fun delete(accountKey: String) = withContext(Dispatchers.IO) {
        prefs.edit().remove(PREFIX + accountKey).commit()
        Unit
    }

    override suspend fun loadAll(): List<StoredAccount> = withContext(Dispatchers.IO) {
        prefs.all.entries
            .filter { it.key.startsWith(PREFIX) }
            .mapNotNull { (_, v) -> (v as? String)?.let { runCatching { json.decodeFromString<StoredAccount>(it) }.getOrNull() } }
            .sortedBy { it.accountKey }
    }

    override suspend fun setBlocked(accountKey: String, block: Block?) = withContext(Dispatchers.IO) {
        val current = prefs.getString(PREFIX + accountKey, null)
            ?.let { runCatching { json.decodeFromString<StoredAccount>(it) }.getOrNull() }
            ?: return@withContext
        put(current.copy(blocked = block))
    }

    private fun put(account: StoredAccount) {
        prefs.edit().putString(PREFIX + account.accountKey, json.encodeToString(StoredAccount.serializer(), account)).commit()
    }

    companion object {
        private const val PREFIX = "acc:"
        private const val FILE = "escolapais_vault"

        /**
         * Preferências cifradas (AES-256, chave no Keystore). Se o Keystore perder a chave (restauro de backup,
         * clone do telemóvel, reinstalação) o ficheiro fica ilegível: apaga-se e o utilizador entra de novo.
         */
        fun create(context: Context): PrefsCredentialVault {
            val app = context.applicationContext
            fun open(): SharedPreferences {
                val key = MasterKey.Builder(app).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
                return EncryptedSharedPreferences.create(
                    app, FILE, key,
                    EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                    EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
                )
            }
            fun openChecked() = open().also { it.all } // força a desencriptação para detetar chaves perdidas
            val prefs = try {
                openChecked()
            } catch (first: Exception) {
                // Erros transitórios do Keystore (comuns em alguns fabricantes): tenta de novo uma vez, sem apagar nada.
                try {
                    openChecked()
                } catch (second: Exception) {
                    // Só se apaga quando o ficheiro/chave estão mesmo irrecuperáveis; senão propaga (a UI mostra "tentar de novo").
                    if (!second.isUnrecoverableKeyLoss()) throw second
                    app.deleteSharedPreferences(FILE)
                    open()
                }
            }
            return PrefsCredentialVault(prefs)
        }

        private fun Throwable.isUnrecoverableKeyLoss(): Boolean =
            generateSequence(this) { it.cause }.take(8).any {
                it is java.security.GeneralSecurityException ||
                    it.javaClass.name == "com.google.crypto.tink.shaded.protobuf.InvalidProtocolBufferException" ||
                    it.javaClass.simpleName == "InvalidProtocolBufferException"
            }
    }
}
