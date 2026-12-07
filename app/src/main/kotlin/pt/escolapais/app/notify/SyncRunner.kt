package pt.escolapais.app.notify

import android.content.Context
import androidx.glance.appwidget.updateAll
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import pt.escolapais.app.data.AppSettings
import pt.escolapais.app.data.CachingSchoolRepository
import pt.escolapais.app.data.SettingsStore
import pt.escolapais.app.session.AccountSessions
import pt.escolapais.app.widget.MealWidget
import pt.escolapais.app.widget.WidgetSnapshot
import pt.escolapais.app.widget.WidgetStore
import pt.escolapais.app.widget.WidgetStudent
import pt.escolapais.core.connector.Capability
import pt.escolapais.core.model.Student
import pt.escolapais.core.repository.Aggregate
import pt.escolapais.core.repository.SchoolRepository
import java.time.Clock
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import kotlinx.coroutines.sync.withLock

/**
 * Sincronização em segundo plano: atualiza a cache, decide avisos, escreve os dados do widget e agenda o próximo
 * lembrete do almoço. Com `refresh = false` só lê a cache (lembretes à hora certa, sem rede).
 */
class SyncRunner(
    private val context: Context,
    private val repository: CachingSchoolRepository,
    private val sessions: AccountSessions,
    private val settings: SettingsStore,
    private val notifier: Notifier,
    private val seenStore: SeenStore,
    private val widgetStore: WidgetStore,
    private val scheduler: SyncScheduler,
    private val clock: Clock,
    private val calendarSync: pt.escolapais.app.calendar.CalendarSync? = null,
) {
    private val runLock = kotlinx.coroutines.sync.Mutex()

    /** Serializado: SyncWorker e ReminderWorker em simultâneo não leem/gravam os avisos vistos em corrida (avisos duplicados). */
    suspend fun run(refresh: Boolean, widget: Boolean = refresh) = runLock.withLock { runLocked(refresh, widget) }

    private suspend fun runLocked(refresh: Boolean, widget: Boolean) {
        // Lembretes e widget (refresh = false) usam só a cache: sem logins de rede.
        if (refresh) sessions.awaitRestored() else sessions.loadLocal()
        val prefs = settings.settings.first()
        if (!prefs.onboardingDone) return
        val repo: SchoolRepository = if (refresh) repository.also { it.invalidate() } else repository.cacheOnlyView()
        val now = LocalDateTime.now(clock)

        val data = repo.students.value.map { loadData(repo, it, now.toLocalDate(), prefs.notifications) }

        if (widget) writeWidget(data, now)
        // Calendário do telemóvel (opcional): depois de atualizar os dados; nunca falha a sincronização.
        if (refresh) calendarSync?.takeIf { it.active }?.let { cs ->
            runCatching { withContext(Dispatchers.IO) { cs.sync(data, now.toLocalDate()) } }
        }

        val plan = NotificationPlanner.plan(data, prefs.notifications, now, seenStore.load())
        val accountPlan = if (refresh) NotificationPlanner.planAccounts(sessions.problems.values, plan.seen) else null
        val drafts = plan.drafts + accountPlan?.drafts.orEmpty()
        seenStore.save(accountPlan?.seen ?: plan.seen)
        drafts.forEach { notifier.show(it, now.toLocalDate()) }

        // Próximo lembrete do almoço (à hora-limite menos a antecedência), a partir da cache.
        val next = if (prefs.notifications.lunch) {
            NotificationPlanner.nextLunchReminder(data.flatMap { it.meals.orEmpty() }, prefs.notifications.lunchLeadMinutes, now)
        } else null
        if (next != null) scheduler.scheduleLunchReminder(next, now) else scheduler.cancelLunchReminder()
    }

    private suspend fun loadData(repo: SchoolRepository, student: Student, today: LocalDate, notif: pt.escolapais.app.data.NotificationPrefs): StudentData = coroutineScope {
        val id = student.id
        val caps = repo.capabilities(id)
        fun <T> Aggregate<T>.usable(): List<T>? = if (items.isEmpty() && visibleFailures.isNotEmpty()) null else items

        val meals = async {
            if (Capability.MEALS !in caps) return@async null
            val month = YearMonth.from(today)
            val months = if (today.dayOfMonth >= 20) listOf(month, month.plusMonths(1)) else listOf(month)
            val parts = months.map { repo.meals(id, it).usable() }
            if (parts.all { it == null }) null else parts.flatMap { it.orEmpty() }
        }
        val agenda = async { if (Capability.AGENDA in caps) repo.agendaYear(id).usable() else null }
        val messages = async { if (Capability.MESSAGES in caps) repo.messages(id, today.minusDays(30)).usable() else null }
        val invoices = async { if (Capability.FINANCE in caps) repo.invoices(id).usable() else null }
        val periods = async { if (Capability.PERIOD_ASSESSMENTS in caps) repo.periodAssessments(id).usable() else null }
        // Acessos e saldo só se pedidos nas Definições (poupa pedidos ao SIGE).
        val access = async {
            if (Capability.SCHOOL_ACCESS in caps && id in notif.accessStudents) repo.schoolAccess(id).usable() else null
        }
        val card = async {
            if (Capability.CARD_BALANCE in caps && notif.lowBalance) repo.cardAccounts(id).usable()?.filter { it.source == pt.escolapais.core.model.Source.INOVAR } else null
        }
        StudentData(student, meals.await(), agenda.await(), messages.await(), invoices.await(), periods.await(), access.await(), card.await())
    }

    private suspend fun writeWidget(data: List<StudentData>, now: LocalDateTime) = withContext(Dispatchers.IO) {
        val today = now.toLocalDate()
        val students = data.map { d ->
            WidgetStudent(
                d.student.id, d.student.displayName,
                meals = d.meals.orEmpty().filter { it.date >= today.minusDays(1) && it.date <= today.plusDays(14) },
                tests = d.agenda.orEmpty().filter { it.isTest && it.date >= today && it.date <= today.plusDays(14) },
            )
        }
        widgetStore.write(WidgetSnapshot(clock.millis(), students))
        runCatching { MealWidget().updateAll(context) }
    }
}
