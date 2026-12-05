package pt.escolapais.app.data

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

enum class ThemeMode { SYSTEM, LIGHT, DARK }

/**
 * Que avisos o encarregado quer receber (todos ligados por omissão; o Android pede a permissão em contexto).
 * @property lunchLeadMinutes antecedência do lembrete antes da hora-limite para desmarcar o almoço.
 */
data class NotificationPrefs(
    val lunch: Boolean = true,
    val lunchLeadMinutes: Int = 60,
    val tests: Boolean = true,
    val absences: Boolean = true,
    val payments: Boolean = true,
    val messages: Boolean = true,
) {
    companion object {
        val LEAD_OPTIONS = listOf(30, 60, 120, 180)
    }
}

/**
 * Preferências locais da app (nada sai do telemóvel). Não contém credenciais.
 *
 * @property selectedStudentId educando escolhido no seletor; [ALL_STUDENTS] = vista "Todos"; `null` = primeiro.
 * @property studentColors índice (0..7) da cor por educando.
 * @property readMessageKeys mensagens marcadas como lidas localmente (chave da UI, sem texto da mensagem).
 */
data class AppSettings(
    val onboardingDone: Boolean = false,
    val selectedStudentId: String? = null,
    val studentColors: Map<String, Int> = emptyMap(),
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val highContrast: Boolean = false,
    val readMessageKeys: Set<String> = emptySet(),
    val notifications: NotificationPrefs = NotificationPrefs(),
) {
    companion object {
        const val ALL_STUDENTS = "*"
    }
}

/** Persistência das [AppSettings]. A app usa DataStore; testes e demo usam [InMemorySettingsStore]. */
interface SettingsStore {
    val settings: Flow<AppSettings>
    suspend fun update(transform: (AppSettings) -> AppSettings)
    suspend fun clear()
}

class InMemorySettingsStore(initial: AppSettings = AppSettings()) : SettingsStore {
    private val state = MutableStateFlow(initial)
    override val settings: Flow<AppSettings> = state
    override suspend fun update(transform: (AppSettings) -> AppSettings) = state.update(transform)
    override suspend fun clear() { state.value = AppSettings() }
}
