package com.mosenro.one.lab.office

import android.os.Bundle
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import com.mosenro.one.lab.design.ChoiceStrip
import com.mosenro.one.lab.design.OfficeCard
import com.mosenro.one.lab.design.OfficeChoice
import com.mosenro.one.lab.design.OfficeDesign
import com.mosenro.one.lab.design.OfficeNumbers
import com.mosenro.one.lab.integration.cryptoHighlightPairs
import com.mosenro.one.lab.integration.AssetRecord
import com.mosenro.one.lab.integration.BridgeCatalog
import com.mosenro.one.lab.integration.BridgeResource
import com.mosenro.one.lab.integration.ENTERPRISE_WEB
import com.mosenro.one.lab.integration.OfficialCurveView
import com.mosenro.one.lab.integration.ReadonlyPreview
import com.mosenro.one.lab.integration.enterpriseWindowArgs
import com.mosenro.one.lab.integration.openEnterpriseObject
import com.mosenro.one.lab.integration.openNewEnterpriseInstance
import com.mosenro.one.lab.workspace.SmallButton
import com.mosenro.one.lab.workspace.WorkspaceStore
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.platform.containers.LocalSpatialNavigator
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

internal enum class ParameterView { SUMMARY, ALL, DIFFERENCES, POOL, CHANGES }

/** The fixed header and scrolling values share one grant-checked, ordered selection. */
internal class ResearchTable(
    val runs: DeskRuns,
    val selected: List<BridgeResource>,
    val records: List<AssetRecord>,
    private val state: ResearchDeskState,
    private val mode: DeskMode,
) {
    private val token = selected.firstOrNull()?.let { runs.keyFor(it, selected.getOrNull(1)) }
        ?.takeIf { mode != DeskMode.FACTOR && records.size == selected.size &&
            selected.indices.all { i -> selected[i].matchesRun(records[i]) } }
    private val binding = token?.let { ResearchPage.bind(it, mode, records) }
    val page get() = state.page?.takeIf { it.binding == binding && state.checkpoint == token }
    var view: ParameterView
        get() = page?.view ?: ParameterView.SUMMARY
        set(value) {
            if (token == null || binding == null) return
            state.navigate(token, if (value == ParameterView.SUMMARY) null else ResearchPage(binding, value))
        }

    fun browse(group: Int, strategy: Int) {
        if (token != null) page?.takeIf { it.view == ParameterView.POOL }?.let {
            state.navigate(token, it.copy(group = group, strategy = strategy))
        }
    }

    // Y is in the scrolling column's own coordinates. Never persist pixel offsets.
    val sections = mutableStateMapOf<Int, String>()
}

internal fun visibleSection(tops: Map<Int, String>, offset: Int): String? =
    tops.keys.filter { it <= offset }.maxOrNull()?.let(tops::get)

@Composable
internal fun rememberResearchTable(store: WorkspaceStore): ResearchTable? {
    val sync = store.enterprise
    val catalog = sync.dailyDisplayDirectory() ?: return null
    val issuer = sync.access?.issuer ?: return null
    val workspace = store.workspaceId
    val runs = remember(workspace, issuer, catalog) { DeskRuns(workspace, issuer, catalog) }
    val selected = runs.resolve(store.desk.research.checkpoint)
    val records = selected.mapNotNull { run -> store.readonly.official(issuer, run)?.takeIf(run::matchesRun) }
    val mode = store.desk.mode
    return remember(runs, sync.authEpoch, selected, records, mode) {
        ResearchTable(runs, selected, records, store.desk.research, mode)
    }
}

