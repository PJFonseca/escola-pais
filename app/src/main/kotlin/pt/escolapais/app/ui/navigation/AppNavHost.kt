package pt.escolapais.app.ui.navigation

import android.net.Uri
import android.util.Base64
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import pt.escolapais.app.data.AppSettings
import pt.escolapais.app.di.AppDependencies
import pt.escolapais.app.di.LocalAppDependencies
import pt.escolapais.app.di.appViewModel
import pt.escolapais.app.ui.common.openUrl
import pt.escolapais.app.ui.common.reportProblemUrl
import pt.escolapais.app.ui.components.ErrorActions
import pt.escolapais.app.ui.components.ProvideErrorActions
import pt.escolapais.app.ui.inbox.MessageDetailScreen
import pt.escolapais.app.ui.onboarding.AccountsViewModel
import pt.escolapais.app.ui.onboarding.CaptchaScreen
import pt.escolapais.app.ui.onboarding.LinkingScreen
import pt.escolapais.app.ui.onboarding.LinkingViewModel
import pt.escolapais.app.ui.onboarding.LoginScreen
import pt.escolapais.app.ui.onboarding.NotificationsScreen
import pt.escolapais.app.ui.onboarding.PlatformsScreen
import pt.escolapais.app.ui.onboarding.PrivacyScreen
import pt.escolapais.app.ui.onboarding.WelcomeScreen
import pt.escolapais.app.ui.settings.AboutScreen
import pt.escolapais.app.ui.settings.NotificationSettingsScreen
import pt.escolapais.app.ui.settings.PrivacySettingsScreen
import pt.escolapais.app.ui.settings.SettingsScreen
import pt.escolapais.app.ui.settings.SettingsViewModel
import pt.escolapais.app.ui.settings.StudentsSettingsScreen
import pt.escolapais.app.ui.shell.MainShell
import pt.escolapais.app.share.ReceiveShareScreen
import pt.escolapais.app.share.SendShareScreen
import pt.escolapais.app.ui.theme.EscolaPaisTheme
import pt.escolapais.app.ui.theme.StudentPalette
import pt.escolapais.core.model.Source

/** Rotas da app. Cada ecrã vive no seu pacote `ui/<ecra>/`. */
object Routes {
    const val WELCOME = "welcome"
    const val PRIVACY = "privacy?next={next}"
    fun privacy(next: String = PLATFORMS) = "privacy?next=$next"
    const val SHARE_RECEIVE_ONBOARDING = "share/receive"
    const val PLATFORMS = "platforms"
    const val LOGIN = "login/{source}"
    const val CAPTCHA = "captcha?url={url}"
    const val LINKING = "linking"
    const val NOTIFICATIONS = "notifications"
    const val MAIN = "main"
    const val MESSAGE = "message/{key}"
    const val SETTINGS = "settings"
    const val SETTINGS_ADD = "settings/add"
    const val SETTINGS_LINKING = "settings/linking"
    const val SETTINGS_STUDENTS = "settings/students?join={join}&source={source}"
    const val SETTINGS_STUDENTS_PLAIN = "settings/students"
    fun studentsJoin(id: String, source: Source) = "settings/students?join=${Uri.encode(id)}&source=${source.name}"
    const val SETTINGS_NOTIFICATIONS = "settings/notifications"
    const val SETTINGS_CALENDAR = "settings/calendar"
    const val SETTINGS_PRIVACY = "settings/privacy"
    const val SETTINGS_ABOUT = "settings/about"
    const val SETTINGS_SHARE = "settings/share"
    const val SETTINGS_RECEIVE = "settings/receive"

    fun login(source: Source) = "login/${source.name}"
    fun captcha(url: String?) = "captcha?url=${Uri.encode(url.orEmpty())}"
    fun message(key: String) = "message/" + Base64.encodeToString(key.toByteArray(), Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
    fun decodeMessageKey(arg: String?): String =
        runCatching { String(Base64.decode(arg.orEmpty(), Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)) }.getOrDefault("")
}

/** Raiz da app: tema (a partir das preferências), dependências e navegação. */
@Composable
fun AppRoot(deps: AppDependencies) {
    val settings by deps.settings.settings.collectAsStateWithLifecycle(initialValue = null)
    val current = settings
    CompositionLocalProvider(LocalAppDependencies provides deps) {
        EscolaPaisTheme(current?.themeMode ?: pt.escolapais.app.data.ThemeMode.SYSTEM, current?.highContrast ?: false) {
            if (current == null) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { Box(Modifier.fillMaxSize()) }
            } else {
                val start = remember { if (current.onboardingDone) Routes.MAIN else Routes.WELCOME }
                AppNavHost(start)
                pt.escolapais.app.ui.update.UpdateGate()
            }
        }
    }
}

