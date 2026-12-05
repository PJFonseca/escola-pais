package pt.escolapais.connectors.inovar

import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import pt.escolapais.core.connector.ConnectorEnvironment
import pt.escolapais.core.connector.Credentials
import pt.escolapais.core.model.AccessKind
import pt.escolapais.core.model.PlatformStudent
import pt.escolapais.core.model.Source
import pt.escolapais.core.result.ConnectorException
import pt.escolapais.core.result.ConnectorError
import pt.escolapais.core.result.Feature
import java.time.Instant
import java.util.Base64
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class SigeSchoolAppClientTest {
    private val server = MockWebServer()
    private val creds = Credentials("ana.exemplo@example.org", "segredo-ficticio")
    private val student = PlatformStudent(Source.INOVAR, "inovar:agr-exemplo.inovarmais.com", "1", "Maria Exemplo Silva")
    private val recorded = mutableListOf<RecordedRequest>()
    private val sigePath = "/PortalExemplo/"

    private var comsige: () -> MockResponse = { json(comsigeJson()) }
    private var tokenBody = """{"AcessToken":"bearer-ficticio","NumerosDeIdentificacao":["111","222"]}"""
    private var alunosBody: () -> String = { alunosJson("tok-1") }
    private var acessosCodes = ArrayDeque<Int>()
    private var acessosBody = """[{"DataHora":"2026-12-05T08:12:00","Tipo":"Entrada","Porta":"Principal"},{"DataHora":"2026-12-05T13:20:00","Tipo":"Saida"}]"""
    private var refreshCode = 200
    private var alunosCalls = 0

    private fun url(path: String) = server.url(path).toString()

    private fun comsigeJson() = """[
      {"Name":"Outra Escola","uID":"x","uriInovarAlunos":"${url("/outra/")}","uriUnicard":"https://outra.example/","uriKids":"","district":"X","GUID":"g1"},
      {"Name":"Agrupamento de Escolas Exemplo","uID":"y","uriInovarAlunos":"${url("/agr/")}","uriUnicard":"${url(sigePath)}","uriKids":"","district":"Y","GUID":"g2"}]"""

    private fun alunosJson(token: String, tokenSige: Boolean = true) = """[
      {"Nome":"Joao Outro","IDAlunoSige":"900","UrlSige":"${url(sigePath)}","TokenSige":"x","RefreshTokenSige":"y","Processo":"111"},
      {"Nome":"Maria Exemplo Silva","Turma":"6B","IDAlunoSige":"777","UrlSige":"${url(sigePath)}","TokenSige":"${if (tokenSige) token else ""}","RefreshTokenSige":"rt-1","Processo":"222"}]"""

    private fun json(b: String) = MockResponse().setHeader("Content-Type", "application/json").setBody(b)

    init {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                recorded += request
                val p = request.requestUrl!!.encodedPath
                return when {
                    p == "/api/schoolapp/escolas/comsige" -> comsige()
                    p == "/agr/api/schoolapp/token" -> json(tokenBody)
                    p == "/agr/api/schoolapp/alunos/V2/" -> { alunosCalls++; json(alunosBody()) }
                    p == "${sigePath}magic/Acessos/ByUtilizadorID" ->
                        acessosCodes.removeFirstOrNull()?.takeIf { it != 200 }?.let { MockResponse().setResponseCode(it) } ?: json(acessosBody)
                    p == "${sigePath}magic/Autenticacao/RefreshJwt" ->
                        if (refreshCode == 200) json("""{"Token":"tok-refreshed-ficticio-0000000"}""") else MockResponse().setResponseCode(refreshCode)
                    p == "${sigePath}magic/Utilizador/GetContasByUtilizadorID" ->
                        json("""[{"Nome":"Normal","Saldo":4.37},{"Nome":"SIGA","Saldo":"1,50 €"}]""")
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        server.start()
    }

    @AfterTest fun tearDown() = server.shutdown()

    private fun client() = SigeSchoolAppClient(
        ConnectorEnvironment("1.2.3"), OkHttpClient(), server.url("/"), server.url("/agr/"), schoolHint = "agr",
    )

    @Test fun `flow matches school, bridges SIGE token and lists accesses with required headers`() {
        // "agr" so aparece no host/caminho da escola certa? o match usa o URL: a outra escola nao contem "agr"
        val events = client().access(student, creds)
        assertEquals(2, events.size)
        assertEquals(AccessKind.OUT, events[0].kind) // mais recente primeiro
        assertEquals(AccessKind.IN, events[1].kind)
        assertEquals("Principal", events[1].place)
        val comsigeReq = recorded.first { it.path!!.contains("comsige") }
        assertEquals("22984ebe-790b-4dd4-97a9-04fbb0e0eac4", comsigeReq.getHeader("apikey"))
        assertEquals("okhttp/4.9.3", comsigeReq.getHeader("User-Agent"))
        val tokenReq = recorded.first { it.path!!.endsWith("/token") }
        assertTrue(tokenReq.body.readUtf8().contains("\"Login\""))
        val alunosReq = recorded.first { it.path!!.contains("alunos/V2") }
        assertEquals("Basic " + Base64.getEncoder().encodeToString("${creds.username}:${creds.password}".toByteArray()), alunosReq.getHeader("Authorization"))
        assertEquals("""["111","222"]""", alunosReq.body.readUtf8())
        val acc = recorded.first { it.path!!.contains("Acessos") }
        assertEquals("Bearer tok-1", acc.getHeader("Authorization"))
        assertNotNull(acc.getHeader("Token"))
        assertEquals("777", acc.requestUrl!!.queryParameter("utilizadorID"))
        assertEquals("100", acc.requestUrl!!.queryParameter("linesPerPage"))
    }

    @Test fun `token parse variants`() {
        assertEquals("abc".padEnd(30, 'x'), SigeSchoolAppClient.extractToken(SigeSchoolAppClient.parseTolerant("\"" + "abc".padEnd(30, 'x') + "\"")))
        assertEquals("t1", SigeSchoolAppClient.extractToken(SigeSchoolAppClient.parseTolerant("""{"access_token":"t1"}""")))
        assertEquals("t2", SigeSchoolAppClient.extractToken(SigeSchoolAppClient.parseTolerant("""{"Data":{"token":"t2"}}""")))
        assertEquals(listOf("5", "6"), SigeSchoolAppClient.extractProcessos(SigeSchoolAppClient.parseTolerant("""{"Utilizador":{"NumerosDeIdentificacao":[5,"6"]}}""")))
        assertEquals(listOf("7", "8"), SigeSchoolAppClient.extractProcessos(SigeSchoolAppClient.parseTolerant("""{"NumerosDeIdentificacao":[{"Processo":"7"},{"Processo":"8"}]}""")))
    }

    @Test fun `unknown school falls back to default schoolapp url`() {
        comsige = { json("[]") }
        assertEquals(2, client().access(student, creds).size)
        assertTrue(recorded.any { it.path == "/agr/api/schoolapp/token" })
    }

    @Test fun `empty TokenSige is not available at school`() {
        alunosBody = { alunosJson("", tokenSige = false) }
        val e = assertFailsWith<ConnectorException> { client().access(student, creds) }
        assertEquals(ConnectorError.NotAvailableAtSchool(Feature.SCHOOL_ACCESS), e.error)
    }

    @Test fun `403 from SIGE is not available at school`() {
        acessosCodes += 403
        val e = assertFailsWith<ConnectorException> { client().access(student, creds) }
        assertIs<ConnectorError.NotAvailableAtSchool>(e.error)
    }

    @Test fun `401 refreshes the jwt and retries`() {
        acessosCodes += 401
        assertEquals(2, client().access(student, creds).size)
        val accessReqs = recorded.filter { it.path!!.contains("Acessos") }
        assertEquals("Bearer tok-refreshed-ficticio-0000000", accessReqs.last().getHeader("Authorization"))
        assertEquals("rt-1", recorded.first { it.path!!.contains("RefreshJwt") }.requestUrl!!.queryParameter("refreshToken"))
        assertEquals(1, alunosCalls)
    }

    @Test fun `401 with failed refresh re-runs alunos`() {
        acessosCodes += 401
        refreshCode = 500
        alunosBody = { alunosJson(if (alunosCalls == 1) "tok-1" else "tok-2") }
        assertEquals(2, client().access(student, creds).size)
        assertEquals(2, alunosCalls)
        assertEquals("Bearer tok-2", recorded.last { it.path!!.contains("Acessos") }.getHeader("Authorization"))
    }

    @Test fun `accesses parse bare array and wrappers and pt dates`() {
        val a = SigeSchoolAppClient.parseAccessEvents(SigeSchoolAppClient.parseTolerant(
            """{"Value":[{"Data":"05/12/2026 08:12","Movimento":"E"},{"Data":"05/12/2026","Hora":"13:20","Sentido":2},{"DataHora":"2026-12-05T09:00:00Z","Entrada":false}]}"""))
        assertEquals(listOf(AccessKind.OUT, AccessKind.OUT, AccessKind.IN), a.map { it.kind }.let { listOf(it[0], it[1], it[2]) }.let { it })
        val items = SigeSchoolAppClient.parseAccessEvents(SigeSchoolAppClient.parseTolerant("""{"Items":[{"DataHora":"2026-12-05T09:00:00Z","Descricao":"Saída da escola"}]}"""))
        assertEquals(Instant.parse("2026-12-05T09:00:00Z"), items.single().at)
        assertEquals(AccessKind.OUT, items.single().kind)
    }

    @Test fun `unknown shapes never throw`() {
        assertTrue(SigeSchoolAppClient.parseAccessEvents(SigeSchoolAppClient.parseTolerant("<html>erro</html>")).isEmpty())
        assertTrue(SigeSchoolAppClient.parseAccessEvents(SigeSchoolAppClient.parseTolerant("""{"x":[1,2]}""")).isEmpty())
        assertTrue(SigeSchoolAppClient.parseAccounts(SigeSchoolAppClient.parseTolerant("[]")).isEmpty())
    }

    @Test fun `balance accounts parse numbers and pt strings`() {
        val accounts = client().accounts(student, creds)
        assertEquals(listOf("Normal" to 437L, "SIGA" to 150L), accounts.map { it.name to it.balanceCents })
        val single = SigeSchoolAppClient.parseAccounts(SigeSchoolAppClient.parseTolerant("""{"Saldo":"12,00"}"""))
        assertEquals(1200L, single.single().balanceCents)
    }

    @Test fun `shape log has names and types but never values`() {
        val logs = mutableListOf<String>()
        SigeShapeLog.sink = { logs += it }
        try { client().access(student, creds) } finally { SigeShapeLog.sink = null }
        val all = logs.joinToString("\n")
        assertTrue(all.contains("step=acessos status=200"))
        assertTrue(all.contains("DataHora:String"))
        listOf("Maria", "segredo", "tok-1", "2026-12-05", "777", "Principal").forEach { assertTrue(!all.contains(it), it) }
    }
}
