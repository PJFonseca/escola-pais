package pt.escolapais.app

import android.content.Context
import android.webkit.CookieManager
import android.webkit.WebStorage
import androidx.glance.appwidget.updateAll
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import pt.escolapais.core.result.ConnectorError
import pt.escolapais.core.result.ConnectorResult
import pt.escolapais.app.data.CachingSchoolRepository
import pt.escolapais.app.data.DataStoreSettingsStore
import pt.escolapais.app.data.FileDataCache
import pt.escolapais.app.data.JsonStudentStore
import pt.escolapais.app.data.SettingsStore
import pt.escolapais.app.di.AppDependencies
import pt.escolapais.app.di.ConnectorFactory
import pt.escolapais.app.di.CredentialVault
import pt.escolapais.app.notify.Notifier
import pt.escolapais.app.notify.PrefsSeenStore
import pt.escolapais.app.notify.SyncRunner
import pt.escolapais.app.notify.SyncScheduler
import pt.escolapais.app.security.LazyCredentialVault
import pt.escolapais.app.security.PrefsCredentialVault
import pt.escolapais.app.session.AccountSessions
import pt.escolapais.app.widget.MealWidget
import pt.escolapais.app.widget.WidgetStore
import pt.escolapais.connectors.inovar.InovarConnector
import pt.escolapais.connectors.siga.SigaConnector
import pt.escolapais.core.connector.ConnectorEnvironment
import pt.escolapais.core.connector.SchoolConnector
import pt.escolapais.core.model.SCHOOL_ZONE
import pt.escolapais.core.repository.DefaultSchoolRepository
import pt.escolapais.core.repository.SchoolRepository
import java.io.File
import java.time.Clock
import java.util.concurrent.TimeUnit

/**
 * Grafo de objetos da app. Único sítio onde a app constrói conectores.
 * Implementa [AppDependencies], que é o que a UI (ViewModels) consome.
 *
 * Camadas: conectores -> [DefaultSchoolRepository] (educandos em ficheiro JSON) -> [CachingSchoolRepository]
 * (cache local, modo offline, contas com problemas) = `repository`, o que a UI vê.
 */
class AppContainer(context: Context) : AppDependencies {
    private val app = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override val clock: Clock = Clock.system(SCHOOL_ZONE)
    val environment = ConnectorEnvironment(appVersion = BuildConfig.VERSION_NAME)

    /** Cliente HTTP partilhado. Sem logging de corpos (dados de menores). */
    val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    init {
        // Diagnóstico estrutural do SIGE (só nomes/tipos de campos, nunca valores).
        pt.escolapais.connectors.inovar.SigeShapeLog.sink = { android.util.Log.i("SigeShape", it) }
    }

    val updater = pt.escolapais.app.update.Updater(app, httpClient, environment.userAgent, BuildConfig.VERSION_CODE)
    val updates = pt.escolapais.app.update.UpdateController(updater, scope)

    fun newSigaConnector(): SigaConnector = SigaConnector(environment, client = httpClient)

    /** [agrupamento] tal como o utilizador o escreveu; `null` se inválido. */
    fun newInovarConnector(agrupamento: String): InovarConnector? =
        InovarConnector.baseUrlFor(agrupamento)?.let { InovarConnector(environment, it, httpClient) }

    override val connectors: ConnectorFactory = object : ConnectorFactory {
        override fun newSiga(): SchoolConnector = newSigaConnector()
        override fun newInovar(agrupamento: String): SchoolConnector? = newInovarConnector(agrupamento)
        override suspend fun inovarSchoolName(agrupamento: String): ConnectorResult<String> =
            InovarConnector.baseUrlFor(agrupamento)
                ?.let { pt.escolapais.connectors.inovar.InovarDirectory.schoolName(environment, httpClient, it) }
                ?: ConnectorResult.failure(ConnectorError.Unexpected("Endereço inválido"))
    }

    override val settings: SettingsStore by lazy { DataStoreSettingsStore(app) }

    /** Credenciais cifradas com o Keystore (abre só ao primeiro uso). */
    override val credentialVault: CredentialVault = LazyCredentialVault { PrefsCredentialVault.create(app) }

    /** Educando fundido noutro: a seleção, a cor e as chaves de avisos já vistos passam para o que ficou. */
    private fun migrateMerged(removed: String, kept: String) {
        scope.launch {
            settings.update { st ->
                st.copy(
                    selectedStudentId = if (st.selectedStudentId == removed) kept else st.selectedStudentId,
                    studentColors = (st.studentColors[removed]?.takeIf { kept !in st.studentColors }?.let { st.studentColors + (kept to it) }
                        ?: st.studentColors) - removed,
                )
            }
        }
        scope.launch(Dispatchers.IO) {
            seenStore.save(seenStore.load().mapTo(LinkedHashSet()) { it.replace("|$removed|", "|$kept|") })
            runCatching { cache.clear() }
        }
    }

    private val coreRepository = DefaultSchoolRepository(JsonStudentStore(File(app.filesDir, "students.json")), onMerged = ::migrateMerged)
    val sessions = AccountSessions(coreRepository, credentialVault, connectors, clock)
    /** A cache guarda modelos serializados: muda de pasta a cada versão da app, para não ler dados de versões antigas. */
    private val cache = FileDataCache(File(app.filesDir, "cache-v${BuildConfig.VERSION_CODE}")).also {
        app.filesDir.listFiles()?.filter { f -> f.isDirectory && (f.name == "cache" || f.name.startsWith("cache-v")) && f.name != "cache-v${BuildConfig.VERSION_CODE}" }
            ?.forEach { f -> f.deleteRecursively() }
    }
    private val cachingRepository = CachingSchoolRepository(coreRepository, cache, sessions, clock)

    override val repository: SchoolRepository get() = cachingRepository
    override fun seenKeys(): Set<String> = seenStore.load()

    private val widgetStore = WidgetStore(app)
    private val seenStore = PrefsSeenStore(app)
    val notifier = Notifier(app)
    val scheduler = SyncScheduler(app)
    private val calendarSync = pt.escolapais.app.calendar.CalendarSync(app)
    val syncRunner = SyncRunner(app, cachingRepository, sessions, settings, notifier, seenStore, widgetStore, scheduler, clock, calendarSync)

    /** Arranque do processo: só canais e agendamento. Os logins NÃO se fazem aqui (o processo também arranca para o widget e lembretes). */
    fun start() {
        notifier.createChannels()
        scheduler.schedulePeriodic()
        scheduler.scheduleUpdateCheck()
    }

    /** Re-login das contas guardadas, no scope da app (não é cancelado por ecrãs). Idempotente; chamado quando há UI (MainActivity.onStart). */
    fun ensureRestored() {
        scope.launch { runCatching { sessions.restore() } }
    }

    override fun onMealsChanged() {
        scope.launch { runCatching { syncRunner.run(refresh = false, widget = true) } }
    }

    override suspend fun onDataDeleted() = withContext(Dispatchers.IO) {
        cache.clear()
        seenStore.clear()
        runCatching { calendarSync.disable(deleteCalendar = false) } // só os eventos que a app criou
        widgetStore.clear()
        scheduler.cancelLunchReminder()
        runCatching { MealWidget().updateAll(app) }
        // Sessão/cookies do site oficial aberto no ecrã de captcha (CaptchaScreen).
        withContext(Dispatchers.Main) {
            runCatching {
                CookieManager.getInstance().removeAllCookies(null)
                CookieManager.getInstance().flush()
                WebStorage.getInstance().deleteAllData()
            }
        }
        Unit
    }
}
