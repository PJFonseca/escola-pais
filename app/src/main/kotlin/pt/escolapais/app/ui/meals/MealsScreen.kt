package pt.escolapais.app.ui.meals

import pt.escolapais.app.ui.common.GapEmptyState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.border
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.MenuBook
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material.icons.outlined.Restaurant
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.lazy.items
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import pt.escolapais.app.R
import pt.escolapais.app.di.appViewModel
import pt.escolapais.app.ui.common.PT_PT
import pt.escolapais.app.ui.common.Section
import pt.escolapais.app.ui.common.agoText
import pt.escolapais.app.ui.common.formatEuro
import pt.escolapais.app.ui.common.formatLong
import pt.escolapais.app.ui.common.formatTime
import pt.escolapais.app.ui.common.formatShort
import pt.escolapais.app.ui.common.openUrl
import pt.escolapais.app.ui.common.weekdayLong
import pt.escolapais.app.ui.components.EmptyState
import pt.escolapais.app.ui.components.SectionBody
import pt.escolapais.app.ui.components.SourceChip
import pt.escolapais.app.ui.components.StaleBanner
import pt.escolapais.app.ui.components.StatusPill
import pt.escolapais.app.ui.components.TodayCard
import pt.escolapais.app.ui.components.Tone
import pt.escolapais.app.ui.components.colors
import pt.escolapais.core.model.Meal
import pt.escolapais.core.model.MealLockReason
import pt.escolapais.core.model.MealStatus
import pt.escolapais.core.model.Source
import pt.escolapais.core.model.Money
import pt.escolapais.core.result.ConnectorError
import pt.escolapais.app.DeepLinks
import pt.escolapais.app.ui.common.formatDayPhrase
import pt.escolapais.app.ui.components.LocalShowMessage
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.RadioButton
import androidx.compose.material3.TextButton
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.TextStyle

@Composable
fun MealsScreen(
    studentId: String,
    studentName: String,
    refreshTick: Int,
    onAddAccount: () -> Unit,
    onLink: (Source) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val vm = appViewModel { deps -> MealsViewModel(deps.repository, deps.clock, deps.settings, deps::onMealsChanged) }
    val state by vm.state.collectAsStateWithLifecycle()
    LaunchedEffect(studentId) { vm.load(studentId) }
    LaunchedEffect(refreshTick) { if (refreshTick > 0) vm.refresh() }
    // Lembrete do almoço → abre a folha desse dia (a troca de educando é feita pelo MainShell).
    val link by DeepLinks.meal.collectAsStateWithLifecycle()
    LaunchedEffect(link, studentId) {
        val l = link ?: return@LaunchedEffect
        if (l.studentId != null && l.studentId != studentId) return@LaunchedEffect
        vm.load(studentId)
        vm.openDay(l.date)
        DeepLinks.consumeMeal()
    }
    MealsContent(
        state, studentName, vm::refresh, vm::changeMonth, vm::selectDay, onAddAccount, onLink, modifier = modifier,
        booking = MealBookingActions(vm::requestChange, vm::acceptIntro, vm::confirmChange, vm::dismissChange, vm::consumeChangeResult),
    )
}

