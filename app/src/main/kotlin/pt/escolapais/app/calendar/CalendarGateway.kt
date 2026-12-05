package pt.escolapais.app.calendar

import android.Manifest
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Color
import android.provider.CalendarContract
import androidx.core.content.ContextCompat
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.TimeZone

/** Calendário do telemóvel onde se pode escrever. */
data class DeviceCalendar(val id: Long, val name: String, val account: String, val color: Int)

/** Acesso ao calendário do Android. Todas as chamadas exigem as permissões READ/WRITE_CALENDAR (pedidas em contexto). */
interface CalendarGateway {
    fun hasPermission(): Boolean
    fun writableCalendars(): List<DeviceCalendar>
    fun createCalendar(name: String): Long?
    fun deleteCalendar(id: Long): Boolean
    fun eventsOn(calendarId: Long, date: LocalDate, trackedIds: Set<Long>): List<ExistingEvent>
    fun existing(ids: Collection<Long>): Set<Long>
    fun insert(calendarId: Long, spec: TestEventSpec): Long?
    fun update(eventId: Long, spec: TestEventSpec): Boolean
    fun delete(eventId: Long): Boolean
}

class AndroidCalendarGateway(context: Context) : CalendarGateway {
    private val app = context.applicationContext
    private val resolver get() = app.contentResolver

