package com.mosenro.one.lab.office

import com.mosenro.one.lab.integration.AssetRecord
import com.mosenro.one.lab.integration.AssetType
import com.mosenro.one.lab.integration.BridgeResource
import com.mosenro.one.lab.integration.BridgeRunCurve
import com.mosenro.one.lab.integration.reference
import com.mosenro.one.lab.objects.*
import org.junit.Assert.*
import org.junit.Test

class PoolConfigurationTest {
    private fun text(fields: String) = """[{'name': '组 📈 \\ ( ] , \',', 'strategy_list': [{$fields}]}]"""
    private fun read(value: String) = requireNotNull(PoolConfiguration.read(value))
    private val pool = text("'factor_list': [('X', False, 1.00, 0), ('X', True, 1e-3, 0)], 'other': None")
    private val rc = BridgeResource.RC125
    private val record = AssetRecord(rc.assetId, AssetType.BACKTEST, rc.module, rc.title, rc.version,
        "2026-12-13T00:00:00Z", "", emptyMap(), emptyList(), false, "", null,
        mapOf("strategy_pool" to pool), null, null, emptyList(), emptyList(), curveSource = BridgeRunCurve(rc, 52_079))

    @Test fun nestedChangesKeepTheOriginalSpellingPositionsAndMissingValues() {
        val a = read(pool)
        val b = read(text("'factor_list': [('X', False, 1.0, 0)], 'added': ''"))
        val changes = a.compare(b)
        assertEquals(listOf("factor_list[1][3]", "factor_list[2]", "other", "added"), changes.map { it.field })
        assertTrue(changes.all { it.location == "第 1 组 · 策略 1" })
        assertEquals(listOf("1.00", "('X', True, 1e-3, 0)", "None", null), changes.map { it.left })
        assertEquals(listOf("1.0", null, null, "''"), changes.map { it.right })
        assertEquals(changes.associate { it.path to (it.right to it.left) },
            b.compare(a).associate { it.path to (it.left to it.right) })
        assertEquals(pool, a.root.raw)
        assertTrue(a.compare(a).isEmpty())
        assertTrue(a.compare(read(pool.replace(": ", ":"))).isEmpty())
        assertEquals(1, a.strategyCount)
    }

    @Test fun showOnlyRawForAmbiguousDamagedOrNonDataText() {
        for (s in listOf(null, "null", "{}", "[{}]", "[{'strategy_list':null}]", text("'x':call()"),
            text("'x':'broken"), text("'x':1,'x':2"), text("'x':[1,2)"), text("'x':+"),
            text("'x':1") + "extra", text("'x': 'a' 'b'"), text("'x': 2") + "]")) {
            assertNull(PoolConfiguration.read(s))
        }
        assertNotNull(PoolConfiguration.read("""[{"strategy_list":[{"a": [null,false,1e-3,-1.00]}]}]"""))
    }

    @Test fun deepDataDoesNotUseTheJvmCallStack() {
        fun nest(n: String) = read(text("'x': " + "[".repeat(5000) + n + "]".repeat(5000)))
        val diff = nest("0").compare(nest("1")).single()
        assertEquals("0", diff.left)
        assertEquals("1", diff.right)
    }

    @Test fun exactSourceAndPositionAreRequiredWhenRestoringAReference() {
        val views = PoolViews.of("test", record)!!
        val parts = views.selections().toList()
        assertEquals(3, parts.size)
        val key = views.key(parts.last())
        assertEquals(3, parts.map(views::key).distinct().size)
        assertEquals("('X', True, 1e-3, 0)", PoolViews.of("test", record)!!.find(key)!!.term.raw)
        assertNull(PoolViews.of("other", record)!!.find(key))
        assertNull(PoolViews.of("test", record.copy(version = "3")))
        assertNull(PoolViews.of("test", record.copy(simulated = true)))
        assertNull(PoolViews.of("test", record.copy(parameters = mapOf("strategy_pool" to pool.replace("1e-3", "0.001"))))!!.find(key))
        assertNull(PoolViews.of("test", record.copy(curveSource = null)))
        val official = record.reference("test")
        val item = SpatialObject("part", ObjectKind.BACKTEST, "因子配置", official, configPart = key)
        val other = SpatialObject("other", ObjectKind.BACKTEST, "实验", official.copy(id = "B"))
        val ids = mapOf(item.id to item, other.id to other)
        val base = ObjectLayout.initial()
        val layout = base.copy(objects = base.objects + ids, poses = base.poses + ids.mapValues { ObjectPose(0f,1f,-1f) })
        val encoded = ObjectStorage.encode(layout)
        assertFalse(encoded.toString().contains("factor_list"))
        val restored = ObjectStorage.decode(encoded)
        assertEquals(key, restored.objects["part"]?.configPart)
        assertFalse(ObjectRules.evaluate(restored, "part", "other").allowed)
        assertFalse(ObjectRules.evaluate(restored, "other", "part").allowed)
        for (target in listOf("FOLDER","BIN")) {
            val filed = ObjectRules.drop(restored, "part", target, restored.poses.getValue("part"), { "new" })!!
            val decoded = ObjectStorage.decode(ObjectStorage.encode(filed))
            assertEquals(target, decoded.relationships["part"]?.parent)
            assertEquals(key, ObjectRules.extract(decoded, "part", true)?.objects?.get("part")?.configPart)
        }
    }

