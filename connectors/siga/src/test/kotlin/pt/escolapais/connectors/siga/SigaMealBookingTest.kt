package pt.escolapais.connectors.siga

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import pt.escolapais.core.connector.Capability
import pt.escolapais.core.connector.ConnectorEnvironment
import pt.escolapais.core.connector.Credentials
import pt.escolapais.core.connector.capabilities
import pt.escolapais.core.model.MealLockReason
import pt.escolapais.core.model.MealPlate
import pt.escolapais.core.model.MealStatus
import pt.escolapais.core.model.Money
import pt.escolapais.core.model.PlatformStudent
import pt.escolapais.core.result.ConnectorError
import pt.escolapais.core.result.ConnectorResult
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneOffset
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** Marcar/desmarcar refeições: regras puras e pedidos HTTP exatos (dados fictícios). */
class SigaMealBookingTest {
    private val server = MockWebServer()

    /** Sexta-feira, 4 de dezembro de 2026, 08:00 em Lisboa (= UTC no inverno). */
    private val env = ConnectorEnvironment("1.2.3", Clock.fixed(Instant.parse("2026-12-04T08:00:00Z"), ZoneOffset.UTC))
    private val creds = Credentials("ana.exemplo", "segredo-ficticio")
    private val dec = YearMonth.of(2026, 12)

    @AfterTest fun tearDown() = server.shutdown()

    private fun fixture(name: String) = javaClass.getResource("/siga/$name")!!.readText()
    private fun json(body: String, code: Int = 200) =
        MockResponse().setResponseCode(code).setHeader("Content-Type", "application/json").setBody(body)

    private val posts = CopyOnWriteArrayList<RecordedRequest>()

