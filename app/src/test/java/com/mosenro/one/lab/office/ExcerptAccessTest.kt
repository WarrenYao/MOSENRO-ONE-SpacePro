package com.mosenro.one.lab.office

import com.mosenro.one.lab.integration.*
import com.mosenro.one.lab.objects.ObjectKind
import com.mosenro.one.lab.objects.SpatialObject
import org.junit.Assert.*
import org.junit.Test

class ExcerptAccessTest {
    private val issuer = "https://primary.example"
    private val rc = BridgeResource.RC125
    private val catalog = BridgeCatalog("revision", emptyList(), setOf(rc.scope), setOf(rc.path),
        candidates = listOf(rc))
    private val curve = BridgeRunCurve(rc, 52_079)
    private val pool = """[{'strategy_list': [{'factor_list': [('X', True, 1.0, 0)]}]}]"""
    private val record = AssetRecord(rc.assetId, AssetType.BACKTEST, rc.module, rc.title, rc.version,
        "2026-12-13T00:00:00Z", "", emptyMap(), emptyList(), false, "", null,
        mapOf("strategy_pool" to pool), null, null, emptyList(), emptyList(), curveSource = curve)
    private val views = requireNotNull(PoolViews.of(issuer, record))
    private val ref = record.reference(issuer)
    private val item = SpatialObject("part", ObjectKind.BACKTEST, "摘录", ref,
        configPart = views.key(views.selections().last()))

    @Test fun portableReferenceRequiresTheExactOriginalRecordEvenWithoutItsTimestamp() {
        val portable = item.copy(reference = ref.copy(updatedAt = null))
        assertEquals(1, catalog.verifiedExcerpt(issuer, item, record)?.factor)
        assertEquals(1, catalog.verifiedExcerpt(issuer, portable, record)?.factor)
        assertNull(catalog.verifiedExcerpt(issuer, portable, record.copy(updatedAt = "2026-12-14T00:00:00Z")))
        assertNull(catalog.verifiedExcerpt(issuer, item.copy(reference = ref.copy(version = "2")), record))
        assertNull(catalog.verifiedExcerpt(issuer, item.copy(reference = ref.copy(updatedAt = "different")), record))
        val changed = record.copy(parameters = mapOf("strategy_pool" to pool.replace("1.0", "1.00")))
        assertNull(catalog.verifiedExcerpt(issuer, item, changed))
        assertNull(catalog.verifiedExcerpt(issuer, portable, changed))
    }

    @Test fun closedMissingUnverifiedOrAmbiguousExcerptsCannotReopenTheParentRun() {
        assertNull(catalog.verifiedExcerpt(issuer, item, null))
        assertNull(catalog.verifiedExcerpt(issuer, item.copy(closed = true), record))
        assertNull(catalog.verifiedExcerpt(issuer, item.copy(configPart = "a".repeat(64)), record))
        assertNull(catalog.verifiedExcerpt("https://another.example", item, record))
        assertNull(catalog.verifiedExcerpt(issuer, item, record.copy(simulated = true)))
        for (directory in listOf(catalog.copy(paths = emptySet()), catalog.copy(isolated = true),
            catalog.copy(scopes = emptySet()), catalog.copy(candidates = listOf(rc, rc)))) {
            assertNull(directory.verifiedExcerpt(issuer, item, record))
        }
    }

    @Test fun readingTheConfigurationDoesNotImplyPermissionToReadTheCurve() {
        assertNotNull(catalog.verifiedExcerpt(issuer, item, record))
        assertFalse(curve.allowedBy(catalog))
        assertTrue(curve.allowedBy(catalog.copy(paths = setOf(rc.path, curve.path))))
    }
}
