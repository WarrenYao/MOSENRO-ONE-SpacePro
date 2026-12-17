package com.mosenro.one.lab.office

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mosenro.one.lab.design.ChoiceStrip
import com.mosenro.one.lab.design.OfficeCard
import com.mosenro.one.lab.design.OfficeChoice
import com.mosenro.one.lab.design.OfficeDesign
import com.mosenro.one.lab.design.OfficeNumbers
import com.mosenro.one.lab.integration.BridgeRcPreview
import com.mosenro.one.lab.integration.BridgeResource
import com.mosenro.one.lab.integration.comparisonLabel
import com.mosenro.one.lab.integration.ConnectionHealth
import com.mosenro.one.lab.integration.EnterpriseSession
import com.mosenro.one.lab.integration.GatewayProfile
import com.mosenro.one.lab.integration.OfficialCurveComparison
import com.mosenro.one.lab.integration.OfficialCurveView
import com.mosenro.one.lab.integration.ReadonlyPreview
import com.mosenro.one.lab.integration.cryptoHighlightPairs
import com.mosenro.one.lab.integration.openEnterpriseObject
import com.mosenro.one.lab.workspace.SmallButton
import com.mosenro.one.lab.workspace.WorkspaceStore
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.platform.containers.LocalSpatialNavigator
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
internal fun localMinute(): LocalDateTime {
    val now by produceState(LocalDateTime.now()) {
        while (true) {
            value = LocalDateTime.now()
            delay((60 - value.second) * 1000L)
        }
    }
    return now
}

internal fun greeting(hour: Int) = when (hour) {
    in 5..11 -> "早上好"
    in 12..13 -> "中午好"
    in 14..17 -> "下午好"
    else -> "晚上好"
}

// A user-initiated refresh reads only the already configured Bridge and its approved projections.
internal suspend fun EnterpriseSession.refreshOffice(workday: Boolean) {
    if (profile != GatewayProfile.BRIDGE || busy || endpoint.isBlank()) return
    if (access == null && !configure(endpoint, null, GatewayProfile.BRIDGE)) return
    syncBridgeSources(workday)
}

@Composable
internal fun Workday(store: WorkspaceStore) {
    val edit = store.office.drafts.edit
    val origin = store.enterprise.access?.issuer
    if (edit != null && origin != null && store.office.drafts.owner == draftId(store.workspaceId, origin) &&
        store.enterprise.catalog?.allows(edit) == true) {
        ResearchDraft(store)
        return
    }
    val now = localMinute()
    val sync = store.enterprise
    val brief = dayBrief(store)
    val task = sync.officialTask.takeIf { brief.pending != null }
    val events = sync.officialEvents.takeIf { brief.unread != null }
    val scope = rememberCoroutineScope()
    var expanded by remember(sync.access) { mutableStateOf(false) }
    val canRead = sync.endpoint.isNotBlank() && sync.profile == GatewayProfile.BRIDGE
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("${greeting(now.hour)}，Musk", style = PicoTheme.typography.titleMedium.copy(fontSize = 28.sp))
            Text(now.format(DateTimeFormatter.ofPattern("M 月 d 日  EEEE    HH:mm", Locale.CHINA)),
                color = PicoTheme.colorScheme.labelSecondary)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SmallButton(if (expanded) "收起简报" else "工作简报") { expanded = !expanded }
            if (canRead) {
                SmallButton("同步今日工作", !sync.refreshing) { scope.launch { sync.refreshOffice(true) } }
            } else SmallButton("设置企业连接") { store.office.opened(OfficePage.CONNECTION) }
        }
    }
    if (expanded) OfficeCard(Modifier.fillMaxWidth()) {
        Text(brief.summary, style = PicoTheme.typography.bodyLargeMultiline)
    }
    Text("工作概览", style = PicoTheme.typography.titleSmall)
    OfficeNumbers(listOf(
        "本地待处理" to (brief.pending?.toString() ?: "—"),
        "未读历史事件" to (brief.unread?.toString() ?: "—"),
        "稍后处理" to (brief.later?.toString() ?: "—"),
    ))
    Text("${brief.source}。 ${brief.deadline}。",
        style = PicoTheme.typography.bodySmall, color = PicoTheme.colorScheme.labelSecondary)
    Row(horizontalArrangement = Arrangement.spacedBy(OfficeDesign.gap)) {
        OfficeCard(Modifier.weight(1.6f)) {
            Text("任务与交付", style = PicoTheme.typography.titleSmall)
            OfficialOfficeTask(store)
            if (task == null) {
                val summary = sync.bridge?.task
                if (summary != null) {
                    Text("Office · 第 ${summary.revision} 次修订")
                    for (round in summary.rounds) Text("第 ${round.number} 轮 · ${officeStatusWithSource(round.state)}")
                } else Text("同步后可查看获准的 Office 任务。")
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(OfficeDesign.gap)) {
            OfficeCard(Modifier.fillMaxWidth()) {
                Text("需要关注", style = PicoTheme.typography.titleSmall)
                if (events == null) Text("尚未同步企业事件。")
                else {
                    val pending = events.filter { sync.eventState("bridge002", it.id) != "read" }
                    if (pending.isEmpty()) Text("已读完本次同步的事件。")
                    for (event in pending.take(3)) {
                        Text(event.displayTitle(sync.catalog?.resources.orEmpty()), style = PicoTheme.typography.bodyMedium)
                        Text("${event.at.take(10)}  ·  ${officeStatus(event.state)}", style = PicoTheme.typography.bodySmall,
                            color = PicoTheme.colorScheme.labelSecondary)
                    }
                }
                SmallButton("查看消息") { store.office.opened(OfficePage.MESSAGES) }
            }
            OfficeCard(Modifier.fillMaxWidth()) {
                Text("公司连接", style = PicoTheme.typography.titleSmall)
                Text(sync.catalog?.let { "${it.modules.size} 个登记模块 · ${it.scopes.size} 项只读授权" } ?: sync.status)
                SmallButton("查看工作档案") { store.office.opened(OfficePage.FILES) }
            }
        }
    }
}