    @Test fun emptyPrimaryCanBeComparedWithoutOpeningItsFirstGroup() {
        val empty = read("[]")
        val other = read(pool)
        assertFalse(empty.canBrowse)
        assertTrue(empty.compare(other).isNotEmpty())
        assertNull(empty.strategyGroup(1))
        assertTrue(other.canBrowse)
        assertNotNull(other.strategyGroup(1))
        for (n in listOf(Int.MIN_VALUE, -1, 0, 2, Int.MAX_VALUE)) assertNull(other.strategyGroup(n))
        assertEquals(0, read("[{'strategy_list': []}]").strategyGroup(1)?.get("strategy_list")?.size)
    }

    @Test fun currentSectionChangesOnlyWhenTheNextHeaderReachesTheTop() {
        val offsets = mapOf(430 to "second", 70 to "first", 960 to "third")
        assertNull(visibleSection(emptyMap(), 60))
        assertNull(visibleSection(offsets, 69))
        assertEquals("first", visibleSection(offsets, 70))
        assertEquals("first", visibleSection(offsets, 429))
        assertEquals("second", visibleSection(offsets, 430))
        assertEquals("third", visibleSection(offsets, 1031))
    }

    @Test fun researchPageIsBoundToAuthorizedDataAcrossDeskRecreationAndColdRestore() {
        val catalog = com.mosenro.one.lab.integration.BridgeCatalog("revision", emptyList(), setOf(rc.scope),
            setOf(rc.path), candidates = listOf(rc))
        val runs = DeskRuns("desk", "issuer", catalog)
        val token = requireNotNull(runs.keyFor(rc))
        val state = ResearchDeskState().apply { restore(token) }
        fun table(current: ResearchDeskState, input: AssetRecord? = record, mode: DeskMode = DeskMode.STRATEGY) =
            ResearchTable(runs, listOf(rc), listOfNotNull(input), current, mode)
        val group2 = record.copy(parameters = mapOf("strategy_pool" to
            "[{'strategy_list': [{}]}, {'strategy_list': [{}, {'name': 'privateName'}]}]"))
        val open = table(state, group2)
        open.view = ParameterView.POOL
        open.browse(2, 2)
        assertEquals(2, table(state, group2).page?.group)
        val desk = DeskSnapshot(DeskMode.STRATEGY, OfficePage.FILES, WorkDesk.sides, false, null, null,
            token, emptyList(), researchPage = state.page)
        val raw = desk.encode()
        assertFalse(raw.contains("privateName"))
        val saved = DeskSnapshot.decode(raw)
        assertEquals(desk, saved)
        val cold = ResearchDeskState().apply { restore(saved.experiment, saved.researchPage) }
        assertEquals(ParameterView.SUMMARY, table(cold, null).view)
        assertEquals(ParameterView.SUMMARY, table(cold).view)
        assertEquals(ParameterView.SUMMARY, table(cold, group2, DeskMode.FACTOR).view)
        assertEquals(ParameterView.SUMMARY, table(cold, group2, DeskMode.BACKTEST).view)
        assertEquals(ParameterView.SUMMARY, table(cold, group2.copy(version="new")).view)
        assertEquals(2, table(cold, group2).page?.strategy)
        assertEquals(ParameterView.POOL, table(cold, group2).view)
        val malformed = org.json.JSONObject(raw).apply { getJSONObject("researchPage").put("strategy", -8) }
        assertEquals(desk.copy(researchPage = null), DeskSnapshot.decode(malformed.toString()))
        val legacy = desk.copy(researchPage = null)
        assertEquals(legacy, DeskSnapshot.decode(legacy.encode()))
        val stale = table(cold, group2)
        cold.restore(null)
        stale.view = ParameterView.POOL
        assertNull(cold.page)
    }
}