    /** Calendário servido: [before] até ao primeiro POST, depois [after] (o que o servidor "gravou"). */
    private fun serve(
        before: String = fixture("calendar_write.json"),
        after: String = before,
        postResponse: () -> MockResponse = { json("""{"ResponseCode":1,"ResponseMessage":"SUCCESS","ResponseObject":null}""") },
    ) {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty().substringBefore('?')
                return when {
                    path.endsWith("/api/Login") -> json(fixture("login_ok.json"))
                    path.endsWith("/backoffice/memberlogin.aspx") ->
                        MockResponse().setResponseCode(302).setHeader("Location", "/webapp/initialize?guid=GUID-1")
                    path.endsWith("/webapp/initialize") -> MockResponse().setResponseCode(200).setBody("<html/>")
                    path.endsWith("/AutoLogin") -> json(fixture("autologin.json"))
                    path.endsWith("/GET_UserData") -> json(fixture("userdata.json"))
                    path.endsWith("/GET_ProjectAndUserPlates") -> json(fixture("plates_write.json"))
                    path.endsWith("/CalendarGeneric") && request.method == "POST" -> {
                        posts += request
                        postResponse()
                    }
                    path.endsWith("/CalendarGeneric") -> json(if (posts.isEmpty()) before else after)
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        server.start()
    }

    private suspend fun loggedIn(): Pair<SigaConnector, PlatformStudent> {
        val c = SigaConnector(env, server.url("/"), nodeUrlOverride = server.url("/"))
        assertIs<ConnectorResult.Success<*>>(c.login(creds))
        return c to (c.students() as ConnectorResult.Success).value[0]
    }

    /** Muda o `Requisition` (e opcionalmente o prato) de um dia no JSON do calendário. */
    private fun withDay(date: String, requisition: Int, plate: Pair<Int, String>? = null): String {
        val src = fixture("calendar_write.json")
        val line = src.lines().first { it.contains("\"Date\":\"${date}T00:00:00\"") }
        var changed = line.replace(Regex("\"Requisition\":-?\\d+"), "\"Requisition\":$requisition")
        if (plate != null) {
            changed = changed.replace(Regex("\"IdPlate\":\\d+"), "\"IdPlate\":${plate.first}")
                .replace(Regex("\"Plate\":\"[^\"]*\""), "\"Plate\":\"${plate.second}\"")
        }
        return src.replace(line, changed)
    }

    private fun ConnectorResult<*>.rejection(): String = ((this as ConnectorResult.Failure).error as ConnectorError.Rejected).userMessage

    // ------------------------------------------------------------------ leitura: o que se pode alterar

    @Test fun declaresMealBooking() {
        assertTrue(Capability.MEAL_BOOKING in SigaConnector(env).capabilities)
    }

    @Test fun mealsExposeEditabilityPlatesFinesAndLocks() = runTest {
        serve()
        val (c, st) = loggedIn()
        val m = (c.meals(st, dec) as ConnectorResult.Success).value.associateBy { it.date.dayOfMonth }

        assertEquals(false, m[3]!!.editable) // passado
        m[4]!!.let { // hoje, hora-limite do próprio dia (07:00) já passou
            assertEquals(false, it.editable)
            assertTrue(it.locked)
            assertEquals(MealLockReason.DEADLINE_PASSED, it.lockReason)
            assertEquals(LocalDateTime.of(2026, 12, 4, 7, 0), it.bookingDeadline)
        }
        m[7]!!.let { // marcado, pode desmarcar até às 10:00 do próprio dia
            assertEquals(MealStatus.BOOKED, it.status)
            assertTrue(it.editable)
            assertEquals(LocalDateTime.of(2026, 12, 7, 10, 0), it.bookingDeadline)
            assertTrue(it.plateOptions.isEmpty())
        }
        m[8]!!.let { // livre, terça: dois pratos
            assertEquals(MealStatus.NOT_BOOKED, it.status)
            assertTrue(it.editable)
            assertEquals(false, it.bookingWithFine)
            assertEquals(listOf(MealPlate("655", "Normal"), MealPlate("656", "Vegetariano")), it.plateOptions)
        }
        m[9]!!.let { // livre com multa, quarta: só Normal
            assertTrue(it.editable)
            assertTrue(it.bookingWithFine)
            assertEquals(Money(75), it.fine)
            assertEquals(listOf(MealPlate("655", "Normal")), it.plateOptions)
        }
        m[10]!!.let { // marcado noutra escola
            assertEquals(false, it.editable)
            assertEquals(MealLockReason.OTHER_SCHOOL, it.lockReason)
        }
        assertEquals(false, m[11]!!.editable) // bloqueado pelo servidor
        assertEquals(false, m[12]!!.editable) // sábado
        assertTrue(posts.isEmpty())
    }

    // ------------------------------------------------------------------ escrita: pedido exato

    @Test fun cancelSendsExactRequestOnceAndReturnsVerifiedState() = runTest {
        serve(after = withDay("2026-12-07", 5))
        val (c, st) = loggedIn()
        val r = c.setMeal(st, LocalDate.of(2026, 12, 7), booked = false)

        val meal = (r as ConnectorResult.Success).value
        assertEquals(MealStatus.NOT_BOOKED, meal.status)
        assertEquals(1, posts.size)
        val post = posts.single()
        assertEquals("POST", post.method)
        assertEquals("/apis/requisitions/CalendarGeneric", post.path) // sem query string
        assertEquals("Basic tok-1", post.getHeader("Authorization"))
        assertTrue(post.getHeader("Content-Type")!!.startsWith("application/json"))
        assertEquals("escola-pais/1.2.3 (+https://github.com/PJFonseca/escola-pais)", post.getHeader("User-Agent"))

        val expected = Json.parseToJsonElement(
            """
            [{"IdUser":9101,"IdSubUnit":2,"IsLocked":false,"Balance":{"Balance":10.5,"HasWallet":true},
              "UserPickDays":[{
                "Date":"2026-12-07T00:00:00.000Z","IdSubUnit":2,"IdSchoolRequisition":55,"SchoolRequisition":"Escola Exemplo",
                "IdUser":9101,"IdRequisition":5003,"Requisition":5,"IsRequisitionLocked":false,"IdAttendance":0,"Attendance":0,
                "IsAttendanceLocked":false,"IdPlate":655,"Plate":"Normal","IdUserEchelon":3,"Echelon":"C","FamilyValue":1.46,
                "FineValue":0,"FineStartDate":null,"FineLimitReached":false,"RequisitionWithFine":false,
                "SetRequisition":true,"SetAttendance":false}],
              "IdSchool":55,"UseDigitalVoucher":true,"UserToken":"utok"}]
            """,
        )
        assertEquals(expected, Json.parseToJsonElement(post.body.readUtf8()))
    }

    @Test fun bookFreeDayNeedsPlateChoiceWhenSeveral() = runTest {
        serve(after = withDay("2026-12-08", 4, 656 to "Vegetariano"))
        val (c, st) = loggedIn()
        val tue = LocalDate.of(2026, 12, 8)
        assertEquals("Escolha o prato antes de marcar.", c.setMeal(st, tue, booked = true).rejection())
        assertEquals("Escolha o prato antes de marcar.", c.setMeal(st, tue, booked = true, plateId = "999").rejection())
        assertTrue(posts.isEmpty())

        val meal = (c.setMeal(st, tue, booked = true, plateId = "656") as ConnectorResult.Success).value
        assertEquals(MealStatus.BOOKED, meal.status)
        assertEquals("Vegetariano", meal.plate)
        val day = sentDay()
        assertEquals("2026-12-08T00:00:00.000Z", day.str("Date"))
        assertEquals(4, day.int("Requisition"))
        assertEquals(false, day.bool("RequisitionWithFine"))
        assertEquals("55", day.str("IdSchoolRequisition"))
        assertEquals(656L, day.long("IdPlate"))
        assertEquals("Vegetariano", day.str("Plate"))
        assertEquals(true, day.bool("SetRequisition"))
        assertEquals(false, day.bool("SetAttendance"))
    }

    @Test fun bookingWithFineNeedsExplicitAcceptanceAndSendsRequisition6() = runTest {
        serve(after = withDay("2026-12-09", 6))
        val (c, st) = loggedIn()
        val wed = LocalDate.of(2026, 12, 9)
        assertTrue(c.setMeal(st, wed, booked = true).rejection().contains("multa"))
        assertTrue(posts.isEmpty())

        val meal = (c.setMeal(st, wed, booked = true, acceptFine = true) as ConnectorResult.Success).value
        assertEquals(MealStatus.BOOKED, meal.status) // 6 também é "marcado"
        val day = sentDay()
        assertEquals(6, day.int("Requisition"))
        assertEquals(true, day.bool("RequisitionWithFine"))
        assertEquals(655L, day.long("IdPlate")) // único prato à quarta
    }

    @Test fun blockedDaysNeverPost() = runTest {
        serve()
        val (c, st) = loggedIn()
        fun d(day: Int) = LocalDate.of(2026, 12, day)
        assertEquals("Este dia já passou.", c.setMeal(st, d(3), booked = false).rejection())
        assertEquals("Já passou a hora-limite para alterar este dia.", c.setMeal(st, d(4), booked = false).rejection())
        assertTrue(c.setMeal(st, d(10), booked = false).rejection().contains("noutra escola"))
        assertEquals("A câmara já não permite alterar este dia.", c.setMeal(st, d(11), booked = true).rejection())
        assertEquals("Neste dia não há almoço.", c.setMeal(st, d(12), booked = true).rejection())
        assertEquals("Este dia não aparece no calendário da câmara.", c.setMeal(st, d(14), booked = true).rejection())
        assertTrue(posts.isEmpty())
    }

    @Test fun alreadyInRequestedStateDoesNothing() = runTest {
        serve()
        val (c, st) = loggedIn()
        val r = c.setMeal(st, LocalDate.of(2026, 12, 7), booked = true)
        assertEquals(MealStatus.BOOKED, (r as ConnectorResult.Success).value.status)
        assertTrue(posts.isEmpty())
    }

    @Test fun serverRefusalIsShownAndNotRetried() = runTest {
        serve(postResponse = { json("""{"ResponseCode":2,"ResponseMessage":"Saldo insuficiente","ResponseObject":null}""") })
        val (c, st) = loggedIn()
        val r = c.setMeal(st, LocalDate.of(2026, 12, 7), booked = false)
        assertEquals("A câmara recusou a alteração: Saldo insuficiente", r.rejection())
        assertEquals(1, posts.size)
    }

    @Test fun translationKeysAreNotShownRaw() = runTest {
        serve(postResponse = { json("""{"ResponseCode":2,"ResponseMessage":"MESSAGE_ERROR_OPERATION"}""") })
        val (c, st) = loggedIn()
        assertEquals("A câmara recusou a alteração.", c.setMeal(st, LocalDate.of(2026, 12, 7), booked = false).rejection())
    }

    @Test fun successWithoutChangeOnReReadIsNotConfirmed() = runTest {
        serve() // o servidor diz SUCCESS mas o dia continua marcado
        val (c, st) = loggedIn()
        val r = c.setMeal(st, LocalDate.of(2026, 12, 7), booked = false)
        assertEquals("A câmara não confirmou a alteração.", r.rejection())
        assertEquals(1, posts.size)
    }

    @Test fun http500IsNeverRetriedAndStateComesFromReRead() = runTest {
        serve(after = withDay("2026-12-07", 5), postResponse = { json("", 500) })
        val (c, st) = loggedIn()
        // O servidor gravou apesar do 500: a releitura confirma.
        val r = c.setMeal(st, LocalDate.of(2026, 12, 7), booked = false)
        assertEquals(MealStatus.NOT_BOOKED, (r as ConnectorResult.Success).value.status)
        assertEquals(1, posts.size)
    }

    @Test fun http401OnPostRenewsSessionButDoesNotResend() = runTest {
        serve(postResponse = { json("", 401) })
        val (c, st) = loggedIn()
        val r = c.setMeal(st, LocalDate.of(2026, 12, 7), booked = false)
        assertTrue(r.rejection().startsWith("A alteração não foi feita"))
        assertEquals(1, posts.size)
    }

    // ------------------------------------------------------------------ funções puras

    private fun sentDay(): JsonObject =
        ((Json.parseToJsonElement(posts.last().body.readUtf8()) as JsonArray)[0].jsonObject["UserPickDays"] as JsonArray)[0].jsonObject

    private fun day(s: String) = Json.parseToJsonElement(s).jsonObject
    private val rules = SigaMealBooking.Rules(
        LocalTime.of(10, 0), 0,
        listOf(SigaMealBooking.Plate(655, "Normal", listOf(1, 2, 3, 4, 5), 0), SigaMealBooking.Plate(656, "Veg", listOf(2), 1)),
        setOf("55"),
    )
    private val now = LocalDateTime.of(2026, 12, 4, 8, 0)

    @Test fun isoUtcMatchesMomentToIsoString() {
        assertEquals("2026-12-07T00:00:00.000Z", SigaMealBooking.isoUtc("2026-12-07T00:00:00"))
        // No verão, a meia-noite de Lisboa é 23:00 UTC do dia anterior (como faz o browser em Portugal).
        assertEquals("2026-06-07T23:00:00.000Z", SigaMealBooking.isoUtc("2026-06-08T00:00:00"))
        assertEquals("2026-12-07T00:00:00.000Z", SigaMealBooking.isoUtc("2026-12-07T00:00:00Z"))
    }

    @Test fun cancelKeepsPlateAndFineFlagOfTheDay() {
        val d = day("""{"Date":"2026-12-07T00:00:00","Requisition":6,"RequisitionWithFine":true,"IdSchoolRequisition":55,"IdPlate":655,"Plate":"Normal"}""")
        val info = SigaMealBooking.analyse(d, rules, "55", now, serviceDay = true)!!
        val change = SigaMealBooking.decide(d, info, wantBooked = false, plateId = null, idSchool = "55") as SigaMealBooking.Decision.Change
        val out = SigaMealBooking.toUserPickDay(change.day)
        assertEquals(5, out.int("Requisition"))
        assertEquals(true, out.bool("RequisitionWithFine"))
        assertEquals(655L, out.long("IdPlate"))
    }

    @Test fun plateDaysInAdvanceAndWeekdayFilterPlates() {
        val d = day("""{"Date":"2026-12-08T00:00:00","Requisition":-1,"IdPlate":655,"Plate":"Normal"}""")
        // Terça 8: "Veg" pede 1 dia de antecedência (até 7/12 10:00) → ainda disponível às 08:00 de 4/12.
        assertEquals(listOf(655L, 656L), SigaMealBooking.analyse(d, rules, "55", now, true)!!.plates.map { it.id })
        val later = LocalDateTime.of(2026, 12, 7, 11, 0)
        assertEquals(listOf(655L), SigaMealBooking.analyse(d, rules, "55", later, true)!!.plates.map { it.id })
    }

    @Test fun unknownDeadlineOrSchoolMismatchBlocks() {
        val d = day("""{"Date":"2026-12-08T00:00:00","Requisition":-1,"IdPlate":655,"Plate":"Normal"}""")
        assertEquals(
            SigaMealBooking.Block.DEADLINE_UNKNOWN,
            SigaMealBooking.analyse(d, null, "55", now, true)!!.block,
        )
        assertEquals(SigaMealBooking.Block.SCHOOL_MISMATCH, SigaMealBooking.analyse(d, rules, "56", now, true)!!.block)
    }

    @Test fun fineLimitAndDotNetEmptyDates() {
        val limited = day("""{"Date":"2026-12-08T00:00:00","Requisition":-1,"IdPlate":655,"Plate":"Normal","FineStartDate":"2026-12-01T00:00:00","FineLimitReached":true}""")
        assertEquals(SigaMealBooking.Block.FINE_LIMIT, SigaMealBooking.analyse(limited, rules, "55", now, true)!!.block)
        val empty = day("""{"Date":"2026-12-08T00:00:00","Requisition":-1,"IdPlate":655,"Plate":"Normal","FineStartDate":"0001-01-01T00:00:00","LimitPickTime":"0001-01-01T00:00:00"}""")
        val info = SigaMealBooking.analyse(empty, rules, "55", now, true)!!
        assertEquals(false, info.withFine)
        assertEquals(LocalDateTime.of(2026, 12, 8, 10, 0), info.deadline)
    }

    @Test fun bodyAddsSchoolVoucherAndTokenToServerCollection() {
        val server = day("""{"IdUser":1,"UserPickDays":[{"Date":"x"}],"UserToken":"old"}""")
        val body = SigaMealBooking.body(server, "55", "ut", listOf(day("""{"Requisition":5}""")))
        assertEquals(
            Json.parseToJsonElement("""[{"IdUser":1,"UserPickDays":[{"Requisition":5}],"UserToken":"ut","IdSchool":55,"UseDigitalVoucher":true}]"""),
            body,
        )
    }
}
