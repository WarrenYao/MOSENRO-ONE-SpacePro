package com.mosenro.one.lab.integration

import com.mosenro.one.lab.objects.OBJECT_DETAIL
import com.mosenro.one.lab.objects.REPORT_FOCUS
import com.mosenro.one.lab.objects.SpatialObject
import com.mosenro.one.lab.workspace.SuspendedWindow
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EventVisitTest {
    private val report = AssetRecord(
        "r", AssetType.REPORT, "lab", "隔离报告", "4", "2026-12-13T18:00:00Z",
        "简报", emptyMap(), emptyList(), true, "正文", null, emptyMap(), null, null, emptyList(), emptyList()
    )
    private val reference = report.reference("local")
    private val item = SpatialObject("second", report.kind(), report.title, reference)
    private val target = EventDetail("work", item.id, reference)
    private val window = SuspendedWindow(OBJECT_DETAIL, "work:second", null)

    @Test fun sameSourceOtherInstancesAndPortraitAreNotTheRequestedReader() {
        val others = listOf(
            window.copy(tag = "work:first"), window.copy(tag = "elsewhere:second"), window.copy(id = REPORT_FOCUS)
        )
        assertFalse(target.loaded(item, report, emptyList()))
        assertFalse(target.loaded(item, report, others))
        assertTrue(target.loaded(item, report, others + window))
        assertFalse(target.loaded(item.copy(id = "first"), report, listOf(window)))
    }

    @Test fun mountedDetailsRequireBodyAndSameSourceVersion() {
        val mounted = listOf(window)
        assertFalse(target.loaded(item, null, mounted))
        assertFalse(target.loaded(item, report.copy(content = " "), mounted))
        assertFalse(target.loaded(item, report.copy(version = "5"), mounted))
        assertFalse(target.loaded(item.copy(reference = reference.copy(issuer = "foreign")), report, mounted))
        assertTrue(target.loaded(item.copy(reference = reference.copy(updatedAt = null)), report, mounted))
        // A result window carries structured metrics rather than a report body.
        val result = report.copy(type = AssetType.BACKTEST, content = "", nativeMetrics = mapOf("指标" to "原值"))
        assertTrue(target.loaded(item.copy(kind = result.kind()), result, mounted))
    }

    @Test fun receiptStopsAtTimeoutOrLostAuthorization() = runBlocking {
        assertTrue(flowOf(null, true).awaitEventDetail())
        assertFalse(flowOf(null, false, true).awaitEventDetail())
        assertFalse(flow<Boolean?> { emit(null); awaitCancellation() }.awaitEventDetail(30))
    }

    @Test fun explicitDeferralDuringOpenWinsAndAlreadyReadIsNotReplayed() {
        val initial = mapOf("a" to null, "b" to null, "c" to "later", "d" to "read")
        val current = initial + ("b" to "later")
        assertEquals(setOf("a", "c"), unchangedUnread(initial, current::get))
    }
}
