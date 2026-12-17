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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mosenro.one.lab.design.ChoiceStrip
import com.mosenro.one.lab.design.OfficeCard
import com.mosenro.one.lab.design.OfficeChoice
import com.mosenro.one.lab.design.OfficeMaterial
import com.mosenro.one.lab.design.OfficeSurface
import com.mosenro.one.lab.design.OfficeTheme
import com.mosenro.one.lab.office.DailyNote
import com.mosenro.one.lab.office.DailyTitle
import com.mosenro.one.lab.office.DeskMode
import com.mosenro.one.lab.office.DeskPane
import com.mosenro.one.lab.workspace.SmallButton
import com.mosenro.one.lab.workspace.WorkspaceStore
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.platform.containers.LocalSpatialNavigator

/**
 * Renders the 3-window Space Pro Executive Desk in Sanitized Competition Showcase Mode
 * (Left: Global Quotes + Data Center, Center: Day / Staff / Factor / Strategy / Backtest / Company,
 * Right: Layered Employee Reports + Quick Demo Guide).
 */
@Composable
internal fun ShowcaseDeskPane(store: WorkspaceStore, mode: DeskMode, pane: DeskPane) {
    val sc = store.showcase
    val data = ShowcaseRepository.dataset
    val nav = LocalSpatialNavigator.current
    val light = store.design.theme(if (mode.scientific) OfficeSurface.RESEARCH else OfficeSurface.GENERAL) == OfficeTheme.LIGHT
    val accent = if (light) ShowcasePalette.tealDark else ShowcasePalette.teal

    when (pane) {
        DeskPane.LEFT -> {
            if (!sc.fullSpaceActive) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    DailyTitle("全球行情")
                    SmallButton("数据中心") { sc.openDetail(nav, "datacenter", "dc-01") }
                }
            }
            data.quotes.forEach { q ->
                val col = if (q.up) accent else ShowcasePalette.amber
                PullOutCard(
                    title = q.symbol,
                    accent = accent,
                    preferredSide = "right",
                    onClick = {
                        if (sc.fullSpaceActive) sc.space.openInline(DeskPane.LEFT, "quote", q.id)
                        else sc.openDetail(nav, "quote", q.id)
                    },
                    onExtract = { dir -> sc.openDetail(nav, "quote", q.id, pullDir = dir, pulled = true, sourcePane = DeskPane.LEFT) },
                ) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Column(Modifier.weight(1.1f)) {
                            Text(q.symbol, style = PicoTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("${q.name} · ${q.market}", style = PicoTheme.typography.bodySmall, color = PicoTheme.colorScheme.labelSecondary, maxLines = 1)
                        }
                        SparklineCanvas(q.series, col, Modifier.width(86.dp).height(34.dp))
                        Column(Modifier.weight(1f), horizontalAlignment = Alignment.End) {
                            Text(q.price, style = PicoTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), maxLines = 1)
                            Text("${q.change} · ${q.volume}", style = PicoTheme.typography.bodySmall, color = col, maxLines = 1)
                        }
                    }
                }
            }
        }

        DeskPane.RIGHT -> {
            val unread = data.reports.filter { sc.readReports[it.id] != true && sc.deferredReports[it.id] != true }
            val later = data.reports.filter { sc.deferredReports[it.id] == true }
            val shown = when (sc.reportFilter) {
                "unread" -> unread
                "later" -> later
                else -> data.reports
            }
            ChoiceStrip {
                OfficeChoice("未读 · ${unread.size}", sc.reportFilter == "unread") { sc.reportFilter = "unread" }
                OfficeChoice("稍后 · ${later.size}", sc.reportFilter == "later") { sc.reportFilter = "later" }
                OfficeChoice("全部 · ${data.reports.size}", sc.reportFilter == "all") { sc.reportFilter = "all" }
            }
            if (shown.isEmpty()) {
                OfficeCard(Modifier.fillMaxWidth()) {
                    DailyNote(if (sc.reportFilter == "unread") "今日已全部审阅 ✓" else "暂无报告")
                }
            }
            shown.forEach { rep ->
                val isLater = sc.deferredReports[rep.id] == true
                val isRead = sc.readReports[rep.id] == true
                PullOutCard(
                    title = rep.title,
                    accent = accent,
                    preferredSide = "left",
                    onClick = {
                        if (sc.fullSpaceActive) sc.space.openInline(DeskPane.RIGHT, "report", rep.id)
                        else sc.openDetail(nav, "report", rep.id)
                    },
                    onExtract = { dir -> sc.openDetail(nav, "report", rep.id, pullDir = dir, pulled = true, sourcePane = DeskPane.RIGHT) },
                ) {
                    Text(rep.title, style = PicoTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold), maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        DailyNote("${if (isRead) "已读" else if (isLater) "稍后" else "未读"} · ${rep.author} · ${rep.time}")
                        SmallButton(if (isLater) "取消稍后" else "稍后") { sc.deferredReports[rep.id] = !isLater }
                    }
                }
            }
        }

        DeskPane.CENTER -> {
            when (mode) {
                DeskMode.DAY -> ShowcaseDayCenter(store, accent)
                DeskMode.STAFF -> ShowcaseStaffCenter(store, accent)
                DeskMode.FACTOR -> ShowcaseFactorCenter(store, accent)
                DeskMode.STRATEGY -> ShowcaseStrategyCenter(store, accent)
                DeskMode.BACKTEST -> ShowcaseBacktestCenter(store, accent, light)
                DeskMode.COMPANY -> ShowcaseCompanyCenter(store, accent)
            }
        }
    }
}

