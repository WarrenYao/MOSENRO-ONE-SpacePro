package com.mosenro.one.lab.office

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class DeskArrivalTest {
    @Test fun retriesOnlyMissingRightAndDoesNotUndoAUserClose() = runBlocking {
        val arrival = DeskArrival()
        val calls = mutableListOf<Pair<DeskPane, Boolean>>()
        arrival.open({ true }, { false }) { pane, retry ->
            calls.add(pane to retry)
            // Simulate a lost right mount. The left is acknowledged and is then closed.
            if (pane == DeskPane.LEFT || retry) arrival.mounted(pane)
        }
        assertTrue(arrival.missing.isEmpty())
        arrival.open({ true }, { false }) { _, _ -> fail("Should not reopen a closed pane") }
        assertEquals(listOf(DeskPane.LEFT to false, DeskPane.RIGHT to false, DeskPane.RIGHT to true), calls)
    }

    @Test fun existingPaneIsAcknowledgedAndRestOrWorkspaceSwitchStopsRemainingRequests() = runBlocking {
        val arrival = DeskArrival()
        arrival.open({ false }, { false }) { _, _ -> fail("inactive") }
        assertEquals(2, arrival.missing.size)
        arrival.open({ true }, { it == DeskPane.RIGHT }) { pane, retry ->
            assertEquals(DeskPane.LEFT, pane)
            assertFalse(retry)
            arrival.mounted(pane)
        }
        assertTrue(arrival.missing.isEmpty())
        var same = true
        val interrupted = DeskArrival()
        interrupted.open({ same }, { false }) { pane, _ ->
            assertEquals(DeskPane.LEFT, pane)
            interrupted.mounted(pane)
            same = false
        }
        assertEquals(setOf(DeskPane.RIGHT), interrupted.missing)
    }
}
