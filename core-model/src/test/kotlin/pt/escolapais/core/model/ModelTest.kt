package pt.escolapais.core.model

import kotlinx.serialization.json.Json
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ModelTest {
    private val json = Json { encodeDefaults = false }

    @Test fun dateRangeContains() {
        val r = DateRange(LocalDate.of(2026, 12, 7), LocalDate.of(2026, 12, 11))
        assertTrue(LocalDate.of(2026, 12, 7) in r)
        assertTrue(LocalDate.of(2026, 12, 11) in r)
        assertFalse(LocalDate.of(2026, 12, 12) in r)
        assertFailsWith<IllegalArgumentException> { DateRange(LocalDate.of(2026, 1, 2), LocalDate.of(2026, 1, 1)) }
    }

    @Test fun mealCanChangeRespectsDeadlineAndLock() {
        val meal = Meal(
            source = Source.SIGA, date = LocalDate.of(2026, 12, 9), status = MealStatus.BOOKED,
            plate = "Normal", price = Money(146), bookingDeadline = LocalDateTime.of(2026, 12, 9, 10, 0),
        )
        assertTrue(meal.booked)
        assertTrue(meal.canChange(LocalDateTime.of(2026, 12, 9, 9, 59)))
        assertFalse(meal.canChange(LocalDateTime.of(2026, 12, 9, 10, 0)))
        assertFalse(meal.copy(locked = true).canChange(LocalDateTime.of(2026, 12, 8, 9, 0)))
    }

    @Test fun agendaEventDateUsesLisbonZone() {
        // 23:30 UTC em agosto = 00:30 do dia seguinte em Lisboa (WEST, UTC+1)
        val e = AgendaEvent(
            source = Source.INOVAR, kind = AgendaEventKind.TEST,
            start = Instant.parse("2026-08-10T23:30:00Z"), end = Instant.parse("2026-08-11T00:20:00Z"),
            subject = "Matemática",
        )
        assertTrue(e.isTest)
        assertEquals(LocalDate.of(2026, 8, 11), e.date)
    }

    @Test fun studentSerializationRoundTrip() {
        val st = Student(
            id = "local-1", displayName = "Ana",
            links = listOf(
                PlatformStudent(
                    Source.SIGA, "siga:node9", "1000001", "Ana Exemplo",
                    attributes = mapOf(PlatformStudent.Keys.SIGA_ENCRYPTED_ID to "enc-xyz"),
                ),
                PlatformStudent(Source.INOVAR, "inovar:agr-exemplo", "42", "Ana Maria Exemplo", className = "6.º B"),
            ),
        )
        val back = json.decodeFromString(Student.serializer(), json.encodeToString(Student.serializer(), st))
        assertEquals(st, back)
        assertEquals(setOf(Source.SIGA, Source.INOVAR), back.sources)
        assertEquals("42", back.link(Source.INOVAR)?.externalId)
    }

    @Test fun mealAndInvoiceSerializationRoundTrip() {
        val meal = Meal(Source.SIGA, LocalDate.of(2026, 12, 9), MealStatus.BOOKED, price = Money(146),
            bookingDeadline = LocalDateTime.of(2026, 12, 9, 10, 0))
        assertEquals(meal, json.decodeFromString(Meal.serializer(), json.encodeToString(Meal.serializer(), meal)))
        val inv = Invoice(
            Source.SIGA, "inv-1", "FT 2026/1", total = Money(2628), status = InvoiceStatus.PAID,
            billingPeriod = DateRange(LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 30)),
        )
        assertEquals(inv, json.decodeFromString(Invoice.serializer(), json.encodeToString(Invoice.serializer(), inv)))
    }

    @Test fun platformStudentToStringHidesName() {
        val p = PlatformStudent(Source.SIGA, "siga:node9", "1", "Ana Exemplo")
        assertFalse("Ana" in p.toString())
    }
}