@Composable
private fun ShowcaseDayCenter(store: WorkspaceStore, accent: Color) {
    val sc = store.showcase
    val data = ShowcaseRepository.dataset
    val nav = LocalSpatialNavigator.current
    val lead = data.tasks.first()

    OfficeCard(Modifier.fillMaxWidth()) {
        DailyTitle("今日核心待审")
        Text(lead.title, style = PicoTheme.typography.titleMedium)
        DailyNote(lead.info)
        ChoiceStrip {
            SmallButton("审阅") { sc.openDetail(nav, "task", lead.id) }
            SmallButton("问贾维斯") { sc.dispatchJarvis("总结今天重点待办", store, nav) }
        }
    }

    if (sc.followedIds.isNotEmpty()) {
        OfficeCard(Modifier.fillMaxWidth()) {
            DailyTitle("跟进（${sc.followedIds.size}）")
            sc.followedIds.forEach { fid ->
                val resolved = resolveShowcaseLabel(fid)
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable {
                        sc.openDetail(nav, resolved.first, fid)
                    }.padding(vertical = 6.dp, horizontal = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("• ${resolved.second}", style = PicoTheme.typography.bodyMedium)
                    Text("›", color = accent, style = PicoTheme.typography.bodySmall)
                }
            }
        }
    }

    OfficeCard(Modifier.fillMaxWidth()) {
        DailyTitle("进行中任务")
        data.tasks.forEach { t ->
            val done = sc.doneTasks[t.id] == true
            PullOutCard(
                title = t.label,
                accent = accent,
                preferredSide = "right",
                onClick = {
                    if (sc.fullSpaceActive) sc.space.openInline(DeskPane.CENTER, "task", t.id)
                    else sc.openDetail(nav, "task", t.id)
                },
                onExtract = { dir -> sc.openDetail(nav, "task", t.id, pullDir = dir, pulled = true) },
            ) {
                Text((if (done) "✓ " else "• ") + t.title, style = PicoTheme.typography.bodyMedium, color = if (done) accent else PicoTheme.colorScheme.labelPrimary)
                DailyNote(t.info)
            }
        }
    }
}