/** Sits outside the scrollable area, reserving its own space even when paging by a full viewport. */
@Composable
internal fun ComparisonHeading(table: ResearchTable, scroll: ScrollState) {
    Row(Modifier.fillMaxWidth().padding(end = 8.dp).background(PicoTheme.colorScheme.fillTertiary)
        .padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(OfficeDesign.gap),
        verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(0.7f)) {
            when (table.view) {
                ParameterView.POOL, ParameterView.CHANGES ->
                    SmallButton("返回配置摘要") { table.view = ParameterView.SUMMARY }
                ParameterView.ALL -> SmallButton("只看不同") { table.view = ParameterView.DIFFERENCES }
                else -> SmallButton("查看全部参数") { table.view = ParameterView.ALL }
            }
            val caption = when (table.view) {
                ParameterView.CHANGES -> remember(table, scroll) {
                    derivedStateOf { visibleSection(table.sections, scroll.value) }
                }.value
                ParameterView.POOL -> table.page?.let { "第 ${it.group} 组 · 策略 ${it.strategy}" }
                else -> null
            }
            caption?.let { Text(it, style = PicoTheme.typography.bodyMediumMultiline) }
        }
        for (record in if (table.view == ParameterView.POOL) table.records.take(1) else table.records) Text("${record.id} · v${record.version}", Modifier.weight(1f),
            style = PicoTheme.typography.titleSmall)
    }
}

