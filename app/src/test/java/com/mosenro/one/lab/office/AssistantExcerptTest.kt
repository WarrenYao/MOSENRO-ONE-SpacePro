package com.mosenro.one.lab.office

import com.mosenro.one.lab.integration.AssetRecord
import com.mosenro.one.lab.integration.AssetType
import com.mosenro.one.lab.integration.BridgeCatalog
import com.mosenro.one.lab.integration.BridgeResource
import com.mosenro.one.lab.integration.BridgeRunCurve
import com.mosenro.one.lab.integration.reference
import com.mosenro.one.lab.objects.ObjectKind
import com.mosenro.one.lab.objects.SpatialObject
import org.junit.Assert.*
import org.junit.Test

class AssistantExcerptTest {
    private val run = BridgeResource.RC125
    private val issuer = "issuer"
    private val catalog = BridgeCatalog("test", emptyList(), setOf("rc"), setOf(run.path), candidates = listOf(run))
    private val selection = AssistantSelection("space", issuer, 1, DeskMode.DAY, catalog, null, emptyMap())
    private val pool = "[{'strategy_list':[{'factor_list':[('private-term',1.0)]}]}]"
    private val result = AssetRecord(run.assetId, AssetType.BACKTEST, run.module, run.title, run.version,
        "2026-12-13T00:00:00Z", "", emptyMap(), emptyList(), false, "", null,
        mapOf("strategy_pool" to pool), null, null, emptyList(), emptyList(), curveSource = BridgeRunCurve(run, 52_079))
    private val views = requireNotNull(PoolViews.of(issuer, result))
    private val whole = SpatialObject("view", ObjectKind.BACKTEST, "stale-label", result.reference(issuer))
    private val strategy = whole.copy(id = "s", configPart = views.key(views.selections().first()))
    private val factor = whole.copy(id = "f", configPart = views.key(views.selections().last()))

    @Test fun twoExcerptsHaveDistinctContextButCanOnlyLinkToTheWholeExperiment() {
        val opened = catalog.detailsFor(issuer, listOf(strategy to result, factor to result))
        assertNull(catalog.detailFor(issuer, strategy, result))
        assertTrue(opened.whole.isEmpty())
        assertEquals(listOf("已开策略配置 1.1 · 所属回测 ${run.assetId} v${run.version}",
            "已开因子配置 1.1.1 · 所属回测 ${run.assetId} v${run.version}"), opened.lines())
        val source = selection.agendaSources(null, null, opened.whole, opened.excerpts.keys).single()
        assertTrue(source.label.contains("关联所属回测"))
        assertEquals(run, catalog.agendaResource(selection.workspace, issuer, source.key))
        val all = catalog.detailsFor(issuer, listOf(whole to result, strategy to result, factor to result))
        assertEquals(mapOf(run to result), all.whole)
        assertEquals(opened.lines(), all.lines())
        assertEquals(source, selection.agendaSources(null, null, all.whole, all.excerpts.keys).single())
        assertEquals(source.key, selection.agendaSources(null, null, all.whole).single().key)
    }

    @Test fun missingStaleAndRevokedExcerptsNeverFallBackToLocalTitlesOrTheFullRecord() {
        val changed = result.copy(parameters = mapOf("strategy_pool" to pool.replace("1.0", "2.0")))
        for (pending in listOf(
            catalog.detailsFor(issuer, listOf(factor to null)),
            catalog.detailsFor(issuer, listOf(factor to changed)),
            catalog.detailsFor("other", listOf(factor to result)),
            catalog.copy(paths = emptySet()).detailsFor(issuer, listOf(strategy to result)),
        )) {
            assertEquals(1, pending.pending)
            assertEquals(listOf("配置摘录待核验 · 1 个窗口，请先读取已保存的版本。"), pending.lines())
            assertTrue(selection.agendaSources(null, null, pending.whole, pending.excerpts.keys).isEmpty())
        }
        val closed = catalog.detailsFor(issuer, listOf(factor.copy(closed = true) to result))
        assertTrue(closed.lines().isEmpty())
        assertTrue(closed.whole.isEmpty())
    }
}