@Composable
private fun ShowcaseStaffCenter(store: WorkspaceStore, accent: Color) {
    val sc = store.showcase
    val data = ShowcaseRepository.dataset
    val nav = LocalSpatialNavigator.current
    val avatarColors = listOf(ShowcasePalette.blue, accent, ShowcasePalette.lilac)

    DailyTitle("AI 员工（${data.employees.size}）")
    data.employees.forEachIndexed { idx, emp ->
        val c = avatarColors[idx % avatarColors.size]
        PullOutCard(
            title = emp.name,
            accent = accent,
            preferredSide = "right",
            onClick = {
                if (sc.fullSpaceActive) sc.space.openInline(DeskPane.CENTER, "employee", emp.id)
                else sc.openDetail(nav, "employee", emp.id)
            },
            onExtract = { dir -> sc.openDetail(nav, "employee", emp.id, pullDir = dir, pulled = true) },
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.size(46.dp).clip(CircleShape).background(c.copy(alpha = 0.22f)), contentAlignment = Alignment.Center) {
                    Text(emp.name.take(1), style = PicoTheme.typography.titleMedium, color = c)
                }
                Column(Modifier.weight(1f)) {
                    Text(emp.name, style = PicoTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
                    DailyNote("${emp.dept} · ${emp.role}")
                    Text(emp.summary, style = PicoTheme.typography.bodySmall)
                }
                Text(sc.employeeStatus(emp), style = PicoTheme.typography.bodySmall, color = accent)
            }
        }
    }
}

@Composable
private fun ShowcaseFactorCenter(store: WorkspaceStore, accent: Color) {
    val sc = store.showcase
    val data = ShowcaseRepository.dataset
    val nav = LocalSpatialNavigator.current

    DailyTitle("RC 因子库")
    data.factors.forEach { f ->
        PullOutCard(
            title = f.label,
            accent = accent,
            preferredSide = "right",
            onClick = {
                if (sc.fullSpaceActive) sc.space.openInline(DeskPane.CENTER, "factor", f.id)
                else sc.openDetail(nav, "factor", f.id)
            },
            onExtract = { dir -> sc.openDetail(nav, "factor", f.id, pullDir = dir, pulled = true) },
        ) {
            Column(Modifier.fillMaxWidth()) {
                Text(f.title, style = PicoTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
                DailyNote(f.info)
                Text(f.analysis.sortLogic, style = PicoTheme.typography.bodySmall, color = accent)
            }
        }
    }
}

@Composable
private fun ShowcaseStrategyCenter(store: WorkspaceStore, accent: Color) {
    val sc = store.showcase
    val data = ShowcaseRepository.dataset
    val nav = LocalSpatialNavigator.current

    DailyTitle("策略池")
    data.strategies.forEach { s ->
        PullOutCard(
            title = s.label,
            accent = accent,
            preferredSide = "right",
            onClick = {
                if (sc.fullSpaceActive) sc.space.openInline(DeskPane.CENTER, "strategy", s.id)
                else sc.openDetail(nav, "strategy", s.id)
            },
            onExtract = { dir -> sc.openDetail(nav, "strategy", s.id, pullDir = dir, pulled = true) },
        ) {
            Column(Modifier.fillMaxWidth()) {
                Text(s.title, style = PicoTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
                DailyNote(s.info)
            }
        }
    }
}

@Composable
private fun ShowcaseBacktestCenter(store: WorkspaceStore, accent: Color, light: Boolean) {
    val sc = store.showcase
    val data = ShowcaseRepository.dataset
    val nav = LocalSpatialNavigator.current

    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        DailyTitle("历史回测")
        SmallButton("三策略对比") {
            sc.addRunPeer(data.runs[0].id, data.runs[1].id)
            sc.addRunPeer(data.runs[0].id, data.runs[2].id)
            sc.openDetail(nav, "run", data.runs[0].id, tab = "curve")
        }
    }
    data.runs.forEachIndexed { idx, run ->
        val c = if (idx % 2 == 0) accent else ShowcasePalette.blue
        PullOutCard(
            title = run.label,
            accent = accent,
            preferredSide = "right",
            onClick = {
                if (sc.fullSpaceActive) sc.space.openInline(DeskPane.CENTER, "run", run.id)
                else sc.openDetail(nav, "run", run.id)
            },
            onExtract = { dir -> sc.openDetail(nav, "run", run.id, pullDir = dir, pulled = true) },
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("${run.label} · ${run.title}", style = PicoTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = c)
                Text(if (run.market == "ashare") "A 股四项口径" else "数币五项口径", style = PicoTheme.typography.bodySmall, color = PicoTheme.colorScheme.labelSecondary)
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f)) {
                    val primaryKey = if (run.market == "ashare") "累计收益" else "累积净值"
                    Text("$primaryKey ${run.metrics[primaryKey]} · 年化 ${run.metrics["年化收益"]}", style = PicoTheme.typography.bodyMedium)
                    Text("最大回撤 ${run.metrics["最大回撤"]} · ${if (run.market == "ashare") "总手续费 ${run.metrics["总手续费"]}" else "夏普 ${run.sharpe ?: "—"} · 比 ${run.calmar ?: "—"}"}",
                        style = PicoTheme.typography.bodySmall, color = ShowcasePalette.amber)
                }
                SparklineCanvas(run.series.map { it.nav }, c, Modifier.width(120.dp).height(46.dp))
                SparklineCanvas(run.series.map { it.dd }, ShowcasePalette.amber, Modifier.width(100.dp).height(46.dp))
            }
        }
    }
}

