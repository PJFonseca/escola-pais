package pt.escolapais.app.ui.onboarding

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import pt.escolapais.core.matching.PendingLink
import pt.escolapais.core.model.Student
import pt.escolapais.core.repository.SchoolRepository

data class LinkingUiState(
    val pending: List<PendingLink> = emptyList(),
    val students: List<Student> = emptyList(),
    val busy: Boolean = false,
)

/**
 * Confirmação da associação de educandos. Nunca liga sozinho: cada decisão vem do encarregado
 * ([confirm] = "é a mesma pessoa", [createNew] = "são pessoas diferentes").
 */
class LinkingViewModel(private val repository: SchoolRepository) : ViewModel() {
    private val busy = MutableStateFlow(false)

    val state: StateFlow<LinkingUiState> = combine(repository.pendingLinks, repository.students, busy) { p, s, b ->
        LinkingUiState(p, s, b)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, LinkingUiState())

    fun confirm(candidateKey: String, studentId: String) = run { repository.confirmLink(candidateKey, studentId) }

    fun createNew(candidateKey: String) = run { repository.createStudent(candidateKey) }

    private fun run(block: suspend () -> Unit) {
        if (busy.value) return
        busy.value = true
        viewModelScope.launch {
            try { block() } finally { busy.value = false }
        }
    }
}
