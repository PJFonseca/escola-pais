package pt.escolapais.connectors.inovar

import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer
import pt.escolapais.core.connector.ConnectorEnvironment
import pt.escolapais.core.connector.Credentials
import pt.escolapais.core.model.AccessKind
import pt.escolapais.core.model.PlatformStudent
import pt.escolapais.core.model.Source
import pt.escolapais.core.result.ConnectorError
import pt.escolapais.core.result.ConnectorException
import pt.escolapais.core.result.Feature
import java.time.Instant
import java.util.Base64
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SigeSchoolAppClientTest {
    private val server = MockWebServer()
    private val creds = Credentials("ana.exemplo@example.org", "segredo-ficticio")
    private val student = PlatformStudent(Source.INOVAR, "inovar:agr-exemplo.inovarmais.com", "1", "Maria Exemplo Silva")
    private val recorded = mutableListOf<RecordedRequest>()
    private val unicardPath = "/PortalExemplo/"
    private val pdfBytes = "%PDF-1.4 fictício".toByteArray()

    /** Rótulo do host do MockWebServer: é o "hint" da escola (match exato). */
    private val label get() = server.url("/").host.substringBefore('.')

    private var tokenCalls = 0
    private var acessosCodes = ArrayDeque<Int>()
    private var acessosBody = """[
      {"Data":"2026-12-05T08:12:00","PontoAcesso":"Portaria","Local":"Entrada principal","Sentido":"Entrada","Resultado":"OK","Autorizado":true,"ID":1},
      {"Data":"2026-12-05T13:20:00","PontoAcesso":"Portaria","Local":"Entrada principal","Sentido":"Saída","Resultado":"OK","Autorizado":true,"ID":2},
      {"Data":"2026-12-05T13:25:00","PontoAcesso":"Portaria","Local":"Entrada principal","Sentido":"Entrada","Resultado":"Recusado","Autorizado":false,"ID":3}]"""

    private fun url(path: String) = server.url(path).toString()

    private fun comsigeJson() = """[
      {"Name":"Escola A","uriInovarAlunos":"http://${label}a.example.invalid/alunos/","uriUnicard":"https://outra.example.invalid/portalunicard/"},
      {"Name":"Escola Exemplo","uriInovarAlunos":"${url("/agr/")}","uriUnicard":"${url(unicardPath)}"}]"""

    private fun alunosJson() = """[
      {"nome":"Joao Outro","numeroIdentificador":"900","idAlunoSige":900,"tokenSige":"sige-outro-$tokenCalls","refreshTokenSige":"x","urlSige":"${url(unicardPath)}"},
      {"nome":"Maria Exemplo Silva","numeroIdentificador":"222","idAlunoSige":777,"escola":"Exemplo","turma":"6B",
       "tokenSige":"sige-ficticio-$tokenCalls-JWT","refreshTokenSige":"rts","urlSige":"${url(unicardPath)}","validadeCartao":"2027-07-31"}]"""

    private fun json(b: String) = MockResponse().setHeader("Content-Type", "application/json").setBody(b)

    init {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                recorded += request
                val p = request.requestUrl!!.encodedPath
                return when {
                    p == "/api/schoolapp/escolas/comsige" -> json(comsigeJson())
                    p == "/agr/api/schoolapp/token" -> { tokenCalls++; json("""{"acessToken":"jwt-ficticio-$tokenCalls-0000000000","refreshToken":"rt","expiresAt":"2026-12-06T00:00:00Z"}""") }
                    p == "/agr/api/schoolapp/alunos/V2/" -> json(alunosJson())
                    p == "${unicardPath}magic/Acessos/ByUtilizadorID" ->
                        acessosCodes.removeFirstOrNull()?.takeIf { it != 200 }?.let { MockResponse().setResponseCode(it) } ?: json(acessosBody)
                    p == "${unicardPath}magic/Utilizador/GetContasByUtilizadorID" ->
                        json("""[{"TipoConta":7,"Nome":"Normal","Saldo":10.0,"MostraSaldo":true},{"TipoConta":9,"Nome":"Oculta","Saldo":1.0,"MostraSaldo":false}]""")
                    p == "${unicardPath}magic/Movimentos/ByUtilizadorID" ->
                        json("""[{"ID":10,"Descricao":"Carregamento CARR/000045","Operacao":"Carregamento","Valor":10.0,"Saldo":12.0,"Data":"2026-12-01T10:00:00","DocumentoID":501,"TemplateName":"x"},
                                 {"ID":11,"Descricao":"Factura Simplificada FS2024/000123","Operacao":"Compra","Valor":-2.0,"Saldo":10.0,"Data":"2026-12-03T12:30:00","DocumentoID":502,"TemplateName":"y"}]""")
                    p == "${unicardPath}magic/Movimentos/DetalhesByMovimento" -> json("""[{"Produto":"Almoço","Quant":1.0,"Valor":2.0}]""")
                    p == "${unicardPath}magic/Movimentos/DocumentoToPDF" ->
                        MockResponse().setHeader("Content-Type", "application/pdf").setBody(Buffer().write(pdfBytes))
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        server.start()
    }

    @AfterTest fun tearDown() = server.shutdown()

    private fun client() = SigeSchoolAppClient(
        ConnectorEnvironment("1.2.3"), OkHttpClient(), server.url("/"), server.url("/agr/"), schoolHint = label,
    )

    @Test fun `flow picks the exact school, authenticates without apikey and lists accesses`() {
        val events = client().access(student, creds)
        // O acesso recusado (Autorizado=false) não conta; mais recentes primeiro.
        assertEquals(listOf(AccessKind.OUT, AccessKind.IN), events.map { it.kind })
        assertEquals("Entrada principal", events[1].place)
        val tokenReq = recorded.first { it.path!!.endsWith("/agr/api/schoolapp/token") }
        val body = tokenReq.body.readUtf8()
        assertTrue(body.contains("\"login\"") && body.contains("\"password\""))
        assertNull(tokenReq.getHeader("apikey"))
        assertNull(tokenReq.getHeader("Token"))
        val alunosReq = recorded.first { it.path!!.contains("alunos/V2") }
        // alunos/V2 leva o acessToken do schoolapp; o Unicard leva o tokenSige DO ALUNO (nunca o acessToken).
        assertEquals("Bearer jwt-ficticio-1-0000000000", alunosReq.getHeader("Authorization"))
        val acc = recorded.first { it.path!!.contains("Acessos") }
        assertEquals("Bearer sige-ficticio-1-JWT", acc.getHeader("Authorization"))
        assertTrue(recorded.filter { it.path!!.contains("/magic/") }.none { it.getHeader("Authorization")!!.contains("jwt-ficticio") })
        assertEquals("777", acc.requestUrl!!.queryParameter("utilizadorID"))
        assertEquals("100", acc.requestUrl!!.queryParameter("linesPerPage"))
        // O comsige não é chamado com o apikey do token; o resto do fluxo nunca o leva.
        assertTrue(recorded.filter { it.path!!.contains("Acessos") || it.path!!.contains("alunos") }.none { it.getHeader("apikey") != null })
    }

    @Test fun `comsige matches the school host label EXACTLY, never by prefix`() {
        val comsige = SigeSchoolAppClient.parseTolerant(
            """[
              {"Name":"Errada","uriInovarAlunos":"https://aeescultorfsa.inovarmais.com:443/alunos/","uriUnicard":"https://inovar.escultorfsa.pt/portalunicard/"},
              {"Name":"Certa","uriInovarAlunos":"https://aeescultorfs.inovarmais.com/Alunos/","uriUnicard":"https://aeescultorfs.unicard.pt/portalunicard/"}]""",
        )
        val right = SigeSchoolAppClient.matchSchool(comsige, "aeescultorfs")!!
        assertEquals("https://aeescultorfs.inovarmais.com/Alunos/", right.schoolApp.toString())
        assertEquals("https://aeescultorfs.unicard.pt/portalunicard/", right.unicard)
        // A ordem não importa: a "errada" primeiro ou depois dá o mesmo.
        assertEquals(right.schoolApp, SigeSchoolAppClient.matchSchool(SigeSchoolAppClient.parseTolerant(
            """[{"uriInovarAlunos":"https://aeescultorfs.inovarmais.com/Alunos/","uriUnicard":"https://aeescultorfs.unicard.pt/portalunicard/"},
                {"uriInovarAlunos":"https://aeescultorfsa.inovarmais.com:443/alunos/","uriUnicard":"https://inovar.escultorfsa.pt/portalunicard/"}]"""), "aeescultorfs")!!.schoolApp)
        // A outra escola também é encontrada, mas só pelo seu próprio rótulo.
        assertEquals("https://aeescultorfsa.inovarmais.com/alunos/", SigeSchoolAppClient.matchSchool(comsige, "aeescultorfsa")!!.schoolApp.toString())
        // Um prefixo ou um pedaço do rótulo não chega.
        assertNull(SigeSchoolAppClient.matchSchool(comsige, "aeescultor"))
        assertNull(SigeSchoolAppClient.matchSchool(comsige, "escultorfs"))
    }

    @Test fun `school matching falls back to the unicard host label only when no alunos host matches`() {
        val comsige = SigeSchoolAppClient.parseTolerant(
            """[{"uriInovarAlunos":"https://outro.inovarmais.com/alunos/","uriUnicard":"https://aeexemplo.unicard.pt/portalunicard/"}]""",
        )
        assertEquals("https://aeexemplo.unicard.pt/portalunicard/", SigeSchoolAppClient.matchSchool(comsige, "aeexemplo")!!.unicard)
    }

    @Test fun `token parse variants`() {
        assertEquals("abc".padEnd(30, 'x'), SigeSchoolAppClient.extractToken(SigeSchoolAppClient.parseTolerant("\"" + "abc".padEnd(30, 'x') + "\"")))
        assertEquals("t1", SigeSchoolAppClient.extractToken(SigeSchoolAppClient.parseTolerant("""{"acessToken":"t1","refreshToken":"r"}""")))
        assertEquals("t2", SigeSchoolAppClient.extractToken(SigeSchoolAppClient.parseTolerant("""{"Data":{"token":"t2"}}""")))
    }

    @Test fun `unknown school (no unicard url) is not available at school`() {
        val failing = SigeSchoolAppClient(ConnectorEnvironment("1.2.3"), OkHttpClient(), server.url("/empty/"), server.url("/agr/"), schoolHint = label)
        val e = assertFailsWith<ConnectorException> { failing.access(student, creds) }
        assertEquals(ConnectorError.NotAvailableAtSchool(Feature.SCHOOL_ACCESS), e.error)
    }

    @Test fun `403 from Unicard is not available at school`() {
        acessosCodes += 403
        val e = assertFailsWith<ConnectorException> { client().access(student, creds) }
        assertIs<ConnectorError.NotAvailableAtSchool>(e.error)
    }

    @Test fun `401 re-runs token and alunos and retries with the fresh tokenSige`() {
        acessosCodes += 401
        assertEquals(2, client().access(student, creds).size)
        assertEquals(2, tokenCalls)
        val accessReqs = recorded.filter { it.path!!.contains("Acessos") }
        assertEquals("Bearer sige-ficticio-1-JWT", accessReqs.first().getHeader("Authorization"))
        assertEquals("Bearer sige-ficticio-2-JWT", accessReqs.last().getHeader("Authorization"))
    }

    @Test fun `persistent Unicard 401 is not reported as a password problem`() {
        acessosCodes += 401
        acessosCodes += 401
        val e = assertFailsWith<ConnectorException> { client().access(student, creds) }
        assertTrue(e.error !is ConnectorError.SessionExpired && e.error !is ConnectorError.AuthFailed, e.error.toString())
        assertEquals(2, tokenCalls) // uma só repetição da cadeia de login
    }

    @Test fun `alunos parsing takes tokenSige urlSige and card validity`() {
        val list = SigeSchoolAppClient.parseSigeStudents(
            SigeSchoolAppClient.parseTolerant(
                """[{"nome":"A","idAlunoSige":5,"tokenSige":"tk","refreshTokenSige":"rk","urlSige":"https://x.unicard.pt/PortalUnicard/","validadeCartao":"2027-01-01"},
                    {"nome":"B","numeroIdentificador":"9"}]""",
            ),
            "https://fallback.unicard.pt/portalunicard/",
        )
        assertEquals("5", list[0].userId)
        assertEquals("tk", list[0].token)
        assertEquals("rk", list[0].refreshToken)
        assertEquals("https://x.unicard.pt/PortalUnicard/", list[0].url)
        assertEquals("2027-01-01", list[0].cardValidity)
        assertEquals("9", list[1].userId)
        assertEquals("", list[1].token)
        assertEquals("https://fallback.unicard.pt/portalunicard/", list[1].url)
    }

    @Test fun `accesses parse bare array and wrappers and pt dates`() {
        val a = SigeSchoolAppClient.parseAccessEvents(SigeSchoolAppClient.parseTolerant(
            """{"Value":[{"Data":"05/12/2026 08:12","Movimento":"E"},{"Data":"05/12/2026","Hora":"13:20","Sentido":2},{"DataHora":"2026-12-05T09:00:00Z","Entrada":false}]}"""))
        assertEquals(3, a.size)
        val items = SigeSchoolAppClient.parseAccessEvents(SigeSchoolAppClient.parseTolerant("""{"Items":[{"DataHora":"2026-12-05T09:00:00Z","Descricao":"Saída da escola"}]}"""))
        assertEquals(Instant.parse("2026-12-05T09:00:00Z"), items.single().at)
        assertEquals(AccessKind.OUT, items.single().kind)
    }

    @Test fun `unknown shapes never throw`() {
        assertTrue(SigeSchoolAppClient.parseAccessEvents(SigeSchoolAppClient.parseTolerant("<html>erro</html>")).isEmpty())
        assertTrue(SigeSchoolAppClient.parseAccessEvents(SigeSchoolAppClient.parseTolerant("""{"x":[1,2]}""")).isEmpty())
        assertTrue(SigeSchoolAppClient.parseAccounts(SigeSchoolAppClient.parseTolerant("[]")).isEmpty())
        assertTrue(SigeSchoolAppClient.parseStatement(SigeSchoolAppClient.parseTolerant("<html/>")).isEmpty())
        assertTrue(SigeSchoolAppClient.parseStatementLines(SigeSchoolAppClient.parseTolerant("null")).isEmpty())
    }

    @Test fun `balance accounts skip hidden balances and parse numbers and pt strings`() {
        val accounts = client().accounts(student, creds)
        assertEquals(listOf("Normal" to 1000L), accounts.map { it.name to it.balanceCents })
        val single = SigeSchoolAppClient.parseAccounts(SigeSchoolAppClient.parseTolerant("""{"Saldo":"12,00"}"""))
        assertEquals(1200L, single.single().balanceCents)
    }

    @Test fun `statement uses the NORMAL account type and maps signed amounts newest first`() {
        val list = client().statement(student, creds, page = 2)
        assertEquals(listOf("Factura Simplificada FS2024/000123", "Carregamento CARR/000045"), list.map { it.description })
        assertEquals(-200L, list[0].amountCents)
        assertEquals(1000L, list[0].balanceCents)
        assertEquals(502, list[0].documentId)
        assertEquals("Compra", list[0].operation)
        assertNotNull(list[0].at)
        assertEquals(1000L, list[1].amountCents)
        val req = recorded.first { it.path!!.contains("Movimentos/ByUtilizadorID") }
        assertEquals("7", req.requestUrl!!.queryParameter("tipoconta"))
        assertEquals("2", req.requestUrl!!.queryParameter("page"))
        assertEquals("777", req.requestUrl!!.queryParameter("utilizadorID"))
        assertEquals("50", req.requestUrl!!.queryParameter("linesPerPage"))
    }

    @Test fun `statement details and pdf`() {
        val lines = client().statementDetails(student, creds, 502)
        assertEquals("Almoço", lines.single().product)
        assertEquals(1.0, lines.single().quantity)
        assertEquals(200L, lines.single().amountCents)
        assertEquals("502", recorded.first { it.path!!.contains("DetalhesByMovimento") }.requestUrl!!.queryParameter("documentoID"))

        val doc = client().statementDocument(student, creds, 502)
        assertEquals("application/pdf", doc.mimeType)
        assertTrue(Base64.getDecoder().decode(doc.base64).contentEquals(pdfBytes))
        assertEquals("502", recorded.last { it.path!!.contains("DocumentoToPDF") }.requestUrl!!.queryParameter("documentoId"))
    }

    @Test fun `shape log has names and types but never values`() {
        val logs = mutableListOf<String>()
        SigeShapeLog.sink = { logs += it }
        try { client().access(student, creds) } finally { SigeShapeLog.sink = null }
        val all = logs.joinToString("\n")
        assertTrue(all.contains("step=acessos status=200"))
        assertTrue(all.contains("Data:String"))
        listOf("Maria", "segredo", "jwt-ficticio", "2026-12-05", "777", "Portaria").forEach { assertTrue(!all.contains(it), it) }
    }

    @Test
    fun `validadeCartao aceita varios formatos e ignora vazio`() {
        val p = SigeSchoolAppClient.Companion::parseValidity
        assertEquals(java.time.LocalDate.of(2027, 7, 31), p("2027-07-31"))
        assertEquals(java.time.LocalDate.of(2027, 7, 31), p("2027-07-31T00:00:00"))
        assertEquals(java.time.LocalDate.of(2027, 7, 31), p("31/07/2027"))
        assertEquals(java.time.LocalDate.of(2027, 7, 31), p("07/2027"))
        assertEquals(java.time.LocalDate.of(2027, 2, 28), p("02/27"))
        assertEquals(null, p("  "))
        assertEquals(null, p(null))
        assertEquals(null, p("lixo"))
    }
}
