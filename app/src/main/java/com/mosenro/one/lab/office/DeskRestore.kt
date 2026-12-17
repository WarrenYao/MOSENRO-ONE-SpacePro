package com.mosenro.one.lab.office

import com.mosenro.one.lab.integration.AssetRecord
import com.mosenro.one.lab.integration.BridgeCatalog
import com.mosenro.one.lab.integration.BridgeResource
import com.mosenro.one.lab.integration.BridgeRunCurve
import com.mosenro.one.lab.integration.CurveBookmark
import com.mosenro.one.lab.integration.CurveReader

/**
 * In SDK 6.3.4 placement runs synchronously inside openWindowContainer. Its context only
 * lists existing Planars. Keep the original detail tag and saved side for this call alone.
 * A late callback or a missing parent falls back to system placement, never another detail.
 */
internal class ChartPlacement {
    data class Anchor(val tag: String, val left: Boolean)

    private val opening = ThreadLocal<Anchor>()
    val current: Anchor? get() = opening.get()

    fun open(tag: String, left: Boolean, dispatch: () -> Unit) {
        val previous = current
        opening.set(Anchor(tag, left))
        try {
            dispatch()
        } finally {
            if (previous == null) opening.remove() else opening.set(previous)
        }
    }
}

// For one-window restore leave the rest of the desk alone. A complete restore must
// also wait for the side windows that were intentionally closed to disappear.
internal fun DeskSnapshot.hasMounted(requested: Set<DeskHandle>, expectedSides: Set<DeskPane>?) =
    (expectedSides == null || sides == expectedSides) && windows.containsAll(requested)

internal fun DeskHandle.comparisonRuns(issuer: String, catalog: BridgeCatalog): List<BridgeResource>? {
    if (content != DeskContent.COMPARISON || key != draftId(issuer)) return null
    val runs = pairKey?.split(',')?.map { key ->
        catalog.resources.singleOrNull {
            it.scope == "rc" && it.isolated == catalog.isolated &&
                draftId(it.module, it.assetId, it.version, it.digest) == key
        } ?: return null
    } ?: return null
    return runs.takeIf { it.size == 2 && it[0] != it[1] }
}

// Reading the result's JSON does not establish access to the separate curve file.
internal fun BridgeResource.restorableCurve(catalog: BridgeCatalog, record: AssetRecord?): BridgeRunCurve? {
    if (record == null || isolated != catalog.isolated || !matchesRun(record)) return null
    return record.curveSource?.takeIf { it.allowedBy(catalog) }
}

// A plain local window legitimately has no reading state. An unresolved enterprise
// handle is different: it must never silently erase a previously saved manual view.
internal sealed interface DeskViewKey {
    data object Plain : DeskViewKey
    data class Report(val key: String) : DeskViewKey
    data class Chart(val reader: CurveReader, val key: String) : DeskViewKey
}

internal fun pinDeskViews(
    views: List<DeskViewKey?>,
    read: (String) -> ReadingMark?,
    chart: (String) -> String?,
): SavedViews? {
    val reports = mutableMapOf<String, ReadingMark>()
    val charts = mutableMapOf<String, CurveBookmark>()
    for (view in views) when (view) {
        null -> return null
        DeskViewKey.Plain -> Unit
        is DeskViewKey.Report -> reports[view.key] = read(view.key) ?: return null
        is DeskViewKey.Chart -> {
            val count = if (view.reader.instance == null) 2 else 1
            val raw = chart(view.key)
            val mark = CurveBookmark.decode(raw, count, aligned = true)
            if (raw != null && raw != mark.encode()) return null
            charts[view.key] = mark
        }
    }
    return SavedViews(reports, charts)
}
