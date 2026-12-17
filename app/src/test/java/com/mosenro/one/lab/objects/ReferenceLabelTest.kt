package com.mosenro.one.lab.objects

import com.mosenro.one.lab.integration.BridgeCatalog
import com.mosenro.one.lab.integration.BridgeResource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReferenceLabelTest {
    private val issuer = "https://test.example"
    private val resource = BridgeResource("rc", "TEST-RUN", "Test title", "TEST-ID", "fixture", "37")
    private val catalog = BridgeCatalog("test", emptyList(), setOf("rc"), setOf(resource.path), candidates = listOf(resource))
    private val ref = ResourceRef(resource.module, resource.assetId, resource.version, Provenance.AUTHORIZED,
        updatedAt = "2026-01-01T00:00:00Z", issuer = issuer)
    private val item = SpatialObject("local-object", ObjectKind.BACKTEST, resource.title, ref)

    @Test fun spaceCardHidesLockedVersionAndDateUntilRevalidated() {
        val online = item.referenceLabel(issuer, false, catalog, false)
        assertEquals("v37   ·   锁定   ·   2026-01-01", online.tileCaption("锁定"))
        for (state in listOf(
            item.referenceLabel(issuer, true, catalog, true),
            item.referenceLabel(null, false, catalog, true),
            item.referenceLabel(issuer, false, null, false),
        )) assertEquals("仅保留本地引用", state.tileCaption("锁定"))
    }

    @Test fun unavailableOrWrongVersionNeverExposesReferenceFieldsEvenWithCachedContent() {
        val masked = listOf(
            item.referenceLabel(null, false, catalog, true),
            item.referenceLabel("https://other.example", false, catalog, true),
            item.referenceLabel(issuer, true, catalog, true),
            item.referenceLabel(issuer, false, null, true),
            item.copy(reference = ref.copy(version = "38")).referenceLabel(issuer, false, catalog, true),
            item.copy(reference = ref.copy(issuer = null)).referenceLabel(issuer, false, catalog, true),
        )
        for (label in masked) {
            assertFalse(label.verified)
            assertEquals("仅保留本地引用", label.detail)
            assertEquals(label.name, label.reportHeading)
            for (reports in listOf(false, true)) {
                assertEquals(label.name, label.extractName(reports))
                assertEquals(label.name, label.memberDetail(reports))
            }
            assertFalse(listOf(item.title, item.id, ref.id, ref.module, ref.version, "38", issuer,
                requireNotNull(ref.updatedAt)).any { label.name.contains(it) })
        }
    }

    @Test fun localOrdinalsDistinguishOfflineMembersAndVerifiedLabelsReturnUnchanged() {
        val first = item.referenceLabel(null, false, null, false, 1)
        val second = item.referenceLabel(null, false, null, false, 2)
        assertEquals("引用 · 请连接原来源 · 1", first.extractName(false))
        assertEquals("引用 · 请连接原来源 · 2", second.extractName(true))
        val label = item.referenceLabel(issuer, false, catalog, false, 1)
        assertTrue(label.verified)
        assertEquals(item.title, label.name)
        assertEquals("v37   ·   2026-01-01T00:00:00Z", label.detail)
        assertEquals("TEST-ID v37", label.memberDetail(false))
        assertEquals("Test title v37", label.memberDetail(true))
        assertEquals("Test title · v37", label.reportHeading)
        assertEquals(ref.id, label.extractName(false))
        assertEquals(item.title, label.extractName(true))
    }

    @Test fun otherSourcesStillRequirePreviewAndLocalItemsStayVisible() {
        val other = item.copy(reference = ref.copy(module = "other", updatedAt = null))
        assertFalse(other.referenceLabel(issuer, false, catalog, false).verified)
        assertEquals("v37   ·   other", other.referenceLabel(issuer, false, null, true).detail)
        val local = item.copy(reference = ResourceRef("workspace", "local", "1", Provenance.LOCAL))
        assertEquals(local.title, local.referenceLabel(null, true, null, false, 3).name)
    }
}
