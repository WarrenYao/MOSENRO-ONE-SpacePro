package com.mosenro.one.lab.objects

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WidgetLayoutTest {
    private fun add(layout: ObjectLayout, type: WidgetKind, id: String): ObjectLayout {
        val item = type.create(layout, id)
        return layout.copy(objects = layout.objects + (id to item),
            poses = layout.poses + (id to ObjectRules.freePose(layout)))
    }

    private fun reload(layout: ObjectLayout) =
        ObjectStorage.decode(JSONObject(ObjectStorage.encode(layout).toString()))

    @Test fun localWidgetsRestoreIndependentlyAndDoNotChangeExistingPoses() {
        val initial = ObjectLayout.initial()
        var layout = reload(initial)
        assertEquals(initial, layout)
        for (type in WidgetKind.entries) {
            val key = type.name.lowercase()
            layout = add(add(layout, type, key), type, key + "2")
            val a = layout.objects.getValue(key)
            val b = layout.objects.getValue(key + "2")
            assertNotEquals(a.id, b.id)
            assertNotEquals(a.title, b.title)
            assertEquals(type, a.widget)
            assertEquals(Provenance.LOCAL, a.reference.provenance)
            assertNull(a.reference.issuer)
            assertNotEquals(layout.poses[a.id], layout.poses[b.id])
            val pose = layout.poses.getValue(a.id).copy(z = -1.9f, scale = 1.15f)
            val moved = layout.moving(a.id, pose)
            val next = moved.copy(objects = moved.objects + (a.id to a.copy(pinned = true)) +
                (b.id to b.copy(closed = true)))
            layout = reload(next)
            assertEquals(next, layout)
            assertEquals(pose, layout.poses[a.id])
            assertTrue(layout.visible(a.id))
            assertFalse(layout.visible(b.id))
            assertTrue(layout.objects.getValue(a.id).pinned)
            assertFalse(layout.objects.getValue(b.id).pinned)
        }
        for ((id, pose) in initial.poses) assertEquals(pose, layout.poses[id])
    }

    @Test fun pinnedWidgetIsImmovableUntilUnlockedAndFolderStillAcceptsOtherSources() {
        val layout = add(ObjectLayout.initial(), WidgetKind.TASKS, "tasks")
        val item = layout.objects.getValue("tasks").copy(pinned = true)
        val locked = layout.copy(objects = layout.objects + (item.id to item))
        val pose = locked.poses.getValue(item.id)
        assertEquals(locked, locked.moving(item.id, pose.copy(scale = 1.3f)))
        assertFalse(ObjectAction.MOVE in item.supportedActions)
        assertFalse(ObjectRules.evaluate(locked, item.id, "FOLDER").allowed)
        assertTrue(ObjectRules.evaluate(locked, "REPORT", "FOLDER").allowed)
        for (target in listOf("FOLDER", "BIN")) {
            val dropped = requireNotNull(ObjectRules.drop(layout, item.id, target, pose, { error("No grouping") }))
            assertFalse(dropped.visible(item.id))
            val restored = requireNotNull(ObjectRules.extract(reload(dropped), item.id, false))
            assertEquals(layout, restored)
        }
    }
}
