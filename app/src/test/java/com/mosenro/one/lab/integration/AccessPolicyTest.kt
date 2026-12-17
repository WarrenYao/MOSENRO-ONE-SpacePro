package com.mosenro.one.lab.integration

import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class AccessPolicyTest {
    @Test fun successOnAnotherSourceDoesNotRefreshTheDirectory() {
        for (state in ConnectionHealth.entries) {
            assertFalse(catalogReady(state, true))
            assertEquals(state == ConnectionHealth.CONNECTED, catalogReady(state, false))
        }
    }

    @Test fun independentlyStaleSourceShowsItsOwnTimestampEvenWhenTheOtherHasRecovered() {
        val then = Instant.parse("2026-12-01T00:00:00Z")
        val old = sourceFreshness("001", then, "HTTP 503")
        val okay = sourceFreshness("002", then.plusSeconds(30), null)
        assertTrue(old.contains("仅上次快照") && old.contains("HTTP 503") && old.contains(then.toString()))
        assertFalse(okay.contains("503"))
        assertTrue(sourceFreshness("001", null, "HTTP 503").contains("当前不可用"))
        assertTrue(sourceFreshness("002", null, null).contains("尚未读取"))
    }

    @Test fun expiredIdentityAndMissingResourcesAreDistinctFromTemporaryFailure() {
        for (status in listOf(401, 403)) assertEquals(AccessDisposition.REAUTHENTICATE, accessDisposition(status))
        for (status in listOf(404, 410)) assertEquals(AccessDisposition.REVALIDATE, accessDisposition(status))
        for (status in listOf(408, 429, 500, 502, 503, 504)) {
            assertEquals(AccessDisposition.KEEP_SNAPSHOT, accessDisposition(status))
        }
    }

    @Test fun eventHistoryIsScopedAndDoesNotDisappearAfterFiveHundredMarks() {
        val source = "https://lab.example"
        var entries = setOf("https://other.example|office|id1|read")
        for (i in 1..700) entries = updateEventState(entries, source, "office", "id$i", "later")
        entries = updateEventState(entries, source, "office", "id1", "read")
        assertEquals(701, entries.size)
        assertTrue(entries.contains("https://other.example|office|id1|read"))
        assertTrue(entries.contains("$source|office|id1|read"))
        assertFalse(entries.contains("$source|office|id1|later"))
        assertTrue(entries.contains("$source|office|id10|later"))
        assertThrows(IllegalArgumentException::class.java) { updateEventState(entries, source, "office", "a|b", "read") }
        assertThrows(IllegalArgumentException::class.java) { updateEventState(entries, source, "office", "id1", "send") }
    }

    @Test fun staleSnapshotsAndDeniedSessionsUseDifferentLabels() {
        val synced = Instant.parse("2026-12-01T00:00:00Z")
        val stale = dataFreshness(ConnectionHealth.ISSUE, false, false, synced)
        assertTrue(stale.contains("快照") && stale.contains(synced.toString()))
        assertTrue(dataFreshness(ConnectionHealth.ISSUE, true, false, synced).contains("授权已失效"))
        assertTrue(dataFreshness(ConnectionHealth.ISSUE, false, false, null).contains("不可读取"))
        assertTrue(dataFreshness(ConnectionHealth.CONNECTED, false, true, synced).contains("隔离模拟"))
        assertTrue(dataFreshness(ConnectionHealth.DISCONNECTED, false, false, null).contains("本地引用"))
    }
}
