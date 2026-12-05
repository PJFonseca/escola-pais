package pt.escolapais.app.share

import pt.escolapais.app.data.SettingsStore
import pt.escolapais.app.di.ConnectorFactory
import pt.escolapais.app.di.CredentialVault
import pt.escolapais.app.di.StoredAccount
import pt.escolapais.app.ui.theme.StudentPalette
import pt.escolapais.core.connector.Credentials
import pt.escolapais.core.model.Source
import pt.escolapais.core.model.Student
import pt.escolapais.core.repository.SchoolRepository
import pt.escolapais.core.result.ConnectorError
import pt.escolapais.core.result.ConnectorResult

/** Monta o conteúdo do QR2 a partir do que o emissor escolheu partilhar. */
object SharePayloadBuilder {
    fun build(
        accounts: List<StoredAccount>,
        students: List<Student>,
        /** Cor efetiva de cada educando (a escolhida ou a por omissão, que depende do id local). */
        colorOf: (String) -> Int?,
        includeStudents: Boolean,
        sessionId: ByteArray,
        nowEpochSeconds: Long,
    ): SharePayload {
        val keys = accounts.mapTo(HashSet()) { it.accountKey }
        val shared = if (!includeStudents) emptyList() else students.mapNotNull { st ->
            val links = st.links.filter { it.accountKey in keys }.map { SharedLink(it.source, it.externalId) }.distinct()
            if (links.isEmpty()) null else SharedStudent(st.displayName.take(40), colorOf(st.id), links)
        }
        return SharePayload(
            sessionId = ShareCrypto.b64(sessionId),
            createdAtEpochSeconds = nowEpochSeconds,
            accounts = accounts.map { SharedAccount(it.source, it.portal, it.username, it.password) },
            students = shared,
        )
    }
}

/** Resumo legível (sem credenciais) do que vai ser importado. */
data class ShareSummary(val accounts: List<AccountLabel>, val studentNames: List<String>) {
    data class AccountLabel(val source: Source, val portal: String?)

    companion object {
        fun of(p: SharePayload) = ShareSummary(
            p.accounts.map { AccountLabel(it.source, it.portal) },
            p.students.mapNotNull { it.displayName?.takeIf(String::isNotBlank) },
        )
    }
}

sealed interface AccountImport {
    val source: Source
    val portal: String?

    data class Added(override val source: Source, override val portal: String?, val accountKey: String) : AccountImport
    data class Updated(override val source: Source, override val portal: String?, val accountKey: String) : AccountImport
    data class Failed(override val source: Source, override val portal: String?, val error: ConnectorError?) : AccountImport
}

data class ImportReport(val accounts: List<AccountImport>, val studentsApplied: Int)

/**
 * Importa o que veio do outro telemóvel pelo caminho normal de "adicionar conta": login (verifica as credenciais),
 * `vault.save`, reconciliação dos educandos; depois aplica nomes, cores e associações do emissor, casando pelo
 * id do educando na plataforma. Uma conta que já existe (mesma plataforma + utilizador) é atualizada, não duplicada.
 */
class ShareImporter(
    private val repository: SchoolRepository,
    private val connectors: ConnectorFactory,
    private val vault: CredentialVault,
    private val settings: SettingsStore,
) {
    suspend fun import(payload: SharePayload): ImportReport {
        val stored = vault.loadAll()
        val results = payload.accounts.map { importAccount(it, stored) }
        val applied = applyStudents(payload.students)
        return ImportReport(results, applied)
    }

    private suspend fun importAccount(a: SharedAccount, stored: List<StoredAccount>): AccountImport {
        val portal = a.portal?.trim()?.takeIf { it.isNotEmpty() }
        val connector = when (a.source) {
            Source.SIGA -> connectors.newSiga()
            Source.INOVAR -> portal?.let { connectors.newInovar(it) }
        } ?: return AccountImport.Failed(a.source, portal, null)
        val existing = stored.firstOrNull { it.sameAccount(a.source, portal, a.username) }
        val before = repository.accounts().keys
        val credentials = Credentials(a.username.trim(), a.password)
        return when (val r = repository.addAccount(connector, credentials)) {
            is ConnectorResult.Failure -> AccountImport.Failed(a.source, portal, r.error)
            is ConnectorResult.Success -> {
                val key = r.value.accountKey
                vault.save(key, a.source, portal, credentials)
                if (existing != null && existing.accountKey != key) vault.delete(existing.accountKey)
                if (existing != null || key in before) AccountImport.Updated(a.source, portal, key)
                else AccountImport.Added(a.source, portal, key)
            }
        }
    }

    /** Devolve quantos educandos do emissor foram encontrados e ajustados. */
    suspend fun applyStudents(shared: List<SharedStudent>): Int {
        var applied = 0
        shared.forEachIndexed { index, s ->
            val mine = s.links.toSet()
            val others = shared.filterIndexed { i, _ -> i != index }.flatMapTo(HashSet()) { it.links }
            fun matches(source: Source, externalId: String) = SharedLink(source, externalId) in mine

            val existing = repository.students.value.filter { st -> st.links.any { matches(it.source, it.externalId) } }
            var target: Student? = existing.firstOrNull()
            var created: String? = null
            if (target == null) {
                val first = repository.pendingLinks.value.firstOrNull { matches(it.candidate.source, it.candidate.externalId) }
                    ?: return@forEachIndexed
                target = repository.createStudent(first.candidate.key) ?: return@forEachIndexed
                created = first.candidate.key
            }
            val id = target.id
            // O emissor juntou estes registos num só educando: juntar aqui também.
            existing.drop(1).forEach { repository.merge(id, it.id) }
            repository.pendingLinks.value
                .filter { matches(it.candidate.source, it.candidate.externalId) && it.candidate.key != created }
                .forEach { repository.confirmLink(it.candidate.key, id) }
            // E separar o que o emissor tem como outro educando (ex.: junção automática diferente).
            repository.students.value.firstOrNull { it.id == id }?.links
                ?.filter { SharedLink(it.source, it.externalId) in others && !matches(it.source, it.externalId) }
                ?.forEach { repository.unlink(id, it.key) }

            s.displayName?.trim()?.takeIf { it.isNotEmpty() }?.let { repository.rename(id, it) }
            s.colorIndex?.takeIf { it in 0 until StudentPalette.size }?.let { c ->
                settings.update { it.copy(studentColors = it.studentColors + (id to c)) }
            }
            applied++
        }
        return applied
    }
}

internal fun StoredAccount.sameAccount(source: Source, portal: String?, username: String): Boolean =
    this.source == source &&
        this.username.trim().equals(username.trim(), ignoreCase = true) &&
        (source == Source.SIGA || this.portal?.trim()?.lowercase() == portal?.trim()?.lowercase())
