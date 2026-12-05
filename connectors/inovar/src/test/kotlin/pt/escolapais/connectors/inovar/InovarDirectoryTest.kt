package pt.escolapais.connectors.inovar

import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import pt.escolapais.core.connector.ConnectorEnvironment
import pt.escolapais.core.result.ConnectorError
import pt.escolapais.core.result.ConnectorResult
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class InovarDirectoryTest {
    private val server = MockWebServer()
    private val now = Instant.parse("2026-12-05T10:00:00Z")
    private val env = ConnectorEnvironment("1.2.3", Clock.fixed(now, ZoneOffset.UTC))
    private val base get() = server.url("/consulta/api/")

    @AfterTest fun tearDown() = server.shutdown()

    @Test fun returnsSchoolNameAndSendsFestmani() = runTest {
        server.enqueue(MockResponse().setBody("\"Agrupamento Exemplo\""))
        val r = InovarDirectory.schoolName(env, OkHttpClient(), base)
        assertEquals("Agrupamento Exemplo", (r as ConnectorResult.Success).value)
        val req = server.takeRequest()
        assertEquals("/consulta/api/entidade/escola/nome", req.path)
        assertEquals(inovarFestmani(now), req.getHeader("X-FESTMANI"))
        assertEquals(env.userAgent, req.getHeader("User-Agent"))
    }

    @Test fun notFoundIsFailure() = runTest {
        server.enqueue(MockResponse().setResponseCode(404))
        assertIs<ConnectorError.Unexpected>((InovarDirectory.schoolName(env, OkHttpClient(), base) as ConnectorResult.Failure).error)
    }

    @Test fun nonJsonStringIsFailure() = runTest {
        server.enqueue(MockResponse().setBody("<html>x</html>"))
        assertIs<ConnectorResult.Failure>(InovarDirectory.schoolName(env, OkHttpClient(), base))
    }

    @Test fun serverErrorIsNetwork() = runTest {
        server.enqueue(MockResponse().setResponseCode(503))
        assertIs<ConnectorError.Network>((InovarDirectory.schoolName(env, OkHttpClient(), base) as ConnectorResult.Failure).error)
    }
}
