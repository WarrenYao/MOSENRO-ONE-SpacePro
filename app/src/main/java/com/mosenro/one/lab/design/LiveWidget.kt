package com.mosenro.one.lab.design

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mosenro.one.lab.integration.ConnectionHealth
import com.mosenro.one.lab.integration.EnterpriseSession
import com.mosenro.one.lab.integration.GatewayProfile
import com.mosenro.one.lab.objects.SpatialObject
import com.mosenro.one.lab.objects.WidgetKind
import com.mosenro.one.lab.office.OfficePage
import com.mosenro.one.lab.office.localMinute
import com.mosenro.one.lab.office.missingMessageLabel
import com.mosenro.one.lab.office.displayTitle
import com.mosenro.one.lab.office.officeStatus
import com.mosenro.one.lab.workspace.SmallButton
import com.mosenro.one.lab.workspace.WorkspaceStore
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val clockTime = DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT)
private val calendarDate = DateTimeFormatter.ofPattern("M 月 d 日  EEEE", Locale.CHINA)
private val syncTime = DateTimeFormatter.ofPattern("MM-dd HH:mm", Locale.ROOT)
private val weekDays = listOf("一", "二", "三", "四", "五", "六", "日")

/** An unrelated successful GET must not make a stale source look current. */
internal fun widgetReadState(
    health: ConnectionHealth, denied: Boolean, isolated: Boolean, stale: Boolean, readAt: Instant?,
): String {
    if (denied) return "授权失效"
    val status = when {
        health == ConnectionHealth.DISCONNECTED -> "未连接"
        stale || health == ConnectionHealth.ISSUE -> if (readAt == null) "不可用" else "上次快照"
        health == ConnectionHealth.CONNECTING -> if (readAt == null) "同步中" else "同步中 · 快照"
        readAt == null -> "待读取"
        else -> "快照 " + readAt.atZone(ZoneId.systemDefault()).format(clockTime)
    }
    return if (isolated) "隔离 · $status" else status
}

private fun EnterpriseSession.widgetStamp(type: WidgetKind): String {
    val from001 = type == WidgetKind.DATASETS || type == WidgetKind.TASKS && officialTask == null
    val readAt = when {
        from001 -> syncedAt
        type == WidgetKind.TASKS || type == WidgetKind.PROGRESS -> taskReadAt
        type == WidgetKind.MESSAGES -> eventsReadAt
        else -> catalogReadAt
    }
    return widgetReadState(health, authDenied, access?.isolated == true,
        if (from001) acceptanceStale else catalogStale, readAt)
}

internal fun sourceSummary(name: String, time: Instant?, stale: Boolean): String {
    val stamp = time?.atZone(ZoneId.systemDefault())?.format(syncTime)
    return "$name · " + when {
        stale && stamp != null -> "上次快照 $stamp"
        stale -> "当前不可用"
        stamp != null -> "读取 $stamp"
        else -> "尚未同步"
    }
}

/** The component owns only presentation state. The office session owns all business state. */
@Composable
internal fun LiveWidget(
    store: WorkspaceStore, item: SpatialObject, type: WidgetKind, modifier: Modifier,
    allowEditing: Boolean = true, open: (OfficePage) -> Unit,
) {
    var month by remember(item.id) { mutableStateOf(false) }
    Box(modifier.clip(RoundedCornerShape(OfficeDesign.corner))) {
        OfficeMaterial(store.design, OfficeSurface.GENERAL) {
            Column(Modifier.fillMaxSize().padding(OfficeDesign.gap), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(item.title, Modifier.weight(1f), style = PicoTheme.typography.titleSmall, maxLines = 1,
                        overflow = TextOverflow.Ellipsis)
                    if (type != WidgetKind.CLOCK && type != WidgetKind.STATUS) {
                        Text(store.enterprise.widgetStamp(type), style = PicoTheme.typography.bodySmall, maxLines = 1)
                    }
                    if (item.pinned) Text("  位置已固定", style = PicoTheme.typography.bodySmall)
                }
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.CenterStart) {
                    when (type) {
                        WidgetKind.CLOCK -> LocalCalendar(month)
                        WidgetKind.TASKS -> TaskSummary(store)
                        WidgetKind.MESSAGES -> MessageSummary(store)
                        WidgetKind.STATUS -> ConnectionSummary(store)
                        WidgetKind.MARKET -> com.mosenro.one.lab.integration.MarketSummary(store.enterprise)
                        WidgetKind.NET, WidgetKind.DRAWDOWN -> CurveSummary(store, type)
                        else -> WorkspaceSummary(store, type)
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    when (type) {
                        WidgetKind.CLOCK -> SmallButton(if (month) "时钟" else "本月") { month = !month }
                        WidgetKind.TASKS -> SmallButton("打开待办") { open(OfficePage.TASKS) }
                        WidgetKind.MESSAGES -> SmallButton("查看消息") { open(OfficePage.MESSAGES) }
                        WidgetKind.STATUS -> SmallButton("连接设置") { open(OfficePage.CONNECTION) }
                        WidgetKind.MARKET, WidgetKind.DATASETS -> SmallButton("数据中心") { open(OfficePage.DATA) }
                        WidgetKind.TEAM -> SmallButton("模块清单") { open(OfficePage.CONNECTION) }
                        WidgetKind.REPORTS -> SmallButton("读报告") { open(OfficePage.REPORTS) }
                        WidgetKind.PROGRESS -> SmallButton("看任务") { open(OfficePage.TASKS) }
                        WidgetKind.NET, WidgetKind.DRAWDOWN -> SmallButton("看全图") { open(OfficePage.RC) }
                    }
                    if (allowEditing) {
                        SmallButton(if (item.pinned) "解锁" else "固定") {
                            store.objects.pinWidget(item.id, !item.pinned)
                        }
                        SmallButton("移除") { store.objects.close(item.id, true) }
                    }
                }
            }
        }
    }
}

