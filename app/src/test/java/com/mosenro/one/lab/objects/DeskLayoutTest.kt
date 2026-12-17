package com.mosenro.one.lab.objects

import org.junit.Assert.*
import org.junit.Test

class DeskLayoutTest {
    @Test fun calibrationAndObjectPosesRoundTripAsOneUndoableRecord() {
        val initial = ObjectLayout.initial()
        val oldJson = ObjectStorage.encode(initial)
        assertFalse(oldJson.has("deskHeightCm"))
        assertNull(ObjectStorage.decode(oldJson).deskHeightCm)
        val first = initial.calibratedDesk(75)
        val next = first.calibratedDesk(98)
        val saved = ObjectStorage.encode(next).put("undo", ObjectStorage.encode(first))
        val archive = ObjectStorage.archive(saved.toString())
        assertTrue(archive.complete)
        assertEquals(first, archive.undo)
        assertEquals(next, archive.layout)
        assertEquals(98, archive.layout.deskHeightCm)
        assertEquals(1.08f, archive.layout.poses.getValue("FOLDER").y, 1e-6f)
        assertEquals(.75f, archive.layout.poses.getValue("BIN").y, 1e-6f)
        assertEquals(archive.layout, ObjectStorage.archive(
            ObjectStorage.encode(first).put("redo", saved).toString()).redo)
    }

    @Test fun invalidHeightCannotReplaceAValidRecord() {
        val clean = ObjectLayout.initial()
        for (bad in listOf(0, -1, 3.5, "98", 2147483648L)) {
            assertTrue(runCatching {
                ObjectStorage.decode(ObjectStorage.encode(clean).put("deskHeightCm", bad))
            }.isFailure)
        }
        assertTrue(runCatching { clean.calibratedDesk(0) }.isFailure)
    }

    @Test fun arrangeKeepsCalibratedItemsPinnedClockAndRotation() {
        val original = ObjectLayout.initial()
        val pinned = WidgetKind.CLOCK.create(original,"clock").copy(pinned = true)
        val task = WidgetKind.TASKS.create(original, "task")
        val pose = ObjectPose(.5f,1.2f,-1.55f, 1.1f, qy = .13f, qw = .9915f)
        val input = original.copy(objects = original.objects + mapOf("clock" to pinned,"task" to task),
            poses = original.poses + mapOf("clock" to pose, "task" to pose))
        val result = requireNotNull(input.arrangeOffice(ObjectPose(-.58f, 2.03f, -1.5f)))
        assertEquals(input.poses - "task", result.poses - "task")
        assertNotEquals(pose, result.poses["task"])
        assertEquals(pose.values().drop(3), result.poses.getValue("task").values().drop(3))
        assertEquals(input.objects, result.objects)
    }

    @Test fun impossibleArrangementDeclinesWithoutMovingPartOfTheDesk() {
        val base = ObjectLayout.initial()
        val items = (1..30).map { WidgetKind.CLOCK.create(base,it.toString()) }
        val input = base.copy(objects = base.objects + items.associateBy { it.id },
            poses = base.poses + items.associate { it.id to ObjectPose(0f, 1.1f, -1.5f) })
        assertNull(input.arrangeOffice(null))
    }

    @Test fun readingSpotAccountsForProjectedObstaclesAndLeavesScaleAndAngleAlone() {
        val start = ObjectLayout.initial()
        val old = ObjectPose(.84f, .97f, -1.46f, 1.10f, qy = -.130526f, qw = .991445f)
        val blocker = ObjectPose(0f, -.29f, -3f, 1.5f)
        val desk = start.copy(poses = start.poses + mapOf("REPORT" to old, "BIN" to blocker))
        val first = requireNotNull(desk.readingSpot("REPORT", setOf("REPORT"), null))
        assertEquals(0f, first.x, 1e-6f)
        val shifted = requireNotNull(desk.readingSpot("REPORT", setOf("REPORT", "BIN"), null))
        assertNotEquals(first.x, shifted.x)
        assertEquals(old.values().drop(3), shifted.values().drop(3))
        assertEquals(shifted, desk.readingSpot("REPORT", setOf("REPORT"), blocker))
        assertNull(desk.readingSpot("REPORT", setOf("REPORT"), blocker.copy(scale = 4f)))
        assertNull(desk.readingSpot("REPORT", emptySet(), null))
        assertEquals(old, desk.poses["REPORT"])
        val fixed = WidgetKind.CLOCK.create(start, "clock").copy(pinned = true)
        val other = desk.copy(objects = desk.objects + ("clock" to fixed), poses = desk.poses + ("clock" to old))
        assertNull(other.readingSpot("clock", setOf("clock"), null))
    }
}
