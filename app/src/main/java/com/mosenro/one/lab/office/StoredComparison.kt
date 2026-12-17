package com.mosenro.one.lab.office

import com.mosenro.one.lab.integration.AssetRecord
import com.mosenro.one.lab.integration.BridgeCatalog
import com.mosenro.one.lab.integration.BridgeResource
import com.mosenro.one.lab.integration.ReadonlyCache
import com.mosenro.one.lab.objects.DropAction
import com.mosenro.one.lab.objects.ObjectKind
import com.mosenro.one.lab.objects.ObjectLayout
import com.mosenro.one.lab.objects.Provenance
import com.mosenro.one.lab.objects.SpatialObject
import com.mosenro.one.lab.objects.SyncMode
import com.mosenro.one.lab.workspace.WorkspaceStore
import java.time.Instant

// A file shortcut is local and short-lived. It grants no access to either experiment.
internal class ComparisonFocus(val workspace: String, val epoch: Int, val group: StoredComparison)

internal data class StoredComparison(
    val id: String, val shelf: String, private val issuer: String,
    private val members: List<SpatialObject>, val runs: List<BridgeResource>,
) {
    fun key(workspace: String, catalog: BridgeCatalog): String? =
        DeskRuns(workspace, issuer, catalog).keyFor(runs[0], runs[1])

    // Honour an explicit swap on the desk when re-entering the same pair. A different
    // pair (or a different workspace) cannot influence which original becomes primary.
    fun orderedFor(workspace: String, catalog: BridgeCatalog, selection: String?): StoredComparison {
        if (selection == null || DeskRuns(workspace, issuer, catalog).resolve(selection) != runs.reversed()) return this
        return copy(members = members.reversed(), runs = runs.reversed())
    }

    fun verified(index: Int, cache: ReadonlyCache): AssetRecord? {
        val run = runs[index]
        val record = cache.official(issuer, run)?.takeIf(run::matchesRun) ?: return null
        val stamp = members[index].reference.updatedAt ?: return record
        return record.takeIf { sameInstant(stamp, record.updatedAt) }
    }

    fun records(cache: ReadonlyCache): List<AssetRecord>? =
        runs.indices.map { verified(it, cache) ?: return null }
}

private fun sameInstant(old: String, current: String) =
    runCatching { Instant.parse(old) == Instant.parse(current) }.getOrDefault(false)

/** Bind the two particular objects, not a fresh search by title or the first two catalog entries.
 * A group in a folder can be studied in place. No implicit extraction, including from the bin. */
internal fun ObjectLayout.storedComparison(id: String, issuer: String, catalog: BridgeCatalog): StoredComparison? {
    if (catalog.isolated || issuer.isBlank()) return null
    val group = objects[id] ?: return null
    if (!group.isAssetGroup || group.isReportSet || group.closed || group.reference.provenance != Provenance.LOCAL) return null
    var cursor = id
    val seen = mutableSetOf(id)
    while (true) {
        val link = relationships[cursor] ?: break
        val parent = objects[link.parent] ?: return null
        if (!seen.add(parent.id) || link.action != DropAction.CONTAIN || parent.closed ||
            parent.kind != ObjectKind.FOLDER || parent.reference.provenance != Provenance.LOCAL) return null
        cursor = parent.id
    }
    val ids = children(id)
    if (ids.size != 2) return null
    val members = ids.map { child ->
        val item = objects[child] ?: return null
        if (relationships[child]?.action != DropAction.COMBINE || item.kind != ObjectKind.BACKTEST ||
            item.configPart != null || item.sync != SyncMode.LOCKED || item.closed) return null
        item
    }
    val runs = members.map { item ->
        val ref = item.reference
        if (ref.issuer != issuer || ref.provenance != Provenance.AUTHORIZED) return null
        val run = catalog.find(ref.module, ref.id, ref.version) ?: return null
        if (run.isolated || run.scope != "rc" || (ref.updatedAt != null && run.updatedAt != null &&
                !sameInstant(ref.updatedAt, run.updatedAt))) return null
        run
    }
    if (runs[0].module != runs[1].module ||
        runs[0].assetId == runs[1].assetId && runs[0].version == runs[1].version) return null
    return StoredComparison(id, relationships[id]?.parent ?: FILE_DESKTOP, issuer, members, runs)
}

internal fun WorkspaceStore.currentComparison(id: String): StoredComparison? {
    val catalog = enterprise.dailyDisplayDirectory() ?: return null
    val issuer = enterprise.access?.issuer ?: return null
    return objects.layout.storedComparison(id, issuer, catalog)
}

/** Read missing originals only on an explicit open/retry. The session may change while waiting. */
internal suspend fun WorkspaceStore.readComparison(group: StoredComparison, displayed: () -> Boolean) {
    val sync = enterprise
    val reader = sync.access ?: return
    val epoch = sync.authEpoch
    val catalog = sync.dailyDirectory() ?: return
    val owner = objects
    val workspace = workspaceId
    fun active() = displayed() && workspaceId == workspace && objects === owner && sync.access === reader &&
        sync.authEpoch == epoch && sync.catalog === catalog && currentComparison(group.id) == group
    for ((i, run) in group.runs.withIndex()) {
        if (!active() || sync.dailyDirectory() !== catalog) return
        if (readonly.official(reader.issuer, run) == null) sync.readOfficial(run, ::active)
        if (!active() || group.verified(i, readonly) == null) return
    }
}
