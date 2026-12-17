package com.mosenro.one.lab.office

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.mosenro.one.lab.design.ChoiceStrip
import com.mosenro.one.lab.design.OfficeDesign
import com.mosenro.one.lab.integration.AssetRecord
import com.mosenro.one.lab.integration.BridgeCatalog
import com.mosenro.one.lab.integration.ReadonlyCache
import com.mosenro.one.lab.integration.reference
import com.mosenro.one.lab.objects.BacktestPair
import com.mosenro.one.lab.objects.backtestPair
import com.mosenro.one.lab.workspace.SmallButton
import com.mosenro.one.lab.workspace.WorkspaceStore
import com.pico.spatial.ui.platform.containers.LocalSpatialNavigator

// The pair can be filed even when the separate curve downloads are not authorised.
internal fun BridgeCatalog.canGroupRuns(issuer: String, records: List<AssetRecord>, cache: ReadonlyCache): Boolean {
    if (isolated || issuer.isBlank() || records.size != 2 ||
        records[0].id == records[1].id && records[0].version == records[1].version) return false
    return records.all { record ->
        val source = find(record.module, record.id, record.version) ?: return false
        !source.isolated && source.matchesRun(record) && cache.official(issuer, source) === record
    }
}

/** Both RC entry points act on the same authenticated result versions and local object graph. */
@Composable
internal fun ComparisonGroupActions(store: WorkspaceStore, issuer: String, records: List<AssetRecord>) {
    val sync = store.enterprise
    val reader = sync.access ?: return
    val catalog = sync.dailyDisplayDirectory() ?: return
    if (reader.issuer != issuer || !catalog.canGroupRuns(issuer, records, store.readonly)) return
    val nav = LocalSpatialNavigator.current
    val workspace = store.workspaceId
    val epoch = sync.authEpoch
    val session = store.objects
    val layout = session.layout
    val refs = records.map { it.reference(issuer) }
    val plan = layout.backtestPair(refs)
    fun matches(group: StoredComparison) = group.records(store.readonly)?.all { record ->
        records.any { it === record }
    } == true
    val focus = when (plan) {
        is BacktestPair.Grouped -> layout.storedComparison(plan.id, issuer, catalog)
        is BacktestPair.Blocked -> layout.objects.values.asSequence().filter { it.isAssetGroup && !it.isReportSet }
            .mapNotNull { layout.storedComparison(it.id, issuer, catalog) }
            .singleOrNull { it.shelf != FILE_DESKTOP && matches(it) }
        else -> null
    }?.takeIf { matches(it) }
    var failed by remember(session, epoch, records, layout) { mutableStateOf(false) }
    fun ready() = !store.desk.restoring && store.workspaceId == workspace && store.objects === session &&
        session.layout === layout && session.grabbed == null && sync.authEpoch == epoch &&
        sync.access === reader && sync.dailyDirectory() === catalog &&
        catalog.canGroupRuns(issuer, records, store.readonly)

    Column(verticalArrangement = Arrangement.spacedBy(OfficeDesign.gap)) {
        val message = when (plan) {
            is BacktestPair.Blocked -> if (focus != null) "比较组已收纳。可在文件夹内继续比较。" else plan.reason
            is BacktestPair.Grouped -> "已组成正式回测比较组，可整体移动或收纳。"
            is BacktestPair.Ready -> when (plan.missing.size) {
                0 -> "两份结果已独立放置。合并只改变本地布局。"
                1 -> "合并时将为 ${records[plan.missing.single()].id} 新建一份本地引用。"
                else -> "合并时将新建两份本地引用，保留原始版本。"
            }
        }
        DailyNote(if (failed) "本地布局未改变，请核对状态后重试。" else message)
        ChoiceStrip {
            when (plan) {
                is BacktestPair.Ready -> SmallButton("合并为正式空间比较组", ready()) {
                    if (ready()) failed = !session.combineBacktests(layout, refs.zip(records.map { it.title }))
                }
                is BacktestPair.Grouped -> {
                    if (!store.desk.itemsVisible && plan.id in store.desk.sheltered) {
                        SmallButton("显示比较组", ready()) {
                            if (ready()) store.desk.reveal(plan.id)
                        }
                    }
                    SmallButton("拆分正式比较组", ready()) {
                        if (ready()) {
                            session.split(plan.id)
                            failed = session.layout === layout
                        }
                    }
                }
                is BacktestPair.Blocked -> Unit
            }
            SmallButton(if (focus != null) "查看比较组" else "打开业务文件", ready()) {
                if (ready()) nav.officeAction(store, OfficeAction.Open(OfficePage.FILES),
                    focus?.let { ComparisonFocus(workspace, epoch, it) })
            }
        }
    }
}