/** Three views of one authorized selection. A change of mode must never submit a job. */
@Composable
internal fun ResearchDesk(store: WorkspaceStore, mode: DeskMode, pane: DeskPane,
                          table: ResearchTable?, scroll: ScrollState) {
    val sync = store.enterprise
    val catalog = sync.dailyDisplayDirectory()
    val reader = sync.access
    val scope = rememberCoroutineScope()
    val navigator = LocalSpatialNavigator.current
    val state = store.desk.research
    val workspace = store.workspaceId
    val session = store.objects
    val epoch = sync.authEpoch
    val title = when (mode) {
        DeskMode.FACTOR -> "因子逻辑"
        DeskMode.STRATEGY -> "策略与参数"
        DeskMode.BACKTEST -> "回测配置"
        else -> return
    }
    if (pane == DeskPane.CENTER && (table == null || table.view == ParameterView.SUMMARY)) Text(title, style = PicoTheme.typography.titleMedium)
    if (reader == null || catalog == null || table == null) {
        DailyNote(when {
            sync.authDenied -> "授权已失效，请重新连接。"
            sync.busy -> "正在读取…"
            else -> "同步企业目录后可查看已授权的科研内容。"
        })
        if (!sync.busy && pane == DeskPane.CENTER) DailyPage(store, "查看连接设置", OfficePage.CONNECTION)
        return
    }

    val issuer = reader.issuer
    val runs = table.runs
    val selected = table.selected
    val records = table.records
    fun ready() = sync.access === reader && sync.authEpoch == epoch && sync.dailyDirectory() === catalog &&
        store.workspaceId == workspace && store.objects === session && !sync.busy
    fun select(run: BridgeResource, peer: BridgeResource? = null) {
        val token = runs.keyFor(run, peer) ?: return
        if (!ready()) return
        if (token != state.checkpoint || records.size == selected.size) state.restore(token)
        scope.launch { store.loadDeskExperiment(token) }
    }

    if (catalog.isolated) Text("隔离测试 · 模拟数据")
    if (mode == DeskMode.FACTOR) {
        FactorAvailability(pane)
    } else {
        if (pane == DeskPane.LEFT) {
            if (mode == DeskMode.BACKTEST) Text("策略目录", style = PicoTheme.typography.titleSmall)
            DailyNote("当前未开放策略库。可按历史记录查看实验参数与结果。")
            Text("历史回测", style = PicoTheme.typography.titleSmall)
            if (!catalog.isolated && runs.resources.isNotEmpty()) DailyNote("数字货币 RC · A 股 RC 暂无读取授权")
        }
        if (pane == DeskPane.CENTER && table.view == ParameterView.SUMMARY) {
            DailyNote(if (mode == DeskMode.STRATEGY)
                "可查历史实验中的策略与因子配置。独立策略库、因子逻辑与分析尚未开放。"
            else "仅可查看历史配置。完整 RC 配置页、发起回测及进度查询未开放。")
        }
        val primary = selected.firstOrNull()
        if (runs.resources.isEmpty()) {
            Text("当前目录没有可读的历史回测。")
        } else if (pane == DeskPane.LEFT || primary == null) {
            if (state.checkpoint != null && primary == null) DailyNote("原选择与当前授权版本不符，请重新选择。")
            if (pane == DeskPane.CENTER && store.officeBreak.showing(DeskPane.LEFT.window)) {
                DailyNote("在左窗选择历史实验，可核对配置并比较结果。")
            } else if (pane == DeskPane.LEFT || pane == DeskPane.CENTER) {
                for (run in runs.resources) Column(
                    Modifier.fillMaxWidth(),
                    horizontalAlignment = if (pane == DeskPane.LEFT) Alignment.End else Alignment.Start,
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    OfficeChoice(run.label(), primary == run) { select(run) }
                    if (primary != null && runs.keyFor(primary, run) != null) {
                        val comparing = run == selected.getOrNull(1)
                        SmallButton(if (comparing) "退出比较" else "加入比较") {
                            select(primary, run.takeUnless { comparing })
                        }
                    }
                }
            } else DailyNote("选择历史回测后显示对应结果。")
        } else if (records.size != selected.size) {
            Text(selected.joinToString("  /  ") { it.label() })
            for (run in selected) sync.problem(run)?.let { DailyNote("${run.title} · $it") }
            SmallButton("读取所选版本", selected.none(sync::loading)) { select(primary, selected.getOrNull(1)) }
        } else {
            fun stillSelected() = ready() && selected == runs.resolve(state.checkpoint) &&
                selected.indices.all { store.readonly.official(issuer, selected[it]) === records[it] }
            if (pane == DeskPane.CENTER) {
                val canCompare = records.all { it.curveSource?.allowedBy(catalog) == true }
                val expanded = table.view != ParameterView.SUMMARY
                val fields = remember(records) { historicalFields(records.map { it.parameters }) }
                val pools = remember(issuer, records) { records.map { PoolViews.of(issuer, it) } }
                val first = pools.first()
                val second = pools.getOrNull(1)
                val changes = remember(pools) {
                    if (first != null && second != null && records[0].parameters["strategy_pool"] !=
                        records[1].parameters["strategy_pool"]) first.pool.compare(second.pool) else null
                }
                if (table.view == ParameterView.POOL) {
                    if (first == null) return DailyNote("原配置无法按组阅读。请返回摘要查看原文。")
                    PoolBrowser(store, issuer, records.first(), first, table, ::stillSelected)
                    return
                }
                if (table.view == ParameterView.CHANGES && changes != null) {
                    ChoiceStrip {
                        SmallButton("查看全部参数") { table.view = ParameterView.ALL }
                        if (first?.pool?.canBrowse == true) {
                            SmallButton("浏览主实验策略") { table.view = ParameterView.POOL }
                        }
                    }
                    PoolChanges(changes, records.map { it.id }, table)
                    return
                }
                var error by remember(table) { mutableStateOf(false) }
                if (!expanded) {
                    if (first?.pool?.canBrowse == true || records.size == 2) ChoiceStrip {
                        if (changes != null) SmallButton("定位子项") { table.view = ParameterView.CHANGES }
                        if (first?.pool?.canBrowse == true) {
                            SmallButton("浏览主实验策略") { table.view = ParameterView.POOL }
                        }
                        if (records.size == 2) for ((i, record) in records.withIndex()) {
                            SmallButton("提取 " + selected[i].label(), stillSelected() && session.grabbed == null) {
                                if (stillSelected() && session.grabbed == null) {
                                    val id = navigator.openEnterpriseObject(store, record, issuer)
                                    if (id != null && session.layout.visible(id)) store.desk.reveal(id)
                                    error = id == null
                                }
                            }
                        }
                    }
                    if (error) DailyNote("提取未完成，请核对当前工作区。")
                    if (records.size == 2) ComparisonGroupActions(store, issuer, records)
                }
                if (records.size == 2) ChoiceStrip {
                    if (changes != null && expanded) SmallButton("定位子项") { table.view = ParameterView.CHANGES }
                    SmallButton("大屏比较", canCompare && stillSelected()) {
                        if (stillSelected()) navigator.openWindowContainer(RESEARCH_FOCUS, workspace, Bundle().apply {
                            putString("workspace", workspace)
                            putString("origin", draftId(issuer))
                            putStringArray("pair", selected.map {
                                draftId(it.module, it.assetId, it.version, it.digest)
                            }.toTypedArray())
                        })
                    }
                    SmallButton("仅保留主实验") { select(primary) }
                    if (fields.isNotEmpty()) {
                        SmallButton(if (expanded) "收起完整参数" else "展开完整参数") {
                            table.view = if (expanded) ParameterView.SUMMARY else ParameterView.ALL
                        }
                        Text("${fields.count { it.different }} 项配置差异", Modifier.align(Alignment.CenterVertically),
                            style = PicoTheme.typography.titleSmall)
                    }
                }
                if (records.size == 2 && !canCompare) DailyNote("当前授权未包含两份曲线，可对照历史参数。")
                HistoricalParameters(records, fields, table.view, scroll)
            } else key(workspace, issuer, primary) {
                if (records.size == 2) Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    for (run in selected) OfficeChoice("查看 " + run.label(), primary == run) {
                        if (run != primary) select(run, primary)
                    }
                }
                val record = records.first()
                var failed by remember { mutableStateOf(false) }
                if (records.size != 2) Text(primary.label(), style = PicoTheme.typography.titleMedium)
                ChoiceStrip {
                    SmallButton("独立结果", session.grabbed == null) {
                        if (stillSelected()) failed = navigator.openEnterpriseObject(store, record, issuer) == null
                    }
                    SmallButton("再开一窗", session.grabbed == null) {
                        if (stillSelected()) failed = navigator.openNewEnterpriseInstance(store, record, issuer) == null
                    }
                }
                if (failed) DailyNote("未能提取结果，请稍后重试。")
                HistoricalResult(store, catalog, record)
            }
        }
    }
    if (pane == DeskPane.CENTER && catalog.webAvailable) {
        SmallButton(if (catalog.isolated) "打开隔离只读门户" else "打开企业只读门户") {
            if (ready()) navigator.openWindowContainer(ENTERPRISE_WEB, "$workspace:$issuer:bridge002",
                enterpriseWindowArgs(issuer, "bridge002", workspace))
        }
        DailyNote("只读门户可查阅授权内容，无法编辑配置或发起回测。")
    }
}

