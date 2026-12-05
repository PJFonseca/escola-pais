@file:UseSerializers(LocalDateSerializer::class)

package pt.escolapais.core.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.UseSerializers
import pt.escolapais.core.serialization.LocalDateSerializer
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.time.ZoneId

/** Plataforma de onde vem a informação. */
@Serializable
enum class Source(val displayName: String) {
    /** SIGA (Edubox) — plataforma municipal: refeições, ementas, saldo, faturas, notificações. */
    SIGA("SIGA"),

    /** Inovar Consulta (Inovar+) — plataforma do agrupamento: agenda, faltas, avaliações, avisos. */
    INOVAR("Inovar"),
}

/** Fuso horário das escolas portuguesas (continente). Usar para converter [java.time.Instant] em hora local. */
val SCHOOL_ZONE: ZoneId = ZoneId.of("Europe/Lisbon")

/**
 * Valor monetário em cêntimos de euro (evita erros de vírgula flutuante).
 * Ex.: `Money.ofEuros("1.46")` → 146 cêntimos.
 */
@Serializable
@JvmInline
value class Money(val cents: Long) : Comparable<Money> {
    operator fun plus(other: Money) = Money(cents + other.cents)
    operator fun minus(other: Money) = Money(cents - other.cents)
    override fun compareTo(other: Money) = cents.compareTo(other.cents)

    val isZero: Boolean get() = cents == 0L
    fun toBigDecimal(): BigDecimal = BigDecimal.valueOf(cents, 2)

    /** Formato português: "1,46 €", "-3,00 €". */
    fun format(): String {
        val abs = kotlin.math.abs(cents)
        val sign = if (cents < 0) "-" else ""
        return "$sign${abs / 100},${(abs % 100).toString().padStart(2, '0')} €"
    }

    override fun toString(): String = format()

    companion object {
        val ZERO = Money(0)
        fun ofEuros(euros: BigDecimal): Money =
            Money(euros.setScale(2, RoundingMode.HALF_UP).movePointRight(2).longValueExact())
        fun ofEuros(euros: Double): Money = ofEuros(BigDecimal.valueOf(euros))
        /** Aceita "1.46", "1,46", "1 234,50". */
        fun ofEuros(euros: String): Money =
            ofEuros(BigDecimal(euros.trim().replace(" ", "").replace("€", "").replace(',', '.')))
    }
}

/** Intervalo de datas fechado: [start, endInclusive]. */
@Serializable
data class DateRange(val start: LocalDate, val endInclusive: LocalDate) {
    init {
        require(!endInclusive.isBefore(start)) { "endInclusive ($endInclusive) antes de start ($start)" }
    }
    operator fun contains(date: LocalDate): Boolean = !date.isBefore(start) && !date.isAfter(endInclusive)
}
