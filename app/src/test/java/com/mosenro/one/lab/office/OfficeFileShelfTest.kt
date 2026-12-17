package com.mosenro.one.lab.office

import com.mosenro.one.lab.objects.ObjectKind
import com.mosenro.one.lab.objects.ObjectLayout
import com.mosenro.one.lab.objects.ObjectRules
import com.mosenro.one.lab.objects.Provenance
import com.mosenro.one.lab.objects.ResourceRef
import com.mosenro.one.lab.objects.SpatialObject
import com.mosenro.one.lab.objects.WidgetKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OfficeFileShelfTest {
    private fun ObjectLayout.add(item: SpatialObject) = copy(
        objects = objects + (item.id to item), poses = poses + (item.id to ObjectRules.freePose(this)),
    )

    private fun ObjectLayout.addAsset(id: String) = add(SpatialObject(id, ObjectKind.BACKTEST, id,
        ResourceRef("bridge002.rc", id, "1", Provenance.AUTHORIZED, issuer = "https://test.example")))

    private fun ObjectLayout.drop(id: String, to: String) =
        requireNotNull(ObjectRules.drop(this, id, to, poses.getValue(id), { "group" }))

    private fun ObjectLayout.ids(shelf: String) =
        officeFileShelves().single { it.id == shelf }.entries.map { it.id }

    @Test fun directMembersCountOnceAndSimulatedItemsNeverEnterOffice() {
        val empty = ObjectLayout.initial()
        assertTrue(empty.officeFileShelves().all { it.entries.isEmpty() })
        val nested = empty.add(SpatialObject("inner", ObjectKind.FOLDER, "归档",
            ResourceRef("workspace", "inner", "1", Provenance.LOCAL)))
            .addAsset("result").drop("result", "inner").drop("inner", "FOLDER").drop("REPORT", "FOLDER")
        assertTrue(nested.ids(FILE_DESKTOP).isEmpty())
        assertEquals(listOf("inner"), nested.ids("FOLDER"))
        assertEquals(listOf("result"), nested.ids("inner"))
    }

    @Test fun ignoredGroupsAndTheirMembersStayOutOfDesktopAndCanBeRestored() {
        val pair = ObjectLayout.initial().addAsset("A").addAsset("B").addAsset("C").drop("B", "A")
        assertEquals(listOf("group", "C"), pair.ids(FILE_DESKTOP))
        val ignored = pair.drop("group", "BIN")
        assertEquals(listOf("C"), ignored.ids(FILE_DESKTOP))
        assertEquals(listOf("group"), ignored.ids("BIN"))
        val restored = requireNotNull(ObjectRules.extract(ignored, "group", true))
        assertEquals(listOf("group", "C"), restored.ids(FILE_DESKTOP))
        val split = requireNotNull(ObjectRules.split(restored, "group"))
        assertEquals(listOf("A", "B", "C"), split.ids(FILE_DESKTOP))
        assertTrue(split.officeFileShelves().none { it.id == FILE_CLOSED })
    }

    @Test fun closedIsNotIgnoredAndWidgetsCanBeRecoveredWithoutBusinessAccess() {
        val layout = ObjectLayout.initial().addAsset("A")
        val added = layout.add(WidgetKind.STATUS.create(layout, "widget").copy(closed = true))
        val ignored = added.drop("A", "BIN")
        assertEquals(listOf("widget"), ignored.ids(FILE_CLOSED))
        assertEquals(listOf("A"), ignored.ids("BIN"))
        assertTrue(ignored.ids(FILE_DESKTOP).isEmpty())
    }
}
