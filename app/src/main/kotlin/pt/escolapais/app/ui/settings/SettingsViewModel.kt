package pt.escolapais.app.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import pt.escolapais.app.data.AppSettings
import pt.escolapais.app.data.NotificationPrefs
import pt.escolapais.app.data.SettingsStore
import pt.escolapais.app.data.ThemeMode
import pt.escolapais.app.di.CredentialVault
import pt.escolapais.core.model.Source
import pt.escolapais.core.model.Student
import pt.escolapais.core.repository.SchoolRepository

data class AccountItem(val accountKey: String, val source: Source)

data class SettingsUiState(
    val accounts: List<AccountItem> = emptyList(),
    val students: List<Student> = emptyList(),
    val settings: AppSettings = AppSettings(),
    val pendingCount: Int = 0,
)

class SettingsViewModel(
    private val repository: SchoolRepository,
    private val settingsStore: SettingsStore,
    private val vault: CredentialVault,
    private val afterDeleteAll: suspend () -> Unit = {},
) : ViewModel() {
    private val accountsTick = MutableStateFlow(0)

    val state: StateFlow<SettingsUiState> = combine(
        repository.students, repository.pendingLinks, settingsStore.settings, accountsTick,
    ) { students, pending, settings, _ ->
        SettingsUiState(
            accounts = repository.accounts().map { AccountItem(it.key, it.value) }.sortedBy { it.source },
            students = students, settings = settings, pendingCount = pending.size,
        )
    }.stateIn(viewModelScope, SharingStarted.Eagerly, SettingsUiState())

    fun removeAccount(accountKey: String) {
        viewModelScope.launch {
            repository.removeAccount(accountKey)
            vault.delete(accountKey)
            accountsTick.value++
        }
    }

    /** Apaga contas, credenciais e preferências deste telemóvel. */
    fun deleteAll() {
        // NonCancellable: o ecrã navega logo para Boas-vindas (popUpTo(0)) e o ViewModel é destruído;
        // sem isto a remoção era cancelada a meio e credenciais/dados podiam ficar no telemóvel.
        viewModelScope.launch {
            withContext(NonCancellable) {
                // Também as contas que só existem no cofre (ex.: re-login falhou e não chegaram ao repositório).
                val keys = repository.accounts().keys + vault.loadAll().map { it.accountKey }
                keys.forEach {
                    vault.delete(it)
                    repository.removeAccount(it)
                }
                settingsStore.clear()
                afterDeleteAll()
            }
            accountsTick.value++
        }
    }

    fun setTheme(mode: ThemeMode) = update { it.copy(themeMode = mode) }
    fun setNotifications(change: (NotificationPrefs) -> NotificationPrefs) = update { it.copy(notifications = change(it.notifications)) }
    fun setHighContrast(on: Boolean) = update { it.copy(highContrast = on) }
    fun setMealBooking(on: Boolean) = update { it.copy(mealBooking = on) }
    fun setColor(studentId: String, index: Int) = update { it.copy(studentColors = it.studentColors + (studentId to index)) }
    fun rename(studentId: String, name: String) {
        val clean = name.trim()
        if (clean.isNotEmpty()) viewModelScope.launch { repository.rename(studentId, clean) }
    }
    fun unlink(studentId: String, linkKey: String) {
        viewModelScope.launch { repository.unlink(studentId, linkKey) }
    }
    fun merge(studentId: String, otherId: String) {
        viewModelScope.launch { repository.merge(studentId, otherId) }
    }
    fun split(studentId: String) {
        viewModelScope.launch { repository.split(studentId) }
    }
    fun finishOnboarding() = update { it.copy(onboardingDone = true) }

    private fun update(change: (AppSettings) -> AppSettings) {
        viewModelScope.launch { settingsStore.update(change) }
    }
}
