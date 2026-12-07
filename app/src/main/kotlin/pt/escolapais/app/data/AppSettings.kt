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
    val grades: Boolean = true,
    /** Educandos (ids) com aviso de entrada/saída da escola (desligado por omissão). */
    val accessStudents: Set<String> = emptySet(),
    /** Avisar quando o saldo do cartão fica abaixo de [LOW_BALANCE_CENTS] (desligado por omissão). */
    val lowBalance: Boolean = false,
) {
    companion object {
        val LEAD_OPTIONS = listOf(30, 60, 120, 180)
        const val LOW_BALANCE_CENTS = 300L
    }
}

/**
 * Preferências locais da app (nada sai do telemóvel). Não contém credenciais.
 *
 * @property selectedStudentId educando escolhido no seletor; [ALL_STUDENTS] = vista "Todos"; `null` = primeiro.
 * @property studentColors índice (0..7) da cor por educando.
 * @property readMessageKeys mensagens marcadas como lidas localmente (chave da UI, sem texto da mensagem).
 * @property mealBooking "Marcar refeições (beta)": mostra os botões de marcar/desmarcar no ecrã Refeições.
 * @property mealBookingIntroSeen o encarregado já viu a explicação de que as alterações vão para o sistema da câmara.
 */
data class AppSettings(
    val onboardingDone: Boolean = false,
    val selectedStudentId: String? = null,
    val studentColors: Map<String, Int> = emptyMap(),
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val highContrast: Boolean = false,
    val readMessageKeys: Set<String> = emptySet(),
    val notifications: NotificationPrefs = NotificationPrefs(),
    val mealBooking: Boolean = true,
    val mealBookingIntroSeen: Boolean = false,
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
