package pt.escolapais.app.ui.shell

import pt.escolapais.core.model.Source
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Campaign
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.Restaurant
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.Today
import androidx.compose.material.icons.outlined.Campaign
import androidx.compose.material.icons.outlined.Payments
import androidx.compose.material.icons.outlined.People
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Restaurant
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Today
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import kotlinx.coroutines.launch
import pt.escolapais.app.R
import pt.escolapais.app.di.LocalAppDependencies
import pt.escolapais.app.di.appViewModel
import pt.escolapais.app.ui.components.ChildSwitcher
import pt.escolapais.app.ui.components.EmptyState
import pt.escolapais.app.ui.components.LocalShowMessage
import pt.escolapais.app.ui.finance.FinanceScreen
import pt.escolapais.app.ui.common.Section
import pt.escolapais.app.ui.inbox.InboxScreen
import pt.escolapais.app.ui.inbox.InboxViewModel
import pt.escolapais.app.ui.components.LabelTooltip
import pt.escolapais.app.ui.meals.MealsScreen
import pt.escolapais.app.ui.school.SchoolScreen
import pt.escolapais.app.ui.today.TodayNav
import pt.escolapais.app.ui.today.TodayScreen

/** Destinos da barra inferior (docs/design.md §2.2). Ordem fixa. */
enum class MainTab(val route: String, val icon: ImageVector, val selectedIcon: ImageVector, val labelRes: Int) {
    TODAY("today", Icons.Outlined.Today, Icons.Filled.Today, R.string.nav_today),
    MEALS("meals", Icons.Outlined.Restaurant, Icons.Filled.Restaurant, R.string.nav_meals),
    SCHOOL("school", Icons.Outlined.School, Icons.Filled.School, R.string.nav_school),
    FINANCE("finance", Icons.Outlined.Payments, Icons.Filled.Payments, R.string.nav_finance),
    MESSAGES("messages", Icons.Outlined.Campaign, Icons.Filled.Campaign, R.string.nav_messages),
}