    override fun hasPermission(): Boolean = listOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR)
        .all { ContextCompat.checkSelfPermission(app, it) == PackageManager.PERMISSION_GRANTED }

    override fun writableCalendars(): List<DeviceCalendar> = runCatching {
        val out = mutableListOf<DeviceCalendar>()
        resolver.query(
            CalendarContract.Calendars.CONTENT_URI,
            arrayOf(
                CalendarContract.Calendars._ID, CalendarContract.Calendars.CALENDAR_DISPLAY_NAME,
                CalendarContract.Calendars.ACCOUNT_NAME, CalendarContract.Calendars.CALENDAR_COLOR,
            ),
            "${CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL} >= ?", arrayOf(CalendarContract.Calendars.CAL_ACCESS_CONTRIBUTOR.toString()),
            "${CalendarContract.Calendars.ACCOUNT_NAME}, ${CalendarContract.Calendars.CALENDAR_DISPLAY_NAME}",
        )?.use { c ->
            while (c.moveToNext()) out += DeviceCalendar(c.getLong(0), c.getString(1).orEmpty(), c.getString(2).orEmpty(), c.getInt(3))
        }
        out
    }.getOrDefault(emptyList())

    override fun createCalendar(name: String): Long? = runCatching {
        val account = name
        val uri = CalendarContract.Calendars.CONTENT_URI.buildUpon()
            .appendQueryParameter(CalendarContract.CALLER_IS_SYNCADAPTER, "true")
            .appendQueryParameter(CalendarContract.Calendars.ACCOUNT_NAME, account)
            .appendQueryParameter(CalendarContract.Calendars.ACCOUNT_TYPE, CalendarContract.ACCOUNT_TYPE_LOCAL)
            .build()
        val values = ContentValues().apply {
            put(CalendarContract.Calendars.ACCOUNT_NAME, account)
            put(CalendarContract.Calendars.ACCOUNT_TYPE, CalendarContract.ACCOUNT_TYPE_LOCAL)
            put(CalendarContract.Calendars.NAME, name)
            put(CalendarContract.Calendars.CALENDAR_DISPLAY_NAME, name)
            put(CalendarContract.Calendars.CALENDAR_COLOR, Color.parseColor("#1F6F5C"))
            put(CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL, CalendarContract.Calendars.CAL_ACCESS_OWNER)
            put(CalendarContract.Calendars.OWNER_ACCOUNT, account)
            put(CalendarContract.Calendars.CALENDAR_TIME_ZONE, CALENDAR_ZONE.id)
            put(CalendarContract.Calendars.VISIBLE, 1)
            put(CalendarContract.Calendars.SYNC_EVENTS, 1)
        }
        resolver.insert(uri, values)?.let { ContentUris.parseId(it) }
    }.getOrNull()

    override fun deleteCalendar(id: Long): Boolean = runCatching {
        // Só calendários locais criados pela app (conta local) se apagam com o modo "sync adapter".
        var account: String? = null
        resolver.query(
            ContentUris.withAppendedId(CalendarContract.Calendars.CONTENT_URI, id),
            arrayOf(CalendarContract.Calendars.ACCOUNT_NAME, CalendarContract.Calendars.ACCOUNT_TYPE), null, null, null,
        )?.use { c -> if (c.moveToFirst() && c.getString(1) == CalendarContract.ACCOUNT_TYPE_LOCAL) account = c.getString(0) }
        val name = account ?: return false
        val uri = ContentUris.withAppendedId(CalendarContract.Calendars.CONTENT_URI, id).buildUpon()
            .appendQueryParameter(CalendarContract.CALLER_IS_SYNCADAPTER, "true")
            .appendQueryParameter(CalendarContract.Calendars.ACCOUNT_NAME, name)
            .appendQueryParameter(CalendarContract.Calendars.ACCOUNT_TYPE, CalendarContract.ACCOUNT_TYPE_LOCAL)
            .build()
        resolver.delete(uri, null, null) > 0
    }.getOrDefault(false)

    override fun eventsOn(calendarId: Long, date: LocalDate, trackedIds: Set<Long>): List<ExistingEvent> = runCatching {
        // Margem de um dia: eventos "dia inteiro" estão em UTC; depois filtra-se pela data local/UTC certa.
        val from = date.minusDays(1).atStartOfDay(CALENDAR_ZONE).toInstant().toEpochMilli()
        val to = date.plusDays(2).atStartOfDay(CALENDAR_ZONE).toInstant().toEpochMilli()
        val out = mutableListOf<ExistingEvent>()
        resolver.query(
            CalendarContract.Events.CONTENT_URI,
            arrayOf(
                CalendarContract.Events._ID, CalendarContract.Events.TITLE, CalendarContract.Events.DTSTART,
                CalendarContract.Events.ALL_DAY, CalendarContract.Events.DESCRIPTION,
            ),
            "${CalendarContract.Events.CALENDAR_ID} = ? AND ${CalendarContract.Events.DELETED} = 0 AND " +
                "${CalendarContract.Events.DTSTART} >= ? AND ${CalendarContract.Events.DTSTART} < ?",
            arrayOf(calendarId.toString(), from.toString(), to.toString()), null,
        )?.use { c ->
            while (c.moveToNext()) {
                val start = java.time.Instant.ofEpochMilli(c.getLong(2))
                val day = if (c.getInt(3) == 1) start.atZone(ZoneOffset.UTC).toLocalDate() else start.atZone(CALENDAR_ZONE).toLocalDate()
                if (day != date) continue
                val id = c.getLong(0)
                out += ExistingEvent(id, c.getString(1).orEmpty(), ours = id in trackedIds && c.getString(4).orEmpty().contains(APP_MARKER))
            }
        }
        out
    }.getOrDefault(emptyList())

    override fun existing(ids: Collection<Long>): Set<Long> = ids.filterTo(HashSet()) { id ->
        runCatching {
            resolver.query(
                ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, id),
                arrayOf(CalendarContract.Events._ID, CalendarContract.Events.DELETED), null, null, null,
            )?.use { it.moveToFirst() && it.getInt(1) == 0 } == true
        }.getOrDefault(false)
    }

    private fun values(spec: TestEventSpec) = ContentValues().apply {
        put(CalendarContract.Events.TITLE, spec.title)
        put(CalendarContract.Events.DESCRIPTION, spec.description)
        if (spec.allDay) {
            val start = spec.date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
            put(CalendarContract.Events.ALL_DAY, 1)
            put(CalendarContract.Events.DTSTART, start)
            put(CalendarContract.Events.DTEND, start + 86_400_000L)
            put(CalendarContract.Events.EVENT_TIMEZONE, TimeZone.getTimeZone("UTC").id)
        } else {
            put(CalendarContract.Events.ALL_DAY, 0)
            put(CalendarContract.Events.DTSTART, spec.start!!.toEpochMilli())
            put(CalendarContract.Events.DTEND, spec.end!!.toEpochMilli())
            put(CalendarContract.Events.EVENT_TIMEZONE, CALENDAR_ZONE.id)
        }
    }

    override fun insert(calendarId: Long, spec: TestEventSpec): Long? = runCatching {
        val v = values(spec).apply { put(CalendarContract.Events.CALENDAR_ID, calendarId) }
        resolver.insert(CalendarContract.Events.CONTENT_URI, v)?.let { ContentUris.parseId(it) }
    }.getOrNull()

    override fun update(eventId: Long, spec: TestEventSpec): Boolean = runCatching {
        resolver.update(ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, eventId), values(spec), null, null) > 0
    }.getOrDefault(false)

    override fun delete(eventId: Long): Boolean = runCatching {
        resolver.delete(ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, eventId), null, null) > 0
    }.getOrDefault(false)
}
