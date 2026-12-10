package pt.escolapais.app.ui.finance

import pt.escolapais.app.ui.common.GapEmptyState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material.icons.outlined.Payments
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import pt.escolapais.app.R
import pt.escolapais.app.di.appViewModel
import pt.escolapais.app.ui.common.Section
import pt.escolapais.app.ui.common.copyToClipboard
import pt.escolapais.app.ui.common.formatEuro
import pt.escolapais.app.ui.common.formatFull
import pt.escolapais.app.ui.common.formatShort
import pt.escolapais.app.ui.common.groupedReference
import pt.escolapais.app.ui.common.localDate
import pt.escolapais.app.ui.common.localTime
import pt.escolapais.app.ui.common.formatTime
import pt.escolapais.app.ui.components.colors
import pt.escolapais.app.ui.components.EmptyState
import pt.escolapais.app.ui.components.LocalShowMessage
import pt.escolapais.app.ui.components.OverdueBadge
import pt.escolapais.app.ui.components.PaidBadge
import pt.escolapais.app.ui.components.SectionBody
import pt.escolapais.app.ui.components.StaleBanner
import pt.escolapais.app.ui.components.StatusPill
import pt.escolapais.app.ui.components.TodayCard
import pt.escolapais.app.ui.components.Tone
import pt.escolapais.core.model.CardAccount
import pt.escolapais.core.model.CardStatementEntry
import pt.escolapais.core.model.CardTopupReference
import pt.escolapais.core.model.MealAccount
import pt.escolapais.core.model.MealAccountUnit
import pt.escolapais.core.model.Invoice
import pt.escolapais.core.model.InvoiceStatus
import pt.escolapais.core.model.Money
import pt.escolapais.core.model.PaymentReference
import pt.escolapais.core.model.Source

@Composable
fun FinanceScreen(
    studentId: String,
    refreshTick: Int,
    onAddAccount: () -> Unit,
    onLink: (Source) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val vm = appViewModel { FinanceViewModel(it.repository, it.clock) }
    val state by vm.state.collectAsStateWithLifecycle()
    LaunchedEffect(studentId) { vm.load(studentId) }
    LaunchedEffect(refreshTick) { if (refreshTick > 0) vm.refresh() }
    val wantTab by pt.escolapais.app.DeepLinks.openFinanceTab.collectAsStateWithLifecycle()
    LaunchedEffect(wantTab, studentId) {
        wantTab?.let { name ->
            FinanceTab.entries.firstOrNull { it.name == name }?.let(vm::selectTab)
            pt.escolapais.app.DeepLinks.consumeFinanceTab()
        }
    }
    val context = LocalContext.current
    val show = LocalShowMessage.current
    val failedText = stringResource(R.string.finance_pdf_failed)
    val chooserTitle = stringResource(R.string.finance_pdf_chooser)
    // O PDF pedido chega ao estado; abre-se uma só vez e limpa-se.
    LaunchedEffect(state.documentResult) {
        val r = state.documentResult ?: return@LaunchedEffect
        val doc = (r as? pt.escolapais.core.result.ConnectorResult.Success)?.value
        val opened = doc != null && openInvoiceDocument(context, doc, chooserTitle)
        if (!opened) show(failedText)
        vm.documentHandled()
    }
    FinanceContent(
        state, vm::refresh, onAddAccount, onLink, modifier, onOpenDocument = vm::fetchDocument,
        onOpenStatement = vm::openStatement, onCloseStatement = vm::closeStatement, onOpenStatementDocument = vm::fetchStatementDocument,
        onTab = vm::selectTab,
    )
}