@Composable
internal fun ResearchDesk(store: WorkspaceStore) {
    val enterprise = store.enterprise
    val navigator = LocalSpatialNavigator.current
    val scope = rememberCoroutineScope()
    val issuer = enterprise.access?.issuer
    val assets = enterprise.catalog?.resources.orEmpty().filter { it.scope == "rc" }
    val session = store.objects
    var active by remember(session, issuer) { mutableStateOf<BridgeResource?>(null) }
    var peer by remember(session, issuer) { mutableStateOf<BridgeResource?>(null) }
    var compare by remember(session, issuer) { mutableStateOf(false) }
    var metadata by remember(session, issuer) { mutableStateOf(false) }
    if (issuer != null && assets.isNotEmpty()) {
        ChoiceStrip {
            assets.forEach { resource ->
                OfficeChoice(resource.comparisonLabel(assets), !compare && (active?.takeIf { it in assets } ?: assets.first()) == resource) {
                    active = resource
                    compare = false
                }
            }
            if (assets.size >= 2) OfficeChoice("对比实验", compare) { compare = true }
            SmallButton(if (metadata) "收起登记信息" else "登记信息") { metadata = !metadata }
        }
        val primary = active?.takeIf { it in assets } ?: assets.first()
        val peers = assets.filterNot { it.assetId == primary.assetId && it.version == primary.version }
        val other = peer?.takeIf { it in peers } ?: peers.firstOrNull()
        if (compare && peers.size > 1) ChoiceStrip {
            Text("对照对象")
            for (option in peers) OfficeChoice("${option.assetId} · v${option.version}", option == other) { peer = option }
        }
        val selected = if (compare && other != null) listOf(primary, other) else listOf(primary)
        val records = selected.mapNotNull { store.readonly.official(issuer, it) }
        if (records.size != selected.size) {
            OfficeCard(Modifier.fillMaxWidth()) {
                Text(if (compare) "同源实验对照" else "历史回测 · ${selected.first().assetId}  v${selected.first().version}",
                    style = PicoTheme.typography.titleMedium)
                Text("按授权读取正式策略、原生指标与曲线。只在本地比较，不执行新回测。")
                SmallButton(if (compare) "读取两份正式回测" else "读取绩效与配置", !enterprise.busy) {
                    val reader = enterprise.access
                    scope.launch {
                        for (resource in selected) {
                            if (enterprise.access !== reader || store.objects !== session) break
                            enterprise.readOfficial(resource, { store.objects === session })
                        }
                    }
                }
            }
        } else if (compare && records.size == 2) {
            val (first, second) = records
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SmallButton("大屏比较") {
                    navigator.openWindowContainer(RESEARCH_FOCUS, store.workspaceId, android.os.Bundle().apply {
                        putString("workspace", store.workspaceId)
                        putString("origin", draftId(issuer))
                        putStringArray("pair", selected.map { draftId(it.module, it.assetId, it.version, it.digest) }.toTypedArray())
                    })
                }
            }
            ComparisonGroupActions(store, issuer, records)
            OfficialCurveComparison(enterprise, first, second)
        } else if (records.size == 1) {
            val record = records.single()
            OfficeNumbers(record.cryptoHighlightPairs())
            record.curveSource?.let { OfficialCurveView(enterprise, it) }
            ReadonlyPreview(record, condensed = true)
        }
        Text("独立结果窗口", style = PicoTheme.typography.titleSmall)
        OfficialResources(store, "rc")
    }
    if (assets.isEmpty() || metadata) {
        OfficialCatalogActions(store)
        enterprise.bridge?.let { data ->
            BridgeRcPreview(data) {
                if (enterprise.bridge !== data || enterprise.loadingAcceptance || enterprise.acceptanceStale ||
                    enterprise.access?.isActive != true) return@BridgeRcPreview
                val origin = enterprise.access?.issuer ?: return@BridgeRcPreview
                store.readonly.put(origin, data.asset)
                navigator.openEnterpriseObject(store, data.asset, origin)
            }
        }
    }
}
