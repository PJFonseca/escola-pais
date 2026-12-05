package pt.escolapais.app.notify

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.CoroutineWorker
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import pt.escolapais.app.EscolaPaisApp
import java.time.Duration
import java.time.LocalDateTime
import java.util.concurrent.TimeUnit

/** Agenda a sincronização periódica (poucas vezes por dia) e o lembrete do almoço à hora certa. */
class SyncScheduler(private val context: Context) {
    private val work get() = WorkManager.getInstance(context.applicationContext)

    /** A cada [PERIOD_HOURS] horas (com margem), só com rede e bateria não fraca. Mantém o agendamento existente. */
    fun schedulePeriodic() {
        val request = PeriodicWorkRequestBuilder<SyncWorker>(PERIOD_HOURS, TimeUnit.HOURS, 2, TimeUnit.HOURS)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).setRequiresBatteryNotLow(true).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.MINUTES)
            .build()
        work.enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.KEEP, request)
    }

    /** Uma sincronização já (ex.: depois de escolher o calendário). Não duplica se já houver uma a correr. */
    fun syncNow() {
        val request = OneTimeWorkRequestBuilder<SyncWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build()
        work.enqueueUniqueWork("sync-now", ExistingWorkPolicy.KEEP, request)
    }

    /** Verificação diária de versão nova (só com rede). Mantém o agendamento existente. */
    fun scheduleUpdateCheck() {
        val request = PeriodicWorkRequestBuilder<pt.escolapais.app.update.UpdateWorker>(1, TimeUnit.DAYS, 4, TimeUnit.HOURS)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        work.enqueueUniquePeriodicWork(UPDATE_CHECK, ExistingPeriodicWorkPolicy.KEEP, request)
    }

    /** Lembrete único em [at] (hora local). Lê só a cache: não precisa de rede. */
    fun scheduleLunchReminder(at: LocalDateTime, now: LocalDateTime) {
        val delay = Duration.between(now, at).coerceAtLeast(Duration.ofSeconds(30))
        val request = OneTimeWorkRequestBuilder<ReminderWorker>().setInitialDelay(delay.toMillis(), TimeUnit.MILLISECONDS).build()
        work.enqueueUniqueWork(LUNCH, ExistingWorkPolicy.REPLACE, request)
    }

    fun cancelLunchReminder() { work.cancelUniqueWork(LUNCH) }

    fun cancelAll() { work.cancelUniqueWork(PERIODIC); work.cancelUniqueWork(LUNCH) }

    companion object {
        const val PERIOD_HOURS = 6L
        private const val PERIODIC = "periodic-sync"
        private const val LUNCH = "lunch-reminder"
        private const val UPDATE_CHECK = "update-check"
    }
}

/** Sincronização periódica: rede, cache, avisos e widget. Nunca tenta captcha nem repete logins falhados. */
class SyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = runCatching {
        (applicationContext as EscolaPaisApp).container.syncRunner.run(refresh = true)
    }.fold({ Result.success() }, { if (it is kotlinx.coroutines.CancellationException) throw it else if (runAttemptCount < 3) Result.retry() else Result.failure() })
}

/** Lembrete do almoço à hora certa, a partir da cache. */
class ReminderWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = runCatching {
        (applicationContext as EscolaPaisApp).container.syncRunner.run(refresh = false)
    }.fold({ Result.success() }, { if (it is kotlinx.coroutines.CancellationException) throw it else Result.failure() })
}
