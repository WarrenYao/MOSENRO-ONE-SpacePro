package com.mosenro.one.lab.showcase

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.mosenro.one.lab.design.ChoiceStrip
import com.mosenro.one.lab.design.OfficeCard
import com.mosenro.one.lab.design.OfficeChoice
import com.mosenro.one.lab.design.OfficeMaterial
import com.mosenro.one.lab.design.OfficeSurface
import com.mosenro.one.lab.design.OfficeTheme
import com.mosenro.one.lab.office.DailyNote
import com.mosenro.one.lab.office.DailyTitle
import com.mosenro.one.lab.workspace.SmallButton
import com.mosenro.one.lab.workspace.WorkspaceStore
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.design.TextField
import com.pico.spatial.ui.platform.containers.LocalSpatialNavigator

private val QUICK_MEMO_TAGS = listOf(
    "重点复核回撤",
    "提交投委会",
    "观察提权",
    "补样本外验证",
    "团队跟进执行",
    "晚间再审",
)

/**
 * Native 4K PICO Space Pro floating detail window supporting:
 * - Global Quotes (1-to-3 comparison)
 * - Backtest Runs (5 crypto / 4 A-share metrics, vertical equity+drawdown, 1-to-3 overlay, monthly heatmap, parameter plateau, allocation)
 * - RC 3-Tab Factor Knowledge Cards (Overview / Binning + Rank IC / Linked Strategies)
 * - Strategies, Layered Reports (with Perf vs Cost Experiment Ledger), Tasks/Projects/Decisions, Data Center
 * - Direct Interactive AI Employee Windows (voice delegation + quick task + approve deliverable)
 * - Permanent Notes tab + non-destructive inline Quick-Memo & Spatial Ink handwriting drawer
 */
