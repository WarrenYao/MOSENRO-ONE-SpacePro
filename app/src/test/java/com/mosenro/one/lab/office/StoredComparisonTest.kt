package com.mosenro.one.lab.office

import com.mosenro.one.lab.integration.*
import com.mosenro.one.lab.objects.*
import org.junit.Assert.*
import org.junit.Test

class StoredComparisonTest {
    private val issuer = "https://primary.example"
    private val other = "https://other.example"
    private val group = "comparison"
    private val sources = listOf(BridgeResource.RC125, BridgeResource.RC124)
    private val catalog = BridgeCatalog("revision", emptyList(), setOf("rc"), sources.map { it.path }.toSet(),
        candidates = sources)
    private val records = sources.map { source ->
        AssetRecord(source.assetId, AssetType.BACKTEST, source.module, source.title, source.version,
            "2026-01-19T10:00:00Z", "", emptyMap(), emptyList(), false, "", null, emptyMap(), null, null,
            emptyList(), emptyList(), curveSource = BridgeRunCurve(source, 52_079))
    }
    private val members = records.mapIndexed { n, record ->
        SpatialObject("result$n", ObjectKind.BACKTEST, record.title, record.reference(issuer))
    }
    private val first = members.first()
    private val second = members.last()
    private val layout = ObjectLayout.initial().let { base ->
        val desk = base.copy(objects = base.objects + members.associateBy { it.id },
            poses = base.poses + members.associate { it.id to ObjectPose(0f, 1f, -2f) })
        // Drop onto the second result. The target goes first, unlike both catalog and object order.
        desk.move(first.id, second.id)
    }

    private fun ObjectLayout.move(id: String, target: String) =
        requireNotNull(ObjectRules.drop(this, id, target, poses.getValue(id), { group }))

    private fun replace(vararg items: SpatialObject) =
        layout.copy(objects = layout.objects + items.associateBy { it.id })

    private fun cache() = ReadonlyCache().also { cache -> records.forEach { cache.put(issuer, it) } }

    @Test fun filedGroupReopensInMemberOrderWithoutExtractingItsChildrenOrDownloadingCurves() {
        val filed = layout.move(group, ObjectKind.FOLDER.name)
        val stored = requireNotNull(filed.storedComparison(group, issuer, catalog))
        assertEquals(ObjectKind.FOLDER.name, stored.shelf)
        assertEquals(listOf(second.id, first.id), filed.children(group))
        assertEquals(sources.reversed(), stored.runs)
        assertEquals(records.reversed(), stored.records(cache()))
        val runs = DeskRuns("desk", issuer, catalog)
        val key = requireNotNull(stored.key("desk", catalog))
        assertEquals(runs.keyFor(sources.last(), sources.first()), key)
        assertEquals(stored.runs, runs.resolve(key))
        assertTrue(DeskRuns("another", issuer, catalog).resolve(key).isEmpty())
        assertEquals(ObjectKind.FOLDER.name, filed.relationships[group]?.parent)
    }

    @Test fun explicitSwapAppliesOnlyToThisWorkspaceAndDoesNotRewriteTheStoredOrder() {
        val stored = requireNotNull(layout.storedComparison(group, issuer, catalog))
        val key = DeskRuns("desk", issuer, catalog).keyFor(sources.first(), sources.last())
        val view = stored.orderedFor("desk", catalog, key)
        assertEquals(key, view.key("desk", catalog))
        assertEquals(records, view.records(cache()))
        assertSame(stored, stored.orderedFor("other", catalog, key))
        assertSame(stored, stored.orderedFor("desk", catalog, null))
        assertEquals(records.reversed(), stored.records(cache()))
    }

    @Test fun nestedFolderRejectsClosedOrBrokenAncestorsAndDoesNotSearchForOtherInstances() {
        val folder = layout.objects.getValue(ObjectKind.FOLDER.name)
        val outer = folder.copy(id = "outer", reference = folder.reference.copy(id = "outer"))
        val extra = first.copy(id = "otherLocalInstance")
        val desk = replace(outer, extra).copy(poses = layout.poses +
            mapOf(outer.id to ObjectPose(1f, 1f, -2f), extra.id to ObjectPose(-1f, 1f, -2f)))
        val nested = desk.move(group, folder.id).move(folder.id, outer.id)
        val stored = requireNotNull(nested.storedComparison(group, issuer, catalog))
        assertEquals(folder.id, stored.shelf)
        assertEquals(records.reversed(), stored.records(cache()))
        val hidden = nested.copy(objects = nested.objects + (outer.id to outer.copy(closed = true)))
        assertNull(hidden.storedComparison(group, issuer, catalog))
        val cycle = nested.copy(relationships = nested.relationships + (outer.id to nested.relationships.getValue(group)))
        assertNull(cycle.storedComparison(group, issuer, catalog))
        val missing = nested.copy(objects = nested.objects - first.id)
        assertNull(missing.storedComparison(group, issuer, catalog))
    }

