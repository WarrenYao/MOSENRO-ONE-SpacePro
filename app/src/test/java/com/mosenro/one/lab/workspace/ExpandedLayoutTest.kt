package com.mosenro.one.lab.workspace

import com.mosenro.one.lab.objects.*
import kotlin.math.abs
import org.junit.Assert.*
import org.junit.Test

class ExpandedLayoutTest {
    @Test fun longUnicodeNamesSurviveLayoutAndPortableBackup() {
        val name = "跨市场研究🧭".repeat(24)
        val workspace = Workspace(preferences = requireNotNull(WorkspacePreferences.fromInput(name, "17.25")))
        val transfer = PortableWorkspace.encode(mapOf(WINDOWS_FILE to mapOf("workspace" to WorkspaceCodec.encode(workspace))))
        val saved = PortableWorkspace.decode(transfer).getValue(WINDOWS_FILE)["workspace"] as String
        assertEquals(name, WorkspaceCodec.decode(saved).preferences.name)
    }

    @Test fun panelMotionKeepsPositiveScaleAndValidFiniteUserTransforms() {
        val start = ObjectPose(0f, 1.85f, -1.45f)
        val far = start.transform(3f, 4f, -8f, 3f)
        assertEquals(3f, far.x)
        assertEquals(5.85f, far.y)
        assertEquals(-9.45f, far.z)
        assertEquals(3f, far.scale)
        assertEquals(.2f, start.transform(-4f, -1.5f, 0f, .2f).scale)
        assertEquals(-.65f, start.transform(0f, 0f, 3f, 1f).z)
        assertEquals(far, far.transform(Float.NaN, 0f, 0f, 1f))
        assertEquals(far, far.transform(0f, 0f, 0f, 0f))
        assertEquals(far, far.transform(0f, 0f, 0f, Float.MAX_VALUE))
    }

    @Test fun compactWidgetsUseRealEmptySpaceBeyondTheOldSlotCount() {
        val base = ObjectLayout.initial()
        val items = (1..30).map { WidgetKind.CLOCK.create(base, it.toString()) }
        val start = ObjectPose(0f, 1.1f, -1.5f, .50f)
        val input = base.copy(objects = base.objects + items.associateBy { it.id },
            poses = base.poses + items.associate { it.id to start })
        val placed = requireNotNull(input.arrangeOffice(ObjectPose(.49f, 2f, -1.55f)))
        assertEquals(base.poses, placed.poses.filterKeys { it in base.poses })
        val cards = items.map { placed.poses.getValue(it.id) }
        assertEquals(30, cards.distinct().size)
        for ((index, p) in cards.withIndex()) {
            assertEquals(start.scale, p.scale)
            assertTrue(cards.drop(index + 1).none { abs(p.x - it.x) < .18f && abs(p.y - it.y) < .17f })
        }
    }
}
