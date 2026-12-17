package com.mosenro.one.lab.design

import com.mosenro.one.lab.integration.ConnectionHealth
import java.time.Instant
import org.junit.Assert.*
import org.junit.Test

class WidgetReadStateTest {
    private val last = Instant.parse("2026-12-01T12:30:00Z")

    @Test fun lostConnectionAndDeniedIdentityAreDifferentFromUnreadAndSimulatedData() {
        assertEquals("授权失效", widgetReadState(ConnectionHealth.ISSUE, true, false, true, last))
        assertEquals("上次快照", widgetReadState(ConnectionHealth.ISSUE, false, false, false, last))
        assertEquals("不可用", widgetReadState(ConnectionHealth.ISSUE, false, false, false, null))
        assertEquals("隔离 · 待读取", widgetReadState(ConnectionHealth.CONNECTED, false, true, false, null))
        assertEquals("未连接", widgetReadState(ConnectionHealth.DISCONNECTED, false, false, false, last))
    }

    @Test fun successOfAnotherSourceCannotRelabelStaleData() {
        assertTrue(widgetReadState(ConnectionHealth.CONNECTED, false, true, false, last).startsWith("隔离 · 快照 "))
        assertEquals("隔离 · 上次快照", widgetReadState(ConnectionHealth.CONNECTED, false, true, true, last))
        assertEquals("001 · 当前不可用", sourceSummary("001", null, true))
        assertTrue(sourceSummary("002", last, false).startsWith("002 · 读取 "))
        assertTrue(sourceSummary("002", last, true).startsWith("002 · 上次快照 "))
    }
}
