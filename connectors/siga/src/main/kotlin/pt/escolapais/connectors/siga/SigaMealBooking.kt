package pt.escolapais.connectors.siga

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import pt.escolapais.core.model.SCHOOL_ZONE
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/**
 * Marcar/desmarcar refeições no SIGA: regras e corpo do `POST requisitions/CalendarGeneric`, como funções puras.
 *
 * Reproduz o frontend oficial (Angular, minificado; ver docs/siga-api.md §5):
 * - estado de um dia acabado de carregar (`mn`): marcado (4/6) → `requisitado-antigo` (ou `requisitado-diff-school` se
 *   `IdSchoolRequisition` ≠ escola); não marcado → `livre`. (`requisitado-novo`/`nao-requisitado-antigo` só existem
 *   dentro de uma sessão de edição, que aqui tem sempre um único clique.)
 * - clique (`io`): passado/bloqueado/faturado → nada; hora-limite passada → nada; `livre` sem prato → nada;
 *   `livre` → `Requisition` 6 (com multa) ou 4, `IdSchoolRequisition` = escola, prato escolhido;
 *   `requisitado-antigo` → `Requisition` 5.
 * - multa (`Cn`, sem `FinePermission`/`SuperUserPermission`): `FineStartDate` anterior a agora.
 * - envio (`SubmitUserDays` + `ToUserPickDay`): `[{...UserPickerDaysCollection[0], IdSchool, UseDigitalVoucher: true,
 *   UserToken, UserPickDays: [dias alterados]}]`; sucesso = `ResponseCode` 1.
 *
 * Mais conservador do que o frontend onde há dúvidas: sem hora-limite conhecida não se altera; escola incoerente,
 * mais de um prato sem escolha explícita, ou limite de multas atingido também bloqueiam.
 */
internal object SigaMealBooking {
    const val REQ_NONE = 0
    const val REQ_BOOKED = 4
    const val REQ_CANCELLED = 5
    const val REQ_BOOKED_WITH_FINE = 6

    /** `ResponseCode` de sucesso (o mesmo enum que o resto do SIGA: 1 = SUCCESS, 2 = ERROR, 4 = NODATA). */
    const val RESPONSE_SUCCESS = 1

    fun isBooked(requisition: Int?): Boolean = requisition == REQ_BOOKED || requisition == REQ_BOOKED_WITH_FINE

    /** Prato de `GET_ProjectAndUserPlates` → `SchoolCollection[].SchoolPlates[]`. */
    data class Plate(
        val id: Long,
        val name: String,
        /** Dias da semana como no JS (`getDay()`: 0 = domingo, 1 = segunda ... 5 = sexta). Vazio = sem restrição. */
        val weekDays: List<Int> = emptyList(),
        val daysInAdvance: Int? = null,
        val fineValue: Double? = null,
    )

    /**
     * Regras de marcação.
     * @property limit hora-limite (`LimitPickTime`, ex.: 10:00).
     * @property daysInAdvance menor `DaysInAdvance` dos pratos (prazo geral).
     * @property schoolIds `IdSchool` das escolas em `SchoolCollection` (vazio = desconhecido).
     */
    data class Rules(
        val limit: LocalTime?,
        val daysInAdvance: Int?,
        val plates: List<Plate> = emptyList(),
        val schoolIds: Set<String> = emptySet(),
    )

    enum class Block {
        PAST, LOCKED, INVOICED, DEADLINE_PASSED, DEADLINE_UNKNOWN, NO_SERVICE, NO_PLATE, PLATE_UNAVAILABLE,
        OTHER_SCHOOL, SCHOOL_MISMATCH, FINE_LIMIT,
    }

    /** O que se sabe de um dia, para mostrar e para decidir se se pode alterar. */
    data class DayInfo(
        val date: LocalDate,
        val booked: Boolean,
        val deadline: LocalDateTime?,
        /** Marcar agora tem multa (`Requisition` 6). */
        val withFine: Boolean,
        val fineValue: Double?,
        /** Pratos que se podem escolher ao marcar. */
        val plates: List<Plate>,
        /** `null` = pode alterar-se (marcar se livre, desmarcar se marcado). */
        val block: Block?,
    )