@Composable
private fun LocalCalendar(month: Boolean) {
    val now = localMinute()
    val today = now.toLocalDate()
    val thisMonth = YearMonth.from(today)
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(if (month) 0.dp else 6.dp)) {
        if (month) {
            Text("${today.year} 年 ${today.monthValue} 月", style = PicoTheme.typography.bodySmall)
        } else {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween) {
                Text(clockTime.format(now), style = PicoTheme.typography.titleLarge.copy(fontSize = 36.sp,
                    lineHeight = 42.sp, fontFeatureSettings = "tnum"))
                Text(calendarDate.format(today), style = PicoTheme.typography.bodyMedium)
            }
        }
        val first = if (month) thisMonth.atDay(1) else today
        val monday = first.minusDays((first.dayOfWeek.value - 1).toLong())
        val weeks = if (!month) 1 else (first.dayOfWeek.value - 1 + thisMonth.lengthOfMonth() + 6) / 7
        WeekRow(today, null, month)
        repeat(weeks) { WeekRow(today, monday.plusWeeks(it.toLong()), month) }
    }
}

@Composable
private fun WeekRow(today: LocalDate, monday: LocalDate?, month: Boolean) {
    Row(Modifier.fillMaxWidth()) {
        for (index in 0..6) {
            val day = monday?.plusDays(index.toLong())
            val selected = day == today
            val label = when {
                day == null -> weekDays[index]
                month && day.month != today.month -> ""
                else -> day.dayOfMonth.toString()
            }
            Box(Modifier.weight(1f).background(if (selected) PicoTheme.colorScheme.fillPrimary else Color.Transparent,
                RoundedCornerShape(8.dp)), contentAlignment = Alignment.Center) {
                val style = if (month) PicoTheme.typography.bodySmall.copy(fontSize = 13.sp, lineHeight = 16.sp)
                    else PicoTheme.typography.bodyMedium
                Text(label, color = if (selected) Color.White else PicoTheme.colorScheme.labelPrimary, style = style)
            }
        }
    }
}

