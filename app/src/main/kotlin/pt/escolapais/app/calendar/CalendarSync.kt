package pt.escolapais.app.calendar

import android.content.Context
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import pt.escolapais.app.notify.StudentData
import java.time.LocalDate

/** Escolha do utilizador e registo do que a app criou (só ids e chaves; nenhum texto de mensagens). */
class CalendarSyncStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("calendar_sync", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }

    var enabled: Boolean
        get() = prefs.getBoolean("enabled", false)
        set(v) { prefs.edit().putBoolean("enabled", v).apply() }

    /** Calendário escolhido (`null` = ainda não escolhido). */
    var calendarId: Long?
        get() = prefs.getLong("calendarId", -1L).takeIf { it >= 0 }
        set(v) { prefs.edit().apply { if (v == null) remove("calendarId") else putLong("calendarId", v) }.apply() }

    /** O calendário foi criado pela app (e por isso pode oferecer-se para o apagar). */
    var createdByApp: Boolean
        get() = prefs.getBoolean("createdByApp", false)
        set(v) { prefs.edit().putBoolean("createdByApp", v).apply() }

    var calendarLabel: String?
        get() = prefs.getString("calendarLabel", null)
        set(v) { prefs.edit().putString("calendarLabel", v).apply() }

    var tracked: List<Tracked>
        get() = prefs.getString("tracked", null)?.let { runCatching { json.decodeFromString(ListSerializer(Tracked.serializer()), it) }.getOrNull() }.orEmpty()
        set(v) { prefs.edit().putString("tracked", json.encodeToString(ListSerializer(Tracked.serializer()), v)).apply() }

    fun clear() { prefs.edit().clear().apply() }
}

/** Sincronização dos testes com o calendário do telemóvel (opcional, escolhida pelo encarregado). */
class CalendarSync(val store: CalendarSyncStore, val gateway: CalendarGateway) {
    constructor(context: Context) : this(CalendarSyncStore(context), AndroidCalendarGateway(context))

    val active: Boolean get() = store.enabled && store.calendarId != null

    /** Testes futuros de [data] em formato de evento, mais o intervalo coberto por cada agenda. */
    fun desired(data: List<StudentData>, today: LocalDate): Pair<List<TestEventSpec>, Map<String, ClosedRange<LocalDate>>> {
        val specs = mutableListOf<TestEventSpec>()
        val coverage = mutableMapOf<String, ClosedRange<LocalDate>>()
        for (d in data) {
            val agenda = d.agenda?.takeIf { it.isNotEmpty() } ?: continue
            val dates = agenda.map { it.date }
            coverage[d.student.id] = dates.min()..dates.max()
            agenda.filter { it.isTest && it.date >= today }
                .forEach { specs += testSpec(d.student.id, d.student.displayName, it, agenda) }
        }
        return specs.distinctBy { it.key } to coverage
    }

    /** Aplica o plano. Devolve quantas alterações foram feitas. Silencioso se não há permissão ou calendário. */
    fun sync(data: List<StudentData>, today: LocalDate): Int {
        val calendarId = store.calendarId ?: return 0
        if (!store.enabled || !gateway.hasPermission()) return 0
        if (gateway.writableCalendars().none { it.id == calendarId }) return 0 // calendário apagado ou sem acesso
        val tracked = store.tracked
        val (desired, coverage) = desired(data, today)
        val ours = tracked.filter { it.kind == TrackKind.OURS && it.eventId != null }
        val ourIds = ours.mapNotNull { it.eventId }.toSet()
        val alive = gateway.existing(ourIds)
        val actions = planCalendarSync(desired, tracked, coverage, alive, today) { day -> gateway.eventsOn(calendarId, day, ourIds) }
        val next = tracked.associateBy { it.key }.toMutableMap()
        var changes = 0
        for (a in actions) when (a) {
            is CalendarAction.Insert -> gateway.insert(calendarId, a.spec)?.let { id ->
                next[a.spec.key] = Tracked(a.spec.key, a.spec.studentId, a.spec.date.toString(), TrackKind.OURS, id, a.spec.fingerprint)
                changes++
            }
            is CalendarAction.Update -> if (gateway.update(a.eventId, a.spec)) {
                next[a.spec.key] = next.getValue(a.spec.key).copy(fingerprint = a.spec.fingerprint)
                changes++
            }
            is CalendarAction.Delete -> if (gateway.delete(a.tracked.eventId!!)) { next.remove(a.tracked.key); changes++ }
            is CalendarAction.Record -> next[a.tracked.key] = a.tracked
            is CalendarAction.Forget -> next.remove(a.key)
        }
        store.tracked = next.values.toList()
        return changes
    }

    /** Apaga só os eventos que a app criou (e o calendário, se foi criado pela app e [deleteCalendar]). Desliga a sincronização. */
    fun disable(deleteCalendar: Boolean) {
        if (gateway.hasPermission()) {
            store.tracked.filter { it.kind == TrackKind.OURS }.forEach { t -> t.eventId?.let { gateway.delete(it) } }
            val id = store.calendarId
            if (deleteCalendar && store.createdByApp && id != null) gateway.deleteCalendar(id)
        }
        store.clear()
    }
}