    sealed interface Decision {
        /** O dia já está como pedido: não enviar nada. */
        data object NoChange : Decision
        data class Blocked(val block: Block) : Decision
        /** Mais de um prato possível e nenhum (válido) escolhido. */
        data object PlateRequired : Decision
        /** Dia já alterado (forma do modelo da webapp), pronto para [toUserPickDay]. */
        data class Change(val day: JsonObject) : Decision
    }

    /**
     * Analisa um dia de `UserPickDays[]`.
     * @param serviceDay o dia tem serviço de refeições (não é fim de semana nem dia sem prato).
     * @param idSchool escola do educando (`Filter().IdSchool` na webapp).
     */
    fun analyse(day: JsonObject, rules: Rules?, idSchool: String, now: LocalDateTime, serviceDay: Boolean): DayInfo? {
        val date = day.str("Date")?.let(::parseDate) ?: return null
        val booked = isBooked(day.int("Requisition"))
        val deadline = deadlineOf(day, date, rules)
        val fineStart = day.str("FineStartDate")?.let(::parseDateTime)
        val withFine = !booked && fineStart != null && fineStart.isBefore(now)
        val plates = platesFor(day, date, rules, now)
        val fineValue = day.dbl("FineValue")?.takeIf { it > 0 }
            ?: plates.firstNotNullOfOrNull { it.fineValue?.takeIf { v -> v > 0 } }
        val block = when {
            date.isBefore(now.toLocalDate()) -> Block.PAST
            day.bool("IsRequisitionLockedByInvoice") == true -> Block.INVOICED
            day.bool("IsRequisitionLocked") == true -> Block.LOCKED
            booked && day.str("IdSchoolRequisition") != idSchool -> Block.OTHER_SCHOOL
            !booked && !serviceDay -> Block.NO_SERVICE
            deadline == null -> Block.DEADLINE_UNKNOWN
            !now.isBefore(deadline) -> Block.DEADLINE_PASSED
            booked -> null
            day.bool("IsRequisitionLockedBySelectedPlate") == true -> Block.PLATE_UNAVAILABLE
            plates.isEmpty() -> Block.NO_PLATE
            withFine && day.bool("FineLimitReached") == true -> Block.FINE_LIMIT
            rules != null && rules.schoolIds.isNotEmpty() && idSchool !in rules.schoolIds -> Block.SCHOOL_MISMATCH
            else -> null
        }
        return DayInfo(date, booked, deadline, withFine, fineValue, plates, block)
    }

    /** Aplica o clique da webapp (`io`) para chegar ao estado [wantBooked]. */
    fun decide(day: JsonObject, info: DayInfo, wantBooked: Boolean, plateId: String?, idSchool: String): Decision {
        if (wantBooked == info.booked) return Decision.NoChange
        info.block?.let { return Decision.Blocked(it) }
        val changes = LinkedHashMap<String, JsonElement>()
        if (wantBooked) {
            val plate = when {
                plateId != null -> info.plates.firstOrNull { it.id.toString() == plateId } ?: return Decision.PlateRequired
                info.plates.size == 1 -> info.plates.single()
                else -> return Decision.PlateRequired
            }
            changes["Requisition"] = JsonPrimitive(if (info.withFine) REQ_BOOKED_WITH_FINE else REQ_BOOKED)
            changes["RequisitionWithFine"] = JsonPrimitive(info.withFine)
            changes["IdSchoolRequisition"] = idValue(idSchool)
            changes["IdPlate"] = JsonPrimitive(plate.id)
            changes["Plate"] = JsonPrimitive(plate.name)
        } else {
            changes["Requisition"] = JsonPrimitive(REQ_CANCELLED)
            // A webapp envia o prato selecionado no ecrã (ou 0); aqui mantém-se o prato do próprio dia.
            val idPlate = day.long("IdPlate")?.takeIf { it > 0 }
            changes["IdPlate"] = JsonPrimitive(idPlate ?: 0L)
            changes["Plate"] = JsonPrimitive(if (idPlate != null) day.str("Plate").orEmpty() else "")
        }
        changes["SetRequisition"] = JsonPrimitive(true)
        changes["SetAttendance"] = JsonPrimitive(false)
        return Decision.Change(JsonObject(day + changes))
    }

