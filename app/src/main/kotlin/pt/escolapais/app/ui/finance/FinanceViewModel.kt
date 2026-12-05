package pt.escolapais.app.ui.finance

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import pt.escolapais.app.ui.common.Section
import pt.escolapais.app.ui.common.itemsOrEmpty
import pt.escolapais.app.ui.common.refreshedWith
import pt.escolapais.app.ui.common.toSection
import pt.escolapais.core.connector.Capability
import pt.escolapais.core.model.Balance
import pt.escolapais.core.model.Invoice
import pt.escolapais.core.model.InvoiceStatus
import pt.escolapais.core.model.Money
import pt.escolapais.app.data.invalidateCache
import pt.escolapais.core.repository.SchoolRepository
import pt.escolapais.app.ui.common.PlatformGap
import pt.escolapais.app.ui.common.platformGap
import pt.escolapais.core.model.Source
import java.time.Clock
import java.time.Instant
import java.time.LocalDate

data class FinanceUiState(
    val studentId: String? = null,
    val hasFinance: Boolean = true,
    val gap: PlatformGap = PlatformGap.NONE,
    val today: LocalDate,
    val balance: Section<Balance> = Section.Loading,
    val invoices: Section<Invoice> = Section.Loading,
    val isRefreshing: Boolean = false,
    val loadedAt: Instant? = null,
) {
    /** Faturas por pagar, a mais urgente primeiro. */
    val toPay: List<Invoice>
        get() = invoices.itemsOrEmpty()
            .filter { it.status == InvoiceStatus.PENDING || it.status == InvoiceStatus.OVERDUE }
            .sortedBy { it.dueDate ?: LocalDate.MAX }

    val totalToPay: Money get() = toPay.fold(Money.ZERO) { acc, i -> acc + (i.amountDue ?: i.total) }

    val history: List<Invoice> get() = invoices.itemsOrEmpty().filterNot { it in toPay }

    fun isOverdue(invoice: Invoice): Boolean =
        invoice.status == InvoiceStatus.OVERDUE || (invoice.status == InvoiceStatus.PENDING && invoice.dueDate?.isBefore(today) == true)
}

class FinanceViewModel(
    private val repository: SchoolRepository,
    private val clock: Clock,
) : ViewModel() {
    private val _state = MutableStateFlow(FinanceUiState(today = LocalDate.now(clock)))
    val state: StateFlow<FinanceUiState> = _state.asStateFlow()

    fun load(studentId: String) {
        if (_state.value.studentId == studentId) return
        _state.value = FinanceUiState(studentId = studentId, today = LocalDate.now(clock))
        reload()
    }

    fun refresh() {
        repository.invalidateCache()
        reload()
    }

    private fun reload() {
        val id = _state.value.studentId ?: return
        _state.update {
            it.copy(
                hasFinance = Capability.FINANCE in repository.capabilities(id),
                gap = platformGap(Source.SIGA, Capability.FINANCE in repository.capabilities(id), repository.accounts(), repository.students.value.firstOrNull { s -> s.id == id }),
                today = LocalDate.now(clock), isRefreshing = true,
            )
        }
        viewModelScope.launch {
            coroutineScope {
                launch {
                    val r = repository.balance(id).toSection()
                    _state.update { it.copy(balance = it.balance.refreshedWith(r)) }
                }
                launch {
                    val r = repository.invoices(id).toSection()
                    _state.update { it.copy(invoices = it.invoices.refreshedWith(r)) }
                }
            }
            // Os pedidos acima esperam pelo login das contas: só agora se sabe ao certo que contas existem.
            val capsNow = repository.capabilities(id)
            _state.update {
                it.copy(
                    isRefreshing = false, loadedAt = clock.instant(), hasFinance = Capability.FINANCE in capsNow,
                    gap = platformGap(Source.SIGA, Capability.FINANCE in capsNow, repository.accounts(), repository.students.value.firstOrNull { s -> s.id == id }),
                )
            }
        }
    }
}
