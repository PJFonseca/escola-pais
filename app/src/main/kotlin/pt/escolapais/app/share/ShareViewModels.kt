package pt.escolapais.app.share

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import pt.escolapais.app.data.SettingsStore
import pt.escolapais.app.di.CredentialVault
import pt.escolapais.app.di.StoredAccount
import pt.escolapais.app.ui.theme.StudentPalette
import pt.escolapais.core.model.Source
import pt.escolapais.core.repository.SchoolRepository
import java.time.Clock

// ======================= Quem envia =======================

data class ShareableAccount(val accountKey: String, val source: Source, val portal: String?, val selected: Boolean = true)

sealed interface SendPhase {
    /** À espera do PIN/impressão digital do telemóvel. */
    data object Locked : SendPhase
    data object Choose : SendPhase
    data class Confirm(val code: String) : SendPhase
    data class Showing(val qrText: String, val expiresAtEpochSeconds: Long) : SendPhase {
        override fun toString() = "Showing(expiresAt=$expiresAtEpochSeconds)"
    }
    data object Expired : SendPhase
    data object NoAccounts : SendPhase
}

enum class SendNotice { NOT_A_SHARE_CODE, INVITE_EXPIRED, CODES_DIFFER }

data class SendUiState(
    val phase: SendPhase = SendPhase.Locked,
    val accounts: List<ShareableAccount> = emptyList(),
    val includeStudents: Boolean = true,
    val studentCount: Int = 0,
    val notice: SendNotice? = null,
) {
    val canScan: Boolean get() = accounts.any { it.selected }
}

/**
 * Emissor. As credenciais só são lidas do cofre depois da autenticação do dispositivo e ficam em memória
 * (campo privado, nunca no [state]); o convite lido e o QR2 desaparecem ao terminar, ao expirar ou ao sair.
 */
class SendShareViewModel(
    private val vault: CredentialVault,
    private val repository: SchoolRepository,
    private val settings: SettingsStore,
    private val clock: Clock,
) : ViewModel() {
    private val _state = MutableStateFlow(SendUiState())
    val state: StateFlow<SendUiState> = _state.asStateFlow()

    private var stored: List<StoredAccount> = emptyList()
    private var invite: ShareCrypto.Invite? = null

    private fun now() = clock.instant().epochSecond

    /** Chamado depois de o encarregado se autenticar no telemóvel. */
    fun unlocked() {
        if (_state.value.phase != SendPhase.Locked) return
        viewModelScope.launch {
            stored = vault.loadAll().filter { it.blocked == null }
            _state.update {
                it.copy(
                    phase = if (stored.isEmpty()) SendPhase.NoAccounts else SendPhase.Choose,
                    accounts = stored.map { a -> ShareableAccount(a.accountKey, a.source, a.portal) },
                    studentCount = repository.students.value.size,
                )
            }
        }
    }

    fun toggle(accountKey: String) = _state.update { s ->
        s.copy(accounts = s.accounts.map { if (it.accountKey == accountKey) it.copy(selected = !it.selected) else it })
    }

    fun setIncludeStudents(on: Boolean) = _state.update { it.copy(includeStudents = on) }

    fun dismissNotice() = _state.update { it.copy(notice = null) }

    /** Texto do QR1 lido pela câmara. */
    fun onScanned(text: String) {
        if (_state.value.phase != SendPhase.Choose) return
        val inv = ShareCrypto.decodeInvite(text)
        when {
            inv == null -> _state.update { it.copy(notice = SendNotice.NOT_A_SHARE_CODE) }
            // Relógios diferentes: 1 min de tolerância; convites com prazo absurdo também são recusados.
            now() > inv.expiresAtEpochSeconds + CLOCK_SKEW ||
                inv.expiresAtEpochSeconds > now() + ShareCrypto.TTL_SECONDS + CLOCK_SKEW ->
                _state.update { it.copy(notice = SendNotice.INVITE_EXPIRED) }
            else -> {
                invite = inv
                _state.update {
                    it.copy(phase = SendPhase.Confirm(ShareCrypto.verificationCode(inv.receiverPublic, inv.sessionId)), notice = null)
                }
            }
        }
    }

    /** O encarregado confirmou que os códigos são iguais: só agora se cifra e mostra o QR2. */
    fun confirmCode() {
        val inv = invite ?: return
        if (_state.value.phase !is SendPhase.Confirm) return
        val s = _state.value
        val selectedKeys = s.accounts.filter { it.selected }.mapTo(HashSet()) { it.accountKey }
        viewModelScope.launch {
            val colors = settings.settings.first().studentColors
            val payload = SharePayloadBuilder.build(
                accounts = stored.filter { it.accountKey in selectedKeys },
                students = repository.students.value,
                colorOf = { id -> colors[id] ?: StudentPalette.defaultIndex(id) },
                includeStudents = s.includeStudents,
                sessionId = inv.sessionId,
                nowEpochSeconds = now(),
            )
            val bytes = SharePayloadCodec.encode(payload)
            val qr = try { ShareCrypto.seal(inv, bytes) } finally { bytes.fill(0) }
            _state.update { it.copy(phase = SendPhase.Showing(qr, inv.expiresAtEpochSeconds)) }
        }
    }

    fun rejectCode() {
        invite = null
        _state.update { it.copy(phase = SendPhase.Choose, notice = SendNotice.CODES_DIFFER) }
    }

    /** Chamado a cada segundo pelo ecrã: esconde o QR2 quando o prazo acaba. */
    fun tick() {
        val p = _state.value.phase
        if (p is SendPhase.Showing && now() > p.expiresAtEpochSeconds) {
            invite = null
            _state.update { it.copy(phase = SendPhase.Expired) }
        }
    }

    fun restart() {
        invite = null
        _state.update { it.copy(phase = SendPhase.Choose, notice = null) }
    }

    /** Esquece tudo (credenciais em memória, convite, QR2). */
    fun clear() {
        invite = null
        stored = emptyList()
        _state.value = SendUiState()
    }

    override fun onCleared() = clear()

    private companion object {
        const val CLOCK_SKEW = 60L
    }
}