@Composable
private fun ShowcaseCompanyCenter(store: WorkspaceStore, accent: Color) {
    val sc = store.showcase
    val data = ShowcaseRepository.dataset
    val nav = LocalSpatialNavigator.current

    OfficeCard(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            DailyTitle("实盘策略基准曲线（1x 组合）")
            Text("${data.liveNav}（${data.liveAnnual}）· 回撤 ${data.liveMaxDd} · 比 ${data.liveCalmar}", style = PicoTheme.typography.bodySmall, color = accent)
        }
        SparklineCanvas(data.livePortfolio.map { it.nav }, accent, Modifier.fillMaxWidth().height(92.dp))
    }

    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            DailyTitle("重点项目进度（${data.projects.size}）")
            data.projects.forEach { p ->
                PullOutCard(
                    title = p.label,
                    accent = accent,
                    preferredSide = "right",
                    onClick = {
                        if (sc.fullSpaceActive) sc.space.openInline(DeskPane.CENTER, "task", p.id)
                        else sc.openDetail(nav, "task", p.id)
                    },
                    onExtract = { dir -> sc.openDetail(nav, "task", p.id, pullDir = dir, pulled = true) },
                ) {
                    Text(p.label, style = PicoTheme.typography.bodyMedium)
                    DailyNote(p.info)
                }
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            DailyTitle("待创始人决策（${data.decisions.size}）")
            data.decisions.forEach { d ->
                val done = sc.doneTasks[d.id] == true
                PullOutCard(
                    title = d.label,
                    accent = accent,
                    preferredSide = "right",
                    onClick = {
                        if (sc.fullSpaceActive) sc.space.openInline(DeskPane.CENTER, "task", d.id)
                        else sc.openDetail(nav, "task", d.id)
                    },
                    onExtract = { dir -> sc.openDetail(nav, "task", d.id, pullDir = dir, pulled = true) },
                ) {
                    Text((if (done) "✓ " else "• ") + d.label, style = PicoTheme.typography.bodyMedium, color = if (done) accent else PicoTheme.colorScheme.labelPrimary)
                    DailyNote(if (done) "创始人已确认 ✓" else d.info)
                }
            }
        }
    }
}

internal fun resolveShowcaseLabel(id: String): Pair<String, String> {
    val data = ShowcaseRepository.dataset
    data.quotes.firstOrNull { it.id == id }?.let { return "quote" to "${it.symbol} · ${it.name}" }
    data.runs.firstOrNull { it.id == id }?.let { return "run" to "${it.label} · ${it.title}" }
    data.factors.firstOrNull { it.id == id }?.let { return "factor" to it.label }
    data.strategies.firstOrNull { it.id == id }?.let { return "strategy" to it.label }
    data.reports.firstOrNull { it.id == id }?.let { return "report" to it.title }
    data.employees.firstOrNull { it.id == id }?.let { return "employee" to it.name }
    (data.tasks + data.projects + data.decisions).firstOrNull { it.id == id }?.let { return "task" to it.title }
    return "datacenter" to "企业数据中心"
}

/**
 * Dedicated 15-second Interactive Spatial Guide Window (founder requested!).
 * Lets first-time PICO Space Pro judges discover AND trigger every flagship feature in one click.
 */