private fun BridgeResource.label() = "$assetId · v$version"

@Composable
private fun FactorAvailability(pane: DeskPane) {
    when (pane) {
        DeskPane.LEFT -> DailyNote("当前授权目录未提供因子。")
        DeskPane.CENTER -> DailyNote("计算逻辑、参数、分析及金融含义尚未开放。")
        DeskPane.RIGHT -> DailyNote("RC 因子分析结论与图表尚未开放。")
    }
}

internal data class HistoricalField(val name: String, val values: List<String?>) {
    val different = values.size == 2 && values[0] != values[1]

    // Keep the first difference visible when two serialized configurations share a long prefix.
    fun displayValues(compact: Boolean): List<String?> {
        if (!compact || !different) return values
        val left = values[0] ?: return values
        val right = values[1] ?: return values
        val prefix = left.commonPrefixWith(right)
        val start = maxOf(prefix.lastIndexOf('\n') + 1,
            if (prefix.codePointCount(0, prefix.length) > 16) prefix.offsetByCodePoints(prefix.length, -8) else 0)
        if (start == 0) return values
        return listOf("…" + left.substring(start), "…" + right.substring(start))
    }
}

internal fun historicalFields(parameters: List<Map<String, String>>): List<HistoricalField> =
    parameters.flatMap { it.keys }.distinct().filterNot { it == "正式运行" }
        .map { name -> HistoricalField(name, parameters.map { it[name] }) }
        .sortedByDescending { it.different }

internal fun List<HistoricalField>.visibleParameters(view: ParameterView): List<HistoricalField> =
    if (view == ParameterView.ALL) this else filter { it.different }

// Never pin a field name over the next row, even after changing font scale or window width.
internal fun fieldLabelOffset(scroll: Int, rowTop: Int, rowHeight: Int, labelHeight: Int): Int =
    (scroll - rowTop).coerceIn(0, (rowHeight - labelHeight).coerceAtLeast(0))

