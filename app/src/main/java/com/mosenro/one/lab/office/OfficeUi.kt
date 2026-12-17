package com.mosenro.one.lab.office

import com.mosenro.one.lab.objects.comparisonMembers
import com.mosenro.one.lab.objects.referenceLabel
import androidx.compose.foundation.layout.width
import androidx.compose.ui.text.style.TextOverflow
import com.pico.spatial.ui.design.Button
import com.pico.spatial.ui.design.ButtonDefaults
import com.mosenro.one.lab.design.ChoiceStrip
import com.mosenro.one.lab.design.OfficeChoice
import com.mosenro.one.lab.workspace.isOffice
import com.mosenro.one.lab.integration.OfficialCurveComparison
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.horizontalScroll
import com.pico.spatial.ui.design.TitleBar
import android.os.Bundle
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.mosenro.one.lab.design.OfficeDesign
import com.mosenro.one.lab.design.OfficeMaterial
import com.mosenro.one.lab.design.OfficeSurface
import com.mosenro.one.lab.design.WIDGETS_ID
import com.mosenro.one.lab.CONSOLE_ID
import com.mosenro.one.lab.SETTINGS_ID
import com.mosenro.one.lab.integration.AssetType
import com.mosenro.one.lab.integration.ReadonlyPreview
import com.mosenro.one.lab.integration.OfficialCurveView
import com.mosenro.one.lab.integration.BridgeDatasetList
import com.mosenro.one.lab.integration.BridgeRcPreview
import com.mosenro.one.lab.integration.BridgeTaskPreview
import com.mosenro.one.lab.integration.ConnectionHealth
import com.mosenro.one.lab.integration.GatewayProfile
import com.mosenro.one.lab.integration.permit
import com.mosenro.one.lab.integration.ReadonlyScreen
import com.mosenro.one.lab.integration.openEnterpriseObject
import com.mosenro.one.lab.integration.reference
import com.mosenro.one.lab.objects.OBJECT_DETAIL
import com.mosenro.one.lab.objects.DropAction
import com.mosenro.one.lab.objects.ObjectKind
import com.mosenro.one.lab.objects.Provenance
import com.mosenro.one.lab.objects.SpatialObject
import com.mosenro.one.lab.workspace.Environment
import com.mosenro.one.lab.workspace.focusOffice
import com.mosenro.one.lab.workspace.SmallButton
import com.mosenro.one.lab.workspace.WorkspaceStore
import com.mosenro.one.lab.workspace.switchEnvironment
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.platform.containers.LocalSpatialNavigator
import com.pico.spatial.ui.platform.containers.SpatialNavigator
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.launch

private val mint = Color(0xFF80CEB6)
private val amber = Color(0xFFFFBA82)
private val slate = Color(0xFF79979B)
private val bubble = Color(0xFF203B39)
private val cloud = Color(0xFFF3FAF7)

internal fun SpatialObject.inOffice() = reference.provenance == Provenance.AUTHORIZED ||
    kind == ObjectKind.FOLDER || kind == ObjectKind.BIN || kind == ObjectKind.WIDGET || isAssetGroup

internal fun SpatialNavigator.officeAction(store: WorkspaceStore, action: OfficeAction, focus: ComparisonFocus? = null) {
    val page = when (action) {
        is OfficeAction.Open -> action.page
        OfficeAction.RestoreRecent -> store.office.recent
    }
    store.office.opened(page, focus)
    openWindowContainer(OFFICE_ID, "office")
}

@Composable
internal fun AssistantBadge(store: WorkspaceStore, onClick: () -> Unit) {
    val tint = assistantTint(store)
    Canvas(Modifier.size(52.dp).semantics { contentDescription = "智能光球" }
        .clickable(role = Role.Button, onClick = onClick)) {
        drawCircle(Brush.radialGradient(listOf(cloud, tint, Color(0xFF213C43)),
            center = center.copy(x = size.width * 0.38f, y = size.height * 0.37f), radius = size.width * 0.49f),
            radius = size.width * 0.42f)
    }
}

private fun assistantTint(store: WorkspaceStore) = when (store.enterprise.health) {
    ConnectionHealth.CONNECTED -> mint
    ConnectionHealth.ISSUE -> amber
    ConnectionHealth.DISCONNECTED, ConnectionHealth.CONNECTING -> slate
}

