package com.mosenro.one.lab.integration

import java.io.EOFException
import java.net.ProtocolException
import java.net.SocketTimeoutException
import java.time.Instant
import javax.net.ssl.SSLHandshakeException
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class RcTransferTest {
    @Test fun requiresBothApprovedMetadataAndAttachmentForTheSameResource() {
        val source = BridgeRunCurve(BridgeResource.RC124, 52_079)
        val approved = BridgeCatalog("test", emptyList(), setOf("rc"), setOf(source.path, source.resource.path))
        assertTrue(source.allowedBy(approved))
        assertFalse(source.allowedBy(approved.copy(scopes = emptySet())))
        assertFalse(source.allowedBy(approved.copy(paths = setOf(source.path))))
        assertFalse(source.allowedBy(approved.copy(paths = setOf(source.resource.path))))
        assertFalse(BridgeRunCurve(BridgeResource.RC125, 52_079).allowedBy(approved))
        assertFalse(source.copy(rows = 52_078).allowedBy(approved))
    }

    @Test fun retriesOnlyTransientErrorsAndStopsAtThirdAttempt() {
        assertTrue(canRetryCurve(ProtocolException(), 1))
        assertTrue(canRetryCurve(SocketTimeoutException(), 2))
        assertTrue(canRetryCurve(GatewayStatus(503), 1))
        assertFalse(canRetryCurve(EOFException(), 3))
        assertFalse(canRetryCurve(SSLHandshakeException("untrusted"), 1))
        for (code in listOf(301, 401, 403, 404, 429)) assertFalse(canRetryCurve(GatewayStatus(code), 1))
    }

    @Test fun rejectsPartialExcessAndWrongDigestEvenAtCorrectLength() {
        val body = byteArrayOf(1, 2, 3)
        assertThrows(EOFException::class.java) { readCurveBytes(body.inputStream(), 4) {} }
        assertThrows(IllegalArgumentException::class.java) { readCurveBytes(body.inputStream(), 2) {} }
        var transferred = 0
        assertArrayEquals(body, readCurveBytes(body.inputStream(), 3) { transferred = it })
        assertEquals(3, transferred)
        val source = BridgeRunCurve(BridgeResource.RC124, 52_079)
        assertThrows(IllegalArgumentException::class.java) { verifiedRcCurve(ByteArray(source.expectedBytes), source) }
    }

    @Test fun recentWindowUsesOriginalRowsEvenIfAbsentFromTheOverview() {
        val fixture = """candle_begin_time,net_value,drawdown
            |2023-12-31 23:00:00,1,0
            |2024-01-01 00:00:00,10,-1
            |2024-10-02 23:00:00,2,-0.1
            |2024-10-03 00:00:00,3,-0.2
            |2024-12-31 22:00:00,4,-0.3""".trimMargin()
        val parsed = parseRcCurve(fixture.toByteArray(), 5, buckets = 1)
        val recent = parsed.section(CurveWindow.QUARTER)
        assertEquals(5, parsed.originalRows)
        assertEquals(4, parsed.section(CurveWindow.YEAR).rows)
        assertEquals(2, recent.rows)
        assertEquals(Instant.parse("2024-10-03T00:00:00Z").epochSecond, recent.start)
        assertFalse(recent.samples.first() in parsed.samples)
        assertEquals(3.0, recent.samples.first().net, 0.0)
    }
}
