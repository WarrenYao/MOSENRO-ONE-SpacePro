package com.mosenro.one.lab.office

import com.mosenro.one.lab.design.OfficeCard
import com.mosenro.one.lab.design.OfficeChoice
import com.mosenro.one.lab.design.ChoiceStrip
import com.mosenro.one.lab.design.OfficeDesign
import com.pico.spatial.ui.design.PicoTheme
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.key
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.mosenro.one.lab.integration.AssetRecord
import com.mosenro.one.lab.integration.BridgeTask
import com.mosenro.one.lab.integration.eventResource
import com.mosenro.one.lab.integration.openNewEnterpriseInstance
import com.mosenro.one.lab.integration.BridgeEvent
import com.mosenro.one.lab.integration.EventVisit
import com.mosenro.one.lab.integration.BridgeResource
import com.mosenro.one.lab.integration.ENTERPRISE_WEB
import com.mosenro.one.lab.integration.enterpriseWindowArgs
import com.mosenro.one.lab.integration.openEnterpriseObject
import com.mosenro.one.lab.workspace.SmallButton
import com.mosenro.one.lab.workspace.WorkspaceStore
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.platform.containers.LocalSpatialNavigator
import kotlinx.coroutines.launch

@Composable
internal fun OfficialResources(store: WorkspaceStore, scopeName: String, single: BridgeResource? = null) {
    val enterprise = store.enterprise
    val catalog = enterprise.catalog ?: return
    val navigator = LocalSpatialNavigator.current
    val scope = rememberCoroutineScope()
    val approved = catalog.resources.filter {
        it.scope in scopeName.split(',') && it.scope != "office" && (single == null || it == single)
    }
    for (resource in approved) {
        val name = if (catalog.resources.count { it.title == resource.title } > 1)
            "${resource.title} · ${resource.assetId} v${resource.version}" else resource.title
        enterprise.problem(resource)?.let { DailyNote(it) }
        SmallButton("读取 $name", !enterprise.busy && !enterprise.loading(resource)) {
            val objects = store.objects
            scope.launch {
                enterprise.readOfficial(resource, { store.objects === objects }) { asset, issuer ->
                    navigator.openEnterpriseObject(store, asset, issuer)
                }
            }
        }
    }
}

internal fun BridgeEvent.displayTitle(resources: List<BridgeResource> = BridgeResource.entries) =
    resources.singleOrNull { it.id == subject }?.title
        ?: if (source == "office.execution") "Office 任务执行" else "企业事件"

internal fun officeStatus(raw: String) = when (raw) {
    "failed" -> "执行失败"
    "delivered" -> "已交付"
    "completed" -> "已完成"
    "prepared" -> "已准备"
    else -> raw
}

internal fun officeRoundLabel(round: String, includeTime: Boolean = false): String {
    val parts = round.split(" · ")
    if (parts.size != 3 || parts.any { it.isBlank() }) return round
    val summary = "${parts[0]} · ${officeStatus(parts[1])}"
    return if (includeTime) "$summary   ·   ${localDeskStamp(parts[2])}" else summary
}

internal fun officeStatusWithSource(raw: String?): String {
    if (raw.isNullOrBlank()) return "未提供"
    val label = officeStatus(raw)
    return if (label == raw) raw else "$label（$raw）"
}

@Composable
internal fun OfficialOfficeTask(store: WorkspaceStore) {
    val enterprise = store.enterprise
    val catalog = enterprise.catalog ?: return
    val tasks = catalog.resources.filter { it.scope == "office" }
    if (tasks.isEmpty()) {
        Text("当前目录没有获准的 Office 任务。")
        return
    }
    val scope = rememberCoroutineScope()
    val current = enterprise.officialTask
    if (current == null || tasks.size > 1) {
        for (resource in tasks) {
            val label = if (tasks.size == 1 && !catalog.isolated) "读取正式 Office 任务"
                else "读取 ${resource.title} · v${resource.version} · ${resource.id}"
            SmallButton(label, !enterprise.busy) { scope.launch { enterprise.readOfficialTask(resource) } }
        }
    }
    if (current == null) return
    val issuer = enterprise.access?.issuer ?: return
    OfficeTaskDetails(store, current, issuer, embedded = true)
}