@Composable
private fun HistoricalParameters(records: List<AssetRecord>, fields: List<HistoricalField>,
                                 view: ParameterView, scroll: ScrollState) {
    val compact = records.size == 2 && view == ParameterView.SUMMARY && fields.isNotEmpty()
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(OfficeDesign.gap)) {
        for (record in records) OfficeCard(Modifier.weight(1f)) {
            Text("${record.id} · v${record.version}", style = PicoTheme.typography.titleSmall)
            if (record.summary.isNotBlank()) Text(record.summary, style = PicoTheme.typography.bodyMediumMultiline,
                maxLines = if (compact) 2 else Int.MAX_VALUE, overflow = TextOverflow.Ellipsis)
            record.parameters["正式运行"]?.let { DailyNote("运行编号 · $it") }
            DailyNote("策略版本 · ${record.strategyVersion ?: "未提供"}")
            DailyNote("${record.rangeStart ?: "未提供"} — ${record.rangeEnd ?: "未提供"} UTC")
            DailyNote("更新于 ${localDeskStamp(record.updatedAt)}")
        }
    }
    if (records.map { it.rangeStart to it.rangeEnd }.distinct().size > 1) {
        Text("两次实验的数据区间不同，原始区间保持不变。")
    }
    if (fields.isEmpty()) return DailyNote("来源未提供参数。")
    val visible = fields.visibleParameters(if (records.size == 1) ParameterView.ALL else view)
    if (visible.isEmpty()) return DailyNote("两份记录已提供的配置参数相同。")
    if (compact) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(OfficeDesign.gap)) {
        Text("差异摘录", Modifier.weight(0.7f), style = PicoTheme.typography.titleSmall)
        for (record in records) Text("${record.id} · v${record.version}", Modifier.weight(1f),
            style = PicoTheme.typography.titleSmall)
    } else if (records.size == 2) {
        Text(if (view == ParameterView.ALL) "原始配置" else "不同参数 · 完整原值",
            style = PicoTheme.typography.titleSmall)
    }
    val numberStyle = PicoTheme.typography.bodyMediumMultiline.copy(fontFeatureSettings = "tnum")
    // These rows remain direct children of the desk's single scrolling column. Their local
    // origins are independent of scroll. Move only the label during placement, never the data.
    for (field in visible) key(field.name) {
        var top by remember { mutableIntStateOf(0) }
        var height by remember { mutableIntStateOf(0) }
        var labelHeight by remember { mutableIntStateOf(0) }
        Row(Modifier.fillMaxWidth().onPlaced {
            top = it.positionInParent().y.roundToInt()
            height = it.size.height
        }, horizontalArrangement = Arrangement.spacedBy(OfficeDesign.gap)) {
            Text(if (field.different) "${field.name} · 不同" else field.name,
                modifier = Modifier.weight(0.7f).onSizeChanged { labelHeight = it.height }.offset {
                    IntOffset(0, fieldLabelOffset(scroll.value, top, height, labelHeight))
                }, color = if (field.different) PicoTheme.colorScheme.labelPrimary else PicoTheme.colorScheme.labelSecondary)
            for (value in field.displayValues(compact)) Text(value ?: "未提供", modifier = Modifier.weight(1f),
                style = numberStyle, maxLines = if (compact) 2 else Int.MAX_VALUE, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun HistoricalResult(store: WorkspaceStore, catalog: BridgeCatalog, record: AssetRecord) {
    // Keep the five official crypto metrics near the inward edge and above variable-height
    // chart content so loading a curve cannot push them out of the first viewport.
    Text("原始绩效", style = PicoTheme.typography.titleSmall)
    Column(Modifier.widthIn(max = 460.dp), verticalArrangement = Arrangement.spacedBy(OfficeDesign.gap)) {
        for (row in record.cryptoHighlightPairs().chunked(3)) {
            OfficeNumbers(row)
        }
    }
    val source = record.curveSource
    if (source != null && source.allowedBy(catalog)) OfficialCurveView(store.enterprise, source)
    else DailyNote("当前授权未包含资金曲线。")
    OfficeCard(Modifier.fillMaxWidth()) {
        Text("选币 / 选股", style = PicoTheme.typography.titleSmall)
        DailyNote("来源未提供明细。")
        Text("仓位管理", style = PicoTheme.typography.titleSmall)
        DailyNote("来源未提供仓位记录。")
    }
    ReadonlyPreview(record, condensed = true)
}
