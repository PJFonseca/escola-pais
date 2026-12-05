package pt.escolapais.app.security

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import pt.escolapais.app.di.Block
import pt.escolapais.app.di.CredentialVault
import pt.escolapais.app.di.StoredAccount
import pt.escolapais.core.connector.Credentials
import pt.escolapais.core.model.Source

/** Só abre o Keystore na primeira utilização (em IO), para não atrasar o arranque da app. */
class LazyCredentialVault(factory: () -> CredentialVault) : CredentialVault {
    private val inner by lazy(factory)
    private suspend fun vault() = withContext(Dispatchers.IO) { inner }

    override suspend fun save(accountKey: String, source: Source, portal: String?, credentials: Credentials) =
        vault().save(accountKey, source, portal, credentials)

    override suspend fun delete(accountKey: String) = vault().delete(accountKey)
    override suspend fun loadAll(): List<StoredAccount> = vault().loadAll()
    override suspend fun setBlocked(accountKey: String, block: Block?) = vault().setBlocked(accountKey, block)
}