@Composable
internal fun OfficeTaskDetails(store: WorkspaceStore, current: BridgeTask, issuer: String, embedded: Boolean) {
    val enterprise = store.enterprise
    val navigator = LocalSpatialNavigator.current
    val session = store.objects
    fun verified(): AssetRecord? {
        val active = enterprise.dailyDirectory() ?: return null
        if (enterprise.access?.issuer != issuer || session !== store.objects || session.grabbed != null) return null
        val task = active.dailyTask(current) ?: return null
        val resource = active.find("bridge002.office", task.id, task.revision.toString()) ?: return null
        if (enterprise.officialTask != task) return null
        // Changing workspace clears the in-memory asset cache. The same session can still
        // hold the verified task shown directly above this button.
        return store.readonly.official(issuer, resource)?.takeIf { it.task == task } ?: resource.taskRecord(task)
    }
    var expanded by remember(issuer, current.id, current.revision) { mutableStateOf(false) }
    var source by remember(issuer, current.id, current.revision) { mutableStateOf(false) }
    val saved = store.office.taskFavorite(issuer, current.id)
    Text(current.title, style = PicoTheme.typography.titleMedium)
    Text("负责人 · ${current.owner ?: "未提供"}      截止日期 · ${current.deadline ?: "未提供"}")
    Text("任务总状态 · ${officeStatusWithSource(current.state)}      修订 ${current.revision}")
    for (round in current.roundStates) {
        Text(officeRoundLabel(round))
    }
    ChoiceStrip {
        SmallButton(if (saved) "取消本地待处理" else "加入本地待处理") {
            store.office.toggleTaskFavorite(issuer, current.id)
        }
        SmallButton(if (source) "收起交付记录" else "查看交付记录") { source = !source }
        if (embedded) SmallButton("提取任务窗口", verified() != null) {
            verified()?.let {
                store.readonly.put(issuer, it)
                navigator.openNewEnterpriseInstance(store, it, issuer)
            }
        }
    }
    if (source) {
        Text("Office · ${current.id} · 来源更新 ${current.updatedAt}", style = PicoTheme.typography.bodySmall)
        if (enterprise.officialTask == current) enterprise.taskReadAt?.let { Text("本次读取 · $it", style = PicoTheme.typography.bodySmall) }
        for (round in current.roundStates) Text(round)
        for (execution in current.executions) Text(execution)
        if (current.assets.isNotEmpty()) Text("关联成果 · ${current.assets.joinToString()}")
        else Text("任务未提供直接关联资产，交付记录按执行显示。")
    }
    SmallButton(if (expanded) "收起原始任务正文" else "打开原始任务正文") { expanded = !expanded }
    if (expanded) Text(current.brief, style = PicoTheme.typography.bodyLargeMultiline)
}

@Composable
internal fun OfficialMessages(store: WorkspaceStore) {
    val enterprise = store.enterprise
    val scope = rememberCoroutineScope()
    val navigator = LocalSpatialNavigator.current
    val directory = enterprise.catalog?.takeIf { enterprise.access?.isActive == true && !enterprise.authDenied }
    if (directory == null || !directory.eventsAvailable) {
        Text(enterprise.missingMessageLabel())
        return
    }
    val label = if (enterprise.catalog?.isolated == true) "隔离模拟" else "正式"
    SmallButton("读取或补读${label}历史事件", enterprise.directoryCurrent && !enterprise.busy && !enterprise.loadingEvents) {
        scope.launch { enterprise.readOfficialEvents() }
    }
    if (enterprise.eventsIssue != null) DailyNote(enterprise.eventsLabel)
    var latest by remember(directory, store.workspaceId) { mutableStateOf<Any?>(null) }
    val entries = enterprise.officialEvents
    if (entries == null) {
        DailyNote(enterprise.missingMessageLabel())
        return
    }
    val unread = entries.count { enterprise.eventState("bridge002", it.id) == null }
    val later = entries.count { enterprise.eventState("bridge002", it.id) == "later" }
    Text("${label}历史消息 · 共 ${entries.size} 条 · 未读 $unread 条 · 稍后 $later 条")
    DailyNote(if (enterprise.catalogStale) "上次读取的历史消息，授权目录待核对。" else "每条消息单独计数，标记仅本机有效。")
    enterprise.eventsReadAt?.let { Text("最近读取 · $it", style = PicoTheme.typography.bodySmall) }
    var filter by remember(enterprise.access) { mutableStateOf("全部") }
    ChoiceStrip {
        for (value in listOf("全部", "未读", "稍后处理", "已读")) OfficeChoice(value, filter == value) { filter = value }
    }
    val statuses = mapOf("read" to "已读", "later" to "稍后处理")
    val filtered = entries.filter { filter == "全部" || (statuses[enterprise.eventState("bridge002", it.id)] ?: "未读") == filter }
    if (filtered.isEmpty()) Text("当前筛选没有历史事件。")
    val resources = directory.resources
    filtered.forEach { event -> key(enterprise.authEpoch, event.id) {
        val state = enterprise.eventState("bridge002", event.id)
        val resource = remember(directory, event) { directory.eventResource(event) }
        var details by remember { mutableStateOf(false) }
        val subject = event.displayTitle(resources)
        val status = officeStatus(event.state)
        var failed by remember(event) { mutableStateOf(false) }
        OfficeCard(Modifier.fillMaxWidth()) {
            Text("$subject    ·    $status", style = PicoTheme.typography.titleSmall)
            Text("${event.at}   /   本机 · ${statuses[state] ?: "未读"}", color = PicoTheme.colorScheme.labelSecondary)
            if (resource == null) DailyNote("关联版本不在当前授权内，请重新同步目录。")
            else {
                DailyNote("${event.subject} · v${resource.version}")
                if (enterprise.loading(resource)) DailyNote("正在读取此版本…")
                enterprise.problem(resource)?.let { DailyNote("$it · 点按下方按钮单独重试") }
                if (failed && enterprise.problem(resource) == null) DailyNote("未确认内容可见，请核对版本或重试。")
            }
            ChoiceStrip {
                if (resource != null) SmallButton(
                    if (resource.scope == "office") "定位$status" else "确认打开 · ${resource.title}",
                    enterprise.dailyDirectory() === directory && !enterprise.loading(resource),
                ) {
                    val start = android.os.SystemClock.elapsedRealtime()
                    val ticket = Any()
                    latest = ticket
                    failed = false
                    val visit = EventVisit(store, "bridge002", listOf(event.id)) {
                        latest === ticket && enterprise.catalog === directory && event in enterprise.officialEvents.orEmpty()
                    }
                    scope.launch {
                        if (!visit.current()) return@launch
                        var record: AssetRecord? = null
                        enterprise.readOfficial(resource, visit::current) { asset, _ -> record = asset }
                        val opened = record?.let { loaded ->
                            visit.open(navigator, loaded, taskSubject = event.subject.takeIf { resource.scope == "office" })
                        } == true
                        if (visit.current()) failed = !opened
                        if (com.mosenro.one.lab.BuildConfig.DEBUG) android.util.Log.i("OfficeVisit",
                            "scope=${resource.scope} opened=$opened elapsedMs=${android.os.SystemClock.elapsedRealtime() - start}")
                    }
                }
                if (state != "later") SmallButton("稍后处理 · $subject") { enterprise.mark("bridge002", event.id, "later") }
                SmallButton(if (details) "收起来源" else "查看来源") { details = !details }
            }
            if (details) Text("${event.type} · ${event.state} · ${event.source}\n${event.subject}\n${event.id}")
        }
    } }
}

