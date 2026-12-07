package pt.escolapais.app.notify

import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import pt.escolapais.app.MainActivity
import pt.escolapais.app.R
import pt.escolapais.app.ui.common.formatShort
import pt.escolapais.core.model.Source
import java.time.LocalDate

/** Canais de notificação e emissão dos avisos (texto em pt-PT a partir dos recursos). */
class Notifier(private val context: Context) {
    private val app = context.applicationContext

    fun createChannels() {
        val manager = app.getSystemService(NotificationManager::class.java) ?: return
        fun channel(c: NotifChannel, name: Int, desc: Int, importance: Int) =
            NotificationChannel(c.id, app.getString(name), importance).apply { description = app.getString(desc) }
        manager.createNotificationChannels(
            listOf(
                channel(NotifChannel.LUNCH, R.string.channel_lunch, R.string.channel_lunch_desc, NotificationManager.IMPORTANCE_DEFAULT),
                channel(NotifChannel.TESTS, R.string.channel_tests, R.string.channel_tests_desc, NotificationManager.IMPORTANCE_DEFAULT),
                channel(NotifChannel.ABSENCES, R.string.channel_absences, R.string.channel_absences_desc, NotificationManager.IMPORTANCE_DEFAULT),
                channel(NotifChannel.PAYMENTS, R.string.channel_payments, R.string.channel_payments_desc, NotificationManager.IMPORTANCE_DEFAULT),
                channel(NotifChannel.GRADES, R.string.channel_grades, R.string.channel_grades_desc, NotificationManager.IMPORTANCE_DEFAULT),
                channel(NotifChannel.NOTICES, R.string.channel_notices, R.string.channel_notices_desc, NotificationManager.IMPORTANCE_LOW),
                channel(NotifChannel.ACCOUNT, R.string.channel_account, R.string.channel_account_desc, NotificationManager.IMPORTANCE_DEFAULT),
                channel(NotifChannel.ACCESS, R.string.channel_access, R.string.channel_access_desc, NotificationManager.IMPORTANCE_DEFAULT),
                channel(NotifChannel.CARD, R.string.channel_card, R.string.channel_card_desc, NotificationManager.IMPORTANCE_DEFAULT),
                channel(NotifChannel.UPDATES, R.string.channel_updates, R.string.channel_updates_desc, NotificationManager.IMPORTANCE_LOW),
            ),
        )
    }

    /** Os avisos estão permitidos no Android (permissão POST_NOTIFICATIONS e definições da app)? */
    fun enabled(): Boolean = NotificationManagerCompat.from(app).areNotificationsEnabled()