    /** Campos enviados por dia (`ToUserPickDay`), pela mesma ordem. Campos ausentes no dia não são enviados (como `undefined` em JS). */
    private val USER_PICK_DAY_FIELDS = listOf(
        "Date", "IdSubUnit", "IdSchoolRequisition", "SchoolRequisition", "IdSchoolAttendance", "SchoolAttendance",
        "IdUserSchool", "IdUser", "IdRequisition", "Requisition", "IsRequisitionLocked", "IdAttendance", "Attendance",
        "IsAttendanceLocked", "IdPlate", "Plate", "IdUserEchelon", "Echelon", "FamilyValue", "IdPeriod", "IsPeriodSelected",
        "FineValue", "PlateValue", "LimitPickTime", "FineStartDate", "FineLimitReached", "RequisitionWithFine",
        "SetRequisition", "SetAttendance",
    )

    /** `ToUserPickDay`: só os campos conhecidos; `Date` em ISO UTC (`moment(dia local).toISOString()`). */
    fun toUserPickDay(day: JsonObject): JsonObject {
        val out = LinkedHashMap<String, JsonElement>()
        for (k in USER_PICK_DAY_FIELDS) {
            val v = day[k] ?: continue
            out[k] = if (k == "Date") JsonPrimitive(isoUtc(v.prim()?.content ?: continue) ?: continue) else v
        }
        return JsonObject(out)
    }

    /** Corpo do POST: array com a coleção do servidor e só os dias alterados. */
    fun body(serverUserPick: JsonObject, idSchool: String, userToken: String, days: List<JsonObject>): JsonArray {
        val o = LinkedHashMap<String, JsonElement>(serverUserPick)
        o["IdSchool"] = idValue(idSchool)
        o["UseDigitalVoucher"] = JsonPrimitive(true)
        o["UserToken"] = JsonPrimitive(userToken)
        o["UserPickDays"] = JsonArray(days)
        return JsonArray(listOf(JsonObject(o)))
    }

    // ---- prazos e pratos

    /**
     * Hora-limite do dia: a mais cedo entre `LimitPickTime` do próprio dia (se trouxer data) e a calculada pelas regras
     * (dia − `DaysInAdvance`, à `LimitPickTime` da escola).
     */
    fun deadlineOf(day: JsonObject, date: LocalDate, rules: Rules?): LocalDateTime? {
        val own = day.str("LimitPickTime")?.let(::parseDateTime)
        val fromRules = if (rules?.limit != null && rules.daysInAdvance != null) {
            LocalDateTime.of(date.minusDays(rules.daysInAdvance.toLong()), rules.limit)
        } else null
        return listOfNotNull(own, fromRules).minOrNull()
    }

    private fun platesFor(day: JsonObject, date: LocalDate, rules: Rules?, now: LocalDateTime): List<Plate> {
        val jsDay = if (date.dayOfWeek == DayOfWeek.SUNDAY) 0 else date.dayOfWeek.value
        val fromRules = rules?.plates.orEmpty().filter { p ->
            p.id > 0 && (p.weekDays.isEmpty() || jsDay in p.weekDays) &&
                (p.daysInAdvance == null || rules?.limit == null ||
                    now.isBefore(LocalDateTime.of(date.minusDays(p.daysInAdvance.toLong()), rules.limit)))
        }
        if (fromRules.isNotEmpty() || rules?.plates.orEmpty().any { it.id > 0 }) return fromRules
        // Regras sem identificadores de prato: usa o prato que o servidor já associa ao dia.
        val id = day.long("IdPlate")?.takeIf { it > 0 } ?: return emptyList()
        val name = day.str("Plate")?.takeIf { it.isNotBlank() } ?: return emptyList()
        return listOf(Plate(id, name))
    }

