package com.mosenro.one.lab.office

import com.mosenro.one.lab.objects.*
import org.junit.Assert.*
import org.junit.Test

class DeskFinderTest {
    private fun ObjectLayout.add(item: SpatialObject) = copy(
        objects = objects + (item.id to item), poses = poses + (item.id to ObjectRules.freePose(this)),
    )

    private fun ObjectLayout.drop(id: String, to: String) =
        requireNotNull(ObjectRules.drop(this, id, to, poses.getValue(id), { "pair" }))

    private fun result(id: String) = SpatialObject(id, ObjectKind.BACKTEST, "同名",
        ResourceRef("bridge002.rc", id, "1", Provenance.AUTHORIZED, issuer = "https://test.example"))

    @Test fun exposesOnlyCurrentDesktopAndKeepsDistinctInstances() {
        val all = ObjectLayout.initial().add(result("1")).add(result("2")).add(result("3"))
            .add(result("4").copy(closed = true)).drop("3", "BIN")
        assertEquals(listOf("1", "2"), all.deskItems()[DeskSection.ASSETS]?.map { it.id })
        assertEquals(listOf("FOLDER", "BIN"), all.deskItems()[DeskSection.STORAGE]?.map { it.id })
        assertNull(all.deskItems()[DeskSection.WIDGETS])
        assertNull(all.deskSection(all.objects.getValue("REPORT")))
        val grouped = all.drop("1", "2")
        assertEquals(listOf("pair"), grouped.deskItems()[DeskSection.ASSETS]?.map { it.id })
        assertNull(grouped.drop("pair", "FOLDER").deskItems()[DeskSection.ASSETS])
    }

    @Test fun inspectionNeverTransformsOrExtractsAnOffScreenPinnedWidget() {
        val initial = ObjectLayout.initial()
        val clock = WidgetKind.CLOCK.create(initial, "clock").copy(pinned = true)
        val placed = initial.add(clock)
        val old = ObjectPose(3f, 4f, -2f, 2.3f, 0f, .6f, 0f, .8f)
        val layout = placed.copy(poses = placed.poses + ("clock" to old), deskHeightCm = 78)
        val item = layout.deskItems().getValue(DeskSection.WIDGETS).single()
        assertSame(clock, item)
        val look = DeskLook(item.id)
        assertTrue(look.pose.y < look.copy(above = true).pose.y)
        assertEquals(look.pose, look.pose.inBounds())
        assertSame(old, layout.poses[clock.id])
        assertTrue(item.pinned)
        assertEquals(78, layout.deskHeightCm)
    }

    @Test fun localAgendaCanOpenBeforeTheFirstTaskOrWhenNothingIsDue() {
        assertEquals("本机安排 · 读取中", agendaEntryLabel(false, null, false))
        assertEquals("本机安排 · 读取失败", agendaEntryLabel(false, null, true))
        assertEquals("安排今天", agendaEntryLabel(false, 0, false))
        assertEquals("本机安排 · 2 项", agendaEntryLabel(false, 2, false))
        assertNull(agendaEntryLabel(true, 0, false))
        assertNull(agendaEntryLabel(true, null, true))
        assertEquals("本机遗留 · 1 项", agendaEntryLabel(true, 1, false))
    }
}
