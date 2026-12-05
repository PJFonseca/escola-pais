package pt.escolapais.app.widget

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.provideContent
import androidx.glance.layout.Column
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.padding
import androidx.glance.background
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import kotlinx.coroutines.flow.first
import pt.escolapais.app.EscolaPaisApp
import pt.escolapais.app.MainActivity
import pt.escolapais.app.R
import pt.escolapais.app.data.AppSettings
import pt.escolapais.app.ui.common.formatTime
import pt.escolapais.app.ui.common.weekdayShort
import pt.escolapais.core.model.MealStatus
import pt.escolapais.core.model.SCHOOL_ZONE
import java.time.Clock
import java.time.LocalDate

/** Linhas de texto do widget, já formatadas (separado da UI Glance para ser testável). */
data class WidgetLines(val title: String, val lunch: String, val deadline: String?, val test: String, val footer: String)

/**
 * Widget 2x2: almoço de hoje e próximo teste do educando selecionado. Só mostra dados da última sincronização
 * (nunca faz pedidos de rede) e indica quando estão desatualizados.
 */
class MealWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val container = (context.applicationContext as EscolaPaisApp).container
        val selected = container.settings.settings.first().selectedStudentId.takeIf { it != AppSettings.ALL_STUDENTS }
        val snapshot = WidgetStore(context).read()
        val lines = snapshot?.forStudent(selected)?.let { s ->
            buildLines(context, s, snapshot.updatedAtMillis, Clock.system(SCHOOL_ZONE))
        }
        provideContent {
            GlanceTheme {
                Content(context, lines)
            }
        }
    }

    @Composable
    private fun Content(context: Context, lines: WidgetLines?) {
        Column(
            GlanceModifier.fillMaxSize().background(GlanceTheme.colors.widgetBackground).padding(12.dp)
                .clickable(actionStartActivity(android.content.Intent(context, MainActivity::class.java))),
        ) {
            if (lines == null) {
                Text(
                    context.getString(R.string.widget_open_app),
                    style = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = 14.sp, fontWeight = FontWeight.Medium),
                )
            } else {
                Text(lines.title, style = TextStyle(color = GlanceTheme.colors.onSurfaceVariant, fontSize = 12.sp))
                Text(lines.lunch, style = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = 16.sp, fontWeight = FontWeight.Bold))
                lines.deadline?.let { Text(it, style = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = 12.sp)) }
                Text(lines.test, style = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = 12.sp), modifier = GlanceModifier.padding(top = 6.dp))
                Text(lines.footer, style = TextStyle(color = GlanceTheme.colors.onSurfaceVariant, fontSize = 10.sp), modifier = GlanceModifier.padding(top = 4.dp))
            }
        }
    }

    companion object {
        /** Mais de 36 h sem sincronizar = "desatualizado". */
        const val STALE_MILLIS = 36 * 3_600_000L

        fun buildLines(context: Context, s: WidgetStudent, updatedAtMillis: Long, clock: Clock): WidgetLines {
            val today = LocalDate.now(clock)
            val meal = s.mealOn(today)
            val now = java.time.LocalDateTime.now(clock)
            val lunch = when {
                meal == null || meal.status == MealStatus.UNAVAILABLE -> context.getString(R.string.widget_lunch_none)
                meal.booked -> context.getString(R.string.widget_lunch_booked, meal.plate?.let { ": $it" }.orEmpty())
                else -> context.getString(R.string.widget_lunch_not_booked)
            }
            val deadline = meal?.takeIf { it.booked && it.canChange(now) }?.bookingDeadline
                ?.let { context.getString(R.string.widget_deadline, it.formatTime()) }
            val test = s.nextTest(today)?.let {
                context.getString(R.string.widget_next_test, it.subject ?: it.title ?: "", it.date.weekdayShort())
            } ?: context.getString(R.string.widget_no_test)
            val stale = clock.millis() - updatedAtMillis > STALE_MILLIS
            val footer = if (stale) context.getString(R.string.widget_stale)
            else context.getString(R.string.widget_updated, java.time.Instant.ofEpochMilli(updatedAtMillis).atZone(SCHOOL_ZONE).toLocalTime().formatTime())
            return WidgetLines(s.name, lunch, deadline, test, footer)
        }
    }
}

class MealWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = MealWidget()
}