@Composable
private fun Summary(headline: String, detail: String, context: String) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(headline, style = PicoTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(detail, style = PicoTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(context, color = PicoTheme.colorScheme.labelSecondary, style = PicoTheme.typography.bodySmall, maxLines = 1,
            overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun TaskSummary(store: WorkspaceStore) {
    val enterprise = store.enterprise
    val issuer = enterprise.access?.issuer
    val task = enterprise.officialTask
    val id = task?.id ?: enterprise.bridge?.task?.id
    val headline = when {
        id == null || issuer == null -> "尚未读取任务"
        store.office.taskFavorite(issuer, id) -> "已加入本地待办"
        else -> "未加入本地待办"
    }
    Summary(headline, task?.title ?: if (id == null) "打开待办查看已授权任务" else "仅已读取 Office 摘要",
        if (task == null) enterprise.status else "截止 · ${task.deadline ?: "未提供"}")
}

@Composable
private fun MessageSummary(store: WorkspaceStore) {
    val enterprise = store.enterprise
    val events = enterprise.officialEvents
    if (events == null) {
        Summary("未读状态未知", enterprise.missingMessageLabel(), enterprise.status)
        return
    }
    val pending = events.count { enterprise.eventState("bridge002", it.id) == "later" }
    val unread = events.filter { enterprise.eventState("bridge002", it.id) == null }
    val first = unread.firstOrNull()
    Summary("历史消息未读 ${unread.size} 条", first?.let { "${it.displayTitle(enterprise.catalog?.resources.orEmpty())} · ${officeStatus(it.state)}" } ?: "暂无未读历史消息",
        "本机稍后 $pending 条 · 共 ${events.size} 条")
}

@Composable
private fun ConnectionSummary(store: WorkspaceStore) {
    val enterprise = store.enterprise
    val state = when (enterprise.health) {
        ConnectionHealth.CONNECTED -> "企业入口已连接"
        ConnectionHealth.CONNECTING -> "正在连接"
        ConnectionHealth.ISSUE -> "连接异常"
        ConnectionHealth.DISCONNECTED -> "未连接企业入口"
    }
    val heading = when {
        enterprise.authDenied -> "授权失效 · 请重新连接"
        enterprise.access?.isolated == true -> "隔离模拟 · $state"
        else -> state
    }
    val issue = enterprise.health == ConnectionHealth.ISSUE
    if (enterprise.profile == GatewayProfile.BRIDGE) {
        val modules = enterprise.catalog?.let { " · ${it.modules.size} 模块" }.orEmpty()
        Summary(heading + modules, sourceSummary("001", enterprise.syncedAt, issue || enterprise.acceptanceStale),
            sourceSummary("002", enterprise.catalogReadAt, issue || enterprise.catalogStale))
    } else {
        Summary(heading, enterprise.status, sourceSummary("目录", enterprise.syncedAt, issue))
    }
}

@Composable
private fun WorkspaceSummary(store: WorkspaceStore, type: WidgetKind) {
    val sync = store.enterprise
    val catalog = sync.catalog
    val resources = catalog?.resources.orEmpty()
    when (type) {
        WidgetKind.DATASETS -> {
            val data = sync.bridge?.datasets.orEmpty()
            Summary(if (data.isEmpty()) "尚无发布数据" else "已发布  ${data.size} 组",
                data.joinToString("  ·  ") { "${it.offset} / ${it.version}" }.ifBlank { sync.status },
                sync.acceptanceLabel)
        }
        WidgetKind.REPORTS -> {
            val reports = resources.filter { it.scope == "kotler" || it.scope == "baw" }
            Summary(if (reports.isEmpty()) "没有可读报告" else "授权报告  ${reports.size}",
                reports.joinToString(" · ") { "${it.title} v${it.version}" }.ifBlank { sync.status }, sync.freshnessLabel)
        }
        WidgetKind.PROGRESS -> {
            val record = sync.officialTask?.takeIf { task -> resources.any {
                it.scope == "office" && it.id == task.id && it.version == task.revision.toString()
            } }
            Summary(record?.state?.let(::officeStatus) ?: "任务状态未提供",
                record?.title ?: "打开待办读取授权记录", record?.let { "v${it.revision} · ${it.updatedAt}" } ?: sync.status)
        }
        WidgetKind.TEAM -> {
            val names = catalog?.modules.orEmpty().filter { it.id == "antigravity" || it.id == "grok-kotler" }
            Summary("员工进度待接入", names.joinToString("、") { it.label }.ifEmpty { "未获团队目录" },
                "仅模块登记 · 未提供员工实时状态")
        }
        else -> Unit
    }
}

@Composable
private fun CurveSummary(store: WorkspaceStore, type: WidgetKind) {
    val sync = store.enterprise
    val issuer = sync.access?.issuer
    val curves = sync.catalog?.resources.orEmpty().filter { it.scope == "rc" }.mapNotNull { resource ->
        val source = issuer?.let { store.readonly.official(it, resource)?.curveSource } ?: return@mapNotNull null
        sync.verifiedCurve(source)?.let { resource to it.value }
    }
    if (curves.isEmpty()) {
        Summary("等待读取原始曲线", "请在 RC 中读取回测和原始序列", sync.freshnessLabel)
        return
    }
    var index by remember(issuer, sync.authEpoch) { mutableStateOf(0) }
    val (source, curve) = curves[index % curves.size]
    val window = curve.section(com.mosenro.one.lab.integration.CurveWindow.FULL)
    val isNet = type == WidgetKind.NET
    Column(Modifier.fillMaxWidth().background(OfficeDesign.chart, RoundedCornerShape(12.dp)).padding(8.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("${source.assetId}  v${source.version}", color = Color.White)
            if (curves.size > 1) SmallButton("切换") { index = (index + 1) % curves.size }
        }
        com.mosenro.one.lab.integration.CurveLine(if (isNet) "净值" else "回撤", listOf(window), window.start,
            window.end, 68.dp, if (isNet) OfficeDesign.mint else OfficeDesign.coral, null) {
                if (isNet) it.net else it.drawdown
            }
        Text(if (sync.health == ConnectionHealth.CONNECTED && !sync.catalogStale) "历史原始数据 · ${curve.originalRows} 行" else "上次历史快照",
            color = Color.White, style = PicoTheme.typography.bodySmall)
    }
}