@Composable
internal fun AssistantMenu(store: WorkspaceStore) {
    val navigator = LocalSpatialNavigator.current
    val scope = rememberCoroutineScope()
    val office = store.office
    if (office.journalOpen) {
        SecretaryPanel(store)
        return
    }
    var controls by remember { mutableStateOf(false) }
    var commands by remember { mutableStateOf(false) }
    val now = localMinute()
    val bridge = store.enterprise.bridge
    var note by remember(store.workspaceId) { mutableStateOf<String?>(null) }
    val catalog = store.enterprise.dailyDisplayDirectory()
    val ready = store.enterprise.directoryCurrent && catalog != null
    val dataReady = (store.enterprise.market != null || bridge != null && !store.enterprise.acceptanceStale) &&
        store.enterprise.access?.isActive == true && store.enterprise.health == ConnectionHealth.CONNECTED
    val entries = if (catalog == null) listOf(
        "企业总部" to OfficePage.TASKS, "打开 RC" to OfficePage.RC, "科特勒" to null,
        "科研团队" to null, "数据中心" to OfficePage.DATA, "待办" to OfficePage.TASKS, "设置" to OfficePage.CONNECTION,
    ) else catalog.modules.map { module ->
        val rc = module.id != null && module.source == "rc" && catalog.modules.permit("rc") &&
            catalog.resources.any { it.scope == "rc" }
        val page = if (module.state == "formal_endpoint_unverified") null else when (module.id) {
            "office" -> OfficePage.TASKS
            "DEP-001" -> OfficePage.DATA
            "grok-kotler" -> OfficePage.REPORTS.takeIf { catalog.resources.any { it.scope == "kotler" } }
            "antigravity" -> OfficePage.REPORTS.takeIf { catalog.resources.any { it.scope == "baw" } }
            "codex-engineering" -> OfficePage.CONNECTION
            else -> OfficePage.RC.takeIf { rc }
        }
        val label = when (module.id) {
            "office" -> "企业总部"
            "grok-kotler" -> "科特勒"
            "antigravity" -> "科研团队"
            "DEP-001" -> "数据中心"
            "codex-engineering" -> "工程"
            else -> when {
                module.state == "formal_endpoint_unverified" -> "A 股 RC"
                rc -> "数字货币 RC"
                else -> module.label
            }
        }
        label to page
    } + ("设置" to OfficePage.CONNECTION)

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("智能光球", style = PicoTheme.typography.titleMedium)
            SmallButton("关闭光球菜单") { navigator.closeWindowContainer() }
        }
        Text("${greeting(now.hour)}，Musk  ·  ${store.enterprise.status}", color = cloud,
            modifier = Modifier.background(bubble, RoundedCornerShape(17.dp, 17.dp, 17.dp, 4.dp))
                .padding(horizontal = 14.dp, vertical = 8.dp))
        note?.let { Text(it) }
        if (commands) {
            VoiceControls(store, { commands = false }) { action ->
                navigator.officeAction(store, action)
                navigator.closeWindowContainer(ASSISTANT_MENU_ID, "assistant")
            }
            return@Column
        }
        if (!controls) BoxWithConstraints(Modifier.fillMaxWidth().height(198.dp)) {
            val radiusX = (maxWidth / 2 - 62.dp).coerceAtLeast(50.dp)
            val radiusY = 74.dp
            for ((index, entry) in entries.withIndex()) {
                val (label, page) = entry
                val angle = 2 * PI * index / entries.size - PI / 2
                val enabled = when (page) {
                    null -> false
                    OfficePage.CONNECTION, OfficePage.TASKS -> true
                    OfficePage.DATA -> dataReady
                    OfficePage.RC -> catalog == null || ready
                    else -> ready
                }
                Box(Modifier.align(Alignment.Center).offset(radiusX * cos(angle).toFloat(),
                    radiusY * sin(angle).toFloat())) {
                    Button(
                        modifier = Modifier.width(116.dp),
                        size = ButtonDefaults.Small,
                        enabled = enabled,
                        onClick = {
                            if (page != null) {
                                navigator.officeAction(store, OfficeAction.Open(page))
                                navigator.closeWindowContainer(ASSISTANT_MENU_ID, "assistant")
                            }
                        },
                    ) {
                        Text(label, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            Box(Modifier.align(Alignment.Center)) {
                AssistantBadge(store) {
                    navigator.officeAction(store, OfficeAction.RestoreRecent)
                    navigator.closeWindowContainer(ASSISTANT_MENU_ID, "assistant")
                }
            }
        }
        if (!controls && catalog == null) Text("请同步获准目录后打开业务模块。", style = PicoTheme.typography.bodySmall)
        else if (!controls) Text("A 股 RC 入口待核验  ·  工程仅登记", style = PicoTheme.typography.bodySmall)
        if (!controls) {
            val message = assistantProactive(store, now.atZone(java.time.ZoneId.systemDefault()))
            if (message.isNotEmpty()) Text(message, style = PicoTheme.typography.bodyMediumMultiline)
            SecretaryDeliveries(store)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            SmallButton("恢复最近办公") {
                navigator.officeAction(store, OfficeAction.RestoreRecent)
                navigator.closeWindowContainer(ASSISTANT_MENU_ID, "assistant")
            }
            SmallButton("组件库") {
                navigator.openWindowContainer(WIDGETS_ID, "widgets")
                navigator.closeWindowContainer(ASSISTANT_MENU_ID, "assistant")
            }
            SmallButton("打开消息") {
                navigator.officeAction(store, OfficeAction.Open(OfficePage.MESSAGES))
                navigator.closeWindowContainer(ASSISTANT_MENU_ID, "assistant")
            }
            SmallButton(if (controls) "返回菜单" else "空间设置") { controls = !controls }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SmallButton("语音与文字指令") { commands = true }
            SmallButton("想法与安排") {
                office.showPlans = false
                office.journalOpen = true
            }
            if (store.activeEnvironment.isOffice || store.activeEnvironment == Environment.SYSTEM) {
                SmallButton("休息一下", !store.arranging && !store.enterprise.busy && !store.desk.restoring && store.objects.grabbed == null) {
                    store.officeBreak.requested = true
                    navigator.closeWindowContainer(ASSISTANT_MENU_ID, "assistant")
                }
            }
        }
        if (!controls) return@Column
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            SmallButton("工作区设置") { navigator.openWindowContainer(SETTINGS_ID) }
            if (office.hidden) SmallButton("召回光球") { office.show(true) }
            else SmallButton("隐藏光球") { office.show(false); navigator.closeWindowContainer() }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for ((mode, text) in listOf(Environment.SYSTEM to "系统环境", Environment.OFFICE_FOREST to "森林办公")) {
                SmallButton(text, !store.arranging && store.activeEnvironment != mode) {
                    scope.launch {
                        store.arranging = true
                        try { note = switchEnvironment(navigator, store, mode) }
                        finally { store.arranging = false }
                    }
                }
            }
            SmallButton("开发诊断", !store.arranging) {
                scope.launch {
                    if (store.office.focused) focusOffice(navigator, store, false)
                    navigator.openWindowContainer(CONSOLE_ID)
                    navigator.closeWindowContainer(ASSISTANT_MENU_ID, "assistant")
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            SmallButton("进入空间办公", !store.arranging && store.activeEnvironment != Environment.OFFICE_MIXED) {
                scope.launch {
                    office.show(true)
                    store.arranging = true
                    try { note = switchEnvironment(navigator, store, Environment.OFFICE_MIXED) }
                    finally { store.arranging = false }
                }
            }
            SmallButton(if (office.pinned) "解锁位置" else "固定位置") { office.pin(!office.pinned) }
            SmallButton(if (office.follow) "停止跟随" else "预览跟随", store.activeEnvironment.isOffice && !office.pinned && !office.hidden) {
                office.previewFollow(!office.follow)
            }
        }
        if (store.activeEnvironment.isOffice && !office.hidden) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                SmallButton("向左移光球", !office.pinned && !office.follow) { office.move(office.pose.translated(-0.10f, 0f, 0f)) }
                SmallButton("向右移光球", !office.pinned && !office.follow) { office.move(office.pose.translated(0.10f, 0f, 0f)) }
            }
        }
    }
}

@Composable
internal fun OfficeWindow(store: WorkspaceStore) {
    val navigator = LocalSpatialNavigator.current
    val scope = rememberCoroutineScope()
    var layoutNote by remember(store.workspaceId) { mutableStateOf<String?>(null) }
    val page = store.office.recent
    val sync = store.enterprise
    val snapshot = sync.bridge.takeIf { sync.profile == GatewayProfile.BRIDGE }
    OfficeMaterial(store.design, if (page == OfficePage.RC) OfficeSurface.RESEARCH else OfficeSurface.GENERAL) {
        Column(Modifier.fillMaxSize().padding(OfficeDesign.inset), verticalArrangement = Arrangement.spacedBy(OfficeDesign.gap)) {
            TitleBar(title = {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(if (page == OfficePage.RC) "RC 研究工作区" else "企业办公",
                        style = PicoTheme.typography.titleMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (!store.office.focused && (store.state.panels.values.any { it.open && !it.minimized } ||
                            store.state.comparisons.isNotEmpty())) {
                            SmallButton("专注办公", !store.arranging) {
                                scope.launch {
                                    layoutNote = if (focusOffice(navigator, store, true)) null
                                        else "部分诊断窗口未能切换，请在光球的开发诊断中检查。"
                                }
                            }
                        }
                        val history = dayBrief(store).unread
                        val menu = if (store.office.pinned && history != null && history > 0) "光球菜单 · 未读 $history 条" else "光球菜单"
                        SmallButton(menu) { navigator.openWindowContainer(ASSISTANT_MENU_ID, "assistant") }
                        SmallButton("工作组件") { navigator.openWindowContainer(WIDGETS_ID, "widgets") }
                        SmallButton("关闭企业办公") { navigator.closeWindowContainer() }
                    }
                }
            })
            ChoiceStrip {
                for (tab in listOf(OfficePage.TASKS, OfficePage.RC, OfficePage.REPORTS, OfficePage.MESSAGES,
                    OfficePage.FILES, OfficePage.DATA, OfficePage.CONNECTION)) {
                    OfficeChoice(tab.label, tab == page) { store.office.opened(tab) }
                }
            }
            layoutNote?.let { Text(it, style = PicoTheme.typography.bodySmall) }
            val scroll = key(page, store.workspaceId) { rememberScrollState() }
            Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(scroll), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (page == OfficePage.CONNECTION) {
                    if (store.office.focused) SmallButton("恢复诊断窗", !store.arranging) {
                        scope.launch {
                            layoutNote = if (focusOffice(navigator, store, false)) null else "部分诊断窗口未能恢复。"
                        }
                    }
                    OfficialCatalogActions(store)
                    ReadonlyScreen(store)
                    return@Column
                }
                if (sync.health == ConnectionHealth.CONNECTED) {
                    val hint = if (scroll.canScrollForward) "    ·    向下滚动查看更多 ↓" else ""
                    Text("${sync.freshnessLabel}$hint", style = PicoTheme.typography.bodySmall,
                        color = PicoTheme.colorScheme.labelSecondary)
                } else Text(sync.status, style = PicoTheme.typography.bodySmall)
                if (sync.health != ConnectionHealth.CONNECTED && snapshot != null) {
                    Text("显示上次读取的数据 · ${sync.syncedAt}", style = PicoTheme.typography.bodySmall)
                }
                if (snapshot == null && sync.catalog == null && page != OfficePage.FILES &&
                    page != OfficePage.TASKS && page != OfficePage.MESSAGES) {
                    Text("请连接已获准的 Bridge 001，以读取企业数据。")
                }
                if (page != OfficePage.TASKS && sync.endpoint.isNotBlank() && sync.profile == GatewayProfile.BRIDGE && !sync.busy &&
                    sync.health != ConnectionHealth.CONNECTED) {
                    SmallButton("连接已保存的入口") {
                        scope.launch { sync.refreshOffice(page == OfficePage.TASKS) }
                    }
                }
                if (snapshot != null && sync.catalog == null && page != OfficePage.RC) OfficialCatalogActions(store)
                when (page) {
                    OfficePage.RC -> ResearchDesk(store)
                    OfficePage.REPORTS -> ReportShelf(store)
                    OfficePage.DATA -> {
                        val session = store.objects
                        val user = sync.access
                        com.mosenro.one.lab.integration.MarketExplorer(sync) { resource ->
                            scope.launch {
                                sync.readOfficial(resource, { store.objects === session && sync.access === user }) { asset, issuer ->
                                    navigator.openEnterpriseObject(store, asset, issuer)
                                }
                            }
                        }
                        if (snapshot != null) {
                            Text(sync.acceptanceLabel)
                            BridgeDatasetList(snapshot.datasets)
                        } else if (sync.directoryCurrent && !sync.acceptanceStale) {
                            sync.independentDatasets?.let { BridgeDatasetList(it) }
                        }
                    }
                    OfficePage.TASKS -> Workday(store)
                    OfficePage.FILES -> OfficeFiles(store, scroll)
                    OfficePage.MESSAGES -> OfficialMessages(store)
                    OfficePage.CONNECTION -> Unit
                }
            }
        }
    }
}

