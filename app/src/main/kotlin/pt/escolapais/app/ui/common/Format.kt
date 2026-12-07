package pt.escolapais.app.ui.common

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import pt.escolapais.app.R
import pt.escolapais.core.model.Money
import pt.escolapais.core.model.SCHOOL_ZONE
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale

val PT_PT: Locale = Locale.forLanguageTag("pt-PT")

private val dayLongFmt = DateTimeFormatter.ofPattern("EEEE, d 'de' MMMM", PT_PT)
private val dayFullFmt = DateTimeFormatter.ofPattern("d 'de' MMMM 'de' yyyy", PT_PT)
private val dayShortFmt = DateTimeFormatter.ofPattern("d MMM", PT_PT)
private val weekdayShortFmt = DateTimeFormatter.ofPattern("EEE", PT_PT)
private val weekdayLongFmt = DateTimeFormatter.ofPattern("EEEE", PT_PT)
private val monthYearFmt = DateTimeFormatter.ofPattern("LLLL 'de' yyyy", PT_PT)
private val timeFmt = DateTimeFormatter.ofPattern("HH:mm", PT_PT)

private fun String.cap() = replaceFirstChar { if (it.isLowerCase()) it.titlecase(PT_PT) else it.toString() }

/** "Terça-feira, 8 de dezembro" */
fun LocalDate.formatLong(): String = format(dayLongFmt).cap()

/** "segunda, 7 de dezembro" (para frases: "Desmarcar o almoço de segunda, 7 de dezembro?") */
fun LocalDate.formatDayPhrase(): String = format(dayLongFmt).replace("-feira", "").lowercase(PT_PT)

/** "8 dez" */
fun LocalDate.formatShort(): String = format(dayShortFmt).removeSuffix(".")

/** "ter" (3 letras, sem ponto) */
fun LocalDate.weekdayShort(): String = format(weekdayShortFmt).removeSuffix(".").cap()

/** "31 de julho de 2027" */
fun LocalDate.formatFull(): String = format(dayFullFmt)

/** "terça-feira" */
fun LocalDate.weekdayLong(): String = format(weekdayLongFmt)

fun LocalTime.formatTime(): String = format(timeFmt)
fun LocalDateTime.formatTime(): String = format(timeFmt)

/** "dezembro de 2026" */
fun YearMonth.formatLong(): String = format(monthYearFmt)

fun Instant.localTime(): LocalTime = atZone(SCHOOL_ZONE).toLocalTime()
fun Instant.localDate(): LocalDate = atZone(SCHOOL_ZONE).toLocalDate()

/** "10:15–11:15" */
fun timeRange(start: Instant, end: Instant): String = "${start.localTime().formatTime()}–${end.localTime().formatTime()}"

/** "1,46 €" */
fun Money.formatEuro(): String = format()

/** "123 456 789" (grupos de 3, para ler e copiar). */
fun String.groupedReference(): String = filterNot { it.isWhitespace() }.chunked(3).joinToString(" ")

/** "Atualizado há 3 min" / "agora mesmo" / "há 2 h" / "ontem às 18:30" (sem o prefixo "Atualizado"). */
@Composable
fun agoText(instant: Instant): String {
    val now = remember(instant) { Instant.now() }
    val d = Duration.between(instant, now)
    val minutes = d.toMinutes().coerceAtLeast(0)
    val hours = d.toHours().coerceAtLeast(0)
    return when {
        minutes < 1 -> stringResource(R.string.ago_now)
        minutes < 60 -> stringResource(R.string.ago_minutes, minutes.toInt())
        hours < 24 -> pluralStringResource(R.plurals.ago_hours, hours.toInt(), hours.toInt())
        else -> {
            val local = instant.atZone(SCHOOL_ZONE)
            val yesterday = LocalDate.now(SCHOOL_ZONE).minusDays(1)
            if (local.toLocalDate() == yesterday) {
                stringResource(R.string.ago_yesterday, local.toLocalTime().formatTime())
            } else {
                stringResource(R.string.ago_date, local.toLocalDate().formatShort(), local.toLocalTime().formatTime())
            }
        }
    }
}
