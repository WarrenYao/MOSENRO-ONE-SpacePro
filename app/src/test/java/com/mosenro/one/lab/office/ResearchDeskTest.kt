package com.mosenro.one.lab.office

import com.mosenro.one.lab.integration.AssetRecord
import com.mosenro.one.lab.integration.AssetType
import com.mosenro.one.lab.integration.BridgeCatalog
import com.mosenro.one.lab.integration.BridgeResource
import com.mosenro.one.lab.integration.BridgeRunCurve
import com.mosenro.one.lab.integration.CurveSeal
import com.mosenro.one.lab.integration.JsonSeal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ResearchDeskTest {
    private val first = BridgeResource.RC125
    private val second = BridgeResource.RC124
    private fun catalog(vararg items: BridgeResource) = BridgeCatalog(
        "revision", emptyList(), items.map { it.scope }.toSet(), items.map { it.path }.toSet(),
        candidates = items.toList(),
    )

    private fun runs(vararg items: BridgeResource) = DeskRuns("workspace", "issuer", catalog(*items))

    @Test fun longLabelStaysInsideItsRowOnlyWhileScrollingThroughIt() {
        assertEquals(0, fieldLabelOffset(30, 120, 830, 40))
        assertEquals(0, fieldLabelOffset(120, 120, 830, 40))
        assertEquals(270, fieldLabelOffset(390, 120, 830, 40))
        assertEquals(790, fieldLabelOffset(940, 120, 830, 40))
        assertEquals(790, fieldLabelOffset(1400, 120, 830, 40))
        assertEquals(0, fieldLabelOffset(1400, 120, 27, 40))
        assertEquals(0, fieldLabelOffset(1400, 120, 0, 0))
    }

    @Test fun expandedDifferenceFilterPreservesExactValuesAndNullsInBothOrders() {
        val value = "原文📈\n".repeat(1200)
        val left = mapOf("相同" to value, "策略池" to value + "甲", "额外" to "")
        val right = mapOf("相同" to value, "策略池" to value + "乙")
        for (order in listOf(listOf(left, right), listOf(right, left))) {
            val fields = historicalFields(order)
            assertEquals(listOf("策略池", "额外", "相同"), fields.visibleParameters(ParameterView.ALL).map { it.name })
            val different = fields.visibleParameters(ParameterView.DIFFERENCES)
            assertEquals(listOf("策略池", "额外"), different.map { it.name })
            for (field in different) assertEquals(order.map { it[field.name] }, field.displayValues(false))
        }
        assertTrue(historicalFields(listOf(left, left)).visibleParameters(ParameterView.DIFFERENCES).isEmpty())
    }

    @Test fun comparisonPutsDifferencesFirstAndFollowsTheSelectedColumnOrder() {
        val a = linkedMapOf("正式运行" to "A", "相同" to "42", "精度" to "1.00", "主列独有" to "0")
        val b = linkedMapOf("正式运行" to "B", "相同" to "42", "精度" to "1.0", "副列独有" to "10")
        val fields = historicalFields(listOf(a, b))
        assertEquals(listOf("精度", "主列独有", "副列独有", "相同"), fields.map { it.name })
        assertEquals(3, fields.count { it.different })
        assertEquals(listOf("0", null), fields[1].displayValues(true))
        assertEquals(listOf(null, "10"), fields[2].displayValues(true))
        val reversed = historicalFields(listOf(b, a))
        for (field in fields) {
            assertEquals(listOf(b[field.name], a[field.name]), reversed.single { it.name == field.name }.displayValues(false))
        }
        assertFalse(historicalFields(listOf(a, a + ("正式运行" to "C"))).any { it.different })
    }

    @Test fun changingOneLongValueShowsItsDivergenceAndRetainsBothOriginals() {
        val common = "参数\n" + "原始数据".repeat(8) + "📈1234567"
        val a = mapOf("实验" to common + "甲")
        val b = mapOf("实验" to common + "乙")
        val field = historicalFields(listOf(a, b)).single()
        assertEquals(listOf("…📈1234567甲", "…📈1234567乙"), field.displayValues(true))
        assertEquals(listOf(common + "甲", common + "乙"), field.displayValues(false))
        val single = historicalFields(listOf(a)).single()
        assertFalse(single.different)
        assertEquals(listOf(common + "甲"), single.displayValues(true))
    }

    @Test fun selectionPreservesOrderWithoutSavingAnyEnterpriseData() {
        val index = runs(first, second)
        val state = ResearchDeskState()
        assertTrue(index.resolve(null).isEmpty())
        state.restore(index.keyFor(second, first))
        val key = requireNotNull(state.checkpoint)
        assertTrue(key.matches(Regex("[a-f0-9]{64},[a-f0-9]{64}")))
        assertFalse(key.contains(first.assetId))
        assertEquals(listOf(second, first), runs(first, second).resolve(key))
        assertEquals(listOf(second, first), runs(second, first).resolve(key))
        state.restore(index.keyFor(first))
        assertEquals(listOf(first), index.resolve(state.checkpoint))
        state.restore(null)
        assertNull(state.checkpoint)
    }

    @Test fun cannotSilentlySubstituteAnotherGrantOrVersion() {
        val key = requireNotNull(runs(first, second).keyFor(first, second))
        val catalog = catalog(first, second)
        assertTrue(DeskRuns("different", "issuer", catalog).resolve(key).isEmpty())
        assertTrue(DeskRuns("workspace", "different", catalog).resolve(key).isEmpty())
        assertTrue(runs(first).resolve(key).isEmpty())
        assertTrue(runs(first, second.copy(version = "2")).resolve(key).isEmpty())
        assertTrue(runs(first, second.copy(digest = first.digest)).resolve(key).isEmpty())
        assertTrue(runs(first, second.copy(json = JsonSeal(first.digest, 10))).resolve(key).isEmpty())
        assertTrue(runs(first, second.copy(curve = CurveSeal(5, 20))).resolve(key).isEmpty())
        assertTrue(DeskRuns("workspace", "issuer", catalog.copy(scopes = emptySet())).resolve(key).isEmpty())
        assertTrue(DeskRuns("workspace", "issuer", catalog.copy(paths = setOf(first.path))).resolve(key).isEmpty())
    }

    @Test fun ambiguousVersionsUnrelatedResourcesAndMixedGrantsAreNotSelectable() {
        val alias = first.copy(id = "other")
        val otherVersion = first.copy(id = "v2", version = "2")
        val isolated = second.copy(isolated = true)
        val index = runs(first, alias, otherVersion, BridgeResource.OFFICE, isolated)
        assertEquals(listOf(otherVersion), index.resources)
        assertNull(index.keyFor(first))
        assertNull(index.keyFor(otherVersion, alias))
        val compatible = runs(first, otherVersion)
        assertEquals(listOf(first, otherVersion), compatible.resolve(compatible.keyFor(first, otherVersion)))
        val isolatedIndex = DeskRuns("workspace", "issuer", catalog(isolated).copy(isolated = true))
        assertTrue(isolatedIndex.resolve(runs(second).keyFor(second)).isEmpty())
        assertEquals(listOf(isolated), isolatedIndex.resolve(isolatedIndex.keyFor(isolated)))
    }

    @Test fun malformedOrRepeatedSelectionFailsClosed() {
        val index = runs(first, second)
        val token = requireNotNull(index.keyFor(first))
        val state = ResearchDeskState()
        assertNull(index.keyFor(first, first))
        assertTrue(index.resolve("$token,$token").isEmpty())
        for (input in listOf(first.id, "$token,$token,$token", " $token", "$token,", first.assetId)) {
            state.restore(input)
            assertNull(state.checkpoint)
            assertTrue(index.resolve(input).isEmpty())
        }
    }

    @Test fun cachedDataMustBelongToTheExactRunAndProvenance() {
        val record = AssetRecord(first.assetId, AssetType.BACKTEST, first.module, first.title, first.version,
            "2026-12-13T00:00:00Z", "", emptyMap(), emptyList(), false, "", null, emptyMap(), null, null,
            emptyList(), emptyList(), curveSource = BridgeRunCurve(first, 52_079))
        assertTrue(first.matchesRun(record))
        assertFalse(first.matchesRun(record.copy(simulated = true)))
        assertFalse(first.matchesRun(record.copy(type = AssetType.RC_RESULT)))
        assertFalse(first.matchesRun(record.copy(version = "2")))
        assertFalse(first.matchesRun(record.copy(curveSource = BridgeRunCurve(second, 52_079))))
        assertFalse(first.matchesRun(record.copy(curveSource = null)))
    }
}
