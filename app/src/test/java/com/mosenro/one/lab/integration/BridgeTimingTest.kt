package com.mosenro.one.lab.integration

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BridgeTimingTest {
    private var ms = 0L
    private fun timer(call: BridgeCall) = BridgeTiming(call) { ms * 1_000_000L }

    @Test fun elapsedTimesBelongToOneReadEvenWhenOtherCallsOverlap() {
        val acceptance = timer(BridgeCall.ACCEPTANCE)
        ms = 2
        acceptance.waitingForHeaders()
        ms = 200
        val task = timer(BridgeCall.TASK)
        task.waitingForHeaders()
        ms = 203
        task.receivedHeaders(200)
        ms = 210
        task.decoding()
        ms = 215
        assertEquals("kind=task http=200 setupMs=0 headersMs=3 bodyMs=7 parseMs=5 totalMs=15 failed=none",
            task.summary(true))
        ms = 943
        assertEquals("kind=acceptance http=0 setupMs=2 headersMs=941 bodyMs=0 parseMs=0 totalMs=943 failed=headers",
            acceptance.summary(false))
    }

    @Test fun rejectedHttpResponseHasNoBodyOrParsingTime() {
        val events = timer(BridgeCall.EVENTS)
        events.waitingForHeaders()
        ms = 61
        events.receivedHeaders(403)
        ms = 63
        assertEquals("kind=events http=403 setupMs=0 headersMs=61 bodyMs=0 parseMs=0 totalMs=63 failed=status",
            events.summary(false))
    }

    @Test fun failuresAreAssignedToTheActualStageEvenWithHttp200() {
        val catalog = timer(BridgeCall.CATALOG)
        assertTrue(catalog.summary(false).endsWith("failed=setup"))
        catalog.waitingForHeaders()
        ms = 120
        catalog.receivedHeaders(200)
        ms = 139
        assertEquals("kind=catalog http=200 setupMs=0 headersMs=120 bodyMs=19 parseMs=0 totalMs=139 failed=body",
            catalog.summary(false))
        catalog.decoding()
        ms = 145
        assertTrue(catalog.summary(false).endsWith("bodyMs=19 parseMs=6 totalMs=145 failed=parse"))
    }
}
