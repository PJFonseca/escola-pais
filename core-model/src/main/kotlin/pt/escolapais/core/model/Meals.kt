@file:UseSerializers(LocalDateSerializer::class, LocalDateTimeSerializer::class)

package pt.escolapais.core.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.UseSerializers
import pt.escolapais.core.serialization.LocalDateSerializer
import pt.escolapais.core.serialization.LocalDateTimeSerializer
import java.time.LocalDate
import java.time.LocalDateTime

@Serializable
enum class MealStatus {
    /** Refeição marcada (SIGA `Requisition = 4`, ou `6` = marcada com multa). */
    BOOKED,

    /** Dia com serviço mas sem marcação. */
    NOT_BOOKED,

    /** Sem serviço / não aplicável (fim de semana, feriado, interrupção; SIGA `Requisition = -1`). */
    UNAVAILABLE,
}

/**
 * Refeição de um dia para um educando (SIGA `CalendarGeneric` → `UserPickDays[]`).
 *
 * @property mealType ex.: "Almoço" (subunidade SIGA).
 * @property plate prato/opção, ex.: "Normal", "Vegetariano".
 * @property price preço para a família (SIGA `FamilyValue`).
 * @property locked já não pode ser alterada (prazo, faturação, ...).
 * @property bookingDeadline hora-limite para marcar/desmarcar este dia (calculada pelo conector a partir de
 *   `LimitPickTime` e `DaysInAdvance`), em hora local de [SCHOOL_ZONE]. `null` se desconhecida.
 */
@Serializable
data class Meal(
    val source: Source,
    val date: LocalDate,
    val status: MealStatus,
    val mealType: String? = null,
    val plate: String? = null,
    val price: Money? = null,
    val locked: Boolean = false,
    val lockReason: MealLockReason? = null,
    val bookingDeadline: LocalDateTime? = null,
    /** Presença registada no refeitório (null = desconhecido/ainda não registado). */
    val attended: Boolean? = null,
    /** Multa aplicada/aplicável (marcação fora de prazo). */
    val fine: Money? = null,
    /**
     * O conector sabe alterar este dia (marcar se não está marcado, desmarcar se está) e, quando foi lido, a alteração era
     * permitida. A UI confirma ainda [canChange] com a hora atual.
     */
    val editable: Boolean = false,
    /** Marcar agora este dia tem multa (fora de prazo normal); o valor, se conhecido, está em [fine]. */
    val bookingWithFine: Boolean = false,
    /** Pratos que se podem escolher ao marcar este dia (vazio = não se pode marcar). */
    val plateOptions: List<MealPlate> = emptyList(),
) {
    val booked: Boolean get() = status == MealStatus.BOOKED

    /** Ainda é possível alterar a marcação em [now]? (pelo prazo e bloqueios; para escrever ver também [editable]). */
    fun canChange(now: LocalDateTime): Boolean =
        !locked && status != MealStatus.UNAVAILABLE && (bookingDeadline == null || now.isBefore(bookingDeadline))
}

/** Prato/opção que se pode escolher ao marcar (SIGA `IdPlate`/`Plate`). */
@Serializable
data class MealPlate(val id: String, val name: String)

@Serializable
enum class MealLockReason {
    DEADLINE_PASSED, INVOICED, ATTENDANCE_RECORDED, OTHER,

    /** Marcado noutra escola (SIGA `requisitado-diff-school`). */
    OTHER_SCHOOL,

    /** Atingido o limite de marcações com multa. */
    FINE_LIMIT,

    /** Nenhum prato disponível neste dia (periodicidade/antecedência do prato). */
    PLATE_UNAVAILABLE,
}

/**
 * Ementa publicada (normalmente um PDF) válida para um período.
 * SIGA `GET_Year_UserFirmsMenus` → `MenuList[]`.
 */
@Serializable
data class MenuDocument(
    val source: Source,
    val period: DateRange,
    /** URL do documento (PDF). */
    val url: String,
    val title: String? = null,
    /** Fornecedor/empresa (SIGA `Firm`). */
    val provider: String? = null,
    val schoolName: String? = null,
    val mealType: String? = null,
    /** A plataforma marca esta ementa como a atual (SIGA `IsActual`). */
    val current: Boolean = false,
) {
    fun covers(date: LocalDate): Boolean = date in period
}