/**
 * Ecrã principal: seletor de educando no topo, 5 destinos em baixo (rail em ecrãs >= 840 dp).
 * Os destinos sem conta mostram um convite em vez de desaparecerem.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainShell(
    onOpenSettings: () -> Unit,
    onAddAccount: () -> Unit,
    onLinkPending: () -> Unit,
    onLinkProfile: (String, Source) -> Unit,
    onOpenMessage: (String) -> Unit,
) {
    val deps = LocalAppDependencies.current
    val selectionVm = appViewModel(activityScoped = true) { SelectionViewModel(it.repository, it.settings) }
    val selection by selectionVm.state.collectAsStateWithLifecycle()
    val inboxVm = appViewModel(activityScoped = true) { InboxViewModel(it.repository, it.settings, it.clock) }
    val inbox by inboxVm.state.collectAsStateWithLifecycle()
    val pending by deps.repository.pendingLinks.collectAsStateWithLifecycle()

    val tabNav = rememberNavController()
    val entry by tabNav.currentBackStackEntryAsState()
    val route = entry?.destination?.route ?: MainTab.TODAY.route
    var refreshTick by rememberSaveable { mutableIntStateOf(0) }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    val allowAll = route == MainTab.TODAY.route || route == MainTab.MESSAGES.route
    val targets = selection.targets(allowAll)

    // A caixa de mensagens carrega sempre (o contador da barra precisa dela), com os mesmos alvos que o ecrã Mensagens.
    LaunchedEffect(selection.students, selection.selectedId) {
        if (selection.loaded && selection.students.isNotEmpty()) inboxVm.load(selection.targets(allowAll = true))
    }

    val wide = LocalConfiguration.current.screenWidthDp >= 840
    val unread = inbox.unreadCount

    fun go(tab: MainTab) {
        tabNav.navigate(tab.route) {
            popUpTo(tabNav.graph.findStartDestination().id) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }

    // Aviso do almoço → educando certo + separador Refeições (o MealsScreen abre o dia e consome o pedido).
    val mealLink by pt.escolapais.app.DeepLinks.meal.collectAsStateWithLifecycle()
    LaunchedEffect(mealLink, selection.loaded) {
        val link = mealLink ?: return@LaunchedEffect
        if (!selection.loaded || selection.selected == null) return@LaunchedEffect
        val target = link.studentId?.takeIf { id -> selection.students.any { it.id == id } }
        if (target != null && selection.selected?.id != target) selectionVm.select(target)
        if (route != MainTab.MEALS.route) runCatching { go(MainTab.MEALS) }
    }

    // Aviso de mensagem → separador Mensagens e, se for uma só, o seu detalhe (a caixa carrega primeiro).
    val messageLink by pt.escolapais.app.DeepLinks.message.collectAsStateWithLifecycle()
    LaunchedEffect(messageLink, selection.loaded, inbox.items) {
        val link = messageLink ?: return@LaunchedEffect
        if (!selection.loaded || selection.selected == null) return@LaunchedEffect
        if (route != MainTab.MESSAGES.route) runCatching { go(MainTab.MESSAGES) }
        val key = link.key
        if (key != null && inbox.items is Section.Loading) return@LaunchedEffect // espera pela caixa
        pt.escolapais.app.DeepLinks.consumeMessage()
        if (key != null && inboxVm.find(key) != null) onOpenMessage(key)
    }
    // Aviso de finanças → educando certo + separador Finanças.
    val tabLink by pt.escolapais.app.DeepLinks.tab.collectAsStateWithLifecycle()
    LaunchedEffect(tabLink, selection.loaded) {
        val link = tabLink ?: return@LaunchedEffect
        if (!selection.loaded || selection.selected == null) return@LaunchedEffect
        val target = link.studentId?.takeIf { id -> selection.students.any { it.id == id } }
        if (target != null && selection.selected?.id != target) selectionVm.select(target)
        if (link.tab == pt.escolapais.app.DeepLinks.TAB_EVALUATIONS) pt.escolapais.app.DeepLinks.requestEvaluations()
        if (link.tab == pt.escolapais.app.DeepLinks.TAB_ACCESS) pt.escolapais.app.DeepLinks.requestAccess()
        val route = if (link.tab == pt.escolapais.app.DeepLinks.TAB_EVALUATIONS || link.tab == pt.escolapais.app.DeepLinks.TAB_ACCESS) MainTab.SCHOOL.route else link.tab
        MainTab.entries.firstOrNull { it.route == route }?.let { runCatching { go(it) } }
        pt.escolapais.app.DeepLinks.consumeTab()
    }

    @Composable
    fun tabLabel(tab: MainTab) = stringResource(tab.labelRes)

    @Composable
    fun tabIcon(tab: MainTab, selected: Boolean) {
        val vector = if (selected) tab.selectedIcon else tab.icon
        val label = tabLabel(tab)
        LabelTooltip(label) {
            if (tab == MainTab.MESSAGES && unread > 0) {
                val description = label + ", " + pluralStringResource(R.plurals.nav_messages_unread, unread, unread)
                BadgedBox(
                    badge = { Badge { Text(if (unread > 9) "9+" else unread.toString()) } },
                    modifier = Modifier.semantics { contentDescription = description },
                ) { Icon(vector, null) }
            } else {
                Icon(vector, label)
            }
        }
    }

    CompositionLocalProvider(LocalShowMessage provides { msg -> scope.launch { snackbar.showSnackbar(msg) } }) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { ChildSwitcher(selection, allowAll, onSelect = selectionVm::select) },
                    actions = {
                        IconButton(onClick = { refreshTick++; if (route == MainTab.MESSAGES.route) inboxVm.refresh() }) {
                            Icon(Icons.Outlined.Refresh, stringResource(R.string.action_refresh))
                        }
                        IconButton(onClick = onOpenSettings) { Icon(Icons.Outlined.Settings, stringResource(R.string.settings_title)) }
                    },
                )
            },
            bottomBar = {
                if (!wide) {
                    NavigationBar {
                        MainTab.entries.forEach { tab ->
                            NavigationBarItem(
                                selected = route == tab.route, onClick = { go(tab) },
                                icon = { tabIcon(tab, route == tab.route) }, label = null, alwaysShowLabel = false,
                            )
                        }
                    }
                }
            },
            snackbarHost = { SnackbarHost(snackbar) },
        ) { padding ->
            Row(Modifier.fillMaxSize().padding(padding)) {
                if (wide) {
                    NavigationRail {
                        MainTab.entries.forEach { tab ->
                            NavigationRailItem(
                                selected = route == tab.route, onClick = { go(tab) },
                                icon = { tabIcon(tab, route == tab.route) }, label = null, alwaysShowLabel = false,
                            )
                        }
                    }
                }
                Box(Modifier.weight(1f).fillMaxSize()) {
                    val student = selection.selected
                    if (selection.loaded && student == null) {
                        NoStudents(pending.isNotEmpty(), onAddAccount, onLinkPending)
                    } else if (student != null) {
                        NavHost(tabNav, startDestination = MainTab.TODAY.route) {
                            composable(MainTab.TODAY.route) {
                                TodayScreen(
                                    selection.targets(true), selection, refreshTick,
                                    TodayNav(
                                        onOpenMeals = { go(MainTab.MEALS) }, onOpenSchool = { go(MainTab.SCHOOL) },
                                        onOpenEvaluations = { pt.escolapais.app.DeepLinks.requestEvaluations(); go(MainTab.SCHOOL) },
                                        onOpenFinance = { go(MainTab.FINANCE) }, onOpenMessages = { go(MainTab.MESSAGES) },
                                        onOpenAccess = { pt.escolapais.app.DeepLinks.requestSchoolTab("ACCESS"); go(MainTab.SCHOOL) },
                                        onOpenAbsences = { pt.escolapais.app.DeepLinks.requestSchoolTab("ABSENCES"); go(MainTab.SCHOOL) },
                                        onOpenTests = { pt.escolapais.app.DeepLinks.requestSchoolTab("EVENTS"); go(MainTab.SCHOOL) },
                                        onOpenCard = { pt.escolapais.app.DeepLinks.requestFinanceTab("CARD"); go(MainTab.FINANCE) },
                                        onSelectStudent = selectionVm::select, onAddAccount = onAddAccount,
                                        accounts = deps.repository.accounts(), onLinkProfile = onLinkProfile,
                                    ),
                                )
                            }
                            composable(MainTab.MEALS.route) {
                                MealsScreen(student.id, student.displayName, refreshTick, onAddAccount, { onLinkProfile(student.id, it) })
                            }
                            composable(MainTab.SCHOOL.route) { SchoolScreen(student.id, refreshTick, onAddAccount, { onLinkProfile(student.id, it) }) }
                            composable(MainTab.FINANCE.route) { FinanceScreen(student.id, refreshTick, onAddAccount, { onLinkProfile(student.id, it) }) }
                            composable(MainTab.MESSAGES.route) {
                                InboxScreen(selection.targets(true), selection, refreshTick, onOpenMessage)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun NoStudents(hasPending: Boolean, onAddAccount: () -> Unit, onLinkPending: () -> Unit) {
    if (hasPending) {
        EmptyState(
            Icons.Outlined.People, stringResource(R.string.no_students_pending_title), Modifier.padding(16.dp),
            text = stringResource(R.string.no_students_pending_text),
            actionLabel = stringResource(R.string.no_students_pending_action), onAction = onLinkPending,
        )
    } else {
        EmptyState(
            Icons.Outlined.People, stringResource(R.string.no_students_title), Modifier.padding(16.dp),
            text = stringResource(R.string.no_students_text),
            actionLabel = stringResource(R.string.action_add_account), onAction = onAddAccount,
        )
    }
}
