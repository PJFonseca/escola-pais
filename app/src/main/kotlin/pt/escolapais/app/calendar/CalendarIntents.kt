package pt.escolapais.app.calendar

import android.content.Context
import android.content.Intent
import android.provider.CalendarContract

/** "Adicionar ao calendário" de um teste: abre o editor do calendário do telemóvel (sem permissões; o utilizador confirma). */
fun addTestToCalendarIntent(spec: TestEventSpec): Intent {
    val zone = CALENDAR_ZONE
    val begin = spec.start?.toEpochMilli() ?: spec.date.atStartOfDay(java.time.ZoneOffset.UTC).toInstant().toEpochMilli()
    val end = spec.end?.toEpochMilli() ?: (begin + 86_400_000L)
    return Intent(Intent.ACTION_INSERT, CalendarContract.Events.CONTENT_URI)
        .putExtra(CalendarContract.Events.TITLE, spec.title)
        .putExtra(CalendarContract.Events.DESCRIPTION, spec.description.replace(APP_MARKER, "").trim())
        .putExtra(CalendarContract.EXTRA_EVENT_ALL_DAY, spec.allDay)
        .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, begin)
        .putExtra(CalendarContract.EXTRA_EVENT_END_TIME, end)
        .putExtra(CalendarContract.Events.EVENT_TIMEZONE, if (spec.allDay) "UTC" else zone.id)
}

fun Context.startAddTest(spec: TestEventSpec) {
    runCatching { startActivity(addTestToCalendarIntent(spec).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}
