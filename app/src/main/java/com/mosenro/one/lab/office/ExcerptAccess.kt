package com.mosenro.one.lab.office

import com.mosenro.one.lab.integration.AssetRecord
import com.mosenro.one.lab.integration.BridgeCatalog
import com.mosenro.one.lab.integration.reference
import com.mosenro.one.lab.objects.ObjectKind
import com.mosenro.one.lab.objects.SpatialObject
import com.mosenro.one.lab.objects.SyncMode
import com.mosenro.one.lab.workspace.WorkspaceStore

/** The saved fingerprint selects a view of one specific pool. Even a fresh result with the
 * same asset ID and version cannot substitute for the original term if the pool changed. */
internal fun BridgeCatalog.verifiedExcerpt(
    issuer: String, item: SpatialObject, record: AssetRecord?,
): PoolSelection? {
    val key = item.configPart ?: return null
    if (item.closed || item.kind != ObjectKind.BACKTEST || item.sync != SyncMode.LOCKED ||
        issuer.isBlank() || record == null || record.task != null) return null
    val ref = item.reference
    // Portable workspaces omit the original timestamp. The pool seal still includes it.
    if (ref.copy(updatedAt = ref.updatedAt ?: record.updatedAt) != record.reference(issuer)) return null
    val source = find(ref.module, ref.id, ref.version) ?: return null
    if (source.isolated != isolated || !source.matchesRun(record)) return null
    return PoolViews.of(issuer, record)?.find(key)
}

/** Re-read the active session and cache at the point of an action, including after a GET. */
internal fun WorkspaceStore.excerptReady(item: SpatialObject, requireCurve: Boolean = false): Boolean {
    val catalog = enterprise.dailyDirectory() ?: return false
    val issuer = enterprise.access?.issuer ?: return false
    val current = objects.layout.objects[item.id] ?: return false
    if (current.reference != item.reference || current.configPart != item.configPart) return false
    val record = readonly.preview(current.reference) ?: return false
    if (catalog.verifiedExcerpt(issuer, current, record) == null) return false
    return !requireCurve || record.curveSource?.allowedBy(catalog) == true
}
