package com.mosenro.one.lab.integration

import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class DocumentIsolationTest {
    @Test fun timeoutLeavesOfficeUsableAndOnlyFailedSourceRetries() = runBlocking {
        val results = mutableListOf<String>()
        val errors = mutableListOf<String>()
        val connected = CountDownLatch(1)
        val local = InetAddress.getLoopbackAddress()
        ServerSocket(0, 1, local).use { server ->
            val start = System.nanoTime()
            val run = launch(start = CoroutineStart.UNDISPATCHED) {
                readDocument({
                    Socket(local, server.localPort).use { socket ->
                        socket.soTimeout = 300
                        connected.countDown()
                        socket.getInputStream().read()
                        "unexpected"
                    }
                }, { true }, { throw it }, { errors.add(it) }, { results.add(it) })
            }
            assertTrue(connected.await(2, TimeUnit.SECONDS))
            server.accept().use {
                assertEquals("office", readAhead { "office" }.await().getOrThrow())
                assertFalse(run.isCompleted)
                run.join()
            }
            val retry = System.nanoTime()
            assertTrue(errors.single().contains("超时"))
            assertTrue(results.isEmpty())
            readDocument({ "verified run" }, { true }, { throw it }, { fail(it) }, { results.add(it) })
            assertEquals(listOf("verified run"), results)
            println("isolated timeoutMs=${(retry-start)/1e6} failures=${errors.size} retryMs=${(System.nanoTime()-retry)/1e6}")
        }
    }

    @Test fun supersededResponseCannotPublishButDenialStillRevokes() = runBlocking {
        val rejected = mutableListOf<Int>()
        val errors = mutableListOf<String>()
        for (code in listOf(200, 401, 403, 404, 503)) {
            readDocument({ if (code == 200) "old" else throw GatewayStatus(code) },
                { code >= 404 }, { rejected.add((it as GatewayStatus).code) },
                { errors.add(it) }, { fail("late response") })
        }
        assertEquals(listOf(401, 403, 404), rejected)
        assertTrue(errors.single().contains("503"))
    }
}
