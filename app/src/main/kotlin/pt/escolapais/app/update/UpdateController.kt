package pt.escolapais.app.update

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File

sealed interface UpdateState {
    data object Idle : UpdateState
    data class Available(val rel: ReleaseInfo) : UpdateState
    data class Downloading(val rel: ReleaseInfo, val progress: Float) : UpdateState
    data class NeedsPermission(val rel: ReleaseInfo, val apk: File) : UpdateState
    data class Ready(val rel: ReleaseInfo, val apk: File) : UpdateState
    data object Failed : UpdateState
}

/** Resultado de uma procura pedida pela pessoa (Definições). */
enum class ManualCheck { UP_TO_DATE, AVAILABLE, FAILED }

/** Estado das atualizações, partilhado pelo diálogo ([UpdateState]) e pelas Definições. Vive no [scope] da app. */
class UpdateController(private val updater: Updater, private val scope: CoroutineScope) {
    private val _state = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val state: StateFlow<UpdateState> = _state.asStateFlow()
    private var dismissedCode = 0
    private var busy = false

    /** Ao voltar a primeiro plano (limite de 30 s no [Updater]). Não volta a perguntar pela versão já dispensada. */
    fun onForeground() {
        val s = _state.value
        if (s is UpdateState.NeedsPermission && updater.canInstall()) { // voltou das definições com a autorização dada
            _state.value = UpdateState.Ready(s.rel, s.apk); updater.install(s.apk)
            return
        }
        if (s != UpdateState.Idle || busy) return
        busy = true
        scope.launch {
            try {
                val rel = updater.newer()
                if (rel != null && rel.versionCode != dismissedCode) _state.value = UpdateState.Available(rel)
            } finally { busy = false }
        }
    }

    /** Pedido explícito nas Definições: ignora o limite e a versão dispensada. */
    suspend fun checkNow(): ManualCheck {
        val r = updater.check(force = true)
        val rel = r.getOrNull()
        return when {
            r.isFailure -> ManualCheck.FAILED
            rel == null -> ManualCheck.UP_TO_DATE
            else -> { dismissedCode = 0; _state.value = UpdateState.Available(rel); ManualCheck.AVAILABLE }
        }
    }

    fun startUpdate() {
        val rel = when (val s = _state.value) { is UpdateState.Available -> s.rel; else -> return }
        _state.value = UpdateState.Downloading(rel, 0f)
        scope.launch {
            val apk = updater.download(rel) { p -> _state.value = UpdateState.Downloading(rel, p) }
            _state.value = when {
                apk == null -> UpdateState.Failed
                !updater.canInstall() -> UpdateState.NeedsPermission(rel, apk)
                else -> { updater.install(apk); UpdateState.Ready(rel, apk) }
            }
        }
    }

    fun install() { (_state.value as? UpdateState.Ready)?.let { updater.install(it.apk) } }
    fun askPermission() = updater.askPermission()

    fun dismiss() {
        val s = _state.value
        dismissedCode = when (s) {
            is UpdateState.Available -> s.rel.versionCode
            is UpdateState.NeedsPermission -> s.rel.versionCode
            is UpdateState.Ready -> s.rel.versionCode
            else -> dismissedCode
        }
        _state.value = UpdateState.Idle
    }
}
