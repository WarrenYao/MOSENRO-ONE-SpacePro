package com.mosenro.one.lab.integration

import java.security.MessageDigest
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** Hand-built, non-business records. No device, credentials, live service or recorded response required. */
class Bridge003Test {
    private val time = "2026-12-01T04:00:00Z"
    private val body = "# 隔离验证\n仅供测试。"

    private fun digest(text: String) = MessageDigest.getInstance("SHA-256").digest(text.toByteArray())
        .joinToString("") { "%02x".format(it.toInt() and 255) }

    private fun report(id: String = "LAB-R1") = JSONObject()
        .put("id", id).put("asset_id", id).put("version", "7").put("updated_at", time)
        .put("title", "隔离报告").put("type", "report").put("scope", "kotler")
        .put("actions", JSONArray(listOf("read"))).put("path", "/v2/reports/$id")
        .put("body_sha256", digest(body)).put("bytes", 300).put("sha256", digest("json"))

    private fun catalog(vararg entries: JSONObject): JSONObject {
        val json = JSONObject("""{
            "bridge_revision":"MOS-ONE-BRIDGE-002-r1", "resource_contract":"$BRIDGE_003",
            "modules":[
                {"id":"grok-kotler","state":"registered_active","permissions":"fixed_report_read","label":"隔离报告"},
                {"id":"lab-rc","id_source":"rc","state":"serving","permissions":"fixed_resource_read","label":"隔离科研"},
                {"id":"office","state":"serving","permissions":"fixed_resource_read","label":"隔离工作台"}
            ],
            "approved_scopes":["kotler","rc","office","events","lab.acceptance"],
            "v2_paths":["/v2/catalog","/v2/web/","/v2/events"],"v1_paths":["/v1/acceptance"]
        }""")
        json.put("resources", JSONArray(entries.toList()))
        entries.forEach {
            json.getJSONArray("v2_paths").put(it.getString("path"))
            it.optJSONObject("curve")?.let { csv -> json.getJSONArray("v2_paths").put(csv.getString("path")) }
        }
        return json
    }

    @Test fun officialV10RequiresAnExplicitRevisionAndExactGrants() {
        val json = catalog().put("bridge_revision", "MOS-ONE-BRIDGE-002-r2")
        json.remove("resource_contract")
        json.remove("resources")
        json.getJSONArray("v2_paths").put(BridgeResource.RC125.path).put("/v2/rc/runs/UNLISTED")
        val current = json.toBridgeCatalog()
        assertEquals(listOf(BridgeResource.RC125), current.resources)
        assertFalse(current.nativeLink("/v2/rc/runs/UNLISTED"))
        assertFalse(current.nativeLink(BridgeResource.RC125.path + "/curve.csv"))
        json.put("approved_scopes", JSONArray())
        assertTrue(json.toBridgeCatalog().resources.isEmpty())
        json.put("bridge_revision", "MOS-ONE-BRIDGE-002-r3")
        assertThrows(IllegalArgumentException::class.java) { json.toBridgeCatalog() }
    }

    @Test fun bridgeRequiresTheApprovedIssuerBeforeAnyNetworkRead() {
        val local = GatewayAddress("https://127.0.0.1:19342/")
        assertTrue(bridgeIssuerAllowed(true, local))
        assertFalse(bridgeIssuerAllowed(false, local))
        for (other in listOf("https://example.invalid", "https://127.0.0.1:19342/other",
            "https://127.0.0.1:19343", "https://127.0.0.1")) {
            val address = GatewayAddress(other)
            assertFalse(bridgeIssuerAllowed(true, address))
            assertFalse(bridgeIssuerAllowed(false, address))
            assertTrue(runCatching { GatewayReader(other, profile = GatewayProfile.BRIDGE) }.isFailure)
            assertEquals(address.issuer, GatewayReader(other, profile = GatewayProfile.DIRECTORY).issuer)
        }
    }

