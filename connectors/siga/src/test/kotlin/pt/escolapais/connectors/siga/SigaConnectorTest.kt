package pt.escolapais.connectors.siga

import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import pt.escolapais.core.connector.Capability
import pt.escolapais.core.connector.ConnectorEnvironment
import pt.escolapais.core.connector.Credentials
import pt.escolapais.core.connector.capabilities
import pt.escolapais.core.model.InvoiceStatus
import pt.escolapais.core.model.MealLockReason
import pt.escolapais.core.model.MealStatus
import pt.escolapais.core.model.Money
import pt.escolapais.core.model.PlatformStudent
import pt.escolapais.core.model.Source
import pt.escolapais.core.result.ConnectorError
import pt.escolapais.core.result.ConnectorResult
import pt.escolapais.core.result.Feature
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.ZoneOffset
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SigaConnectorTest {
    private val server = MockWebServer()
    private val env = ConnectorEnvironment("1.2.3", Clock.fixed(Instant.parse("2026-12-05T10:00:00Z"), ZoneOffset.UTC))
    private val creds = Credentials("ana.exemplo", "segredo-ficticio")

    @AfterTest fun tearDown() = server.shutdown()

    private fun fixture(name: String) = javaClass.getResource("/siga/$name")!!.readText()
    private fun json(body: String, code: Int = 200) =
        MockResponse().setResponseCode(code).setHeader("Content-Type", "application/json").setBody(body)

    /** Servidor único que faz de central e de node. [overrides] por sufixo de path. */
    private fun serve(
        login: String = "login_ok.json",
        overrides: Map<String, (RecordedRequest) -> MockResponse> = emptyMap(),
    ) {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty().substringBefore('?')
                overrides.entries.firstOrNull { path.endsWith(it.key) }?.let { return it.value(request) }
                return when {
                    path.endsWith("/api/Login") -> json(fixture(login))
                    path.endsWith("/backoffice/memberlogin.aspx") ->
                        MockResponse().setResponseCode(302).setHeader("Location", "/webapp/initialize?guid=GUID-1")
                    path.endsWith("/webapp/initialize") -> MockResponse().setResponseCode(200).setBody("<html/>")
                    path.endsWith("/AutoLogin") -> json(fixture("autologin.json"))
                    path.endsWith("/SIGA2020_Logout") -> json(fixture("nodata.json"))
                    path.endsWith("/GET_UserData") -> json(fixture("userdata.json"))
                    path.endsWith("/CalendarGeneric") -> json(fixture("calendar.json"))
                    path.endsWith("/GET_ProjectAndUserPlates") -> json(fixture("plates.json"))
                    path.endsWith("/GET_Year_UserFirmsMenus") -> json(fixture("menus.json"))
                    path.endsWith("/GET_Faturas") -> json(fixture("faturas.json"))
                    path.endsWith("/GET_Referencias") -> json(fixture("referencias.json"))
                    path.endsWith("/GET_UserBalance") -> json(fixture("balance.json"))
                    path.endsWith("/GetNotificationsByIdsUser") -> json(fixture("notifications.json"))
                    path.endsWith("/GetNotificationsUnreadCount") -> json(fixture("unread.json"))
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        server.start()
    }

    private fun connector() = SigaConnector(env, server.url("/"), nodeUrlOverride = server.url("/"))

    private suspend fun loggedIn(): Pair<SigaConnector, List<PlatformStudent>> {
        val c = connector()
        assertIs<ConnectorResult.Success<*>>(c.login(creds))
        return c to (c.students() as ConnectorResult.Success).value
    }

    @Test fun declaresSigaCapabilities() {
        val c = SigaConnector(env)
        assertEquals(setOf(Capability.MEALS, Capability.MEAL_BOOKING, Capability.MENUS, Capability.MESSAGES, Capability.FINANCE, Capability.CARD_BALANCE, Capability.MEAL_ACCOUNT, Capability.CARD_TOPUP), c.capabilities)
    }

    @Test fun loginOkMapsStudentsAndSendsHeaders() = runTest {
        serve()
        val c = connector()
        val info = (c.login(creds) as ConnectorResult.Success).value
        assertEquals("siga:node9", info.accountKey)
        assertTrue(c.isLoggedIn)
        val students = (c.students() as ConnectorResult.Success).value
        assertEquals(2, students.size)
        assertEquals("Ana Maria Exemplo", students[0].fullName)
        assertEquals("Escola Básica Exemplo de Vila Fictícia", students[0].schoolName)
        assertEquals("6.º Ano", students[0].gradeLabel)
        assertEquals("B", students[0].className)
        assertTrue(students[0].photoBase64!!.startsWith("iVBOR"))
        assertEquals("Rui Teste", students[1].fullName)
        assertEquals("encA", students[0].attributes[PlatformStudent.Keys.SIGA_ENCRYPTED_ID])
        assertEquals("2026/2027", students[0].schoolYear)

        val loginReq = server.takeRequest()
        assertEquals("8bb8a6fa-2653-4099-a2cc-0805feb7b4a9", loginReq.getHeader("X-API-Key"))
        assertEquals("escola-pais/1.2.3 (+https://github.com/PJFonseca/escola-pais)", loginReq.getHeader("User-Agent"))
        assertTrue(loginReq.body.readUtf8().contains("\"passwordIsPlaintext\":true"))
        val auto = generateSequence { server.takeRequest(100, java.util.concurrent.TimeUnit.MILLISECONDS) }
            .first { it.path!!.endsWith("/AutoLogin") }
        assertTrue(auto.body.readUtf8().contains("GUID-1"))
    }

    @Test fun userDataFailureKeepsPlaceholderNames() = runTest {
        serve(overrides = mapOf("/GET_UserData" to { json("", 500) }))
        val (_, students) = loggedIn()
        assertEquals("Educando 1", students[0].fullName)
        assertEquals("Educando 2", students[1].fullName)
    }

    @Test fun captchaIsReportedNotBypassed() = runTest {
        serve(login = "login_captcha.json")
        val r = connector().login(creds)
        assertIs<ConnectorError.CaptchaRequired>((r as ConnectorResult.Failure).error)
        assertEquals(1, server.requestCount) // nenhum retry automático
    }

    @Test fun wrongPasswordIsAuthFailed() = runTest {
        serve(login = "login_bad.json")
        assertIs<ConnectorError.AuthFailed>((connector().login(creds) as ConnectorResult.Failure).error)
    }

    @Test fun firstLoginNeedsWebsite() = runTest {
        serve(login = "login_first.json")
        assertIs<ConnectorError.ActionRequiredOnWebsite>((connector().login(creds) as ConnectorResult.Failure).error)
    }

    @Test fun http401OnLoginIsAuthFailed() = runTest {
        serve(overrides = mapOf("/api/Login" to { json("", 401) }))
        assertIs<ConnectorError.AuthFailed>((connector().login(creds) as ConnectorResult.Failure).error)
    }

    @Test fun mealsMappingAndDeadline() = runTest {
        serve()
        val (c, st) = loggedIn()
        val meals = (c.meals(st[0], YearMonth.of(2026, 12)) as ConnectorResult.Success).value
        assertEquals(listOf(1, 2, 3, 5, 7), meals.map { it.date.dayOfMonth }) // janeiro filtrado
        val d1 = meals[0]
        assertEquals(MealStatus.BOOKED, d1.status)
        assertEquals(Money(146), d1.price)
        assertEquals("Normal", d1.plate)
        assertEquals(MealLockReason.ATTENDANCE_RECORDED, d1.lockReason)
        assertEquals(true, d1.attended)
        assertEquals(LocalDateTime.of(2026, 11, 29, 10, 0), d1.bookingDeadline)
        val d2 = meals[1]
        assertEquals(MealStatus.NOT_BOOKED, d2.status)
        assertEquals(false, d2.locked)
        assertEquals(Money(50), d2.fine)
        assertEquals(MealLockReason.INVOICED, meals[2].lockReason)
        assertEquals(MealStatus.UNAVAILABLE, meals[3].status) // sábado
        assertEquals(MealStatus.NOT_BOOKED, meals[4].status) // dia útil listado sem marcação = livre (o SIGA só lista dias com serviço)
        val req = generateSequence { server.takeRequest(100, java.util.concurrent.TimeUnit.MILLISECONDS) }
            .first { it.path!!.contains("CalendarGeneric") }
        assertEquals("Basic tok-1", req.getHeader("Authorization"))
        assertTrue(req.path!!.contains("IdUserEncrypted=encA") && req.path!!.contains("IdSubUnit=2"))
    }

    @Test fun noDataMeansEmptyList() = runTest {
        serve(overrides = mapOf("/CalendarGeneric" to { json(fixture("nodata.json")) }))
        val (c, st) = loggedIn()
        assertEquals(emptyList(), (c.meals(st[0], YearMonth.of(2026, 12)) as ConnectorResult.Success).value)
    }

    @Test fun sessionExpiredTriggersSingleRelogin() = runTest {
        val calls = AtomicInteger()
        serve(overrides = mapOf("/GET_Year_UserFirmsMenus" to {
            if (calls.getAndIncrement() == 0) json("", 401) else json(fixture("menus.json"))
        }))
        val (c, st) = loggedIn()
        val menus = (c.menus(st[0]) as ConnectorResult.Success).value
        assertEquals(2, menus.size)
        assertTrue(menus[0].current) // mais recente primeiro
        assertEquals(2, calls.get())
        val logins = generateSequence { server.takeRequest(100, java.util.concurrent.TimeUnit.MILLISECONDS) }
            .count { it.path!!.endsWith("/api/Login") }
        assertEquals(2, logins)
    }

    @Test fun persistent401IsSessionExpired() = runTest {
        serve(overrides = mapOf("/GET_Year_UserFirmsMenus" to { json("", 401) }))
        val (c, st) = loggedIn()
        assertIs<ConnectorError.SessionExpired>((c.menus(st[0]) as ConnectorResult.Failure).error)
    }

    @Test fun http403IsNotAvailableAtSchool() = runTest {
        serve(overrides = mapOf("/GET_Year_UserFirmsMenus" to { json("", 403) }))
        val (c, st) = loggedIn()
        val e = (c.menus(st[0]) as ConnectorResult.Failure).error
        assertEquals(Feature.MENUS, (e as ConnectorError.NotAvailableAtSchool).feature)
    }

    @Test fun serverErrorIsNetwork() = runTest {
        serve(overrides = mapOf("/GET_Faturas" to { json("", 503) }))
        val (c, st) = loggedIn()
        assertEquals(503, ((c.invoices(st[0]) as ConnectorResult.Failure).error as ConnectorError.Network).httpCode)
    }

    @Test fun invoicesMappedWithReferences() = runTest {
        serve()
        val (c, st) = loggedIn()
        val inv = (c.invoices(st[0]) as ConnectorResult.Success).value
        assertEquals(listOf("FT 2026/120", "FT 2026/100"), inv.map { it.number })
        assertEquals(InvoiceStatus.PENDING, inv[0].status)
        assertEquals(Money(1000), inv[0].amountDue)
        assertEquals("123 456 789", inv[0].references.single().reference)
        assertEquals(InvoiceStatus.PAID, inv[1].status)
        assertEquals(LocalDate.of(2026, 11, 20), inv[1].paidDate)
        assertEquals(listOf("Refeições outubro"), inv[1].lines)
        assertTrue(inv[1].references.isEmpty())
    }

    @Test fun invoicesRealShapeAndNoDataReferences() = runTest {
        serve(overrides = mapOf(
            "/GET_Faturas" to { json(fixture("faturas_sample.json")) },
            "/GET_Referencias" to { json("""{"ResponseCode":4,"ResponseMessage":"NODATA"}""") },
        ))
        val (c, st) = loggedIn()
        val inv = (c.invoices(st[0]) as ConnectorResult.Success).value.single()
        assertEquals("FS2024/000123", inv.number)
        assertEquals(Money(1000), inv.total)
        assertEquals(Money(1000), inv.amountDue)
        assertEquals(InvoiceStatus.PENDING, inv.status)
        assertEquals(null, inv.statusLabel)
        assertEquals("1", inv.receiptId)
        assertEquals("Refeições (exemplo)", inv.description)
        assertEquals(listOf("Almoço"), inv.lines)
        assertTrue(inv.references.isEmpty())
    }

    @Test fun invoicesNoDataIsEmpty() = runTest {
        serve(overrides = mapOf(
            "/GET_Faturas" to { json(fixture("nodata.json")) },
            "/GET_Referencias" to { json(fixture("nodata.json")) },
        ))
        val (c, st) = loggedIn()
        assertTrue((c.invoices(st[0]) as ConnectorResult.Success).value.isEmpty())
    }

    @Test fun balanceAndFallback() = runTest {
        serve()
        val (c, st) = loggedIn()
        val b = (c.balance(st[0]) as ConnectorResult.Success).value
        assertEquals(Money(1250), b.total)
        assertEquals(Source.SIGA, b.source)
        assertTrue(b.hasWallet)
    }

    @Test fun balanceFallsBackToDashboard() = runTest {
        serve(overrides = mapOf(
            "/GET_UserBalance" to { json("", 500) },
            "/GET_DASHBOARD_Saldo" to { json("""{"ResponseCode":1,"ResponseObject":[{"IdUser":9101,"Saldo":3.2}]}""") },
        ))
        val (c, st) = loggedIn()
        assertEquals(Money(320), (c.balance(st[0]) as ConnectorResult.Success).value.total)
    }

    @Test fun notificationsAndUnread() = runTest {
        serve()
        val (c, st) = loggedIn()
        val msgs = (c.messages(st[0]) as ConnectorResult.Success).value
        assertEquals(listOf("7001", "7000"), msgs.map { it.externalId })
        assertEquals("Saldo baixo", msgs[0].title)
        assertEquals("Saldo baixo\nCarregue o cartão de Ana Exemplo.", msgs[0].body)
        assertEquals(false, msgs[0].read)
        assertNotNull(msgs[0].sentAt)
        assertEquals(true, msgs[1].read)
        assertEquals(2, (c.unreadCount(st[0]) as ConnectorResult.Success).value)
    }

    @Test fun dataCallsBeforeLoginFailGracefully() = runTest {
        serve()
        val c = connector()
        val st = PlatformStudent(Source.SIGA, "siga:node9", "9101", "Ana Exemplo")
        assertIs<ConnectorError.SessionExpired>((c.meals(st, YearMonth.of(2026, 12)) as ConnectorResult.Failure).error)
        assertIs<ConnectorResult.Failure>(c.students())
    }

    @Test fun foreignStudentIsRejected() = runTest {
        serve()
        val (c, _) = loggedIn()
        val other = PlatformStudent(Source.INOVAR, "inovar:x", "1", "Ana Exemplo")
        assertIs<ConnectorError.Unexpected>((c.balance(other) as ConnectorResult.Failure).error)
    }

    @Test fun logoutClearsSession() = runTest {
        serve()
        val (c, _) = loggedIn()
        c.logout()
        assertTrue(!c.isLoggedIn)
        val reqs = generateSequence { server.takeRequest(100, java.util.concurrent.TimeUnit.MILLISECONDS) }.toList()
        assertTrue(reqs.any { it.path!!.endsWith("/SIGA2020_Logout") })
        assertNull(c.students().getOrNullSafe())
    }

    private fun <T> ConnectorResult<T>.getOrNullSafe() = (this as? ConnectorResult.Success)?.value
}
