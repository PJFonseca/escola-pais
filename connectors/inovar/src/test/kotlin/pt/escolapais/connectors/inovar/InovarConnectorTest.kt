package pt.escolapais.connectors.inovar

import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import pt.escolapais.core.connector.ConnectorEnvironment
import pt.escolapais.core.connector.Credentials
import pt.escolapais.core.model.AgendaEventKind
import pt.escolapais.core.model.PlatformStudent
import pt.escolapais.core.result.ConnectorError
import pt.escolapais.core.result.ConnectorResult
import pt.escolapais.core.result.Feature
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.Base64
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class InovarConnectorTest {
    private val server = MockWebServer()
    private val clock = Clock.fixed(Instant.parse("2026-12-05T10:00:00Z"), ZoneOffset.UTC)
    private val env = ConnectorEnvironment("1.2.3", clock)
    private val creds = Credentials("ana.exemplo@example.org", "segredo-ficticio")

    /** Respostas por caminho; `burned` e `loginStatus` ajustáveis por teste. */
    private var burned = false
    private var loginStatus = 200
    private var loginJson = fixture("login_ok.json")
    private val overrides = mutableMapOf<String, MockResponse>()
    private val loginCount get() = server.requestCount.let { recorded.count { it.path == "/consulta/api/loginFU/" } }
    private val recorded = mutableListOf<RecordedRequest>()

    init {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                recorded += request
                val path = request.path!!.removePrefix("/consulta/api/")
                overrides[path]?.let { return it }
                return when (path) {
                    "login/isUserBurned" -> json("""{"BurnedUser":$burned}""")
                    "loginFU/" -> if (loginStatus == 200) json(loginJson) else MockResponse().setResponseCode(loginStatus)
                    "studentPicker/" -> json(fixture("student_picker.json"))
                    "studentPicked/1001" -> json(fixture("student_picked_1001.json"))
                    "studentPicked/1002" -> json(fixture("student_picked_1002.json"))
                    "agenda/semana/5002/1" -> json(fixture("agenda_semana.json"))
                    "assiduidade/5002/1" -> json(fixture("assiduidade.json"))
                    "avaliacao/global/5002/1" -> json(fixture("avaliacao_global.json"))
                    "turmas/config/periodosPrincipais/72/true/1" -> json(fixture("periodos_intercalares.json"))
                    "turmas/config/periodosPrincipais/72/false/1" -> json(fixture("periodos_finais.json"))
                    "sintese/5002/72/1/379/true" -> json(fixture("sintese_intercalar.json"))
                    "sintese/5002/72/1/380/true" -> json(fixture("sintese_vazia.json"))
                    "sintese/5002/72/1/391/false" -> json(fixture("sintese_vazia.json"))
                    "Mensagens/" -> json(fixture("mensagens.json"))
                    "MensagensPorLer/" -> json("1")
                    "infos/datas/5002/1" -> json("""[{"Data":"2026-12-18T00:00:00","Descricao":"Fim do 1.º período","GroupId":1}]""")
                    "infos/avisos/5002/1" -> json("[]")
                    "faltas/historico/5002/1" -> json("""[{"Data":"2026-12-07T00:00:00","Disciplina":"Português","TipoFalta":"FI","Justificada":false}]""")
                    "comportamento/5002/1" -> json("""{"Comportamentos":[{"Data":"2026-11-20T00:00:00","Disciplina":"Matemática","Tipo":"Positivo","Descricao":"Boa participação"}],"Legenda":[]}""")
                    "aluno/conf/menus/" -> json("""[{"Id":1,"Visible":true},{"Id":2,"Visible":false}]""")
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        server.start()
    }

    @AfterTest fun tearDown() = server.shutdown()

    private fun fixture(name: String) =
        javaClass.getResource("/inovar/$name")!!.readText()

    private fun json(body: String) = MockResponse().setBody(body).setHeader("Content-Type", "application/json")

    private fun connector() = InovarConnector(env, server.url("/consulta/api/"))

    private suspend fun loggedStudents(c: InovarConnector): List<PlatformStudent> {
        assertIs<ConnectorResult.Success<*>>(c.login(creds))
        return (c.students() as ConnectorResult.Success).value
    }

    private fun errorOf(r: ConnectorResult<*>) = (r as ConnectorResult.Failure).error

    @Test fun baseUrlForNormalizesInput() {
        val expected = "https://agr-exemplo.inovarmais.com/consulta/api/"
        assertEquals(expected, InovarConnector.baseUrlFor("agr-exemplo").toString())
        assertEquals(expected, InovarConnector.baseUrlFor(" AGR-EXEMPLO.inovarmais.com ").toString())
        assertEquals(expected, InovarConnector.baseUrlFor("https://agr-exemplo.inovarmais.com/consulta").toString())
        assertNull(InovarConnector.baseUrlFor("exemplo.com/x y"))
    }

    @Test fun festmaniIsHmacOfUtcDay() {
        // openssl: printf 20261205 | openssl dgst -sha256 -hmac <chave pública> -binary | base64
        assertEquals("opC48WF6ZNmUSp/PtOIAGFbfcdR/0T/7qYxJ5SQyZQo=", inovarFestmani(Instant.parse("2026-12-05T23:59:59Z")))
        // 00:30 em Lisboa (UTC+1 no verão) ainda é o dia anterior em UTC.
        assertEquals(inovarFestmani(Instant.parse("2026-07-01T22:30:00Z")), inovarFestmani(Instant.parse("2026-07-01T00:00:00Z")))
    }

    @Test fun loginSendsRequiredHeadersAndBase64Fields() = runTest {
        val c = connector()
        val r = c.login(creds)
        val info = (r as ConnectorResult.Success).value
        assertTrue(c.isLoggedIn)
        assertTrue(info.accountKey.startsWith("inovar:"))

        val burnedReq = recorded[0]
        assertEquals("/consulta/api/login/isUserBurned", burnedReq.path)
        val login = recorded[1]
        assertEquals("escola-pais/1.2.3 (+https://github.com/PJFonseca/escola-pais)", login.getHeader("User-Agent"))
        assertEquals("opC48WF6ZNmUSp/PtOIAGFbfcdR/0T/7qYxJ5SQyZQo=", login.getHeader("X-FESTMANI"))
        val b64 = { s: String -> Base64.getEncoder().encodeToString(s.toByteArray()) }
        assertEquals("Basic " + b64("ana.exemplo@example.org:segredo-ficticio"), login.getHeader("Authorization"))
        val body = login.body.readUtf8()
        assertTrue(body.contains(b64("ana.exemplo@example.org")))
        assertTrue(body.contains(b64("segredo-ficticio")))
        assertTrue(body.contains("\"ssoFlow\":null"))
    }

    @Test fun burnedUserReturnsCaptchaRequiredAndNeverLogsIn() = runTest {
        burned = true
        val err = errorOf(connector().login(creds))
        assertIs<ConnectorError.CaptchaRequired>(err)
        assertNotNull(err.webLoginUrl)
        assertEquals(0, loginCount)
    }

    @Test fun wrongPasswordIsAuthFailed() = runTest {
        loginStatus = 401
        assertIs<ConnectorError.AuthFailed>(errorOf(connector().login(creds)))
        loginStatus = 200
        loginJson = """{"IsValid":false,"token":null}"""
        assertIs<ConnectorError.AuthFailed>(errorOf(connector().login(creds)))
    }

    @Test fun studentsUseHighestSchoolYearAndBearerWithoutSpace() = runTest {
        val students = loggedStudents(connector())
        assertEquals(listOf("Ana Exemplo", "Rui Exemplo"), students.map { it.fullName })
        val ana = students[0]
        assertEquals("5002", ana.attributes[PlatformStudent.Keys.INOVAR_ENROLLMENT_ID])
        assertEquals("1", ana.attributes[PlatformStudent.Keys.INOVAR_TEACHING_TYPE])
        assertEquals("72", ana.attributes[PlatformStudent.Keys.INOVAR_CLASS_ID])
        assertEquals("6.º B", ana.className)
        assertEquals("2026/2027", ana.schoolYear)
        assertEquals("RkFLRQ==", ana.photoBase64)
        assertEquals("6001", students[1].attributes[PlatformStudent.Keys.INOVAR_ENROLLMENT_ID])
        assertEquals("Bearerfake.jwt.token", recorded.first { it.path!!.endsWith("studentPicker/") }.getHeader("Authorization"))
    }

    @Test fun agendaMapsLessonsTestsAndAbsences() = runTest {
        val c = connector()
        val ana = loggedStudents(c)[0]
        val events = (c.currentWeek(ana) as ConnectorResult.Success).value
        assertEquals(3, events.size)
        // ordenado por início: Português (08:00, sem Z = UTC), Matemática, Teste
        assertEquals(listOf("Português", "Matemática", "Teste de Matemática, Prof. Exemplo"), events.map { it.title })
        assertEquals(AgendaEventKind.LESSON, events[0].kind)
        assertEquals("FI", events[0].absence?.type)
        assertNull(events[1].absence)
        assertEquals(AgendaEventKind.TEST, events[2].kind)
        assertEquals("Capítulo 3", events[2].details)
        assertEquals(Instant.parse("2026-12-07T08:00:00Z"), events[0].start)
    }

    @Test fun otherEndpointsMapReasonably() = runTest {
        val c = connector()
        val ana = loggedStudents(c)[0]
        val sum = (c.absenceSummary(ana) as ConnectorResult.Success).value
        assertEquals(1, sum[0].unjustified); assertEquals(2, sum[0].justified); assertEquals(3, sum[0].lateness)
        assertEquals(6, sum[0].limit); assertEquals(1, sum[0].other["TPC"])
        val ev = (c.evaluations(ana) as ConnectorResult.Success).value
        assertEquals(listOf("P1"), ev[0].grades.map { it.term })
        assertEquals("Aprovado", ev[1].status)
        assertEquals(LocalDate.of(2026, 12, 18), (c.importantDates(ana) as ConnectorResult.Success).value[0].date)
        assertEquals(1, (c.absenceHistory(ana) as ConnectorResult.Success).value.size)
        assertEquals("Boa participação", (c.behavior(ana) as ConnectorResult.Success).value[0].description)
        assertTrue((c.notices(ana) as ConnectorResult.Success).value.isEmpty())
        assertEquals(1, (c.unreadCount(ana) as ConnectorResult.Success).value)
        val msgs = (c.messages(ana, LocalDate.of(2026, 11, 1)) as ConnectorResult.Success).value
        assertEquals(listOf("Reunião"), msgs.map { it.title })
        assertEquals("Olá\nReunião dia 10.", msgs[0].body)
        assertEquals(mapOf(1 to true, 2 to false), (c.menuVisibility() as ConnectorResult.Success).value)
    }

    @Test fun unauthorizedByConfigurationIsNotAvailableAtSchool() = runTest {
        val c = connector()
        val ana = loggedStudents(c)[0]
        overrides["infos/avisos/5002/1"] = MockResponse().setResponseCode(401).setBody("Unauthorized by configuration")
        overrides["avaliacao/global/5002/1"] = MockResponse().setResponseCode(403)
        val before = loginCount
        assertEquals(ConnectorError.NotAvailableAtSchool(Feature.NOTICES), errorOf(c.notices(ana)))
        assertEquals(ConnectorError.NotAvailableAtSchool(Feature.EVALUATIONS), errorOf(c.evaluations(ana)))
        assertEquals(before, loginCount) // não é sessão expirada: sem re-login
    }

    @Test fun periodAssessmentsMapsIntercalarAndFinal() = runTest {
        val c = connector()
        val ana = loggedStudents(c)[0]
        val list = (c.periodAssessments(ana) as ConnectorResult.Success).value
        assertEquals(3, list.size)
        val first = list.first { it.periodId == "379" }
        assertEquals(pt.escolapais.core.model.AssessmentKind.INTERCALAR, first.kind)
        assertEquals("1.ª Intercalar (1.º Semestre)", first.periodName)
        assertEquals(1, first.order)
        assertTrue(first.hasGrades)
        assertNull(first.appreciation)
        assertNull(first.measures)
        assertEquals(listOf("Português", "Matemática", "Educação Física"), first.grades.map { it.subject })
        assertEquals("B", first.grades[0].grade)
        assertEquals("Bom", first.grades[0].gradeDescription)
        assertEquals("Participa com interesse.", first.grades[0].teacherNote)
        assertNull(first.grades[1].teacherNote)
        assertNull(first.grades[2].grade)
        val empty = list.first { it.periodId == "380" }
        assertTrue(!empty.hasGrades)
        assertNull(empty.appreciation) // "" -> null
        assertEquals(pt.escolapais.core.model.AssessmentKind.FINAL, list.first { it.periodId == "391" }.kind)
        assertTrue(recorded.any { it.path == "/consulta/api/sintese/5002/72/1/391/false" })
    }

    @Test fun periodAssessmentsUnavailableWhenSchoolDisablesBoth() = runTest {
        val c = connector()
        val ana = loggedStudents(c)[0]
        overrides["turmas/config/periodosPrincipais/72/true/1"] = MockResponse().setResponseCode(401).setBody("Unauthorized by configuration")
        // Só um tipo desativado: devolve o outro.
        assertEquals(1, (c.periodAssessments(ana) as ConnectorResult.Success).value.size)
        overrides["turmas/config/periodosPrincipais/72/false/1"] = MockResponse().setResponseCode(403)
        assertEquals(ConnectorError.NotAvailableAtSchool(Feature.PERIOD_ASSESSMENTS), errorOf(c.periodAssessments(ana)))
    }

    @Test fun expiredTokenTriggersSingleReLogin() = runTest {
        val c = connector()
        val ana = loggedStudents(c)[0]
        overrides["assiduidade/5002/1"] = MockResponse().setResponseCode(401).setBody("expired")
        val before = loginCount
        // continua a falhar após o re-login -> SessionExpired, com exatamente 1 re-login
        assertIs<ConnectorError.SessionExpired>(errorOf(c.absenceSummary(ana)))
        assertEquals(before + 1, loginCount)
    }

    @Test fun reLoginRecoversWhenServerIssuesNewToken() = runTest {
        val c = connector()
        val ana = loggedStudents(c)[0]
        var calls = 0
        server.dispatcher.let { original ->
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    if (request.path!!.endsWith("assiduidade/5002/1") && calls++ == 0) {
                        recorded += request
                        return MockResponse().setResponseCode(401)
                    }
                    if (request.path!!.endsWith("loginFU/")) {
                        recorded += request
                        return json(fixture("login_ok.json").replace("fake.jwt.token", "second.token"))
                    }
                    return original.dispatch(request)
                }
            }
        }
        assertTrue(c.absenceSummary(ana) is ConnectorResult.Success)
        assertEquals("Bearersecond.token", recorded.last().getHeader("Authorization"))
    }

    @Test fun serverErrorIsNetworkAndForeignStudentIsRejected() = runTest {
        val c = connector()
        val ana = loggedStudents(c)[0]
        overrides["agenda/semana/5002/1"] = MockResponse().setResponseCode(503)
        assertEquals(503, (errorOf(c.currentWeek(ana)) as ConnectorError.Network).httpCode)
        assertIs<ConnectorError.Unexpected>(errorOf(c.currentWeek(ana.copy(source = pt.escolapais.core.model.Source.SIGA))))
    }

    @Test fun logoutClearsSession() = runTest {
        val c = connector()
        loggedStudents(c)
        c.logout()
        assertTrue(!c.isLoggedIn)
        assertIs<ConnectorError.SessionExpired>(errorOf(c.students()))
    }
}