    @Test fun unpinnedResourcesAreConfinedToAnOptInLoopbackBuild() {
        val local = GatewayAddress("https://127.0.0.1:19342")
        assertTrue(isIsolatedBridge(true, local))
        assertFalse(isIsolatedBridge(false, local))
        assertFalse(isIsolatedBridge(true, GatewayAddress("https://127.0.0.1.example.org")))
        assertFalse(isIsolatedBridge(true, GatewayAddress("https://localhost:19342")))
        val manifest = catalog(report())
        assertTrue(manifest.toBridgeCatalog().resources.isEmpty())
        val active = manifest.toBridgeCatalog(isolated = true)
        val item = active.resources.single()
        assertTrue(item.isolated)
        assertEquals(item, active.find("bridge002.kotler", "LAB-R1", "7"))
        assertNull(active.find("bridge002.kotler", "LAB-R1", "8"))
        assertNull(active.find("bridge002.baw", "LAB-R1", "7"))
        assertTrue(active.nativeLink(item.path))
        assertTrue(active.nativeLink("/v1/acceptance"))
        assertFalse(active.nativeLink(item.path + "/curve.csv"))
        assertFalse(active.nativeLink("/v1/data-center/datasets"))
        assertFalse(active.nativeLink("/v2/web/"))
        assertFalse(active.allows(item.copy(version = "8")))
    }

    @Test fun directoryAdditionAndPermissionWithdrawalAreDifferent() {
        val initial = catalog(report()).toBridgeCatalog(true)
        val expanded = catalog(report(), report("LAB-R2")).toBridgeCatalog(true)
        assertFalse(expanded.narrows(initial))
        assertTrue(initial.narrows(expanded))
        assertTrue(catalog(report().put("sha256", digest("changed"))).toBridgeCatalog(true).narrows(initial))
        assertTrue(initial.copy(scopes = emptySet()).narrows(initial))
        assertTrue(initial.copy(paths = initial.paths - "/v2/web/").narrows(initial))
        assertTrue(initial.copy(legacyPaths = emptySet()).narrows(initial))
        assertFalse(initial.copy(scopes = emptySet()).allows(initial.resources.single()))
        assertFalse(initial.copy(paths = emptySet()).allows(initial.resources.single()))
    }

    @Test fun permissionsAndActionsCannotBeBroadenedByTheManifest() {
        fun denied(json: JSONObject) = assertTrue(json.toBridgeCatalog(true).resources.isEmpty())
        denied(catalog(report()).put("approved_scopes", JSONArray()))
        denied(catalog(report()).put("v2_paths", JSONArray()))
        denied(catalog(report().put("actions", JSONArray(listOf("read", "write")))))
        denied(catalog(report().put("scope", "unknown")))
        for ((name, value) in listOf("permissions" to "discovery_only", "state" to "unavailable", "id" to "another")) {
            val invalid = catalog(report())
            invalid.getJSONArray("modules").getJSONObject(0).put(name, value)
            denied(invalid)
        }
    }

    @Test fun rejectsAmbiguousAndMalformedEntries() {
        for (value in listOf("https://other.example/a", "/v2/reports/OTHER", "/v2/reports/../a",
            "/v2/reports/LAB-R1?file=private", "/v2/reports/LAB-R1%2F")) {
            assertThrows(IllegalArgumentException::class.java) {
                catalog(report().put("path", value)).toBridgeCatalog(true)
            }
        }
        for (bad in listOf(
            report().put("type", "task"), report().put("sha256", "invalid"),
            report().put("bytes", MAX_JSON_BYTES + 1), report().put("version", 2.5),
            report().put("version", "007"), report().put("version", 0), report().put("asset_id", "elsewhere"),
        )) assertThrows(IllegalArgumentException::class.java) { catalog(bad).toBridgeCatalog(true) }
        assertThrows(IllegalArgumentException::class.java) { catalog(report(), report()).toBridgeCatalog(true) }
        assertThrows(IllegalArgumentException::class.java) {
            catalog(report()).put("resource_contract", "unknown").toBridgeCatalog(true)
        }
    }