    @Test fun portableAndEquivalentInstantsAreAcceptedButDifferentOrInvalidInstantsAreNot() {
        val portable = first.copy(reference = first.reference.copy(updatedAt = null))
        val offset = second.copy(reference = second.reference.copy(updatedAt = "2026-01-19T18:00:00+08:00"))
        val stored = requireNotNull(replace(portable, offset).storedComparison(group, issuer, catalog))
        assertEquals(records.reversed(), stored.records(cache()))
        for (stamp in listOf("2026-01-19T10:00:00.001Z", "unparseable")) {
            val changed = second.copy(reference = second.reference.copy(updatedAt = stamp))
            assertNull(replace(portable, changed).storedComparison(group, issuer, catalog)?.records(cache()))
        }
        fun stamped(time: String) = catalog.copy(candidates = listOf(sources.first(), sources.last().copy(updatedAt = time)))
        assertNotNull(layout.storedComparison(group, issuer, stamped("2026-01-19T18:00:00+08:00")))
        assertNull(layout.storedComparison(group, issuer, stamped("2026-01-19T10:00:01Z")))
    }

    @Test fun cacheMustStillContainBothAuthenticRunsOnEveryRead() {
        val stored = requireNotNull(layout.storedComparison(group, issuer, catalog))
        val cache = ReadonlyCache()
        cache.put(issuer, records.first())
        val b = records.last()
        cache.put(other, b)
        assertNull(stored.records(cache))
        for (invalid in listOf(b.copy(simulated = true), b.copy(version = "2"), b.copy(type = AssetType.RC_RESULT),
            b.copy(curveSource = null), b.copy(curveSource = records.first().curveSource),
            b.copy(updatedAt = "2026-01-19T10:00:01Z"))) {
            cache.put(issuer, invalid)
            assertNull(stored.records(cache))
        }
        cache.put(issuer, b)
        assertEquals(records.reversed(), stored.records(cache))
        cache.clear()
        assertNull(stored.records(cache))
    }

    @Test fun wrongIssuerRevokedOrAmbiguousDirectoryCannotResolveOrMintAnotherDeskKey() {
        val stored = requireNotNull(layout.storedComparison(group, issuer, catalog))
        assertNull(layout.storedComparison(group, other, catalog))
        for (changed in listOf(catalog.copy(scopes = emptySet()), catalog.copy(isolated = true),
            catalog.copy(paths = setOf(sources.first().path)), catalog.copy(candidates = sources + sources.first()))) {
            assertNull(layout.storedComparison(group, issuer, changed))
            assertNull(stored.key("desk", changed))
        }
    }

    @Test fun ignoredClosedSplitOrNonComparisonGroupsCannotReopen() {
        val parent = layout.objects.getValue(group)
        val ignored = layout.move(group, ObjectKind.BIN.name)
        assertNull(ignored.storedComparison(group, issuer, catalog))
        val restored = requireNotNull(ObjectRules.extract(ignored, group, true))
        assertEquals(sources.reversed(), restored.storedComparison(group, issuer, catalog)?.runs)
        assertNull(replace(parent.copy(closed = true)).storedComparison(group, issuer, catalog))
        assertNull(requireNotNull(ObjectRules.split(layout, group)).storedComparison(group, issuer, catalog))
        val reports = parent.copy(reference = parent.reference.copy(module = "workspace.reports"))
        assertNull(replace(reports).storedComparison(group, issuer, catalog))
        assertNull(layout.storedComparison(first.id, issuer, catalog))
    }

    @Test fun onlyTwoDifferentCompleteLockedResultsFromThisSourceMayParticipate() {
        val ref = first.reference
        for (bad in listOf(first.copy(closed = true), first.copy(sync = SyncMode.LIVE),
            first.copy(kind = ObjectKind.RC_RESULT), first.copy(configPart = "a".repeat(64)),
            first.copy(reference = second.reference), first.copy(reference = ref.copy(issuer = other)),
            first.copy(reference = ref.copy(provenance = Provenance.SIMULATED)),
            first.copy(reference = ref.copy(version = "2")))) {
            assertNull(replace(bad).storedComparison(group, issuer, catalog))
        }
        val missing = layout.copy(relationships = layout.relationships - first.id)
        assertNull(missing.storedComparison(group, issuer, catalog))
        val extra = replace(first.copy(id = "duplicate")).copy(
            relationships = layout.relationships + ("duplicate" to layout.relationships.getValue(first.id)))
        assertNull(extra.storedComparison(group, issuer, catalog))
    }
}