    @SuppressLint("MissingPermission") // verificado em enabled()
    fun show(draft: NotifDraft, today: LocalDate) {
        if (!enabled()) return
        val (title, text) = texts(draft, today)
        // Lembrete do almoço: abre a folha desse dia no ecrã Refeições (onde se pode desmarcar, com confirmação).
        val target = when {
            draft.kind == NotifKind.LUNCH_REMINDER && draft.date != null -> pt.escolapais.app.DeepLinks.mealIntent(app, draft.studentId, draft.date)
            draft.kind == NotifKind.NEW_MESSAGES -> pt.escolapais.app.DeepLinks.messageIntent(app, draft.messageKey)
            draft.kind == NotifKind.NEW_REFERENCE || draft.kind == NotifKind.REFERENCE_READY || draft.kind == NotifKind.NEW_INVOICE ||
                draft.kind == NotifKind.INVOICE_DUE -> pt.escolapais.app.DeepLinks.tabIntent(app, "finance", draft.studentId)
            draft.kind == NotifKind.NEW_GRADES_INTERCALAR || draft.kind == NotifKind.NEW_GRADES_FINAL ->
                pt.escolapais.app.DeepLinks.tabIntent(app, pt.escolapais.app.DeepLinks.TAB_EVALUATIONS, draft.studentId)
            draft.kind == NotifKind.ACCESS_IN || draft.kind == NotifKind.ACCESS_OUT ->
                pt.escolapais.app.DeepLinks.tabIntent(app, pt.escolapais.app.DeepLinks.TAB_ACCESS, draft.studentId)
            draft.kind == NotifKind.LOW_BALANCE -> pt.escolapais.app.DeepLinks.tabIntent(app, pt.escolapais.app.DeepLinks.TAB_ACCESS, draft.studentId)
            else -> Intent(app, MainActivity::class.java)
        }
        val open = PendingIntent.getActivity(
            app, draft.groupKey.hashCode(),
            target.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = NotificationCompat.Builder(app, draft.channel.id)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(open)
            .setAutoCancel(true)
            // Dados de menores: com o ecrã bloqueado em modo "ocultar conteúdo sensível" mostra só o texto genérico.
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(
                NotificationCompat.Builder(app, draft.channel.id)
                    .setSmallIcon(R.drawable.ic_notification)
                    .setContentTitle(app.getString(R.string.app_name))
                    .setContentText(app.getString(R.string.notif_public_text))
                    .build(),
            )
            .setPriority(if (draft.channel == NotifChannel.NOTICES) NotificationCompat.PRIORITY_LOW else NotificationCompat.PRIORITY_DEFAULT)
            .build()
        NotificationManagerCompat.from(app).notify(draft.groupKey.hashCode(), notification)
    }

    /** Aviso de versão nova (conteúdo não sensível). `true` se foi mostrado. */
    @SuppressLint("MissingPermission") // verificado em enabled()
    fun showUpdate(versionName: String): Boolean {
        if (!enabled()) return false
        val open = PendingIntent.getActivity(
            app, 1, Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = NotificationCompat.Builder(app, NotifChannel.UPDATES.id)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(app.getString(R.string.notif_update_title))
            .setContentText(app.getString(R.string.notif_update_text, versionName))
            .setContentIntent(open)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
        NotificationManagerCompat.from(app).notify("update".hashCode(), notification)
        return true
    }

    internal fun texts(d: NotifDraft, today: LocalDate): Pair<String, String> {
        val r = app.resources
        val name = d.studentName.orEmpty()
        fun source() = app.getString(if (d.source == Source.INOVAR) R.string.source_inovar_short else R.string.source_siga_short)
        return when (d.kind) {
            NotifKind.LUNCH_REMINDER -> {
                val date = d.date ?: today
                val res = when (date) {
                    today -> R.string.notif_lunch_today
                    today.plusDays(1) -> R.string.notif_lunch_tomorrow
                    else -> R.string.notif_lunch_date
                }
                app.getString(R.string.notif_lunch_title) to app.getString(res, name, d.detail.orEmpty(), date.formatShort())
            }
            NotifKind.TEST_TOMORROW ->
                r.getQuantityString(R.plurals.notif_tests_title, d.count, d.count) to
                    (d.detail?.let { app.getString(R.string.notif_tests_text, name, it) } ?: name)
            NotifKind.NEW_ABSENCE -> r.getQuantityString(R.plurals.notif_absences_title, d.count, d.count) to name
            NotifKind.NEW_INVOICE ->
                r.getQuantityString(R.plurals.notif_invoice_title, d.count, d.count) to app.getString(R.string.notif_invoice_text, name)
            NotifKind.NEW_REFERENCE -> {
                val due = d.date?.formatShort().orEmpty()
                val base = if (d.date != null) app.getString(R.string.notif_reference_text, d.amount.orEmpty(), due)
                else app.getString(R.string.notif_reference_text_nodue, d.amount.orEmpty())
                app.getString(R.string.notif_reference_title) to
                    if (d.issuedToday) base + " " + app.getString(R.string.notif_reference_tomorrow_hint) else base
            }
            NotifKind.REFERENCE_READY ->
                app.getString(R.string.notif_reference_ready_title) to app.getString(R.string.notif_reference_ready_text, d.amount.orEmpty())
            NotifKind.INVOICE_DUE -> {
                val late = d.date?.isBefore(today) == true
                app.getString(if (late) R.string.notif_late_title else R.string.notif_due_title) to
                    app.getString(R.string.notif_due_text, name, d.date?.formatShort().orEmpty())
            }
            NotifKind.NEW_MESSAGES -> r.getQuantityString(R.plurals.notif_messages_title, d.count, d.count) to name
            NotifKind.NEW_GRADES_INTERCALAR, NotifKind.NEW_GRADES_FINAL -> {
                val period = d.detail.orEmpty().substringAfter('(', d.detail.orEmpty()).substringBefore(')')
                app.getString(if (d.kind == NotifKind.NEW_GRADES_FINAL) R.string.notif_grades_final_title else R.string.notif_grades_intercalar_title, name, period) to
                    d.detail.orEmpty()
            }
            NotifKind.ACCESS_IN -> app.getString(R.string.notif_access_title) to app.getString(R.string.notif_access_in, name, d.detail.orEmpty())
            NotifKind.ACCESS_OUT -> app.getString(R.string.notif_access_title) to app.getString(R.string.notif_access_out, name, d.detail.orEmpty())
            NotifKind.LOW_BALANCE -> app.getString(R.string.notif_low_balance_title) to app.getString(R.string.notif_low_balance_text, name, d.amount.orEmpty())
            NotifKind.ACCOUNT_AUTH -> app.getString(R.string.notif_account_auth_title, source()) to app.getString(R.string.notif_account_auth_text)
            NotifKind.ACCOUNT_CAPTCHA -> app.getString(R.string.notif_account_captcha_title) to app.getString(R.string.notif_account_captcha_text, source())
            NotifKind.ACCOUNT_ACTION -> app.getString(R.string.notif_account_action_title, source()) to app.getString(R.string.notif_account_action_text)
        }
    }
}