@Composable
fun AppNavHost(startDestination: String, nav: NavHostController = rememberNavController()) {
    val context = LocalContext.current
    val accountsVm = appViewModel(activityScoped = true) { AccountsViewModel(it.repository, it.connectors, it.credentialVault) }
    val linkingVm = appViewModel(activityScoped = true) { LinkingViewModel(it.repository) }
    val settingsVm = appViewModel(activityScoped = true) { SettingsViewModel(it.repository, it.settings, it.credentialVault, it::onDataDeleted) }
    val accounts by accountsVm.state.collectAsStateWithLifecycle()
    val linking by linkingVm.state.collectAsStateWithLifecycle()
    val settings by settingsVm.state.collectAsStateWithLifecycle()

    val errorActions = remember(nav, context) {
        ErrorActions(
            onCaptcha = { url, _ -> nav.navigate(Routes.captcha(url)) },
            onUpdateAccount = { source -> nav.navigate(Routes.login(source)) },
            onOpenUrl = { context.openUrl(it) },
            onReport = { section, kind -> context.openUrl(reportProblemUrl(section, kind)) },
        )
    }

    fun finishOnboarding() {
        settingsVm.finishOnboarding()
        nav.navigate(Routes.MAIN) { popUpTo(0) { inclusive = true } }
    }

    ProvideErrorActions(errorActions) {
        NavHost(nav, startDestination = startDestination) {
            // ----- Onboarding -----
            composable(Routes.WELCOME) { WelcomeScreen(
                    onStart = { nav.navigate(Routes.privacy()) },
                    onTryDemo = { (context as? android.app.Activity)?.let { pt.escolapais.app.DemoMode.set(it, true) } },
                    onReceive = { nav.navigate(Routes.privacy(Routes.SHARE_RECEIVE_ONBOARDING)) },
                ) }
            composable(
                Routes.PRIVACY,
                arguments = listOf(navArgument("next") { type = NavType.StringType; defaultValue = Routes.PLATFORMS }),
            ) { entry ->
                val next = entry.arguments?.getString("next")?.takeIf { it == Routes.SHARE_RECEIVE_ONBOARDING } ?: Routes.PLATFORMS
                PrivacyScreen(onBack = { nav.popBackStack() }, onContinue = { nav.navigate(next) })
            }
            composable(Routes.SHARE_RECEIVE_ONBOARDING) {
                ReceiveShareScreen(
                    onBack = { nav.popBackStack() },
                    onFinished = { imported ->
                        accountsVm.refreshConnected()
                        when {
                            !imported -> nav.navigate(Routes.PLATFORMS) { popUpTo(Routes.WELCOME) }
                            settings.pendingCount > 0 -> nav.navigate(Routes.LINKING) { popUpTo(Routes.WELCOME) }
                            else -> nav.navigate(Routes.NOTIFICATIONS) { popUpTo(Routes.WELCOME) }
                        }
                    },
                )
            }
            composable(Routes.PLATFORMS) {
                LaunchedEffect(Unit) { accountsVm.refreshConnected() }
                PlatformsScreen(
                    accounts, onBack = { nav.popBackStack() },
                    onAdd = { nav.navigate(Routes.login(it)) },
                    onContinue = { nav.navigate(Routes.LINKING) },
                )
            }
            composable(Routes.LOGIN, arguments = listOf(navArgument("source") { type = NavType.StringType })) { entry ->
                val source = entry.arguments?.getString("source")?.let { runCatching { Source.valueOf(it) }.getOrNull() } ?: Source.SIGA
                LaunchedEffect(Unit) { accountsVm.clearPhase() }
                val agrupamentos by produceState(emptyList<pt.escolapais.app.ui.onboarding.Agrupamento>()) {
                    value = withContext(Dispatchers.IO) { pt.escolapais.app.ui.onboarding.Agrupamentos.load(context) }
                }
                LoginScreen(
                    source = source, phase = accounts.phase, onBack = { nav.popBackStack() },
                    agrupamentos = agrupamentos, onVerifyPortal = { accountsVm.verifyPortal(it) },
                    onSubmit = { portal, user, pass ->
                        if (source == Source.SIGA) accountsVm.loginSiga(user, pass) else accountsVm.loginInovar(portal, user, pass)
                    },
                    onDone = { accountsVm.clearPhase(); nav.popBackStack() },
                    onCaptcha = { nav.navigate(Routes.captcha(it)) },
                )
            }
            composable(
                Routes.CAPTCHA,
                arguments = listOf(navArgument("url") { type = NavType.StringType; defaultValue = "" }),
            ) { entry ->
                CaptchaScreen(entry.arguments?.getString("url")?.ifBlank { null }, onClose = { nav.popBackStack() })
            }
            composable(Routes.LINKING) {
                LinkingScreen(
                    linking, colorIndex = { settings.settings.studentColors[it] ?: StudentPalette.defaultIndex(it) },
                    onBack = { nav.popBackStack() },
                    onConfirm = linkingVm::confirm, onCreateNew = linkingVm::createNew,
                    onContinue = { nav.navigate(Routes.NOTIFICATIONS) },
                )
            }
            composable(Routes.NOTIFICATIONS) {
                NotificationsScreen(onBack = { nav.popBackStack() }, onFinish = ::finishOnboarding)
            }

            // ----- Principal -----
            composable(Routes.MAIN) {
                MainShell(
                    onOpenSettings = { nav.navigate(Routes.SETTINGS) },
                    onAddAccount = { nav.navigate(Routes.SETTINGS_ADD) },
                    onLinkPending = { nav.navigate(Routes.SETTINGS_LINKING) },
                    onLinkProfile = { id, source -> nav.navigate(Routes.studentsJoin(id, source)) },
                    onOpenMessage = { nav.navigate(Routes.message(it)) },
                )
            }
            composable(Routes.MESSAGE, arguments = listOf(navArgument("key") { type = NavType.StringType })) { entry ->
                MessageDetailScreen(Routes.decodeMessageKey(entry.arguments?.getString("key")), onBack = { nav.popBackStack() })
            }

            // ----- Definições -----
            composable(Routes.SETTINGS) {
                SettingsScreen(
                    onBack = { nav.popBackStack() },
                    onAddAccount = { nav.navigate(Routes.SETTINGS_ADD) },
                    onStudents = { nav.navigate(Routes.SETTINGS_STUDENTS_PLAIN) },
                    onNotifications = { nav.navigate(Routes.SETTINGS_NOTIFICATIONS) },
                    onCalendar = { nav.navigate(Routes.SETTINGS_CALENDAR) },
                    onPrivacy = { nav.navigate(Routes.SETTINGS_PRIVACY) },
                    onAbout = { nav.navigate(Routes.SETTINGS_ABOUT) },
                    onShare = { nav.navigate(Routes.SETTINGS_SHARE) },
                    onReceive = { nav.navigate(Routes.SETTINGS_RECEIVE) },
                )
            }
            composable(Routes.SETTINGS_SHARE) {
                SendShareScreen(onBack = { nav.popBackStack() }, onDone = { nav.popBackStack() })
            }
            composable(Routes.SETTINGS_RECEIVE) {
                ReceiveShareScreen(
                    onBack = { nav.popBackStack() },
                    onFinished = {
                        accountsVm.refreshConnected()
                        if (settings.pendingCount > 0) {
                            nav.navigate(Routes.SETTINGS_LINKING) { popUpTo(Routes.SETTINGS) }
                        } else {
                            nav.popBackStack()
                        }
                    },
                )
            }
            composable(Routes.SETTINGS_ADD) {
                LaunchedEffect(Unit) { accountsVm.refreshConnected() }
                PlatformsScreen(
                    accounts, onBack = { nav.popBackStack() },
                    onAdd = { nav.navigate(Routes.login(it)) },
                    onContinue = {
                        if (settings.pendingCount > 0) nav.navigate(Routes.SETTINGS_LINKING) else nav.popBackStack()
                    },
                    showSteps = false, continueLabel = androidx.compose.ui.res.stringResource(pt.escolapais.app.R.string.action_done),
                )
            }
            composable(Routes.SETTINGS_LINKING) {
                LinkingScreen(
                    linking, colorIndex = { settings.settings.studentColors[it] ?: StudentPalette.defaultIndex(it) },
                    onBack = { nav.popBackStack() },
                    onConfirm = linkingVm::confirm, onCreateNew = linkingVm::createNew,
                    onContinue = { nav.popBackStack(Routes.MAIN, inclusive = false) },
                    showSteps = false,
                )
            }
            composable(
                Routes.SETTINGS_STUDENTS,
                arguments = listOf(
                    navArgument("join") { type = NavType.StringType; nullable = true; defaultValue = null },
                    navArgument("source") { type = NavType.StringType; nullable = true; defaultValue = null },
                ),
            ) { entry ->
                StudentsSettingsScreen(
                    joinStudentId = entry.arguments?.getString("join"),
                    joinSource = entry.arguments?.getString("source")?.let { n -> Source.entries.firstOrNull { it.name == n } },
                    onBack = { nav.popBackStack() }, onLinkPending = { nav.navigate(Routes.SETTINGS_LINKING) })
            }
            composable(Routes.SETTINGS_CALENDAR) { pt.escolapais.app.ui.settings.CalendarSettingsScreen(onBack = { nav.popBackStack() }) }
            composable(Routes.SETTINGS_NOTIFICATIONS) { NotificationSettingsScreen(onBack = { nav.popBackStack() }) }
            composable(Routes.SETTINGS_PRIVACY) {
                PrivacySettingsScreen(
                    onBack = { nav.popBackStack() },
                    onDeleted = { nav.navigate(Routes.WELCOME) { popUpTo(0) { inclusive = true } } },
                )
            }
            composable(Routes.SETTINGS_ABOUT) { AboutScreen(onBack = { nav.popBackStack() }) }
        }
    }
}
