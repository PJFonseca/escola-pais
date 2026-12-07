package pt.escolapais.app.ui.finance

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import pt.escolapais.app.ui.common.Section
import pt.escolapais.app.ui.common.itemsOrEmpty
import pt.escolapais.app.ui.common.refreshedWith
import pt.escolapais.app.ui.common.toSection
import pt.escolapais.core.connector.Capability
import pt.escolapais.core.model.Balance
import pt.escolapais.core.model.CardAccount
import pt.escolapais.core.model.CardStatementEntry
import pt.escolapais.core.model.CardStatementLine
import pt.escolapais.core.model.CardTopupReference
import pt.escolapais.core.model.InvoiceDocument
import pt.escolapais.core.model.MealAccount
import pt.escolapais.core.result.ConnectorResult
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

/** Separadores do ecrã de finanças: cartão (Unicard/Inovar), refeições (SIGA) e faturas (SIGA). */
enum class FinanceTab { CARD, MEALS, INVOICES }

/** Movimento do extrato aberto (folha de detalhe) e as suas linhas, que se vão buscar ao abrir. */
data class StatementDetail(val entry: CardStatementEntry, val lines: Section<CardStatementLine> = Section.Loading)

data class FinanceUiState(
    val studentId: String? = null,
    val hasFinance: Boolean = true,
    val gap: PlatformGap = PlatformGap.NONE,
    val today: LocalDate,
    val balance: Section<Balance> = Section.Loading,
    val invoices: Section<Invoice> = Section.Loading,
    /** Conta das refeições (área "Refeições"; distinta do cartão). Só se mostra com [hasMealAccount]. */
    val mealAccount: Section<MealAccount> = Section.Loading,
    val hasMealAccount: Boolean = false,
    /** Referências para pagar (só aparecem quando há alguma; `GET_Referencias` costuma dar NODATA). */
    val topup: Section<CardTopupReference> = Section.Loading,
    val hasTopup: Boolean = false,
    /** Cartão NORMAL (Unicard): saldo e extrato. Só se mostram com [hasCardStatement]. */
    val cardAccounts: Section<CardAccount> = Section.Loading,
    val cardStatement: Section<CardStatementEntry> = Section.Loading,
    val hasCardStatement: Boolean = false,
    val statementDetail: StatementDetail? = null,
    /** `receiptId` da fatura cujo PDF está a ser pedido (para o indicador de progresso). */
    val documentLoading: String? = null,
    /** Resultado do último pedido de PDF, à espera de a UI o abrir ([FinanceViewModel.documentHandled]). */
    val documentResult: ConnectorResult<InvoiceDocument>? = null,
    val isRefreshing: Boolean = false,
    val loadedAt: Instant? = null,
    /** Separador escolhido pelo utilizador; ver [currentTab] (só vale se o separador se aplicar ao educando). */
    val tab: FinanceTab = FinanceTab.CARD,
) {
    /** Separadores que se aplicam a este educando, por ordem: Cartão, Refeições, Faturas. */
    val tabs: List<FinanceTab>
        get() = buildList {
            if (hasCardStatement) add(FinanceTab.CARD)
            if (hasMealAccount || hasFinance) add(FinanceTab.MEALS)
            if (hasFinance) add(FinanceTab.INVOICES)
        }

    /** O separador escolhido se existir; senão o primeiro disponível (Cartão, depois Refeições, ...). */
    val currentTab: FinanceTab get() = tab.takeIf { it in tabs } ?: tabs.firstOrNull() ?: FinanceTab.CARD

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

    init {
        // No arranque as contas ligam-se uma a uma: quando o conjunto de conectores muda (ou termina de ligar), recarrega
        // tudo como um pull-to-refresh, senão as secções que dependem de capacidades ainda em falta ficam por carregar.
        viewModelScope.launch { repository.connectorsVersion.drop(1).collect { refresh() } }
    }

    fun load(studentId: String) {
        if (_state.value.studentId == studentId) return
        _state.value = FinanceUiState(studentId = studentId, today = LocalDate.now(clock))
        reload()
    }

    fun selectTab(tab: FinanceTab) {
        _state.update { it.copy(tab = tab) }
    }

    fun refresh() {
        repository.invalidateCache()
        reload()
    }

    /** Pede o PDF da fatura (sempre à rede, só leitura). O resultado fica em [FinanceUiState.documentResult]. */
    fun fetchDocument(receiptId: String) {
        val id = _state.value.studentId ?: return
        if (_state.value.documentLoading != null) return
        _state.update { it.copy(documentLoading = receiptId, documentResult = null) }
        viewModelScope.launch {
            val r = repository.invoiceDocument(id, receiptId)
            _state.update { it.copy(documentLoading = null, documentResult = r) }
        }
    }

    /** Abre o detalhe de um movimento do extrato e pede as suas linhas (sempre à rede após o último `refresh`). */
    fun openStatement(entry: CardStatementEntry) {
        val id = _state.value.studentId ?: return
        _state.update { it.copy(statementDetail = StatementDetail(entry)) }
        val doc = entry.documentId ?: run {
            _state.update { it.copy(statementDetail = StatementDetail(entry, Section.Content(emptyList()))) }
            return
        }
        viewModelScope.launch {
            val r = repository.cardStatementDetails(id, doc).toSection()
            _state.update { st -> if (st.statementDetail?.entry == entry) st.copy(statementDetail = StatementDetail(entry, r)) else st }
        }
    }

    fun closeStatement() {
        _state.update { it.copy(statementDetail = null) }
    }

    /** PDF da fatura de um movimento do extrato (Unicard `DocumentoToPDF`). Mesmo destino que [fetchDocument]. */
    fun fetchStatementDocument(documentId: Int) {
        val id = _state.value.studentId ?: return
        if (_state.value.documentLoading != null) return
        val key = "stmt:$documentId"
        _state.update { it.copy(documentLoading = key, documentResult = null) }
        viewModelScope.launch {
            val r = repository.cardStatementDocument(id, documentId)
            _state.update { it.copy(documentLoading = null, documentResult = r) }
        }
    }

    fun documentHandled() {
        _state.update { it.copy(documentResult = null) }
    }

    private fun reload() {
        val id = _state.value.studentId ?: return
        _state.update {
            it.copy(
                hasFinance = Capability.FINANCE in repository.capabilities(id),
                hasMealAccount = Capability.MEAL_ACCOUNT in repository.capabilities(id),
                hasTopup = Capability.CARD_TOPUP in repository.capabilities(id),
                hasCardStatement = Capability.CARD_STATEMENT in repository.capabilities(id),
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
                if (Capability.MEAL_ACCOUNT in repository.capabilities(id)) launch {
                    val r = repository.mealAccount(id).toSection()
                    _state.update { it.copy(mealAccount = it.mealAccount.refreshedWith(r)) }
                }
                if (Capability.CARD_STATEMENT in repository.capabilities(id)) {
                    launch {
                        // Só o cartão (Unicard/Inovar): as contas do SIGA são das refeições.
                        val agg = repository.cardAccounts(id)
                        val r = agg.copy(items = agg.items.filter { it.source == Source.INOVAR }, failures = agg.failures.filterKeys { it == Source.INOVAR }).toSection()
                        _state.update { it.copy(cardAccounts = it.cardAccounts.refreshedWith(r)) }
                    }
                    launch {
                        val r = repository.cardStatement(id).toSection()
                        _state.update { it.copy(cardStatement = it.cardStatement.refreshedWith(r)) }
                    }
                }
                if (Capability.CARD_TOPUP in repository.capabilities(id)) launch {
                    val r = repository.topupReferences(id).toSection()
                    _state.update { it.copy(topup = it.topup.refreshedWith(r)) }
                }
            }
            // Os pedidos acima esperam pelo login das contas: só agora se sabe ao certo que contas existem.
            val capsNow = repository.capabilities(id)
            _state.update {
                it.copy(
                    isRefreshing = false, loadedAt = clock.instant(), hasFinance = Capability.FINANCE in capsNow,
                    hasMealAccount = Capability.MEAL_ACCOUNT in capsNow, hasTopup = Capability.CARD_TOPUP in capsNow,
                    hasCardStatement = Capability.CARD_STATEMENT in capsNow,
                    gap = platformGap(Source.SIGA, Capability.FINANCE in capsNow, repository.accounts(), repository.students.value.firstOrNull { s -> s.id == id }),
                )
            }
        }
    }
}
