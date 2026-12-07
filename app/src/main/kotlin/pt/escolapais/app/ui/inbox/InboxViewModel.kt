package pt.escolapais.app.ui.inbox

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import pt.escolapais.app.data.SettingsStore
import pt.escolapais.app.ui.common.Section
import pt.escolapais.app.ui.common.refreshedWith
import pt.escolapais.app.ui.common.toSection
import pt.escolapais.app.ui.shell.Targets
import pt.escolapais.core.model.Message
import pt.escolapais.core.model.Source
import pt.escolapais.core.model.Student
import pt.escolapais.core.repository.Aggregate
import pt.escolapais.app.data.invalidateCache
import pt.escolapais.core.repository.SchoolRepository
import java.time.Clock
import java.time.Instant
import java.time.LocalDate

enum class InboxFilter { ALL, SCHOOL, MUNICIPALITY }

/** Mensagem de um educando. [key] identifica-a na UI e no registo local de lidas (sem conteúdo). */
data class InboxItem(val student: Student, val message: Message, val read: Boolean) {
    val key: String get() = inboxKey(student.id, message)
}

fun inboxKey(studentId: String, message: Message) = "$studentId|${message.source.name}|${message.kind.name}|${message.externalId}"

data class InboxUiState(
    val isAll: Boolean = false,
    val filter: InboxFilter = InboxFilter.ALL,
    val items: Section<InboxItem> = Section.Loading,
    val isRefreshing: Boolean = false,
    val loadedAt: Instant? = null,
) {
    val visible: List<InboxItem>
        get() = ((items as? Section.Content)?.items.orEmpty()).filter {
            when (filter) {
                InboxFilter.ALL -> true
                InboxFilter.SCHOOL -> it.message.source == Source.INOVAR
                InboxFilter.MUNICIPALITY -> it.message.source == Source.SIGA
            }
        }
    val unreadCount: Int get() = ((items as? Section.Content)?.items.orEmpty()).count { !it.read }
}

/**
 * Caixa única de avisos e notificações. Âmbito: atividade (a barra inferior mostra o contador de não lidas).
 * "Lida" é só local: não escreve nada nas plataformas.
 */
class InboxViewModel(
    private val repository: SchoolRepository,
    private val settings: SettingsStore,
    private val clock: Clock,
) : ViewModel() {
    private val raw = MutableStateFlow(InboxUiState())
    private var filter = MutableStateFlow(InboxFilter.ALL)

    val state: StateFlow<InboxUiState> = combine(raw, settings.settings, filter) { s, prefs, f ->
        val items = when (val it = s.items) {
            is Section.Content -> it.copy(items = it.items.map { i -> i.copy(read = i.message.read || i.key in prefs.readMessageKeys) })
            else -> it
        }
        s.copy(items = items, filter = f)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, InboxUiState())

    private var current: Targets? = null
    private var job: Job? = null

    init {
        // Contas ligadas uma a uma no arranque: recarrega quando o conjunto de conectores muda.
        viewModelScope.launch { repository.connectorsVersion.drop(1).collect { refresh() } }
    }

    fun load(targets: Targets) {
        if (targets == current) return
        current = targets
        start(targets)
    }

    fun refresh() {
        repository.invalidateCache()
        current?.let { start(it) }
    }

    fun setFilter(f: InboxFilter) { filter.value = f }

    fun markRead(key: String) {
        viewModelScope.launch { settings.update { it.copy(readMessageKeys = it.readMessageKeys + key) } }
    }

    fun find(key: String): InboxItem? = (state.value.items as? Section.Content)?.items?.firstOrNull { it.key == key }

    private fun start(targets: Targets) {
        job?.cancel()
        raw.update { it.copy(isAll = targets.isAll, isRefreshing = true) }
        job = viewModelScope.launch {
            val since = LocalDate.now(clock).minusDays(90)
            val results = coroutineScope {
                targets.students.map { s -> async { s to repository.messages(s.id, since) } }.awaitAll()
            }
            val merged = Aggregate(
                items = results.flatMap { (s, agg) -> agg.items.map { InboxItem(s, it, it.read) } }
                    .sortedByDescending { it.message.sentAt },
                failures = results.flatMap { it.second.failures.entries }.associate { it.key to it.value },
            )
            val allUnavailable = results.isNotEmpty() && results.all { it.second.notAvailableAnywhere }
            val section: Section<InboxItem> =
                if (allUnavailable) Section.Unavailable else merged.toSection()
            raw.update { it.copy(items = it.items.refreshedWith(section), isRefreshing = false, loadedAt = clock.instant()) }
        }
    }
}
