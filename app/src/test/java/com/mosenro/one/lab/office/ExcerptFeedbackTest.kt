package com.mosenro.one.lab.office

import com.mosenro.one.lab.objects.*
import org.junit.Assert.*
import org.junit.Test

class ExcerptFeedbackTest {
    private val ref = ResourceRef("rc", "source-id", "1", Provenance.AUTHORIZED, issuer = "https://example.test")
    private val first = SpatialObject("a", ObjectKind.BACKTEST, "策略配置 1.1 · source-id", ref,
        configPart = "a".repeat(64))
    private val second = first.copy(id = "b", title = "因子配置 1.1.2", configPart = "b".repeat(64))
    private val layout = ObjectLayout.initial().let {
        it.copy(objects = it.objects + listOf(first.id to first, second.id to second),
            poses = it.poses + listOf(first.id to ObjectPose(0f, 1f, -2f), second.id to ObjectPose(1f, 1f, -2f)))
    }

    @Test fun blockedSaveTracksRemainingWindowsAndNeverClaimsASaveOrAllContentVerified() {
        var unresolved = 2
        fun notice() = requireNotNull(excerptSaveNotice(null, true, false) { unresolved })
        assertTrue(notice().contains("2 窗"))
        unresolved--
        assertTrue(notice().contains("1 窗"))
        unresolved--
        assertFalse(notice().contains("核验"))
        assertFalse(notice().contains("已保存"))
        assertTrue(notice().contains("再次「保存现场」"))
        unresolved++
        assertTrue(notice().contains("尚未核验"))
    }

    @Test fun unrelatedFeedbackIsPreservedAndBusyDoesNotMarkOtherWindowsUnverified() {
        assertEquals("无法保存", excerptSaveNotice("无法保存", true, false) { error("unexpected") })
        assertNull(excerptSaveNotice(null, false, false) { error("unexpected") })
        assertEquals("读取中，未改写手动现场。", excerptSaveNotice(null, true, true) { error("unexpected") })
    }

    private fun ObjectLayout.send(target: ObjectKind, vararg ids: String) =
        requireNotNull(ObjectRules.batch(this, ids.toList(), target.name) { error("no new objects") })

    @Test fun confirmedLocalTransfersReportOnlyTheChangedExcerptAndRedactOnRevocation() {
        val filed = layout.send(ObjectKind.FOLDER, first.id)
        val extracted = requireNotNull(ObjectRules.extract(filed, first.id, true))
        val ignored = extracted.send(ObjectKind.BIN, first.id)
        val restored = requireNotNull(ObjectRules.extract(ignored, first.id, true))
        assertEquals("已收纳到文件夹 · 策略配置 1.1", filed.excerptMoveNotice(layout.relationships) { true })
        assertEquals("已取出到桌面 · 策略配置 1.1", extracted.excerptMoveNotice(filed.relationships) { true })
        assertEquals("已在本地忽略 · 配置摘录", ignored.excerptMoveNotice(extracted.relationships) { false })
        assertEquals("已恢复到桌面 · 配置摘录", restored.excerptMoveNotice(ignored.relationships) { false })
        assertNull(ignored.excerptMoveNotice(ignored.relationships) { error("not changed") })
    }

    @Test fun batchesCountExcerptsOnlyAndOtherObjectEditsDoNotClaimSuccess() {
        val other = layout.send(ObjectKind.FOLDER, ObjectKind.REPORT.name)
        assertNull(other.excerptMoveNotice(layout.relationships) { error("not an excerpt") })
        val batch = other.send(ObjectKind.FOLDER, first.id, second.id)
        assertEquals("已收纳到文件夹 · 2 份配置摘录", batch.excerptMoveNotice(layout.relationships) { false })
        assertNull(batch.moving(second.id, ObjectPose(0f, 1f, -3f)).excerptMoveNotice(batch.relationships) { true })
    }
}