@Composable
private fun OfficeFiles(store: WorkspaceStore, scroll: androidx.compose.foundation.ScrollState) {
    val navigator = LocalSpatialNavigator.current
    val session = store.objects
    val layout = session.layout
    val shelves = remember(layout) { layout.officeFileShelves() }
    val folders = layout.objects.values.filter { it.kind == ObjectKind.FOLDER && layout.visible(it.id) }
    val bin = layout.objects.values.firstOrNull { it.kind == ObjectKind.BIN }
    val scope = rememberCoroutineScope()
    var location by remember(session) { mutableStateOf(FILE_DESKTOP) }
    var expanded by remember(session) { mutableStateOf<String?>(null) }
    var multiple by remember(session) { mutableStateOf(false) }
    var chosen by remember(session) { mutableStateOf(emptyList<String>()) }
    val current = shelves.firstOrNull { it.id == location } ?: shelves.first()
    val ignored = current.id == bin?.id

    fun browse(id: String) {
        location = id
        multiple = false
        chosen = emptyList()
        expanded = null
    }
    val request = store.office.comparisonFocus
    var directed by remember(session) { mutableStateOf<String?>(null) }
    LaunchedEffect(session.selected) {
        if (request != null) return@LaunchedEffect
        // Opening a folder or bin from the spatial stage targets the matching shelf.
        if (shelves.any { it.id == session.selected }) browse(session.selected)
    }
    fun move(item: SpatialObject, destination: SpatialObject) {
        session.transfer(item.id, destination.id)
        if (session.layout.relationships[item.id]?.parent == destination.id) browse(destination.id)
    }
    fun extract(item: SpatialObject) {
        session.extract(item.id, true)
        if (session.layout.visible(item.id)) browse(FILE_DESKTOP)
    }
    fun open(item: SpatialObject) {
        if (item.closed) session.close(item.id, false)
        navigator.openWindowContainer(OBJECT_DETAIL, "${store.workspaceId}:${item.id}", Bundle().apply {
            putString("object", item.id)
            putString("workspace", store.workspaceId)
        })
    }
    fun showGroup(group: SpatialObject) {
        expanded = group.id
        if (!group.isReportSet) {
            val pair = store.currentComparison(group.id) ?: return
            scope.launch {
                store.readComparison(pair) { expanded == group.id && location == pair.shelf && !multiple }
            }
            return
        }
        val members = layout.children(group.id).mapNotNull(layout.objects::get)
            .filter { it.reference.provenance == Provenance.AUTHORIZED }
        val reader = store.enterprise.access?.takeIf { it.isActive && !store.enterprise.authDenied } ?: return
        if (members.none { it.reference.issuer == reader.issuer }) return
        if (members.all { it.referenceLabel(store).verified && store.readonly.preview(it.reference) != null }) return
        scope.launch {
            if (store.enterprise.catalog == null) store.enterprise.syncBridge002()
            for (child in members) {
                if (store.objects !== session || store.enterprise.access !== reader || !reader.isActive || store.enterprise.authDenied) break
                val ref = child.reference
                val resource = store.enterprise.catalog?.find(ref.module, ref.id, ref.version) ?: continue
                if (ref.issuer == reader.issuer && store.readonly.preview(ref) == null) {
                    store.enterprise.readOfficial(resource, { store.objects === session })
                }
            }
        }
    }

    LaunchedEffect(request, session) {
        val target = request ?: return@LaunchedEffect
        val group = target.group
        store.office.consumed(target)
        if (store.workspaceId != target.workspace || store.enterprise.authEpoch != target.epoch ||
            store.objects !== session || store.currentComparison(group.id) != group ||
            shelves.none { it.id == group.shelf && it.entries.any { entry -> entry.id == group.id } }) return@LaunchedEffect
        browse(group.shelf)
        directed = group.id
        showGroup(layout.objects.getValue(group.id))
        scroll.scrollTo(0)
    }
    ChoiceStrip {
        for (shelf in shelves) OfficeChoice("${shelf.label} · ${shelf.entries.size}", current.id == shelf.id) {
            browse(shelf.id)
        }
    }
    if (current.id == FILE_DESKTOP) {
        ChoiceStrip {
            val checks = current.entries.filter { !it.pinned && it.id in chosen }
            SmallButton(if (multiple) "退出多选" else "多选投递") {
                multiple = !multiple
                chosen = emptyList()
            }
            if (multiple && checks.isNotEmpty()) {
                Text("已选 ${checks.size} 项")
                if (checks.size >= 2 && checks.all { it.kind == ObjectKind.REPORT }) {
                    SmallButton("组成联合阅读组") {
                        if (session.batch(chosen, null)) browse(FILE_DESKTOP)
                    }
                }
                for (target in folders + listOfNotNull(bin)) {
                    val name = if (target.kind == ObjectKind.BIN) "批量忽略" else "批量收纳到${target.title}"
                    SmallButton(name, checks.isNotEmpty() && checks.size == chosen.size) {
                        if (session.batch(chosen, target.id)) browse(target.id)
                    }
                }
            }
            if (session.canUndo) SmallButton("撤销上次操作") { session.undoDrop(); browse(FILE_DESKTOP) }
            if (session.canRedo) SmallButton("重做上次操作") { session.redoDrop(); browse(FILE_DESKTOP) }
        }
        if (multiple) Text(if (chosen.isEmpty()) "选择要收纳、忽略或组成阅读组的对象。" else "已选择 ${chosen.size} 项，仅更改本地引用。", style = PicoTheme.typography.bodySmall)
    }
    if (ignored) Text("仅隐藏本地引用，企业原件保留。", style = PicoTheme.typography.bodySmall)
    if (current.entries.isEmpty()) {
        Text(when {
            ignored -> "暂无已忽略的业务对象。"
            current.id == FILE_DESKTOP -> "桌面暂无业务对象。可从报告或科研工作区打开已授权的内容。"
            else -> "此文件夹暂时为空。"
        }, color = PicoTheme.colorScheme.labelSecondary)
    }
    val entries = remember(current, directed) {
        current.entries.withIndex().sortedByDescending { it.value.id == directed }
    }
    for ((index, item) in entries) key(item.id) {
        val label = item.referenceLabel(store, index + 1)
        val group = item.kind == ObjectKind.GROUP
        val link = layout.relationships[item.id]
        val members = if (group) layout.children(item.id).mapNotNull(layout.objects::get)
            .filter { it.reference.provenance == Provenance.AUTHORIZED } else emptyList()
        val labels = members.mapIndexed { position, member -> member.referenceLabel(store, position + 1) }
        val detail = when {
            group -> labels.joinToString("   /   ") { it.memberDetail(item.isReportSet) }
            item.widget != null -> if (item.pinned) "位置已固定" else "本地组件"
            item.kind == ObjectKind.FOLDER -> "本地文件夹"
            else -> label.detail
        }
        Column(Modifier.fillMaxWidth().background(PicoTheme.colorScheme.fillTertiary,
            RoundedCornerShape(OfficeDesign.corner)).padding(horizontal = OfficeDesign.inset, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(OfficeDesign.gap)) {
                Column(Modifier.weight(1f)) {
                    Text(label.name, style = PicoTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(detail, color = PicoTheme.colorScheme.labelSecondary, style = PicoTheme.typography.bodySmall,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                when {
                    multiple && item.pinned -> Text("先解锁组件再投递", style = PicoTheme.typography.bodySmall)
                    multiple && current.id == FILE_DESKTOP -> OfficeChoice(
                        if (item.id in chosen) "已选 · ${label.name}" else "选择 · ${label.name}", item.id in chosen,
                    ) {
                        if (!item.pinned) chosen = if (item.id in chosen) chosen - item.id else chosen + item.id
                    }
                    ignored -> SmallButton("恢复忽略") { extract(item) }
                    item.closed -> SmallButton("恢复到桌面") {
                        session.close(item.id, false)
                        browse(FILE_DESKTOP)
                    }
                    item.isReportSet -> SmallButton(if (expanded == item.id) "收起阅读组" else "展开阅读组") {
                        if (expanded == item.id) expanded = null else showGroup(item)
                    }
                    group && expanded == item.id -> SmallButton("收起比较组") { expanded = null }
                    group -> SmallButton("打开比较组 · ${label.name}", !store.enterprise.busy) { showGroup(item) }
                    item.kind == ObjectKind.FOLDER -> SmallButton("进入文件夹") { browse(item.id) }
                    item.widget != null -> SmallButton("组件库") { navigator.openWindowContainer(WIDGETS_ID, "widgets") }
                    else -> SmallButton("打开 ${label.name}") { open(item) }
                }
                if (link != null && !ignored) SmallButton(if (item.isReportSet) "取出阅读组" else if (group) "取出比较组" else "取出") { extract(item) }
                if (!multiple && group && layout.visible(item.id)) SmallButton(if (item.isReportSet) "拆分阅读组" else "拆分正式比较组") { session.split(item.id) }
            }
            if (!multiple && layout.visible(item.id) && !item.pinned) ChoiceStrip {
                for (folder in folders) {
                    SmallButton(if (item.isReportSet) "阅读组放入 ${folder.title}" else if (group) "比较组放入 ${folder.title}" else "放入 ${folder.title}") { move(item, folder) }
                }
                if (bin != null) SmallButton("移入垃圾桶") { move(item, bin) }
            }
        }
        if (!multiple && group && expanded == item.id && !ignored) {
            for ((position, member) in members.withIndex()) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val memberLabel = labels[position]
                SmallButton("打开 ${memberLabel.name}") { open(member) }
                SmallButton("取出 ${memberLabel.extractName(item.isReportSet)}") { extract(member) }
            }
            if (item.isReportSet) {
                for ((position, member) in members.withIndex()) {
                    val memberLabel = labels[position]
                    val summary = if (memberLabel.verified) store.readonly.preview(member.reference)?.summary else null
                    Text(memberLabel.reportHeading, style = PicoTheme.typography.titleSmall)
                    Text(summary?.takeIf { it.isNotBlank() } ?: "请打开已授权的原始报告查看内容。",
                        maxLines = 3, overflow = TextOverflow.Ellipsis)
                }
            } else {
                val sync = store.enterprise
                val original = store.currentComparison(item.id)
                val epoch = sync.authEpoch
                val catalog = sync.dailyDisplayDirectory()
                val selection = store.desk.research.checkpoint
                val pair = if (catalog != null) original?.orderedFor(store.workspaceId, catalog, selection) else null
                val records = pair?.records(store.readonly)
                val token = if (catalog != null) pair?.key(store.workspaceId, catalog) else null
                fun ready() = !store.desk.restoring && !store.arranging && store.objects === session &&
                    sync.authEpoch == epoch && catalog != null && sync.dailyDirectory() === catalog &&
                    expanded == item.id && store.currentComparison(item.id) == original &&
                    store.desk.research.checkpoint == selection
                when {
                    pair != null && records != null && token != null -> {
                        ChoiceStrip {
                            SmallButton("在三窗继续比较", ready()) {
                                if (ready() && pair.records(store.readonly) != null) {
                                    store.desk.choose(DeskMode.BACKTEST)
                                    if (store.desk.research.checkpoint != token) store.desk.research.restore(token)
                                    store.desk.openSides(navigator, store)
                                    navigator.closeWindowContainer()
                                }
                            }
                            Text("主实验 ${records[0].id}    ·    对照 ${records[1].id}")
                        }
                        ComparisonColumns(store, records)
                    }
                    members.size < 2 -> Text("组合成员不足，可先取出比较组再拆分。")
                    sync.busy -> Text("正在核对两个锁定版本…")
                    catalog == null -> Text("请连接原来源，再读取比较组。")
                    pair == null || token == null -> Text("来源、授权或版本不匹配。请分别核对两份结果。")
                    else -> {
                        Text("两份锁定结果尚未完成核验，暂不比较。")
                        SmallButton("重读两个锁定版本", ready()) { if (ready()) showGroup(item) }
                    }
                }
            }
        }
    }
    if (!ignored && current.id != FILE_CLOSED) key(current.id) {
        CompareSavedResults(store, current.entries.filter { it.reference.provenance == Provenance.AUTHORIZED })
    }
}

@Composable
private fun CompareSavedResults(store: WorkspaceStore, assets: List<SpatialObject>) {
    val candidates = assets.filter { it.kind == ObjectKind.BACKTEST && it.configPart == null }
    if (candidates.isEmpty()) return
    val currentIssuer = store.enterprise.access?.issuer
    val ready = candidates.filter { it.referenceLabel(store).verified }.mapNotNull { item ->
        store.readonly.preview(item.reference)?.takeIf { it.type == AssetType.BACKTEST && !it.simulated }
    }.distinctBy { Triple(it.module, it.id, it.version) }
    var selected by remember(store.workspaceId, currentIssuer) { mutableStateOf(emptyList<Triple<String, String, String>>()) }
    Text("回测对照", style = PicoTheme.typography.titleSmall)
    if (ready.size < 2) Text("请在详情窗口读回至少两份同一入口授权的真实历史回测版本。")
    val keys = ready.map { Triple(it.module, it.id, it.version) }.toSet()
    val visibleSelection = selected.filter { it in keys }
    for (result in ready) {
        val id = Triple(result.module, result.id, result.version)
        val active = id in visibleSelection
        SmallButton(if (active) "移出对照 · ${result.id} v${result.version}"
            else "加入对照 · ${result.id} v${result.version}", active || visibleSelection.size < 2) {
            selected = if (active) visibleSelection - id else visibleSelection + id
        }
    }
    val pair = visibleSelection.mapNotNull { id -> ready.firstOrNull { Triple(it.module, it.id, it.version) == id } }
    if (pair.size != 2) return
    val session = store.objects
    val expected = currentIssuer?.let { issuer -> pair.map { it.reference(issuer) } }.orEmpty()
    val candidateIds = candidates.mapTo(mutableSetOf()) { it.id }
    val objects = session.layout.comparisonMembers(expected, candidateIds)
    if (objects.size == 2) SmallButton("合并为正式空间比较组") {
        val reader = store.enterprise.access
        if (reader?.isActive == true && reader.issuer == currentIssuer && store.objects === session &&
            session.layout.comparisonMembers(expected, candidateIds) == objects &&
            objects.all { it.referenceLabel(store).verified } && expected.map(store.readonly::preview) == pair) {
            session.transfer(objects[1].id, objects[0].id)
        }
    } else Text("请将每份选定的同源回测各保留一个可见实例，再合并。")
    ComparisonColumns(store, pair)
}

@Composable
internal fun ComparisonColumns(store: WorkspaceStore, pair: List<com.mosenro.one.lab.integration.AssetRecord>) {
    val (first, second) = pair
    val incompleteRange = pair.any { it.rangeStart == null || it.rangeEnd == null }
    if (incompleteRange) Text("至少一份回测未提供完整日期区间。")
    else if (first.rangeStart != second.rangeStart || first.rangeEnd != second.rangeEnd) {
        Text("日期区间不同。两个图表各自使用原始区间和原始样本。")
    }
    if (first.strategyVersion != second.strategyVersion) Text("策略版本不同。")
    if (first.parameters != second.parameters) Text("实验参数不同。")
    val combined = first.curveSource != null && second.curveSource != null
    if (combined) OfficialCurveComparison(store.enterprise, first, second)
    else Text("每个图表采用独立纵轴，按原始指标及参数比较。")
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        for (record in pair) Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(record.title, style = PicoTheme.typography.titleSmall)
            if (!combined) record.curveSource?.let { OfficialCurveView(store.enterprise, it) }
            ReadonlyPreview(record)
        }
    }
}
