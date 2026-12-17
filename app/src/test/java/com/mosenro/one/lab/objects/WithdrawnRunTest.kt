package com.mosenro.one.lab.objects

import com.mosenro.one.lab.integration.*
import org.junit.Assert.*
import org.junit.Test

class WithdrawnRunTest {
    @Test fun narrowingHidesRunWithoutRevokingOfficeOrClosingOtherIssuers() {
        val run = BridgeResource.RC125
        val task = BridgeResource.OFFICE
        val csv = "${run.path}/curve.csv"
        val before = BridgeCatalog("fixture", emptyList(), setOf("office","rc"),
            setOf(task.path, run.path, csv))
        val ref = ResourceRef(run.module, run.assetId, run.version, Provenance.AUTHORIZED, issuer = "lab")
        val noCurve = before.copy(paths = before.paths - csv)
        val after = noCurve.copy(paths = setOf(task.path))
        assertTrue(after.narrows(before))
        assertTrue(after.allows(task))
        assertFalse(after.allows(run))
        assertFalse(ref.withdrawnRun("lab", before, true))
        assertTrue(ref.withdrawnRun("lab", noCurve, true))
        assertFalse(ref.withdrawnRun("lab", noCurve, false))
        assertTrue(ref.withdrawnRun("lab", after, false))
        assertFalse(ref.withdrawnRun("another", after, true))
        assertFalse(ref.withdrawnRun("lab", null, true))
        assertFalse(ref.copy(module = task.module).withdrawnRun("lab", after, false))
    }

    @Test fun standaloneDirectoryRequiresExplicitPermissionAndPath() {
        val path = "/v1/data-center/datasets"
        val dep = BridgeCatalogModule("DEP-001", "directory", "serving", "fixed_resource_read")
        val catalog = BridgeCatalog("r2", listOf(dep), emptySet(), emptySet(), setOf(path))
        assertTrue(catalog.nativeLink(path))
        assertFalse(catalog.acceptanceAvailable)
        assertFalse(catalog.nativeLink("/v1/acceptance"))
        assertFalse(catalog.copy(legacyPaths = emptySet()).nativeLink(path))
        assertFalse(catalog.copy(modules = listOf(dep.copy(permission = null))).nativeLink(path))
        assertFalse(catalog.copy(modules = listOf(dep.copy(state = "offline"))).nativeLink(path))
        assertFalse(catalog.copy(isolated = true).nativeLink(path))
    }
}