@Composable
private fun invoiceTitle(i: Invoice) = i.lines.firstOrNull() ?: stringResource(R.string.invoice_number, i.number)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun FinanceContent(
    state: FinanceUiState,
    onRefresh: () -> Unit,
    onAddAccount: () -> Unit,
    onLink: (Source) -> Unit = {},
    modifier: Modifier = Modifier,
    onOpenDocument: (receiptId: String) -> Unit = {},
    onOpenStatement: (CardStatementEntry) -> Unit = {},
    onCloseStatement: () -> Unit = {},
    onOpenStatementDocument: (documentId: Int) -> Unit = {},
    onTab: (FinanceTab) -> Unit = {},
) {
    if (!state.hasFinance && !state.hasCardStatement && state.isRefreshing) {
        // A ligar às contas: ainda não se sabe se a conta existe — não convidar a adicioná-la já.
        androidx.compose.foundation.layout.Box(modifier.fillMaxSize(), contentAlignment = androidx.compose.ui.Alignment.Center) {
            androidx.compose.material3.CircularProgressIndicator()
        }
        return
    }
    if (!state.hasFinance && !state.hasCardStatement) {
        GapEmptyState(
            state.gap, Source.SIGA, Icons.Outlined.Payments, R.string.invite_siga_finance_title, R.string.invite_siga_finance_text, onAddAccount, onLink, modifier.padding(16.dp),
        )
        return
    }
    var detail by remember { mutableStateOf<Invoice?>(null) }
    val tabs = state.tabs
    val current = state.currentTab
    Column(modifier.fillMaxSize()) {
        // Com um só separador não há barra: mostra-se logo o conteúdo.
        if (tabs.size > 1) {
            TabRow(selectedTabIndex = tabs.indexOf(current).coerceAtLeast(0)) {
                tabs.forEach { tab ->
                    Tab(
                        selected = tab == current, onClick = { onTab(tab) },
                        modifier = Modifier.heightIn(min = 48.dp),
                        text = { Text(stringResource(tabTitle(tab))) },
                    )
                }
            }
        }
        PullToRefreshBox(isRefreshing = state.isRefreshing, onRefresh = onRefresh, modifier = Modifier.fillMaxSize()) {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item("stale") { StaleBanner(listOf(state.balance, state.invoices, state.mealAccount, state.cardAccounts, state.cardStatement), state.loadedAt, onRefresh) }
                when (current) {
                    FinanceTab.CARD -> cardTab(state, onRefresh, onOpenStatement)
                    FinanceTab.MEALS -> mealsTab(state, onRefresh)
                    FinanceTab.INVOICES -> invoicesTab(state, onRefresh) { detail = it }
                }
            }
        }
    }
    state.statementDetail?.let { d ->
        ModalBottomSheet(onDismissRequest = onCloseStatement) {
            StatementDetailSheet(
                d, loading = d.entry.documentId != null && state.documentLoading == "stmt:${d.entry.documentId}",
                onOpenDocument = onOpenStatementDocument, modifier = Modifier.padding(horizontal = 24.dp).padding(bottom = 24.dp),
            )
        }
    }
    detail?.let { inv ->
        ModalBottomSheet(onDismissRequest = { detail = null }) {
            InvoiceDetail(
                inv, state.isOverdue(inv), loading = inv.receiptId != null && state.documentLoading == inv.receiptId,
                onOpenDocument = onOpenDocument, modifier = Modifier.padding(horizontal = 24.dp).padding(bottom = 24.dp),
            )
        }
    }
}