@Composable
internal fun ShowcaseGuideWindow(store: WorkspaceStore, onClose: (() -> Unit)? = null) {
    val sc = store.showcase
    val data = ShowcaseRepository.dataset
    val nav = LocalSpatialNavigator.current
    OfficeMaterial(store.design, OfficeSurface.REPORT) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("MOSENRO ONE · 全空间 3D 交互图鉴", style = PicoTheme.typography.titleMedium)
                SmallButton("关闭") { onClose?.invoke() ?: nav.closeWindowContainer() }
            }
            DailyNote("15 秒快速体验「全空间模式」6 项核心 3D 交互能力：")

            OfficeCard(Modifier.fillMaxWidth()) {
                DailyTitle("1. 横拉卡片出窗 + 抓顶栏 6DoF 随便放 + 双手捏合缩放")
                DailyNote("按住任意行情/研报/因子/策略/AI员工卡片横向拉出，即生成独立 4K 3D 浮窗；抓住浮窗顶部发光横条可拖到房间任意位置，双手捏合直接放大缩小。")
            }
            OfficeCard(Modifier.fillMaxWidth()) {
                DailyTitle("2. 底部 3D 垃圾桶关闭 + 两窗物理靠近磁吸合并")
                DailyNote("拖动浮窗时下方自动浮现 3D 垃圾桶，拖入松手即删；将两个行情窗或两个回测窗拖到一起，亮绿松手自动合成为同图对比（最多 3 条）。")
            }
            OfficeCard(Modifier.fillMaxWidth()) {
                DailyTitle("2. 随行 3D 光球 · Siri 式语音控窗（不弹大黑窗）")
                DailyNote("轻点下方发光 3D 光球直接说话（内置离线中文识别），或点下方按钮立刻演示语音打开 AI 员工：")
                ChoiceStrip {
                    SmallButton("演示：帮我打开科特勒") { sc.dispatchJarvis("帮我打开科特勒", store, nav) }
                    SmallButton("演示：打开策略报告") { sc.dispatchJarvis("帮我打开策略报告", store, nav) }
                }
            }
            OfficeCard(Modifier.fillMaxWidth()) {
                DailyTitle("3. AI 员工独立窗口 · 直接对话与派活")
                DailyNote("每位 AI 员工窗口下半区均可语音交代任务、一键派发复核或批准最新交付。")
                SmallButton("打开 Antigravity 研发团队") { sc.openDetail(nav, "employee", "emp-ag") }
            }
            OfficeCard(Modifier.fillMaxWidth()) {
                DailyTitle("4. 多标的 / 多策略跨市场同图对比（最多 3 条）")
                DailyNote("支持 BTC + ETH + NVDA 同图涨跌幅对比，或数币双袖 + 低波对照 + A 股半波同图叠加。")
                ChoiceStrip {
                    SmallButton("3 标的同图对比") {
                        sc.addQuotePeer("q-btc", "q-eth")
                        sc.addQuotePeer("q-btc", "q-nvda")
                        sc.openDetail(nav, "quote", "q-btc")
                    }
                    SmallButton("3 策略同图对比") {
                        sc.addRunPeer(data.runs[0].id, data.runs[1].id)
                        sc.addRunPeer(data.runs[0].id, data.runs[2].id)
                        sc.openDetail(nav, "run", data.runs[0].id, tab = "curve")
                    }
                }
            }
            OfficeCard(Modifier.fillMaxWidth()) {
                DailyTitle("5. RC 3 页因子知识卡 & 空间手写批注（Spatial Ink）")
                DailyNote("每个窗口均可原位拉开手写画板直接书写保存，所有文字与手写便签永久留存在「备注」标签。")
                SmallButton("打开 A 股因子知识卡 + Rank IC") { sc.openDetail(nav, "factor", "f-dsv20") }
            }
            OfficeCard(Modifier.fillMaxWidth()) {
                DailyTitle("6. 全局昼夜浅色 / 深色主题一键切换")
                DailyNote("白天自动清爽浅色玻璃、夜间自动护眼深色玻璃，也可随时一键或语音切换。")
                ChoiceStrip {
                    SmallButton("切换浅色主题") { store.design.set(null, OfficeTheme.LIGHT) }
                    SmallButton("切换深色主题") { store.design.set(null, OfficeTheme.DARK) }
                }
            }
        }
    }
}