@Composable
internal fun ShowcaseDetailWindow(
    store: WorkspaceStore,
    kind: String,
    id: String,
    initialTab: String?,
    floatingUid: String? = null,
    dragBanner: String? = null,
    isInline: Boolean = false,
    onClose: (() -> Unit)? = null,
) {
    val sc = store.showcase
    val data = ShowcaseRepository.dataset
    val nav = LocalSpatialNavigator.current
    val surface = OfficeSurface.REPORT
    val light = store.design.theme(surface) == OfficeTheme.LIGHT
    val accent = if (light) ShowcasePalette.tealDark else ShowcasePalette.teal

    var memoDrawerOpen by remember(kind, id) { mutableStateOf(false) }
    var activeTab by remember(kind, id, initialTab) {
        mutableStateOf(
            initialTab ?: when (kind) {
                "quote" -> "quote"
                "run" -> "overview"
                "factor" -> "factorCard"
                "strategy" -> "body"
                "report" -> "brief"
                "employee" -> "employee"
                "datacenter" -> "datacenter"
                else -> "body"
            }
        )
    }

    val title = remember(kind, id) { resolveShowcaseLabel(id).second }
    val noteCount = sc.noteCount(id)
    val followed = id in sc.followedIds

    OfficeMaterial(store.design, surface) {
        Column(Modifier.fillMaxSize().padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (!dragBanner.isNullOrBlank()) {
                Box(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                        .background(accent.copy(alpha = 0.20f))
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(dragBanner, style = PicoTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold), color = accent)
                }
            }
            // Top bar (zero +/- buttons — scaling is 100% two-hand pinch gesture!)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (isInline) {
                        SmallButton("‹ 返回") { onClose?.invoke() }
                    }
                    Text(title, Modifier.weight(1f), style = PicoTheme.typography.titleMedium, maxLines = 1)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (kind != "datacenter" && kind != "employee") {
                        SmallButton(if (followed) "已跟进 ✓" else "跟进") { sc.toggleFollow(id) }
                    }
                    if (!isInline) {
                        SmallButton("关闭") { onClose?.invoke() ?: nav.closeWindowContainer() }
                    }
                }
            }

            // Tab bar (except employee & datacenter)
            val tabs: List<Pair<String, String>> = when (kind) {
                "quote" -> listOf("行情走势" to "quote", "标的说明" to "body", notesTabLabel(noteCount) to "notes")
                "run" -> buildList {
                    val run = data.runs.firstOrNull { it.id == id }
                    add("概览" to "overview")
                    add("资金曲线" to "curve")
                    if (run?.monthlyReturns?.isNotEmpty() == true) add("月度热力" to "monthly")
                    if (run?.parameterStudy != null) add("参数平原" to "params")
                    if (run?.allocation != null) add("仓位成本" to "allocation")
                    add(notesTabLabel(noteCount) to "notes")
                }
                "factor" -> listOf("因子概览" to "factorCard", "因子分析" to "factorViz", "关联策略" to "factorStrategies", notesTabLabel(noteCount) to "notes")
                "strategy" -> buildList {
                    val s = data.strategies.firstOrNull { it.id == id }
                    val run = data.runs.firstOrNull { it.id == s?.runId }
                    add("策略逻辑" to "body")
                    add("资金曲线" to "curve")
                    if (run?.monthlyReturns?.isNotEmpty() == true) add("月度热力" to "monthly")
                    if (run?.parameterStudy != null) add("参数平原" to "params")
                    if (run?.allocation != null) add("仓位成本" to "allocation")
                    add(notesTabLabel(noteCount) to "notes")
                }
                "report" -> buildList {
                    val rep = data.reports.firstOrNull { it.id == id }
                    add("简报" to "brief")
                    add("完整报告" to "body")
                    if (rep?.ledger?.isNotEmpty() == true) add("实验台账" to "ledger")
                    add(notesTabLabel(noteCount) to "notes")
                }
                "task" -> listOf("详情" to "body", notesTabLabel(noteCount) to "notes")
                else -> emptyList()
            }
            if (tabs.isNotEmpty()) {
                ChoiceStrip {
                    tabs.forEach { (label, key) ->
                        OfficeChoice(label, activeTab == key) {
                            memoDrawerOpen = false
                            activeTab = key
                        }
                    }
                }
            }

            // Scrollable body
            Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (activeTab == "notes") {
                    ShowcaseNotesTab(sc, id)
                } else {
                    when (kind) {
                        "quote" -> {
                            val q = data.quotes.firstOrNull { it.id == id } ?: data.quotes.first()
                            if (activeTab == "quote") {
                                val peers = sc.quoteComparePeers[q.id].orEmpty().mapNotNull { pid -> data.quotes.firstOrNull { it.id == pid } }
                                val allShown = listOf(q) + peers
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    allShown.forEachIndexed { idx, qt ->
                                        val c = if (allShown.size == 1) (if (qt.up) accent else ShowcasePalette.amber) else ShowcasePalette.seriesColors[idx % 3]
                                        OfficeCard(Modifier.weight(1f)) {
                                            DailyNote("${qt.symbol} · ${qt.name}")
                                            Text("${qt.price} (${qt.change})", style = PicoTheme.typography.titleMedium, color = c)
                                            DailyNote("成交额 ${qt.volume} · ${qt.market}")
                                        }
                                    }
                                }
                                QuoteTrendCanvas(allShown, light, Modifier.fillMaxWidth().height(250.dp))
                                if (peers.isNotEmpty()) {
                                    ChoiceStrip {
                                        SmallButton("拆分单标的") { sc.clearQuotePeers(q.id) }
                                    }
                                }
                            } else {
                                OfficeCard(Modifier.fillMaxWidth()) {
                                    DailyTitle("${q.symbol} · ${q.name}")
                                    Text("市场：${q.market}\n最新价：${q.price}\n24H 涨跌：${q.change}\n成交额：${q.volume}")
                                }
                            }
                        }

                        "run" -> {
                            val run = data.runs.firstOrNull { it.id == id } ?: data.runs.first()
                            val peers = sc.runComparePeers[run.id].orEmpty().mapNotNull { pid -> data.runs.firstOrNull { it.id == pid } }
                            val allRuns = listOf(run) + peers
                            when (activeTab) {
                                "overview" -> {
                                    // Strict Crypto 5 metrics vs A-share 4 metrics (never fake Sharpe on A-share!)
                                    val keys = if (run.market == "ashare") listOf("累计收益", "年化收益", "最大回撤", "总手续费")
                                    else listOf("累积净值", "年化收益", "最大回撤", "夏普比率", "收益回撤比")
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        keys.forEach { k ->
                                            val c = when (k) {
                                                "年化收益" -> accent
                                                "最大回撤" -> ShowcasePalette.amber
                                                "夏普比率", "总手续费" -> ShowcasePalette.blue
                                                "收益回撤比" -> ShowcasePalette.lilac
                                                else -> PicoTheme.colorScheme.labelPrimary
                                            }
                                            OfficeCard(Modifier.weight(1f)) {
                                                DailyNote(k)
                                                Text(run.metrics[k] ?: "—", style = PicoTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), color = c)
                                            }
                                        }
                                    }
                                    DailyNote("最深回撤区间：${run.ddRange} · 框架 ${run.framework}")
                                    VerticalEquityDrawdownView(allRuns, light)
                                }
                                "curve" -> {
                                    RunKpiStrip(run, accent)
                                    VerticalEquityDrawdownView(allRuns, light)
                                    if (allRuns.size > 1) {
                                        MergedRunCompareTable(allRuns, accent)
                                    }
                                    if (peers.isNotEmpty()) {
                                        ChoiceStrip {
                                            SmallButton("结束多策略对比") { sc.clearRunPeers(run.id) }
                                        }
                                    }
                                    OfficeCard(Modifier.fillMaxWidth()) { Text(run.body) }
                                }
                                "monthly" -> MonthlyHeatmapView(run.monthlyReturns, run.market, light)
                                "params" -> run.parameterStudy?.let { ParameterPlateauView(it, light) }
                                "allocation" -> run.allocation?.let { alloc -> AllocationDashboard(alloc, accent) }
                            }
                        }

                        "factor" -> {
                            val f = data.factors.firstOrNull { it.id == id } ?: data.factors.first()
                            val fa = f.analysis
                            when (activeTab) {
                                "factorCard" -> {
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        listOf("因子类型" to fa.factorType, "排序与方向" to fa.direction, "核心表现" to fa.summary).forEach { (k, v) ->
                                            OfficeCard(Modifier.weight(1f)) {
                                                DailyNote(k)
                                                Text(v, style = PicoTheme.typography.bodyMedium, color = accent)
                                            }
                                        }
                                    }
                                    OfficeCard(Modifier.fillMaxWidth()) {
                                        DailyTitle("RC 因子知识卡")
                                        listOf(
                                            "数学定义" to fa.formula,
                                            "金融逻辑" to fa.meaning,
                                            "短 / 中 / 长周期表现" to fa.periodSummary,
                                            "升序 / 降序选标逻辑" to fa.sortLogic,
                                            "前置过滤与风控" to fa.filterNote,
                                            "单调性与多空收益" to "${fa.monotonicity} · 多空年化 ${fa.longShort}",
                                        ).forEach { (k, v) ->
                                            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                                Text(k, Modifier.weight(0.32f), color = accent, style = PicoTheme.typography.bodyMedium)
                                                Text(v, Modifier.weight(0.68f), style = PicoTheme.typography.bodyMedium)
                                            }
                                        }
                                    }
                                    OfficeCard(Modifier.fillMaxWidth()) {
                                        DailyTitle("回测影响与实战解读")
                                        StructuredReportView(f.body, accent)
                                    }
                                }
                                "factorViz" -> {
                                    var subView by remember(f.id) { mutableStateOf(if (fa.icSeries.isNotEmpty()) "ic" else "bins") }
                                    if (fa.icSeries.isNotEmpty()) {
                                        ChoiceStrip {
                                            OfficeChoice("分组净值", subView == "bins") { subView = "bins" }
                                            OfficeChoice("Rank IC 评价", subView == "ic") { subView = "ic" }
                                        }
                                    }
                                    if (subView == "ic" && fa.icSeries.isNotEmpty()) RankIcChart(fa, light, Modifier.fillMaxWidth())
                                    else FactorQuantileChart(fa, light, Modifier.fillMaxWidth())
                                }
                                "factorStrategies" -> {
                                    val linked = data.strategies.filter { it.id in fa.usedInStrategies }
                                    DailyTitle("应用该因子的策略（${linked.size}）")
                                    linked.forEach { s ->
                                        OfficeCard(Modifier.fillMaxWidth().clickable { sc.openDetail(nav, "strategy", s.id) }) {
                                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                                Column(Modifier.weight(1f)) {
                                                    Text(s.title, style = PicoTheme.typography.titleSmall)
                                                    DailyNote(s.info)
                                                }
                                                SmallButton("打开策略 ›") { sc.openDetail(nav, "strategy", s.id) }
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        "strategy" -> {
                            val s = data.strategies.firstOrNull { it.id == id } ?: data.strategies.first()
                            val linkedRun = data.runs.firstOrNull { it.id == s.runId } ?: data.runs.first()
                            val peers = sc.runComparePeers[linkedRun.id].orEmpty().mapNotNull { pid -> data.runs.firstOrNull { it.id == pid } }
                            val allRuns = listOf(linkedRun) + peers
                            when (activeTab) {
                                "curve" -> {
                                    RunKpiStrip(linkedRun, accent)
                                    VerticalEquityDrawdownView(allRuns, light)
                                    if (allRuns.size > 1) {
                                        MergedRunCompareTable(allRuns, accent)
                                    }
                                    if (peers.isNotEmpty()) {
                                        ChoiceStrip {
                                            SmallButton("结束多策略对比") { sc.clearRunPeers(linkedRun.id) }
                                        }
                                    }
                                }
                                "monthly" -> MonthlyHeatmapView(linkedRun.monthlyReturns, linkedRun.market, light)
                                "params" -> linkedRun.parameterStudy?.let { ParameterPlateauView(it, light) }
                                "allocation" -> linkedRun.allocation?.let { alloc -> AllocationDashboard(alloc, accent) }
                                else -> {
                                    RunKpiStrip(linkedRun, accent)
                                    OfficeCard(Modifier.fillMaxWidth()) {
                                        DailyTitle(s.title)
                                        DailyNote("${s.info} · 最深回撤区间 ${linkedRun.ddRange}")
                                        StructuredReportView(s.body, accent)
                                    }
                                }
                            }
                        }

                        "report" -> {
                            val rep = data.reports.firstOrNull { it.id == id } ?: data.reports.first()
                            when (activeTab) {
                                "brief" -> OfficeCard(Modifier.fillMaxWidth()) {
                                    DailyTitle("${rep.author} · ${rep.time}")
                                    StructuredReportView(rep.brief, accent)
                                }
                                "body" -> OfficeCard(Modifier.fillMaxWidth()) {
                                    DailyTitle("${rep.title} · ${rep.author}")
                                    StructuredReportView(rep.body, accent)
                                }
                                "ledger" -> {
                                    var costView by remember(rep.id) { mutableStateOf(false) }
                                    ChoiceStrip {
                                        OfficeChoice("原生五项绩效", !costView) { costView = false }
                                        OfficeChoice("实验成本表", costView) { costView = true }
                                    }
                                    rep.ledger.forEach { entry ->
                                        OfficeCard(Modifier.fillMaxWidth().clickable { sc.openDetail(nav, "run", entry.linkedRunId, tab = "curve") }) {
                                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                                Column(Modifier.weight(1.2f)) {
                                                    Text(entry.label, style = PicoTheme.typography.titleSmall)
                                                    DailyNote(entry.interval)
                                                }
                                                if (costView) {
                                                    Text("成交额 ${entry.turnover} · 手续费 ${entry.fees} · 资金费 ${entry.funding}",
                                                        Modifier.weight(1.5f), style = PicoTheme.typography.bodySmall, color = ShowcasePalette.blue)
                                                } else {
                                                    Text("净值 ${entry.net} · 年化 ${entry.annual} · 回撤 ${entry.maxDd} · 夏普 ${entry.sharpe} · 比 ${entry.calmar}",
                                                        Modifier.weight(1.6f), style = PicoTheme.typography.bodySmall, color = accent)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        "employee" -> {
                            val emp = data.employees.firstOrNull { it.id == id } ?: data.employees.first()
                            ShowcaseEmployeeBody(store, emp, accent)
                        }

                        "datacenter" -> {
                            DailyTitle("企业数据中心 · 实时更新状态一览")
                            data.dataFeeds.forEach { feed ->
                                OfficeCard(Modifier.fillMaxWidth()) {
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                        Column(Modifier.weight(1.3f)) {
                                            Text(feed.name, style = PicoTheme.typography.titleSmall)
                                            DailyNote("${feed.market} · ${feed.updated}")
                                        }
                                        Text(feed.status, color = accent, style = PicoTheme.typography.bodyMedium)
                                    }
                                }
                            }
                        }

                        "task" -> {
                            val item = (data.tasks + data.projects + data.decisions).firstOrNull { it.id == id } ?: data.tasks.first()
                            val done = sc.doneTasks[item.id] == true
                            OfficeCard(Modifier.fillMaxWidth()) {
                                DailyTitle(item.title)
                                DailyNote(item.info)
                                Text(item.body)
                            }
                            SmallButton(if (done) "已完成 ✓（点击撤销）" else "标记完成") { sc.toggleDone(item.id) }
                        }
                    }
                }
            }

            // Inline non-destructive Quick-Memo & Spatial Ink Drawer (overlays bottom without losing your chart!)
            if (memoDrawerOpen && activeTab != "notes" && kind != "datacenter" && kind != "employee") {
                OfficeCard(Modifier.fillMaxWidth()) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("手写与批注", style = PicoTheme.typography.titleSmall, color = accent)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            SmallButton("全部备注") { memoDrawerOpen = false; activeTab = "notes" }
                            SmallButton("收起") { memoDrawerOpen = false }
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        SpatialInkPad(
                            onSave = { strokes ->
                                sc.addInkSketch(id, strokes)
                                memoDrawerOpen = false
                            },
                            modifier = Modifier.weight(1.1f),
                            heightDp = 138,
                        )
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            DailyNote("一键快捷批注：")
                            ChoiceStrip {
                                QUICK_MEMO_TAGS.forEach { tag ->
                                    SmallButton(tag) {
                                        sc.addTextNote(id, tag)
                                        memoDrawerOpen = false
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Clean Footer strip (no duplicate Follow button!)
            if (kind != "datacenter" && kind != "employee" && activeTab != "notes") {
                ChoiceStrip {
                    SmallButton("问贾维斯") {
                        sc.activeItemId = id
                        val res = sc.dispatchJarvis("解读当前", store, nav)
                        sc.speech.speakShowcase(res.answer)
                    }
                    SmallButton(if (memoDrawerOpen) "收起手写" else "批注 / 手写") { memoDrawerOpen = !memoDrawerOpen }
                }
            }
        }
    }
}

@Composable
private fun ShowcaseEmployeeBody(store: WorkspaceStore, emp: ShowcaseEmployee, accent: Color) {
    val sc = store.showcase
    val nav = LocalSpatialNavigator.current
    val thread = sc.employeeThreads[emp.id].orEmpty()

    OfficeCard(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(52.dp).clip(CircleShape).background(ShowcasePalette.blue.copy(alpha = 0.22f)), contentAlignment = Alignment.Center) {
                Text(emp.name.take(1), style = PicoTheme.typography.titleLarge, color = ShowcasePalette.blue)
            }
            Column(Modifier.weight(1f)) {
                Text(emp.name, style = PicoTheme.typography.titleMedium)
                DailyNote("${emp.dept} · ${emp.role}")
                Text(sc.employeeStatus(emp), color = accent, style = PicoTheme.typography.bodyMedium)
            }
        }
        Text(emp.bio, style = PicoTheme.typography.bodySmall)
    }

    if (emp.recentRefs.isNotEmpty()) {
        OfficeCard(Modifier.fillMaxWidth()) {
            DailyTitle("近期交付与负责任务（${emp.recentRefs.size}）")
            emp.recentRefs.forEach { ref ->
                val resolved = resolveShowcaseLabel(ref)
                Row(
                    Modifier.fillMaxWidth().clickable { sc.openDetail(nav, resolved.first, ref) }.padding(vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("• ${resolved.second}", style = PicoTheme.typography.bodyMedium)
                    SmallButton("独立打开 ›") { sc.openDetail(nav, resolved.first, ref) }
                }
            }
        }
    }

    OfficeCard(Modifier.fillMaxWidth()) {
        DailyTitle("与 ${emp.name} 直接对话与交代任务")
        if (thread.isEmpty()) {
            DailyNote("创始人好，随时可语音交代任务。")
        } else {
            thread.takeLast(6).forEach { msg ->
                Box(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                        .background(if (msg.fromUser) ShowcasePalette.blue.copy(alpha = 0.16f) else accent.copy(alpha = 0.12f))
                        .padding(10.dp),
                ) {
                    Text(
                        "${if (msg.fromUser) "我" else emp.name}（${msg.stamp}）：${msg.text}",
                        style = PicoTheme.typography.bodyMedium,
                    )
                }
            }
        }
        if (sc.speech.notice.isNotBlank()) DailyNote(sc.speech.notice)
        ChoiceStrip {
            SmallButton(if (sc.speech.listening) "停止聆听" else "语音交代任务") {
                if (sc.speech.listening) {
                    sc.speech.finish()
                } else {
                    sc.speech.listen(null) { spoken ->
                        val reply = sc.sendToEmployee(emp, spoken)
                        if (reply.isNotBlank()) sc.speech.speakShowcase(reply)
                    }
                }
            }
            SmallButton("派发复核任务") {
                val reply = sc.sendToEmployee(emp, "请立即复核最新交付的核心指标、最大回撤与风控边界，并向我汇报。")
                if (reply.isNotBlank()) sc.speech.speakShowcase(reply)
            }
            SmallButton("批准最新交付") {
                val reply = sc.approveEmployee(emp)
                sc.speech.speakShowcase(reply)
            }
        }
    }
}

@Composable
private fun ShowcaseNotesTab(sc: ShowcaseState, itemId: String) {
    val lines = sc.textNotes[itemId].orEmpty()
    val sketches = sc.inkSketches[itemId].orEmpty()

    OfficeCard(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            DailyTitle("已保存文字与手写备注（${lines.size + sketches.size}）")
            if (lines.isNotEmpty() || sketches.isNotEmpty()) SmallButton("清空备注") { sc.clearNotes(itemId) }
        }
        if (lines.isEmpty() && sketches.isEmpty()) {
            DailyNote("暂无备注")
        } else {
            lines.forEach { Text("• $it", style = PicoTheme.typography.bodyMedium) }
            sketches.forEach { sk ->
                DailyNote("手写便签 · ${sk.stamp}")
                InkSketchPreview(sk, Modifier.fillMaxWidth().height(110.dp))
            }
        }
    }

    var customDraft by remember(itemId) { mutableStateOf("") }
    OfficeCard(Modifier.fillMaxWidth()) {
        DailyTitle("文字备注")
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            TextField(
                value = customDraft,
                onValueChange = { customDraft = it },
                modifier = Modifier.weight(1f),
                singleLine = true,
            )
            SmallButton("保存备注") {
                if (customDraft.isNotBlank()) {
                    sc.addTextNote(itemId, customDraft)
                    customDraft = ""
                }
            }
        }
        ChoiceStrip {
            QUICK_MEMO_TAGS.forEach { tag -> SmallButton(tag) { sc.addTextNote(itemId, tag) } }
        }
    }

    OfficeCard(Modifier.fillMaxWidth()) {
        DailyTitle("Spatial Ink 手写画板")
        SpatialInkPad(onSave = { strokes -> sc.addInkSketch(itemId, strokes) }, heightDp = 122)
    }
}

@Composable
private fun RunKpiStrip(run: ShowcaseRun, accent: Color) {
    val keys = if (run.market == "ashare") listOf("累计收益", "年化收益", "最大回撤", "总手续费")
    else listOf("累积净值", "年化收益", "最大回撤", "夏普比率", "收益回撤比")
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        keys.forEach { k ->
            val c = when (k) {
                "年化收益" -> accent
                "最大回撤" -> ShowcasePalette.amber
                "夏普比率", "总手续费" -> ShowcasePalette.blue
                "收益回撤比" -> ShowcasePalette.lilac
                else -> PicoTheme.colorScheme.labelPrimary
            }
            OfficeCard(Modifier.weight(1f)) {
                DailyNote(k)
                Text(run.metrics[k] ?: "—", style = PicoTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = c)
            }
        }
    }
}

@Composable
private fun MergedRunCompareTable(runs: List<ShowcaseRun>, accent: Color) {
    OfficeCard(Modifier.fillMaxWidth()) {
        DailyTitle("多策略并排绩效对比（${runs.size} 条）")
        runs.take(3).forEachIndexed { idx, r ->
            val c = ShowcasePalette.seriesColors[idx % 3]
            val primary = if (r.market == "ashare") r.metrics["累计收益"] else r.metrics["累积净值"]
            val tail = if (r.market == "ashare") "手续费 ${r.metrics["总手续费"] ?: "—"}" else "夏普 ${r.sharpe ?: "—"} · 比 ${r.calmar ?: "—"}"
            Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(r.label, Modifier.weight(1f), color = c, style = PicoTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold))
                Text("${primary ?: "—"} · 年化 ${r.metrics["年化收益"] ?: "—"} · 回撤 ${r.metrics["最大回撤"] ?: "—"} · $tail",
                    Modifier.weight(2.2f), style = PicoTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
private fun AllocationDashboard(alloc: AllocationSummary, accent: Color) {
    OfficeCard(Modifier.fillMaxWidth()) {
        DailyTitle("子策略权重分配")
        // Stacked horizontal RC allocation bar
        Row(Modifier.fillMaxWidth().height(16.dp).clip(RoundedCornerShape(8.dp)), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            alloc.sleeves.forEachIndexed { idx, sl ->
                val w = sl.weight.toFloat().coerceAtLeast(0.05f)
                Box(Modifier.weight(w).height(16.dp).background(ShowcasePalette.seriesColors[idx % 3]))
            }
        }
        alloc.sleeves.forEachIndexed { idx, sl ->
            val c = ShowcasePalette.seriesColors[idx % 3]
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(sl.name, Modifier.weight(1.4f), style = PicoTheme.typography.bodyMedium)
                Box(Modifier.weight(1f).height(10.dp).clip(RoundedCornerShape(5.dp)).background(c.copy(alpha = 0.20f))) {
                    Box(Modifier.fillMaxWidth(sl.weight.toFloat().coerceIn(0.05f, 1f)).height(10.dp).clip(RoundedCornerShape(5.dp)).background(c))
                }
                Text("${(sl.weight * 100).toInt()}%", color = c, style = PicoTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold))
            }
        }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OfficeCard(Modifier.weight(1f)) {
            DailyNote("多空敞口与杠杆")
            Text("多 ${alloc.longExposure} / 空 ${alloc.shortExposure}", style = PicoTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold), color = accent)
            DailyNote("杠杆 ${alloc.leverage}")
        }
        OfficeCard(Modifier.weight(1f)) {
            DailyNote("持仓与调仓约束")
            Text("持仓 ${alloc.holdingCount} · 单标上限 ${alloc.maxSingleWeight}", style = PicoTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold), color = ShowcasePalette.blue)
            DailyNote("调仓 ${alloc.rebalance}")
        }
        OfficeCard(Modifier.weight(1f)) {
            DailyNote("独立实验成本")
            Text("手续费 ${alloc.fees}", style = PicoTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold), color = ShowcasePalette.amber)
            DailyNote("成交额 ${alloc.turnover} · 资金费 ${alloc.funding}")
        }
    }
}

@Composable
private fun StructuredReportView(raw: String, accent: Color) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        raw.lines().map { it.trim() }.filter { it.isNotEmpty() }.forEach { line ->
            when {
                line.startsWith("### ") -> Text(
                    line.removePrefix("### ").trim(),
                    style = PicoTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = accent,
                )
                line.startsWith("## ") -> Text(
                    line.removePrefix("## ").trim(),
                    style = PicoTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = accent,
                )
                line.startsWith("# ") -> Text(
                    line.removePrefix("# ").trim(),
                    style = PicoTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                )
                line.startsWith("- ") -> Text("• ${line.removePrefix("- ").trim()}", style = PicoTheme.typography.bodyMedium)
                else -> Text(line, style = PicoTheme.typography.bodyMedium)
            }
        }
    }
}

private fun notesTabLabel(count: Int): String = if (count > 0) "备注($count)" else "备注"
