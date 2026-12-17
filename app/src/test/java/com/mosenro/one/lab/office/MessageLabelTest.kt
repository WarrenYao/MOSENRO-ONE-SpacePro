package com.mosenro.one.lab.office

import com.mosenro.one.lab.integration.BridgeEvent
import com.mosenro.one.lab.integration.BridgeResource
import org.junit.Assert.assertEquals
import org.junit.Test

class MessageLabelTest {
    private val event = BridgeEvent("id", "internal.kind", "date", "opaque", "delivered", "office.execution", null)

    @Test fun labelsAreReadableAndLeaveSourceUnchanged() {
        assertEquals("Office 任务执行", event.displayTitle())
        assertEquals("已交付", officeStatus(event.state))
        assertEquals("office.execution", event.source)
        assertEquals("企业事件", event.copy(source = "internal.unknown").displayTitle())
    }

    @Test fun onlyExactSubjectMatchesAResource() {
        for (resource in BridgeResource.entries) {
            assertEquals(resource.title, event.copy(subject = resource.id).displayTitle())
            assertEquals("企业事件", event.copy(subject = resource.id + "-copy", source = "unknown").displayTitle())
        }
    }
}
