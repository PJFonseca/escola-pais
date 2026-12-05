package pt.escolapais.app.update

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import pt.escolapais.app.EscolaPaisApp

/** Verificação diária em segundo plano: se há versão nova, avisa uma vez por versão (canal "Atualizações"). */
class UpdateWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val container = (applicationContext as EscolaPaisApp).container
        val rel = container.updater.check(force = true).getOrNull() ?: return Result.success()
        val prefs = applicationContext.getSharedPreferences("update", Context.MODE_PRIVATE)
        if (prefs.getInt("notified_code", 0) < rel.versionCode) {
            if (container.notifier.showUpdate(rel.versionName)) prefs.edit().putInt("notified_code", rel.versionCode).apply()
        }
        return Result.success()
    }
}