/** Ações de marcar/desmarcar (por omissão sem efeito, para pré-visualizações). */
class MealBookingActions(
    val request: (LocalDate, Boolean, String?) -> Unit = { _, _, _ -> },
    val acceptIntro: () -> Unit = {},
    val confirm: () -> Unit = {},
    val dismiss: () -> Unit = {},
    val consumeResult: () -> Unit = {},
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MealsContent(
    state: MealsUiState,
    studentName: String,
    onRefresh: () -> Unit,
    onMonth: (Int) -> Unit,
    onSelectDay: (LocalDate?) -> Unit,
    onAddAccount: () -> Unit,
    onLink: (Source) -> Unit = {},
    modifier: Modifier = Modifier,
    booking: MealBookingActions = MealBookingActions(),
) {
    if (!state.hasMeals && state.isRefreshing) {
        // A ligar às contas: ainda não se sabe se a conta existe — não convidar a adicioná-la já.
        androidx.compose.foundation.layout.Box(modifier.fillMaxSize(), contentAlignment = androidx.compose.ui.Alignment.Center) {
            androidx.compose.material3.CircularProgressIndicator()
        }
        return
    }
    if (!state.hasMeals) {
        GapEmptyState(
            state.gap, Source.SIGA, Icons.Outlined.Restaurant, R.string.invite_siga_title, R.string.invite_siga_text, onAddAccount, onLink, modifier.padding(16.dp),
        )
        return
    }
    val context = LocalContext.current
    PullToRefreshBox(isRefreshing = state.isRefreshing, onRefresh = onRefresh, modifier = modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item("stale") { StaleBanner(listOf(state.meals, state.balance, state.menus), state.loadedAt, onRefresh) }
            item("balance") { BalanceLine(state, onRefresh) }
            if (state.month == java.time.YearMonth.from(state.today)) item("today") { TodayMealCard(state, studentName, onRefresh) }
            item("calendar") { CalendarCard(state, onMonth, onSelectDay, onRefresh) }
            item("menu") { MenuButton(state, onRefresh) { context.openUrl(it) } }
            item("hint") {
                Text(
                    stringResource(if (state.bookingEnabled) R.string.meals_booking_hint else R.string.meals_read_only_hint),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
    val day = state.selectedDay
    if (day != null) {
        ModalBottomSheet(onDismissRequest = { if (!state.saving) onSelectDay(null) }) {
            DayDetail(
                day, state.mealsByDay[day], state, booking,
                Modifier.padding(horizontal = 24.dp, vertical = 8.dp).padding(bottom = 24.dp),
            )
        }
    }
    MealBookingDialogs(state, booking, onSelectDay)
}

// ---------- Marcar / desmarcar ----------

@Composable
private fun MealBookingDialogs(state: MealsUiState, booking: MealBookingActions, onSelectDay: (LocalDate?) -> Unit) {
    state.introFor?.let {
        AlertDialog(
            onDismissRequest = booking.dismiss,
            icon = { Icon(Icons.Outlined.Info, null) },
            title = { Text(stringResource(R.string.booking_intro_title)) },
            text = { Text(stringResource(R.string.booking_intro_text)) },
            confirmButton = { TextButton(onClick = booking.acceptIntro) { Text(stringResource(R.string.booking_intro_continue)) } },
            dismissButton = { TextButton(onClick = booking.dismiss) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
    state.confirm?.let { req ->
        val day = req.date.formatDayPhrase()
        AlertDialog(
            onDismissRequest = booking.dismiss,
            title = { Text(stringResource(if (req.book) R.string.booking_confirm_book_title else R.string.booking_confirm_cancel_title, day)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    req.plate?.let { Text(stringResource(R.string.booking_plate, it.name), style = MaterialTheme.typography.bodyLarge) }
                    req.price?.let {
                        Text(
                            stringResource(if (req.book) R.string.booking_price_book else R.string.booking_price_cancel, it.formatEuro()),
                            style = MaterialTheme.typography.bodyLarge,
                        )
                    }
                    if (req.withFine) FineWarning(req.fine)
                    Text(
                        stringResource(R.string.booking_confirm_note), style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = {
                Button(onClick = booking.confirm) {
                    Text(stringResource(if (req.book) R.string.booking_confirm_book else R.string.booking_confirm_cancel))
                }
            },
            dismissButton = { TextButton(onClick = booking.dismiss) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
    when (val r = state.changeResult) {
        null -> Unit
        is MealChangeResult.Done -> {
            val text = stringResource(
                if (r.meal.booked) R.string.booking_done_booked else R.string.booking_done_cancelled, r.meal.date.formatDayPhrase(),
            )
            val show = LocalShowMessage.current
            LaunchedEffect(r) {
                onSelectDay(null)
                show(text)
                booking.consumeResult()
            }
        }
        is MealChangeResult.Failed -> {
            val text = when (val e = r.error) {
                is ConnectorError.Rejected -> e.userMessage
                is ConnectorError.Network -> stringResource(R.string.booking_failed_network)
                is ConnectorError.SessionExpired, is ConnectorError.AuthFailed, is ConnectorError.CaptchaRequired ->
                    stringResource(R.string.booking_failed_session)
                is ConnectorError.NotAvailableAtSchool -> stringResource(R.string.booking_failed_unavailable)
                else -> stringResource(R.string.booking_failed_generic)
            }
            AlertDialog(
                onDismissRequest = booking.consumeResult,
                icon = { Icon(Icons.Outlined.Warning, null) },
                title = { Text(stringResource(R.string.booking_failed_title)) },
                text = { Text(text) },
                confirmButton = { TextButton(onClick = booking.consumeResult) { Text(stringResource(R.string.action_ok)) } },
            )
        }
    }
}

@Composable
private fun FineWarning(fine: Money?) {
    StatusPill(
        Icons.Outlined.Warning,
        if (fine != null && !fine.isZero) stringResource(R.string.booking_fine_warning, fine.formatEuro())
        else stringResource(R.string.booking_fine_warning_unknown),
        Tone.Warning,
    )
}

/** Botão de marcar/desmarcar com prazo, prato e multa — ou a razão por que não se pode alterar. */
@Composable
private fun BookingSection(meal: Meal, state: MealsUiState, booking: MealBookingActions) {
    if (!state.bookingEnabled || meal.status == MealStatus.UNAVAILABLE || meal.date.isBefore(state.today)) return
    if (!state.canEdit(meal)) {
        // MealSummary já mostra a razão quando é conhecida; aqui só o caso sem razão.
        if (meal.lockReason == null) {
            Text(
                stringResource(R.string.booking_not_editable), style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        return
    }
    val book = !meal.booked
    var plateId by rememberSaveable(meal.date) { mutableStateOf(meal.plateOptions.singleOrNull()?.id) }
    meal.bookingDeadline?.let { d ->
        Text(
            stringResource(
                if (book) R.string.booking_book_until else R.string.booking_cancel_until,
                d.formatTime(), d.toLocalDate().formatDayPhrase(),
            ),
            style = MaterialTheme.typography.bodyMedium,
        )
    }
    if (book && meal.plateOptions.size > 1) {
        Text(stringResource(R.string.booking_choose_plate), style = MaterialTheme.typography.titleSmall)
        Column(Modifier.selectableGroup()) {
            meal.plateOptions.forEach { p ->
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 48.dp)
                        .selectable(selected = plateId == p.id, onClick = { plateId = p.id }, role = Role.RadioButton),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = plateId == p.id, onClick = null)
                    Text(p.name, Modifier.padding(start = 12.dp), style = MaterialTheme.typography.bodyLarge)
                }
            }
        }
    }
    if (book && meal.bookingWithFine) FineWarning(meal.fine)
    Button(
        onClick = { booking.request(meal.date, book, plateId) },
        enabled = !state.saving && (!book || plateId != null),
        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
    ) {
        if (state.saving) {
            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            Text(stringResource(R.string.booking_sending), Modifier.padding(start = 12.dp))
        } else {
            Text(stringResource(if (book) R.string.booking_book else R.string.booking_cancel))
        }
    }
}

@Composable
private fun BalanceLine(state: MealsUiState, onRefresh: () -> Unit) {
    SectionBody(state.balance, "balance", onRefresh, unavailableSource = Source.SIGA, compact = true, empty = {}) { items ->
        val b = items.first()
        val amount = (b.available ?: b.total).formatEuro()
        val text = stringResource(R.string.meals_balance, amount)
        Row(
            Modifier.fillMaxWidth().semantics(mergeDescendants = true) { contentDescription = text },
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(text, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            SourceChip(Source.SIGA)
        }
    }
}

@Composable
private fun TodayMealCard(state: MealsUiState, name: String, onRefresh: () -> Unit) {
    val title = stringResource(R.string.meals_today)
    TodayCard(title, sources = listOf(Source.SIGA)) {
        SectionBody(state.meals, "meals", onRefresh, unavailableSource = Source.SIGA, compact = true, empty = {
            Text(stringResource(R.string.lunch_none_today), style = MaterialTheme.typography.bodyLarge)
        }) {
            val meal = state.mealsByDay[state.today]
            if (meal == null || meal.status == MealStatus.UNAVAILABLE) {
                Text(stringResource(R.string.lunch_none_today), style = MaterialTheme.typography.bodyLarge)
            } else {
                MealSummary(meal, state.now, name)
            }
        }
    }
}

/** Estado, prato, preço e prazo de um almoço (sem ações de escrita: v1 só leitura). */
@Composable
private fun MealSummary(meal: Meal, now: java.time.LocalDateTime, name: String) {
    when (meal.status) {
        MealStatus.BOOKED -> StatusPill(Icons.Outlined.CheckCircle, stringResource(R.string.lunch_booked), Tone.Success)
        MealStatus.NOT_BOOKED -> StatusPill(Icons.Outlined.Remove, stringResource(R.string.lunch_not_booked_short), Tone.Neutral)
        MealStatus.UNAVAILABLE -> Unit
    }
    meal.plate?.let { Text(it, style = MaterialTheme.typography.bodyLarge) }
    meal.price?.let { Text(stringResource(R.string.meals_price, it.formatEuro()), style = MaterialTheme.typography.bodyMedium) }
    val deadline = meal.bookingDeadline
    val timing = when {
        meal.canChange(now) && deadline != null && !meal.booked -> stringResource(R.string.lunch_can_book, deadline.formatTime())
        meal.canChange(now) && deadline != null -> stringResource(R.string.lunch_can_change, deadline.formatTime())
        meal.locked || (deadline != null && !now.isBefore(deadline)) -> stringResource(R.string.lunch_cannot_change)
        else -> null
    }
    if (timing != null) Text(timing, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    meal.lockReason?.let { Text(stringResource(lockReasonRes(it)), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    meal.fine?.takeIf { !it.isZero }?.let {
        StatusPill(Icons.Outlined.Warning, stringResource(R.string.lunch_fine, it.formatEuro()), Tone.Warning)
    }
}

private fun lockReasonRes(r: MealLockReason) = when (r) {
    MealLockReason.DEADLINE_PASSED -> R.string.lock_deadline
    MealLockReason.INVOICED -> R.string.lock_invoiced
    MealLockReason.ATTENDANCE_RECORDED -> R.string.lock_attendance
    MealLockReason.OTHER -> R.string.lock_other
    MealLockReason.OTHER_SCHOOL -> R.string.lock_other_school
    MealLockReason.FINE_LIMIT -> R.string.lock_fine_limit
    MealLockReason.PLATE_UNAVAILABLE -> R.string.lock_plate
}

@Composable
private fun DayDetail(day: LocalDate, meal: Meal?, state: MealsUiState, booking: MealBookingActions, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(day.formatLong(), style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
        if (meal == null || meal.status == MealStatus.UNAVAILABLE) {
            Text(stringResource(R.string.lunch_none_that_day), style = MaterialTheme.typography.bodyLarge)
        } else {
            MealSummary(meal, state.now, "")
            BookingSection(meal, state, booking)
        }
    }
}

// ---------- Calendário ----------

private data class DaySymbol(val icon: ImageVector, val tone: Tone, val textRes: Int)

private fun symbolFor(meal: Meal?, today: LocalDate): DaySymbol? = when {
    meal == null || meal.status == MealStatus.UNAVAILABLE -> null
    meal.fine?.isZero == false -> DaySymbol(Icons.Outlined.Warning, Tone.Warning, R.string.cal_fine)
    meal.booked && meal.attended == false -> DaySymbol(Icons.Outlined.Close, Tone.Danger, R.string.cal_not_attended)
    meal.booked && meal.locked && !meal.date.isBefore(today) -> DaySymbol(Icons.Outlined.Lock, Tone.Success, R.string.cal_locked)
    meal.booked -> DaySymbol(Icons.Outlined.CheckCircle, Tone.Success, R.string.cal_booked)
    else -> DaySymbol(Icons.Outlined.Remove, Tone.Neutral, R.string.cal_not_booked)
}

@Composable
private fun CalendarCard(state: MealsUiState, onMonth: (Int) -> Unit, onSelect: (LocalDate?) -> Unit, onRefresh: () -> Unit) {
    val month = state.month
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            IconButton(onClick = { onMonth(-1) }) {
                Icon(Icons.AutoMirrored.Outlined.KeyboardArrowLeft, stringResource(R.string.cal_previous_month))
            }
            Text(
                month.formatLong().replaceFirstChar { it.uppercase() }, style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.semantics { heading() },
            )
            IconButton(onClick = { onMonth(1) }) {
                Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, stringResource(R.string.cal_next_month))
            }
        }
        when (val sec = state.meals) {
            Section.Loading -> pt.escolapais.app.ui.components.SkeletonCard(lines = 4)
            Section.Unavailable -> pt.escolapais.app.ui.components.UnavailableState(Source.SIGA, compact = true)
            is Section.Failed -> pt.escolapais.app.ui.components.ErrorState(sec.failures, "calendar", onRefresh, compact = true)
            is Section.Content -> {
                Row(Modifier.fillMaxWidth()) {
                    DayOfWeek.entries.forEach { d ->
                        Text(
                            d.getDisplayName(TextStyle.NARROW, PT_PT).uppercase(),
                            Modifier.weight(1f).clearAndSetSemanticsDesc(d.getDisplayName(TextStyle.FULL, PT_PT)),
                            textAlign = TextAlign.Center, style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                val first = month.atDay(1)
                val offset = first.dayOfWeek.value - 1
                val cells = offset + month.lengthOfMonth()
                val rows = (cells + 6) / 7
                repeat(rows) { r ->
                    Row(Modifier.fillMaxWidth()) {
                        repeat(7) { c ->
                            val index = r * 7 + c - offset
                            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                                if (index in 0 until month.lengthOfMonth()) {
                                    val date = month.atDay(index + 1)
                                    DayCell(date, state.mealsByDay[date], state.today, onClick = { onSelect(date) })
                                }
                            }
                        }
                    }
                }
                Legend()
            }
        }
    }
}

private fun Modifier.clearAndSetSemanticsDesc(desc: String) = this.semantics { contentDescription = desc }

@Composable
private fun DayCell(date: LocalDate, meal: Meal?, today: LocalDate, onClick: () -> Unit) {
    val symbol = symbolFor(meal, today)
    val stateText = symbol?.let { stringResource(it.textRes) } ?: stringResource(R.string.cal_no_service)
    val description = stringResource(R.string.cal_day_description, date.formatLong().replaceFirstChar { it.lowercase() }, stateText)
    val isToday = date == today
    Column(
        Modifier
            .heightIn(min = 52.dp)
            .fillMaxWidth()
            .padding(1.dp)
            .then(if (isToday) Modifier.border(BorderStroke(2.dp, MaterialTheme.colorScheme.primary), RoundedCornerShape(12.dp)) else Modifier)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = description },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text("${date.dayOfMonth}", style = MaterialTheme.typography.bodyMedium)
        if (symbol != null) {
            Icon(symbol.icon, contentDescription = null, Modifier.size(18.dp), tint = symbol.tone.colors().content)
        } else {
            Box(Modifier.size(18.dp))
        }
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun Legend() {
    val items = listOf(
        Triple(Icons.Outlined.CheckCircle, Tone.Success, R.string.cal_booked),
        Triple(Icons.Outlined.Remove, Tone.Neutral, R.string.cal_not_booked),
        Triple(Icons.Outlined.Lock, Tone.Success, R.string.cal_locked),
        Triple(Icons.Outlined.Close, Tone.Danger, R.string.cal_not_attended),
    )
    androidx.compose.foundation.layout.FlowRow(
        Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        items.forEach { (icon, tone, text) ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Icon(icon, null, Modifier.size(16.dp), tint = tone.colors().content)
                Text(stringResource(text), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

// ---------- Ementa ----------

@Composable
private fun MenuButton(state: MealsUiState, onRefresh: () -> Unit, open: (String) -> Unit) {
    SectionBody(
        state.menus, "menus", onRefresh, unavailableSource = Source.SIGA, compact = true,
        empty = { Text(stringResource(R.string.menu_none), style = MaterialTheme.typography.bodyMedium) },
    ) { menus ->
        val menu = menus.firstOrNull { it.covers(state.today) } ?: menus.firstOrNull { it.current } ?: menus.first()
        OutlinedButton(onClick = { open(menu.url) }, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
            Icon(Icons.Outlined.MenuBook, null, Modifier.padding(end = 8.dp))
            Text(stringResource(R.string.menu_see))
        }
    }
}
