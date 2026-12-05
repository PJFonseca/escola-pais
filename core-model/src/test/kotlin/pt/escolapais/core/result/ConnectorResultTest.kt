package pt.escolapais.core.result

import kotlinx.coroutines.CancellationException
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNull

class ConnectorResultTest {
    @Test fun mapAndFlatMap() {
        val r: ConnectorResult<Int> = ConnectorResult.success(2)
        assertEquals(4, r.map { it * 2 }.getOrNull())
        val f: ConnectorResult<Int> = ConnectorResult.failure(ConnectorError.SessionExpired())
        assertNull(f.map { it * 2 }.getOrNull())
        assertIs<ConnectorError.SessionExpired>(f.flatMap { ConnectorResult.success(it) }.errorOrNull())
        assertEquals(-1, f.getOrElse { -1 })
    }

    @Test fun connectorCatchingMapsExceptions() {
        assertIs<ConnectorError.Network>(connectorCatching { throw IOException("timeout") }.errorOrNull())
        assertIs<ConnectorError.CaptchaRequired>(
            connectorCatching { throw ConnectorException(ConnectorError.CaptchaRequired()) }.errorOrNull(),
        )
        assertIs<ConnectorError.Unexpected>(connectorCatching { error("json") }.errorOrNull())
        assertFailsWith<CancellationException> { connectorCatching { throw CancellationException("x") } }
    }
}
