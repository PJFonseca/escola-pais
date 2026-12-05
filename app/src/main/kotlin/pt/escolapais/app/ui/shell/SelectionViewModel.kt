package pt.escolapais.app.ui.shell

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import pt.escolapais.app.data.AppSettings
import pt.escolapais.app.data.SettingsStore
import pt.escolapais.app.ui.theme.StudentPalette
import pt.escolapais.core.model.Student
import pt.escolapais.core.repository.SchoolRepository

/** Educandos a mostrar num ecrã: um só, ou todos (vista "Todos os educandos"). */
data class Targets(val students: List<Student>, val isAll: Boolean = false) {
    val single: Student? get() = if (isAll) null else students.firstOrNull()
    val isEmpty: Boolean get() = students.isEmpty()
}

data class SelectionUiState(
    val loaded: Boolean = false,
    val students: List<Student> = emptyList(),
    /** `null` = por omissão o primeiro; [AppSettings.ALL_STUDENTS] = todos. */
    val selectedId: String? = null,
    val colors: Map<String, Int> = emptyMap(),
) {
    val hasMultiple: Boolean get() = students.size > 1
    val isAllSelected: Boolean get() = selectedId == AppSettings.ALL_STUDENTS && hasMultiple
    val selected: Student? get() = students.firstOrNull { it.id == selectedId } ?: students.firstOrNull()

    /** [allowAll]: só o Hoje e as Mensagens aceitam a vista "Todos". */
    fun targets(allowAll: Boolean): Targets = when {
        allowAll && isAllSelected -> Targets(students, isAll = true)
        else -> Targets(listOfNotNull(selected))
    }

    fun colorIndex(student: Student): Int = colors[student.id] ?: StudentPalette.defaultIndex(student.id)
}

/** Educando escolhido no seletor (persistente entre ecrãs e sessões). Âmbito: atividade. */
class SelectionViewModel(
    repository: SchoolRepository,
    private val settings: SettingsStore,
) : ViewModel() {
    val state: StateFlow<SelectionUiState> = combine(repository.students, settings.settings) { students, s ->
        SelectionUiState(true, students, s.selectedStudentId, s.studentColors)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, SelectionUiState())

    /** [studentId] `null` escolhe "Todos os educandos". */
    fun select(studentId: String?) {
        viewModelScope.launch { settings.update { it.copy(selectedStudentId = studentId ?: AppSettings.ALL_STUDENTS) } }
    }

    fun setColor(studentId: String, index: Int) {
        viewModelScope.launch { settings.update { it.copy(studentColors = it.studentColors + (studentId to index)) } }
    }
}
