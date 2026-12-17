package com.mosenro.one.lab.integration

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class BridgeGrantsTest {
    private val item = BridgeResource("kotler", "LAB-REPORT-001", "测试", "LAB-REPORT-001",
        "0".repeat(64), "7", isolated = true)
    private val event = BridgeEvent("LAB-EVT-001", "fixture", "2026-12-01T04:00:00Z", item.id,
        "delivered", "fixture", null)
    private val grant = EventGrant(item.scope, item.id, item.version,
        "ea08fdbdd6a7c49c9f432d17f08e5b8ea9c5f7a398ba0aac7776ae1fed4533d0")
    private val catalog = BridgeCatalog("test", emptyList(), setOf("events", item.scope, "lab.acceptance"),
        setOf("/v2/events", item.path), setOf("/v1/acceptance"), listOf(item), BRIDGE_003, true,
        eventGrants = setOf(grant))

    @Test fun singlePropertyChangesAndUnknownSubjectsAreFilteredBeforeDeduplication() {
        assertEquals(grant.sha256, event.fingerprint())
        val foreign = listOf(event.copy(id = "LAB-X"), event.copy(subject = "LAB-OTHER"), event.copy(type = "other"),
            event.copy(source = "other"), event.copy(at = "2026-12-01T04:00:01Z"), event.copy(priority = ""),
            event.copy(state = "different"))
        assertTrue(catalog.authorizedEvents(foreign).isEmpty())
        assertEquals(listOf(event), catalog.authorizedEvents(foreign + event + event))
        assertFalse(projectionDigest("a", "bc") == projectionDigest("ab", "c"))
        assertFalse(projectionDigest(null) == projectionDigest(""))
    }

    @Test fun subjectVersionPathAndScopeRemainRequiredEvenWhenTheEventDigestMatches() {
        assertEquals(listOf(event), catalog.authorizedEvents(listOf(event)))
        val absent = listOf(
            catalog.copy(scopes = setOf("events")), catalog.copy(scopes = setOf(item.scope)),
            catalog.copy(paths = setOf("/v2/events")), catalog.copy(paths = setOf(item.path)),
            catalog.copy(eventGrants = emptySet()), catalog.copy(eventGrants = setOf(grant.copy(version = "8"))),
        )
        for (revoked in absent) {
            assertTrue(revoked.narrows(catalog))
            assertTrue(revoked.authorizedEvents(listOf(event)).isEmpty())
        }
        val changed = event.copy(subject = "LAB-OTHER")
        val mislabeled = catalog.copy(eventGrants = setOf(grant.copy(sha256 = changed.fingerprint())))
        assertTrue(mislabeled.authorizedEvents(listOf(changed)).isEmpty())
    }

    @Test fun candidateGrantCannotExpandTheApprovedEnterpriseEventSet() {
        val json = JSONObject("""{"event_grants":[{"scope":"kotler","id":"LAB-REPORT-001",
            "version":"7","sha256":"${grant.sha256}"}]}""")
        assertEquals(setOf(grant), json.eventGrants(true, BRIDGE_003))
        assertTrue(json.eventGrants(false, BRIDGE_003).isEmpty())
        assertEquals(6, json.eventGrants(false, null).size)
        assertTrue(catalog.copy(isolated = false).authorizedEvents(listOf(event)).isEmpty())
        val body = JSONObject("""{"events":[{"id":"LAB-EVT-001","subject_id":"LAB-REPORT-001",
            "type":"fixture","at":"2026-12-01T04:00:00Z","status":"delivered","source":"fixture"}]}""")
        assertEquals(listOf(event), body.toBridgeEvents(catalog))
    }

    @Test fun onlyTheOriginalIssuerWithoutARegisteredCatalogCanUseLegacyFallback() {
        assertTrue(allowLegacyOnly(404, false, ORIGINAL_BRIDGE_ISSUER))
        assertFalse(allowLegacyOnly(404, true, ORIGINAL_BRIDGE_ISSUER))
        assertFalse(allowLegacyOnly(404, false, projectionDigest("https://other.example")))
        for (code in listOf(301, 401, 403, 410, 503)) {
            assertFalse(allowLegacyOnly(code, false, ORIGINAL_BRIDGE_ISSUER))
        }
    }

    @Test fun v1RequiresExactGrantsAndVerifiedDatasetIdentity() {
        assertTrue(catalog.acceptanceAvailable)
        assertFalse(catalog.copy(legacyPaths = emptySet()).acceptanceAvailable)
        assertFalse(catalog.copy(scopes = setOf("events")).acceptanceAvailable)
        assertFalse(catalog.copy(isolated = false).acceptanceAvailable)
        val data = JSONObject("""{
            "data_center":{"datasets":[{"id":"LAB-DATA","name":"隔离测试集","market":"fixture",
             "frequency":"1d","source":"test","offset":"0m","coverage_verified":false,
             "current_version":{"id":"LAB-V1","published":"t","start":"t","end":"t"}}]},
            "rc_run":{"id":"LAB-RUN-001","kind":"fixture","status":"fixture","dataset":"LAB-DATA",
                      "framework":"LAB","created":"t","updated":"t","result_items":0},
            "rc_asset":{"id":"LAB-ASSET-001","version":1,"job":"LAB-RUN-001","dataset":"LAB-DATA",
                        "framework":"LAB","updated":"t","created":"t","kind":"fixture"},
            "office_task":{"id":"LAB-TASK-001","projectId":"LAB","revision":4,"updatedAt":"t","rounds":[]}
        }""").toBridgeAcceptance()
        data.requireApprovedProjection(true)
        assertThrows(IllegalArgumentException::class.java) { data.requireApprovedProjection(false) }
        val source = data.datasets.single()
        for (changed in listOf(data.copy(datasets = listOf(source.copy(id = "unapproved"))),
            data.copy(datasets = listOf(source, source)), data.copy(task = data.task.copy(id = "other")),
            data.copy(asset = data.asset.copy(version = "2")))) {
            assertThrows(IllegalArgumentException::class.java) { changed.requireApprovedProjection(true) }
        }
    }

    @Test fun removingOneComponentClosesTheAggregatePath() {
        val active = BridgeCatalog("test", listOf(BridgeCatalogModule("DEP-001", "数据", "serving", "fixed_resource_read")),
            setOf("office", "rc"), setOf(BridgeResource.RC125.path, BridgeResource.OFFICE.path),
            setOf("/v1/acceptance", "/v1/data-center/datasets"))
        assertTrue(active.acceptanceAvailable)
        assertFalse(active.copy(modules = emptyList()).acceptanceAvailable)
        assertFalse(active.copy(scopes = setOf("rc")).acceptanceAvailable)
        assertFalse(active.copy(legacyPaths = setOf("/v1/acceptance")).acceptanceAvailable)
        assertFalse(active.copy(paths = setOf(BridgeResource.RC125.path)).nativeLink("/v1/acceptance"))
    }
}