@Composable
internal fun OfficialCatalogActions(store: WorkspaceStore) {
    val enterprise = store.enterprise
    val scope = rememberCoroutineScope()
    val navigator = LocalSpatialNavigator.current
    SmallButton("同步 Bridge 002 正式目录", !enterprise.refreshing && enterprise.access != null) {
        scope.launch { enterprise.syncBridge002() }
    }
    val catalog = enterprise.catalog ?: return
    Text("${catalog.revision} · ${catalog.scopes.sorted().joinToString()}")
    catalog.contract?.let {
        Text("$it · ${catalog.resources.size} 项可读资源${if (catalog.isolated) " · 隔离模拟" else ""}")
    }
    enterprise.catalogReadAt?.let { Text("授权目录 · $it", style = PicoTheme.typography.bodySmall) }
    val web = if (catalog.isolated) "打开隔离只读网页" else "打开正式只读网页"
    if (catalog.webAvailable) SmallButton(web) {
        val issuer = enterprise.access?.issuer ?: return@SmallButton
        navigator.openWindowContainer(ENTERPRISE_WEB, "${store.workspaceId}:$issuer:bridge002",
            enterpriseWindowArgs(issuer, "bridge002", store.workspaceId))
    }
    var expanded by remember(catalog) { mutableStateOf(false) }
    SmallButton(if (expanded) "收起资源清单" else "展开资源清单") { expanded = !expanded }
    if (expanded) {
        for (module in catalog.modules) {
            Text(listOfNotNull(module.label, module.version, module.state, module.permission).joinToString(" · "),
                style = PicoTheme.typography.bodySmall)
        }
        for (resource in catalog.resources) {
            Text("只读 · ${resource.scope} · ${resource.assetId} v${resource.version} · ${resource.title}")
            resource.updatedAt?.let { Text("来源更新 · $it", style = PicoTheme.typography.bodySmall) }
        }
    }
}

@Composable
internal fun ReportShelf(store: WorkspaceStore) {
    val catalog = store.enterprise.catalog ?: return
    val issuer = store.enterprise.access?.issuer ?: return
    val sources = catalog.resources.filter { it.scope in setOf("kotler", "baw") }
    Text("研究报告", style = PicoTheme.typography.titleMedium)
    if (sources.isEmpty()) Text("当前目录没有获准的报告。")
    for (resource in sources) {
        val loaded = store.readonly.official(issuer, resource)
        OfficeCard(Modifier.fillMaxWidth()) {
            Text(resource.title, style = PicoTheme.typography.titleSmall)
            Text(if (loaded == null) "授权版本 v${resource.version}   ·   ${resource.updatedAt ?: "按需读取"}"
                else "v${loaded.version}   ·   ${loaded.updatedAt}   ·   已校验原文",
                color = PicoTheme.colorScheme.labelSecondary)
            if (loaded != null && loaded.summary.isNotBlank()) {
                Text(loaded.summary, maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            }
            OfficialResources(store, resource.scope, resource)
        }
    }
}