    @Test fun explicitReportSealsAndTheBodyAreValidatedIndependently() {
        val item = catalog(report()).toBridgeCatalog(true).resources.single()
        val seal = requireNotNull(item.json)
        seal.verify(digest("json"), 300)
        assertThrows(IllegalArgumentException::class.java) { seal.verify(digest("json"), 299) }
        assertThrows(IllegalArgumentException::class.java) { seal.verify(digest("wrong"), 300) }
        val data = JSONObject().put("id", item.id).put("number", 7).put("updatedAt", time)
            .put("taskId", "LAB-T").put("report_artifact_id", "LAB-A")
            .put("report_md", body).put("sha256", digest(body))
        val parsed = item.record(data)
        assertEquals(body, parsed.content)
        assertTrue(parsed.simulated)
        for ((name, value) in mapOf("id" to "another", "number" to "8", "sha256" to digest("tampered"),
            "report_md" to "$body!", "updatedAt" to "2026-12-01T04:00:01Z")) {
            assertThrows(IllegalArgumentException::class.java) { item.record(JSONObject(data.toString()).put(name, value)) }
        }
    }

    @Test fun dynamicTaskRequiresCurrentIdentityAndVersion() {
        val task = report("LAB-T").put("type", "task").put("scope", "office").put("path", "/v2/office/tasks/LAB-T")
        val item = catalog(task).toBridgeCatalog(true).resources.single()
        val data = JSONObject().put("id", "LAB-T").put("revision", 7).put("title", "测试")
            .put("brief", "隔离").put("updatedAt", time)
        assertEquals(7, item.task(data).revision)
        assertThrows(IllegalArgumentException::class.java) { item.task(data.put("revision", 6)) }
        assertThrows(IllegalArgumentException::class.java) { item.task(data.put("revision", 7).put("id", "LAB-X")) }
    }

    @Test fun isolatedCsvCanHaveDifferentLengthsAndOnlyAnApprovedAttachmentCanBeOpened() {
        val csv = "candle_begin_time,net_value,drawdown\n2026-01-01 00:00:00,1,0\n2026-01-02 00:00:00,1,0\n"
        val path = "/v2/rc/runs/LAB-RUN"
        val file = JSONObject().put("path", "$path/curve.csv").put("sha256", digest(csv))
            .put("bytes", csv.toByteArray().size).put("rows", 2)
        val grant = report("LAB-RUN").put("scope", "rc").put("type", "backtest")
            .put("asset_id", "LAB-A").put("path", path).put("curve", file)
        val active = catalog(grant).toBridgeCatalog(true)
        val source = BridgeRunCurve(active.resources.single(), 2)
        assertTrue(source.allowedBy(active))
        assertEquals(2, verifiedRcCurve(csv.toByteArray(), source).originalRows)
        assertFalse(source.allowedBy(active.copy(paths = active.paths - source.path)))
        assertFalse(active.copy(paths = active.paths - source.path).nativeLink(source.path))
        assertFalse(source.copy(rows = 3).allowedBy(active))
        assertThrows(IllegalArgumentException::class.java) { catalog(grant, JSONObject(grant.toString())
            .put("id", "LAB-OTHER").put("path", "/v2/rc/runs/LAB-OTHER")
            .put("curve", JSONObject(file.toString()).put("path", "/v2/rc/runs/LAB-OTHER/curve.csv")))
            .toBridgeCatalog(true) }
    }

    @Test fun v2FallbackPreservesOriginalApprovalAndCannotOverridePublishedFingerprints() {
        val existing = BridgeResource.KOTLER
        val manifest = catalog(report(existing.id))
        val legacy = JSONObject(manifest.toString()).apply { remove("resources"); remove("resource_contract") }
        assertEquals(listOf(existing), legacy.toBridgeCatalog().resources)
        assertThrows(IllegalArgumentException::class.java) {
            legacy.put("resource_contract", JSONObject.NULL).toBridgeCatalog()
        }
        assertThrows(IllegalArgumentException::class.java) { manifest.toBridgeCatalog() }
        val good = report(existing.id).put("version", existing.version).put("body_sha256", existing.digest)
        assertEquals(existing.digest, catalog(good).toBridgeCatalog().resources.single().digest)
    }
}