@Composable
private fun AllPaid() {
    EmptyState(
        Icons.Outlined.CheckCircle, stringResource(R.string.finance_all_paid), tone = Tone.Success,
        text = stringResource(R.string.finance_all_paid_text),
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ToPayCard(inv: Invoice, overdue: Boolean, issuedToday: Boolean = false, onClick: (() -> Unit)? = null) {
    val amount = (inv.amountDue ?: inv.total)
    val title = stringResource(R.string.finance_to_pay)
    val due = inv.dueDate?.let { stringResource(R.string.finance_until, it.formatShort(), invoiceTitle(inv)) } ?: invoiceTitle(inv)
    val ref = inv.references.firstOrNull()
    TodayCard(
        title, tone = if (overdue) Tone.Danger else Tone.Neutral, sources = listOf(Source.SIGA), onClick = onClick,
        description = listOfNotNull(
            title, amount.formatEuro(), due, if (overdue) stringResource(R.string.badge_overdue) else null,
            ref?.entity?.let { stringResource(R.string.finance_entity, it) }, ref?.let { stringResource(R.string.finance_reference, it.reference.groupedReference()) },
        ).joinToString(". "),
    ) {
        Text(amount.formatEuro(), style = MaterialTheme.typography.headlineSmall)
        if (overdue) OverdueBadge()
        Text(due, style = MaterialTheme.typography.bodyMedium)
        if (ref != null && issuedToday) {
            Text(stringResource(R.string.finance_issued_today_hint), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (ref != null) ReferenceBlock(ref, amount.formatEuro())
    }
}

@Composable
private fun ReferenceBlock(ref: PaymentReference, amountText: String) {
    val context = LocalContext.current
    val show = LocalShowMessage.current
    val copied = stringResource(R.string.finance_copied)
    val label = stringResource(R.string.finance_reference_label)
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        ref.entity?.let { e -> CopyRow(stringResource(R.string.finance_entity, e), stringResource(R.string.finance_copy_entity)) { context.copyToClipboard(label, e); show(copied) } }
        CopyRow(stringResource(R.string.finance_reference, ref.reference.groupedReference()), stringResource(R.string.finance_copy_reference_part)) {
            context.copyToClipboard(label, ref.reference.filterNot { it.isWhitespace() }); show(copied)
        }
        CopyRow(stringResource(R.string.finance_amount, amountText), stringResource(R.string.finance_copy_amount)) {
            context.copyToClipboard(label, amountText.removeSuffix(" €")); show(copied)
        }
        Button(
            onClick = { context.copyToClipboard(label, ref.reference.filterNot { it.isWhitespace() }); show(copied) },
            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
        ) {
            Icon(Icons.Outlined.ContentCopy, null, Modifier.padding(end = 8.dp))
            Text(stringResource(R.string.finance_copy_reference))
        }
    }
}

@Composable
private fun CopyRow(text: String, copyDescription: String, onCopy: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        Text(text, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        IconButton(onClick = onCopy) { Icon(Icons.Outlined.ContentCopy, copyDescription) }
    }
}

@Composable
private fun StatusFor(inv: Invoice, overdue: Boolean) {
    when {
        inv.status == InvoiceStatus.PAID -> PaidBadge()
        overdue -> OverdueBadge()
        inv.status == InvoiceStatus.PENDING -> StatusPill(Icons.Outlined.Payments, stringResource(R.string.badge_to_pay), Tone.Warning)
        inv.status == InvoiceStatus.CANCELLED -> StatusPill(Icons.Outlined.Payments, stringResource(R.string.badge_cancelled), Tone.Neutral)
        inv.statusLabel != null -> StatusPill(Icons.Outlined.Payments, inv.statusLabel!!, Tone.Neutral)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun InvoiceRow(inv: Invoice, overdue: Boolean, onClick: () -> Unit) {
    val title = invoiceTitle(inv)
    val statusText = when {
        inv.status == InvoiceStatus.PAID -> stringResource(R.string.badge_paid)
        overdue -> stringResource(R.string.badge_overdue)
        else -> inv.statusLabel.orEmpty()
    }
    Column(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(role = Role.Button, onClick = onClick).padding(vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("$title · ${inv.total.formatEuro()}", style = MaterialTheme.typography.bodyLarge)
            StatusFor(inv, overdue)
        }
        Text(
            listOfNotNull(inv.issueDate?.let { stringResource(R.string.finance_issued, it.formatShort()) }).joinToString(),
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun InvoiceDetail(
    inv: Invoice, overdue: Boolean, loading: Boolean, onOpenDocument: (String) -> Unit, modifier: Modifier = Modifier,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(invoiceTitle(inv), style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
        Text(inv.total.formatEuro(), style = MaterialTheme.typography.headlineSmall)
        StatusFor(inv, overdue)
        Text(stringResource(R.string.invoice_number, inv.number), style = MaterialTheme.typography.bodyMedium)
        inv.issueDate?.let { Text(stringResource(R.string.finance_issued, it.formatShort()), style = MaterialTheme.typography.bodyMedium) }
        inv.dueDate?.let { Text(stringResource(R.string.finance_due_on, it.formatShort()), style = MaterialTheme.typography.bodyMedium) }
        inv.paidDate?.let { Text(stringResource(R.string.finance_paid_on, it.formatShort()), style = MaterialTheme.typography.bodyMedium) }
        inv.paymentMethod?.let { Text(stringResource(R.string.finance_method, it), style = MaterialTheme.typography.bodyMedium) }
        inv.references.firstOrNull()?.takeIf { inv.status != InvoiceStatus.PAID }?.let { ReferenceBlock(it, (inv.amountDue ?: inv.total).formatEuro()) }
        inv.receiptId?.let { receiptId ->
            OutlinedButton(
                onClick = { onOpenDocument(receiptId) }, enabled = !loading,
                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
            ) {
                if (loading) {
                    CircularProgressIndicator(Modifier.padding(end = 8.dp).size(20.dp), strokeWidth = 2.dp)
                    Text(stringResource(R.string.finance_pdf_loading))
                } else {
                    Icon(Icons.Outlined.PictureAsPdf, null, Modifier.padding(end = 8.dp))
                    Text(stringResource(R.string.finance_open_pdf))
                }
            }
        }
    }
}

@Composable
private fun AreaTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
}

/** Conta das refeições: saldo total em destaque e uma linha por serviço (escalão, preços, estimativa e saldo). */
@Composable
private fun MealAccountBlock(account: MealAccount) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Text(
                stringResource(R.string.finance_balance, Money(account.totalBalanceCents).formatEuro()),
                style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f),
            )
        }
        account.units.forEach { MealUnitRow(it) }
    }
}

@Composable
private fun MealUnitRow(u: MealAccountUnit) {
    fun Long?.eur() = this?.let { Money(it).formatEuro() }
    val title = listOfNotNull(u.description, u.tier).joinToString(" · ")
    val details = listOfNotNull(
        u.mealPriceCents.eur()?.let { stringResource(R.string.finance_meal_price, it) },
        u.monthlyFeeCents.eur()?.let { stringResource(R.string.finance_monthly_fee, it) },
        u.estimateCents.eur()?.let { stringResource(R.string.finance_estimate, it) },
        u.balanceCents.eur()?.let { stringResource(R.string.finance_balance, it) },
        if (u.enrolled) null else stringResource(R.string.finance_not_enrolled),
    ).joinToString(" · ")
    Column(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(title, style = MaterialTheme.typography.bodyLarge)
        if (details.isNotEmpty()) Text(details, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Referências para pagar fora da app (só aparece quando existem). */
@Composable
private fun TopupReferences(refs: List<CardTopupReference>) {
    val context = LocalContext.current
    val show = LocalShowMessage.current
    val copied = stringResource(R.string.finance_copied)
    val label = stringResource(R.string.finance_reference_label)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        AreaTitle(stringResource(R.string.finance_references))
        refs.forEach { r ->
            val ref = r.reference ?: return@forEach
            r.entity?.let { Text(stringResource(R.string.finance_entity, it), style = MaterialTheme.typography.bodyLarge) }
            CopyRow(stringResource(R.string.finance_reference, ref.groupedReference()), stringResource(R.string.finance_copy_reference_part)) {
                context.copyToClipboard(label, ref.filterNot { it.isWhitespace() }); show(copied)
            }
            r.minAmountCents?.let { Text(stringResource(R.string.finance_min_amount, Money(it).formatEuro()), style = MaterialTheme.typography.bodyMedium) }
        }
    }
}

/** Separador "Cartão": saldo (conta NORMAL do Unicard) e extrato com saldo corrido; tocar num movimento abre o detalhe. */
private fun LazyListScope.cardTab(state: FinanceUiState, onRefresh: () -> Unit, onOpen: (CardStatementEntry) -> Unit) {
    item("card_title") { AreaTitle(stringResource(R.string.finance_card)) }
    item("card_balance") {
        SectionBody(state.cardAccounts, "cardAccounts", onRefresh, unavailableSource = Source.INOVAR, compact = true, empty = {}) { list ->
            CardBalanceBlock(list)
        }
    }
    item("statement_title") {
        Text(stringResource(R.string.finance_statement), style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
    }
    val st = state.cardStatement
    if (st is Section.Content && st.items.isNotEmpty()) {
        items(st.items) { StatementRow(it) { onOpen(it) } }
    } else {
        item("statement_body") {
            SectionBody(
                st, "cardStatement", onRefresh, unavailableSource = Source.INOVAR,
                empty = { Text(stringResource(R.string.finance_statement_empty), style = MaterialTheme.typography.bodyMedium) },
            ) {}
        }
    }
}

@Composable
private fun CardBalanceBlock(accounts: List<CardAccount>) {
    val total = Money(accounts.sumOf { it.balanceCents })
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Text(stringResource(R.string.finance_balance, total.formatEuro()), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
        }
        accounts.firstNotNullOfOrNull { it.validUntil }?.let {
            Text(stringResource(R.string.finance_card_valid, it.formatFull()), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (accounts.size > 1) accounts.forEach {
            Text("${it.name}: ${Money(it.balanceCents).formatEuro()}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun amountColor(cents: Long) = when {
    cents > 0 -> Tone.Success.colors().content
    cents < 0 -> Tone.Danger.colors().content
    else -> MaterialTheme.colorScheme.onSurface
}

private fun signed(cents: Long) = (if (cents > 0) "+" else "") + Money(cents).formatEuro()

/** Movimento: descrição, data e hora, valor com sinal e cor (+ verde, - vermelho) e saldo corrido. */
@Composable
private fun StatementRow(e: CardStatementEntry, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(role = Role.Button, onClick = onClick).padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(e.description, style = MaterialTheme.typography.bodyLarge)
            val secondary = listOfNotNull(
                e.at?.let { it.localDate().formatShort() + " " + it.localTime().formatTime() },
                e.balanceCents?.let { stringResource(R.string.finance_balance, Money(it).formatEuro()) },
            ).joinToString(" · ")
            if (secondary.isNotEmpty()) Text(secondary, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text(signed(e.amountCents), style = MaterialTheme.typography.titleMedium, color = amountColor(e.amountCents))
    }
}

/** Detalhe de um movimento: linhas (produto, quantidade, valor) e, havendo documento, "Transferir fatura" (PDF). */
@Composable
private fun StatementDetailSheet(d: StatementDetail, loading: Boolean, onOpenDocument: (Int) -> Unit, modifier: Modifier = Modifier) {
    val e = d.entry
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(e.description, style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
        Text(signed(e.amountCents), style = MaterialTheme.typography.headlineSmall, color = amountColor(e.amountCents))
        e.at?.let { Text(it.localDate().formatShort() + " " + it.localTime().formatTime(), style = MaterialTheme.typography.bodyMedium) }
        e.balanceCents?.let { Text(stringResource(R.string.finance_balance, Money(it).formatEuro()), style = MaterialTheme.typography.bodyMedium) }
        SectionBody(d.lines, "cardStatementLines", {}, unavailableSource = Source.INOVAR, compact = true, empty = {}) { lines ->
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                lines.forEach { l ->
                    val qty = l.quantity?.takeIf { it != 1.0 }?.let { " × " + (if (it % 1.0 == 0.0) it.toLong().toString() else it.toString()) }.orEmpty()
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(l.product + qty, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                        l.amountCents?.let { Text(Money(it).formatEuro(), style = MaterialTheme.typography.bodyLarge) }
                    }
                }
            }
        }
        e.documentId?.let { doc ->
            OutlinedButton(
                onClick = { onOpenDocument(doc) }, enabled = !loading,
                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
            ) {
                if (loading) {
                    CircularProgressIndicator(Modifier.padding(end = 8.dp).size(20.dp), strokeWidth = 2.dp)
                    Text(stringResource(R.string.finance_pdf_loading))
                } else {
                    Icon(Icons.Outlined.PictureAsPdf, null, Modifier.padding(end = 8.dp))
                    Text(stringResource(R.string.finance_open_pdf))
                }
            }
        }
    }
}

@androidx.annotation.StringRes
private fun tabTitle(tab: FinanceTab) = when (tab) {
    FinanceTab.CARD -> R.string.finance_card
    FinanceTab.MEALS -> R.string.finance_meals
    FinanceTab.INVOICES -> R.string.finance_invoices
}

/** Separador "Refeições" (SIGA): conta das refeições (ou, sem ela, o saldo SIGA) e referências a pagar à câmara. */
private fun LazyListScope.mealsTab(state: FinanceUiState, onRefresh: () -> Unit) {
    item("meals_title") { AreaTitle(stringResource(R.string.finance_meals)) }
    if (state.hasMealAccount) {
        item("meals_body") {
            SectionBody(
                state.mealAccount, "mealAccount", onRefresh, unavailableSource = Source.SIGA,
                empty = { Text(stringResource(R.string.finance_meals_empty), style = MaterialTheme.typography.bodyMedium) },
            ) { list -> MealAccountBlock(list.first()) }
        }
    } else {
        item("balance") {
            SectionBody(state.balance, "balance", onRefresh, unavailableSource = Source.SIGA, compact = true, empty = {}) { list ->
                val b = list.first()
                val text = stringResource(R.string.finance_balance, (b.available ?: b.total).formatEuro())
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(text, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                }
            }
        }
    }
    (state.topup as? Section.Content)?.items?.filter { it.reference != null }?.takeIf { it.isNotEmpty() }?.let { refs ->
        item("topup") { TopupReferences(refs) }
    }
}

/** Separador "Faturas" (SIGA): por pagar e histórico (tocar abre o detalhe com o PDF). */
private fun LazyListScope.invoicesTab(state: FinanceUiState, onRefresh: () -> Unit, onOpen: (Invoice) -> Unit) {
    item("topay") {
        SectionBody(
            state.invoices, "invoices", onRefresh, unavailableSource = Source.SIGA,
            empty = { AllPaid() },
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (state.toPay.isEmpty()) AllPaid() else state.toPay.forEach { inv -> ToPayCard(inv, state.isOverdue(inv), inv.issueDate == state.today) { onOpen(inv) } }
            }
        }
    }
    if (state.history.isNotEmpty()) {
        item("history_title") {
            Text(stringResource(R.string.finance_invoices), style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
        }
        items(state.history.size) { idx ->
            val inv = state.history[idx]
            InvoiceRow(inv, state.isOverdue(inv)) { onOpen(inv) }
        }
    }
}