// ======================= Quem recebe =======================

sealed interface ReceivePhase {
    data class Waiting(val qrText: String, val code: String, val expiresAtEpochSeconds: Long) : ReceivePhase {
        override fun toString() = "Waiting(expiresAt=$expiresAtEpochSeconds)"
    }
    data class Review(val summary: ShareSummary) : ReceivePhase
    data object Importing : ReceivePhase
    data class Done(val report: ImportReport) : ReceivePhase
    data object Expired : ReceivePhase
}

data class ReceiveUiState(val phase: ReceivePhase, val notice: ShareFailure? = null)

/**
 * Recetor. O par de chaves efémero vive só aqui ([ReceiverSession]); o conteúdo decifrado fica num campo privado até
 * o encarregado confirmar a importação e é largado logo a seguir.
 */
class ReceiveShareViewModel(
    private val importer: ShareImporter,
    private val clock: Clock,
) : ViewModel() {
    private var session: ReceiverSession = newSession()
    private var payload: SharePayload? = null

    private val _state = MutableStateFlow(ReceiveUiState(waiting(session)))
    val state: StateFlow<ReceiveUiState> = _state.asStateFlow()

    private fun newSession() = ReceiverSession({ clock.instant().epochSecond })
    private fun waiting(s: ReceiverSession) = ReceivePhase.Waiting(s.inviteText, s.verificationCode, s.expiresAtEpochSeconds)

    /** Texto do QR2 lido pela câmara. */
    fun onScanned(text: String) {
        if (_state.value.phase !is ReceivePhase.Waiting) return
        try {
            val p = session.open(text)
            payload = p
            _state.value = ReceiveUiState(ReceivePhase.Review(ShareSummary.of(p)))
        } catch (e: ShareException) {
            if (e.failure == ShareFailure.EXPIRED) {
                _state.value = ReceiveUiState(ReceivePhase.Expired, e.failure)
            } else {
                _state.update { it.copy(notice = e.failure) }
            }
        }
    }

    fun confirmImport() {
        val p = payload ?: return
        if (_state.value.phase !is ReceivePhase.Review) return
        _state.value = ReceiveUiState(ReceivePhase.Importing)
        viewModelScope.launch {
            // Uma vez começada, a importação termina mesmo que o ecrã feche (evita contas a meio).
            val report = withContext(NonCancellable) { importer.import(p) }
            payload = null
            _state.value = ReceiveUiState(ReceivePhase.Done(report))
        }
    }

    fun dismissNotice() = _state.update { it.copy(notice = null) }

    /** Cancela a revisão ou gera um novo código depois de expirar. */
    fun restart() {
        payload = null
        session.close()
        session = newSession()
        _state.value = ReceiveUiState(waiting(session))
    }

    fun tick() {
        if (_state.value.phase is ReceivePhase.Waiting && session.isExpired) {
            session.close()
            _state.value = ReceiveUiState(ReceivePhase.Expired)
        }
    }

    override fun onCleared() {
        session.close()
        payload = null
    }
}