    fun parsePlates(school: JsonObject?): List<Plate> = school?.get("SchoolPlates").arr().orEmpty().mapNotNull { it.obj() }.map { p ->
        Plate(
            id = p.long("IdPlate") ?: 0L,
            name = p.str("Plate")?.trim().orEmpty().ifEmpty { "Prato ${p.long("IdPlate") ?: ""}".trim() },
            weekDays = p["WeekDayPeriodicity"].arr().orEmpty().mapNotNull { e ->
                e.prim()?.content?.toIntOrNull() ?: e.obj()?.let { o -> o.int("IdWeekDay") ?: o.int("WeekDay") ?: o.int("Id") }
            },
            daysInAdvance = p.int("DaysInAdvance"),
            fineValue = p.dbl("FineValue"),
        )
    }

    // ---- datas

    private val ISO_MILLIS: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'")

    /** "2026-12-07T00:00:00" (hora local de Portugal) → "2026-12-07T00:00:00.000Z"; aceita também datas com fuso. */
    fun isoUtc(s: String): String? {
        val instant = runCatching { OffsetDateTime.parse(s).toInstant() }.getOrNull()
            ?: parseDateTime(s)?.atZone(SCHOOL_ZONE)?.toInstant()
            ?: return null
        return ISO_MILLIS.format(instant.atOffset(ZoneOffset.UTC))
    }

    fun parseDate(s: String): LocalDate? = runCatching { LocalDate.parse(s.take(10)) }.getOrNull()

    /**
     * Data/hora local (Portugal). Datas com fuso são convertidas; só data = meia-noite; só hora = `null`.
     * Anos < 2000 (ex.: `0001-01-01T00:00:00`, o "vazio" de .NET) contam como ausentes.
     */
    fun parseDateTime(s: String): LocalDateTime? = parseDateTimeRaw(s)?.takeIf { it.year >= 2000 }

    private fun parseDateTimeRaw(s: String): LocalDateTime? {
        val t = s.trim()
        runCatching { return OffsetDateTime.parse(t).atZoneSameInstant(SCHOOL_ZONE).toLocalDateTime() }
        runCatching { return LocalDateTime.parse(t.replace(' ', 'T').take(19)) }
        runCatching { return LocalDateTime.parse(t.replace(' ', 'T').take(16)) }
        return if (t.length == 10) parseDate(t)?.atStartOfDay() else null
    }

    /** Identificadores numéricos vão como número (como na webapp); outros como texto. */
    private fun idValue(id: String): JsonPrimitive = id.toLongOrNull()?.let { JsonPrimitive(it) } ?: JsonPrimitive(id)
}

// ---- helpers JSON tolerantes (iguais aos do conector)

internal fun JsonElement?.obj(): JsonObject? = this as? JsonObject
internal fun JsonElement?.arr(): JsonArray? = this as? JsonArray
internal fun JsonElement?.prim(): JsonPrimitive? = (this as? JsonPrimitive)?.takeIf { it !is JsonNull }
internal fun JsonObject.str(k: String): String? = this[k].prim()?.content
internal fun JsonObject.int(k: String): Int? = this[k].prim()?.content?.toDoubleOrNull()?.toInt()
internal fun JsonObject.long(k: String): Long? = this[k].prim()?.content?.toDoubleOrNull()?.toLong()
internal fun JsonObject.dbl(k: String): Double? = this[k].prim()?.content?.replace(',', '.')?.toDoubleOrNull()
internal fun JsonObject.bool(k: String): Boolean? = this[k].prim()?.content?.lowercase()?.let {
    when (it) { "true" -> true; "false" -> false; else -> null }
}
