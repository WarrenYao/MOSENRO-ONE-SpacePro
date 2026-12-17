package com.mosenro.one.lab.office

import com.mosenro.one.lab.integration.BridgeTask
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DayBriefTest {
    private val now = ZonedDateTime.parse("2026-12-13T10:00:00+08:00[Asia/Shanghai]")
    private val task = BridgeTask("id", "title", null, "", 1, "", listOf("completed"),
        emptyList(), emptyList(), null, null)

    @Test fun dateOnlyDoesNotExpireAtTheStartOfTodayAndMissingIsNotEstimated() {
        assertTrue(deadlineLabel("2026-12-12", now).startsWith("已过"))
        assertTrue(deadlineLabel("2026-12-13", now).startsWith("今天到期"))
        assertEquals("截止日期 2026-12-14", deadlineLabel("2026-12-14", now))
        assertEquals("截止时间未提供", deadlineLabel(null, now))
        assertTrue(deadlineLabel("invalid", now).contains("无法识别"))
    }

    @Test fun exactDeadlinesUseTheDeviceZoneAndElapsedTime() {
        assertEquals("今天 23:45 到期", deadlineLabel("2026-12-13T15:45:00Z", now))
        assertEquals("截止时间 2026-12-14 01:00", deadlineLabel("2026-12-13T17:00:00Z", now))
        assertEquals("已过截止时间 2026-12-13 09:00", deadlineLabel("2026-12-13T03:00:00+02:00", now))
        assertEquals("今天 11:00 到期", deadlineLabel("2026-12-13T11:00", now))
    }

    @Test fun eventFlagsAreLocalAndRoundCompletionDoesNotChangeTaskState() {
        val result = composeBrief("仅上次同步", task, true,
            mapOf("a" to "read", "b" to null, "c" to "later"), now)
        assertEquals(1, result.unread)
        assertEquals(1, result.later)
        assertEquals(1, result.pending)
        assertTrue(result.summary.contains("仅上次同步"))
        assertFalse(result.summary.contains("已完成"))
    }

    @Test fun closedTaskDoesNotIssueDeadlineReminderEvenIfLocalMarkIsStillSet() {
        for (state in listOf("completed", "CLOSED", "cancelled", "done", "已结束")) {
            val result = composeBrief("本地", task.copy(state = state, deadline = "2020-01-01"), true, emptyMap(), now)
            assertEquals(0, result.pending)
            assertFalse(result.deadline.contains("已过"))
            assertEquals(0, result.unread)
        }
    }

    @Test fun noDataAndUnavailableScopeAreDistinctFromAnEmptyResult() {
        val absent = composeBrief("未连接", null, false, null, now)
        assertNull(absent.pending)
        assertNull(absent.unread)
        assertFalse(absent.summary.contains("完成"))
        val blocked = composeBrief("受限", task, true, mapOf("e" to "later"), now, true, true)
        assertNull(blocked.pending)
        assertNull(blocked.later)
        assertTrue(blocked.summary.contains("未获任务授权"))
        assertTrue(blocked.summary.contains("未获消息授权"))
    }
}
