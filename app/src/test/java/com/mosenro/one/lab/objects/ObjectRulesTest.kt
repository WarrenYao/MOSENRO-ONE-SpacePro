package com.mosenro.one.lab.objects

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ObjectRulesTest {
    @Test
    fun comparesDifferentStocksAndAddsThirdWithSynchronizedConditions() {
        val draft = fixture(stockObject("a", "A", 30), stockObject("b", "B", 90), stockObject("c", "C", 365))
        val pair = drop(draft, "b", "a", "g")
        assertEquals(LinkMode.PERIOD, pair.objects.getValue("g").mode)
        assertEquals(listOf("a", "b"), pair.children("g"))
        assertEquals(30, pair.objects.getValue("b").stock?.days)
        val trio = drop(pair, "c", "g")
        assertEquals(listOf("a", "b", "c"), trio.children("g"))
        assertEquals("类型不兼容", ObjectRules.evaluate(trio, "REPORT", "g").rejection)
        assertEquals(30, trio.objects.getValue("c").stock?.days)
        val dated = requireNotNull(ObjectRules.changeMode(trio, "g", LinkMode.DATES))
        val conditions = dated.objects.getValue("b").stock!!.copy(range = AnalysisRange(
            LocalDate.of(2025, 1, 10), LocalDate.of(2025, 3, 1),
        ))
        val synchronized = requireNotNull(ObjectRules.changeStock(dated, "b", conditions))
        assertTrue(synchronized.children("g").all { synchronized.objects.getValue(it).stock!!.range == conditions.range })
        val independent = requireNotNull(ObjectRules.changeMode(synchronized, "g", LinkMode.INDEPENDENT))
        val changed = requireNotNull(ObjectRules.changeStock(independent, "a", conditions.copy(ticker = "A", days = 365)))
        assertEquals(30, changed.objects.getValue("b").stock?.days)
    }

    @Test
    fun customGroupCanStartEmptyAndSwitchRulesOnceItHasMembers() {
        val custom = SpatialObject("custom", ObjectKind.GROUP, "我的联动",
            ResourceRef("workspace", "custom", "1", Provenance.LOCAL), mode = LinkMode.INDEPENDENT)
        val draft = fixture(custom, stockObject("a", "A", 30), stockObject("b", "B", 90))
        val populated = drop(drop(draft, "a", "custom"), "b", "custom")
        assertEquals(90, populated.objects.getValue("b").stock?.days)
        val linked = requireNotNull(ObjectRules.changeMode(populated, "custom", LinkMode.PERIOD))
        assertEquals(30, linked.objects.getValue("b").stock?.days)
        assertEquals("我的联动", linked.objects.getValue("custom").title)
    }

    @Test
    fun sameTickerRequiresDistinctPeriodsAndRetainsMemberReferencesWhenGroupMovesOrSplits() {
        val draft = fixture(stockObject("a", "A", 30), stockObject("b", "A", 90), stockObject("c", "A", 90))
        val pair = drop(draft, "b", "a", "g")
        assertEquals(LinkMode.MULTI_PERIOD, pair.objects.getValue("g").mode)
        assertNull(ObjectRules.drop(pair, "c", "g", pair.poses.getValue("c"), { "unexpected" }))
        assertNull(ObjectRules.changeMode(pair, "g", LinkMode.PERIOD))
        val origin = pair.poses.getValue("g")
        val shifted = pair.moving("g", origin.translated(0.1f, 0f, 0f))
        val memberOrigin = pair.relationships.getValue("a").returnPose
        assertEquals(memberOrigin.x + 0.1f, shifted.relationships.getValue("a").returnPose.x, 0.001f)
        val split = requireNotNull(ObjectRules.split(shifted, "g"))
        assertFalse(split.visible("g"))
        assertTrue(split.visible("a"))
        assertTrue(split.visible("b"))
        assertEquals(draft.objects.getValue("b").reference, split.objects.getValue("b").reference)
        assertEquals(90, split.objects.getValue("b").stock?.days)
    }

    @Test
    fun nestedFoldersRejectCyclesAndIgnoreDoesNotDeleteAnySource() {
        val sub = SpatialObject("child", ObjectKind.FOLDER, "child", ResourceRef("workspace", "child", "1", Provenance.LOCAL))
        val draft = fixture(sub)
        val nested = drop(draft, "child", "FOLDER")
        assertEquals("不能形成循环引用", ObjectRules.evaluate(nested, "FOLDER", "child").rejection)
        assertNull(ObjectRules.drop(nested, "FOLDER", "child", draft.poses.getValue("FOLDER"), { "unexpected" }))
        val extracted = requireNotNull(ObjectRules.extract(nested, "child", true))
        val report = draft.objects.getValue("REPORT").copy(favorite = true)
        val stored = drop(extracted.copy(objects = extracted.objects + (report.id to report)), "REPORT", "child")
        val ignored = requireNotNull(ObjectRules.extract(stored, "REPORT", false)).let { drop(it, "REPORT", "BIN") }
        assertFalse(ignored.visible("REPORT"))
        assertEquals(DropAction.IGNORE, ignored.relationships.getValue("REPORT").action)
        assertEquals(report.reference, ignored.objects.getValue("REPORT").reference)
        val restored = ObjectRules.extract(ignored, "REPORT", true)
        assertNotNull(restored)
        assertTrue(restored!!.visible("REPORT"))
        assertFalse(restored.objects.getValue("REPORT").favorite)
        assertFalse(ObjectRules.evaluate(restored, "FOLDER", "BIN").allowed)
    }

    @Test
    fun approvedBacktestsKeepBothVersionedReferencesThroughGroupStorageAndSplit() {
        fun result(localId: String, referenceId: String, issuer: String = "https://research.example") =
            SpatialObject(localId, ObjectKind.BACKTEST, localId,
                ResourceRef("bridge002.rc", referenceId, "1", Provenance.AUTHORIZED, issuer = issuer))
        val first = result("first", "POS-000125")
        val second = result("second", "POS-000124")
        val draft = fixture(first, second, result("other", "POS-000125", "https://other.example"))
        assertFalse(ObjectRules.evaluate(draft, "other", "second").allowed)
        val combined = drop(draft, "second", "first", "comparison")
        assertEquals("workspace.backtests", combined.objects.getValue("comparison").reference.module)
        assertEquals(listOf("first", "second"), combined.children("comparison"))
        assertNull(ObjectRules.changeMode(combined, "comparison", LinkMode.DATES))
        val archived = drop(combined, "comparison", "FOLDER")
        assertFalse(archived.visible("comparison"))
        val reloaded = ObjectStorage.decode(org.json.JSONObject(ObjectStorage.encode(archived).toString()))
        assertEquals(archived, reloaded)
        val restored = requireNotNull(ObjectRules.extract(reloaded, "comparison", true))
        val split = requireNotNull(ObjectRules.split(restored, "comparison"))
        assertEquals(first.reference, split.objects.getValue("first").reference)
        assertEquals(second.reference, split.objects.getValue("second").reference)
        assertTrue(split.visible("first") && split.visible("second"))
    }

    private fun fixture(vararg records: SpatialObject): ObjectLayout {
        val original = ObjectLayout.initial()
        return original.copy(objects = original.objects + records.associateBy { it.id },
            poses = original.poses + records.mapIndexed { index, item ->
                item.id to ObjectPose(-0.7f + index * 0.4f, 2.05f, -1.62f)
            })
    }

    private fun drop(layout: ObjectLayout, source: String, target: String, created: String = "unused"): ObjectLayout =
        requireNotNull(ObjectRules.drop(layout, source, target, layout.poses.getValue(source), { created }))
}
