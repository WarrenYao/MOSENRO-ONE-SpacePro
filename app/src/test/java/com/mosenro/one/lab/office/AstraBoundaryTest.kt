package com.mosenro.one.lab.office

import com.mosenro.one.lab.design.parseDeskHeight
import com.mosenro.one.lab.objects.*
import java.util.UUID
import org.junit.Assert.*
import org.junit.Test

class AstraBoundaryTest {
    @Test fun taskStateKeepsTheSourceAndUnknownValues() {
        assertEquals("已准备（prepared）", officeStatusWithSource("prepared"))
        assertEquals("new_state", officeStatusWithSource("new_state"))
        assertEquals("未提供", officeStatusWithSource(null))
        assertEquals("未提供", officeStatusWithSource("  "))
    }

    @Test fun deskUsesEditedValueAndDoesNotDefaultOrClip() {
        for (value in listOf("0", "-1", "75.9", "", "2e3", "NaN", "无效", "2147483648")) {
            assertNull(parseDeskHeight(value))
        }
        assertEquals(98, parseDeskHeight(" 98 "))
        assertEquals(58, parseDeskHeight("58"))
        assertEquals(160, parseDeskHeight("160"))
    }

    @Test fun initialChartSideRespectsSavedOrbAndLeftCameraPreview() {
        val right = ObjectPose(.48f, 1.52f, -1.4f)
        assertTrue(chartStartsLeft(right, following = false, hidden = false))
        assertFalse(chartStartsLeft(right.copy(x = -.48f), following = false, hidden = false))
        assertFalse(chartStartsLeft(right, following = true, hidden = false))
        assertFalse(chartStartsLeft(right, following = false, hidden = true))
    }

    @Test fun edgeIsTransientAndPinTakesPriority() {
        val old = ObjectPose(-.48f, 2.03f, -1.5f)
        val view = assistantPosition(old, true, false)
        assertTrue(view.x < -.85f)
        assertEquals(old, view.copy(x = old.x))
        assertEquals(old, assistantPosition(old, true, true))
        assertEquals(old, assistantPosition(old, false, false))
        assertEquals(view, assistantPosition(view, true, false))
        assertEquals(-view.x, assistantPosition(old.copy(x = .48f), true, false).x, 1e-6f)
    }

    @Test fun everyWidgetUsesLocalPlacementAndCanBeFiledAndRecovered() {
        var desk = ObjectLayout.initial()
        for (kind in WidgetKind.entries) {
            val item = kind.create(desk, kind.name)
            val pose = ObjectRules.freePose(desk)
            desk = desk.copy(objects = desk.objects + (item.id to item), poses = desk.poses + (item.id to pose))
            for (where in listOf(ObjectKind.FOLDER, ObjectKind.BIN)) {
                val filed = requireNotNull(ObjectRules.drop(desk, item.id, where.name, pose, { error("no group") }))
                val stored = ObjectStorage.archive(ObjectStorage.encode(filed).toString()).layout
                assertEquals(kind, stored.objects.getValue(item.id).widget)
                assertNull(stored.objects.getValue(item.id).reference.issuer)
                assertEquals(where.name, stored.relationships.getValue(item.id).parent)
                val restored = requireNotNull(ObjectRules.extract(stored, item.id, false))
                assertTrue(restored.visible(item.id))
                assertEquals(pose, restored.poses.getValue(item.id))
            }
        }
    }

    @Test fun referencesAndDraftRequestAreScopedAndRoundTrip() {
        val fields = listOf("desk", "source", "module", "id", "revision", "seal")
        val id = draftId(*fields.toTypedArray())
        for (index in fields.indices) {
            val next = fields.toMutableList().also { it[index] += "_other" }
            assertNotEquals(id, draftId(*next.toTypedArray()))
        }
        val draft = LocalDraft(draftId("隔离观察"), "待研究的问题", UUID.randomUUID().toString())
        assertEquals(draft, LocalDraft.decode(draft.json().toString()))
        assertTrue(runCatching { LocalDraft.decode(draft.json().put("request", "bad").toString()) }.isFailure)
        assertFalse(draft.json().toString().contains("隔离观察"))
    }
}
