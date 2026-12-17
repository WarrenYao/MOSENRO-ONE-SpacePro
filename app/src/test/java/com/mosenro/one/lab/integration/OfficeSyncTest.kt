package com.mosenro.one.lab.integration

import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class OfficeSyncTest {
    private val task = BridgeResource("office", "a", "A", "a", "", "1", isolated = true)
    private val other = task.copy(id = "b", assetId = "b", title = "B")
    private val book = BridgeCatalog("lab", emptyList(), setOf("office"), setOf(task.path, other.path),
        candidates = listOf(task, other), isolated = true)

    @Test fun onlyOneUnambiguousOfficeGrantCanStartByItself() {
        assertNull(book.officeResource(null))
        assertEquals(other, book.officeResource("b"))
        assertEquals(other, book.officeResource("a", other))
        assertNull(book.officeResource("b", other.copy(version = "2")))
        assertNull(book.copy(scopes = emptySet()).officeResource("a"))
        assertNull(book.copy(candidates = listOf(task, task.copy(version = "2"))).officeResource("a"))
        assertEquals(task, book.copy(paths = setOf(task.path)).officeResource(null))
    }

    @Test fun supplementaryOutageDoesNotCancelOfficeAndCannotMaskItsResult() = runBlocking {
        val waiting = CountDownLatch(1)
        val release = CountDownLatch(1)
        val events = readAhead {
            waiting.countDown()
            check(release.await(5, TimeUnit.SECONDS))
            throw GatewayStatus(503)
        }
        try {
            val office = readAhead {
                check(waiting.await(5, TimeUnit.SECONDS))
                "verified"
            }
            assertEquals("verified", office.await().getOrThrow())
            assertFalse(events.isCompleted)
        } finally {
            release.countDown()
        }
        assertEquals(503, (events.await().exceptionOrNull() as GatewayStatus).code)
    }

    @Test fun lateResultsCannotRepopulateRevokedOrReconfiguredSessions() {
        assertFalse(matchesRequest(false, true, 1, 1))
        assertFalse(matchesRequest(true, false, 1, 1))
        assertFalse(matchesRequest(true, true, 2, 1))
        assertTrue(matchesRequest(true, true, 2, 2))
    }

    @Test fun cancellationIsNotARecoverableTransportFailure() = runBlocking {
        val canceled = readAhead<Unit> { throw CancellationException("canceled") }
        canceled.join()
        assertTrue(canceled.isCancelled)
    }

    @Test fun transientSupplementFailuresDoNotImplyLossOfTheDirectoryGrant() {
        for (e in listOf(GatewayStatus(503), java.net.SocketTimeoutException(), java.io.IOException())) {
            assertFalse(e.requiresRevalidation())
        }
        assertTrue(readFailure(GatewayStatus(503)).contains("HTTP 503"))
        assertTrue(readFailure(java.net.SocketTimeoutException()).contains("超时"))
        for (e in listOf(GatewayStatus(410), GatewayStatus(404), IllegalArgumentException(), IllegalStateException())) {
            assertTrue(e.requiresRevalidation())
        }
        for (status in listOf(401,403)) assertTrue(status.deniesSession())
    }
}
