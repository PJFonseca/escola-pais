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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Payments
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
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
import pt.escolapais.app.ui.common.formatShort
import pt.escolapais.app.ui.common.groupedReference
import pt.escolapais.app.ui.components.EmptyState
import pt.escolapais.app.ui.components.LocalShowMessage
import pt.escolapais.app.ui.components.OverdueBadge
import pt.escolapais.app.ui.components.PaidBadge
import pt.escolapais.app.ui.components.SectionBody
import pt.escolapais.app.ui.components.SourceChip
import pt.escolapais.app.ui.components.StaleBanner
import pt.escolapais.app.ui.components.StatusPill
import pt.escolapais.app.ui.components.TodayCard
import pt.escolapais.app.ui.components.Tone
import pt.escolapais.core.model.Invoice
import pt.escolapais.core.model.InvoiceStatus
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
    FinanceContent(state, vm::refresh, onAddAccount, onLink, modifier)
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
) {
    if (!state.hasFinance && state.isRefreshing) {
        // A ligar às contas: ainda não se sabe se a conta existe — não convidar a adicioná-la já.
        androidx.compose.foundation.layout.Box(modifier.fillMaxSize(), contentAlignment = androidx.compose.ui.Alignment.Center) {
            androidx.compose.material3.CircularProgressIndicator()
        }
        return
    }
    if (!state.hasFinance) {
        GapEmptyState(
            state.gap, Source.SIGA, Icons.Outlined.Payments, R.string.invite_siga_finance_title, R.string.invite_siga_finance_text, onAddAccount, onLink, modifier.padding(16.dp),
        )
        return
    }
    var detail by remember { mutableStateOf<Invoice?>(null) }
    PullToRefreshBox(isRefreshing = state.isRefreshing, onRefresh = onRefresh, modifier = modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item("stale") { StaleBanner(listOf(state.balance, state.invoices), state.loadedAt, onRefresh) }
            item("topay") {
                SectionBody(
                    state.invoices, "invoices", onRefresh, unavailableSource = Source.SIGA,
                    empty = { AllPaid() },
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        if (state.toPay.isEmpty()) AllPaid() else state.toPay.forEach { ToPayCard(it, state.isOverdue(it), it.issueDate == state.today) }
                    }
                }
            }
            item("balance") {
                SectionBody(state.balance, "balance", onRefresh, unavailableSource = Source.SIGA, compact = true, empty = {}) { list ->
                    val b = list.first()
                    val text = stringResource(R.string.finance_balance, (b.available ?: b.total).formatEuro())
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(text, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                        SourceChip(Source.SIGA)
                    }
                }
            }
            if (state.history.isNotEmpty()) {
                item("history_title") {
                    Text(stringResource(R.string.finance_invoices), style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
                }
                items(state.history.size) { idx ->
                    val inv = state.history[idx]
                    InvoiceRow(inv, state.isOverdue(inv)) { detail = inv }
                }
            }
        }
    }
    detail?.let { inv ->
        ModalBottomSheet(onDismissRequest = { detail = null }) {
            InvoiceDetail(inv, state.isOverdue(inv), Modifier.padding(horizontal = 24.dp).padding(bottom = 24.dp))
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
private fun ToPayCard(inv: Invoice, overdue: Boolean, issuedToday: Boolean = false) {
    val amount = (inv.amountDue ?: inv.total)
    val title = stringResource(R.string.finance_to_pay)
    val due = inv.dueDate?.let { stringResource(R.string.finance_until, it.formatShort(), invoiceTitle(inv)) } ?: invoiceTitle(inv)
    val ref = inv.references.firstOrNull()
    TodayCard(
        title, tone = if (overdue) Tone.Danger else Tone.Neutral, sources = listOf(Source.SIGA),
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
private fun InvoiceDetail(inv: Invoice, overdue: Boolean, modifier: Modifier = Modifier) {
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
    }
}
