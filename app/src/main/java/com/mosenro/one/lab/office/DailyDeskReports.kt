package com.mosenro.one.lab.office

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.mosenro.one.lab.design.ChoiceStrip
import com.mosenro.one.lab.design.OfficeCard
import com.mosenro.one.lab.design.OfficeChoice
import com.mosenro.one.lab.integration.BridgeCatalog
import com.mosenro.one.lab.integration.BridgeEvent
import com.mosenro.one.lab.integration.BridgeResource
import com.mosenro.one.lab.integration.BridgeTask
import com.mosenro.one.lab.integration.EventVisit
import com.mosenro.one.lab.workspace.SmallButton
import com.mosenro.one.lab.workspace.WorkspaceStore
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.platform.containers.LocalSpatialNavigator
import kotlinx.coroutines.launch

/** A request changes the connection state to CONNECTING until after the cache is populated.
 * Resolve the object only when it has returned to the very same live directory and workspace. */
private class DailyRead(private val store: WorkspaceStore, private val directory: BridgeCatalog) {
    private val sync = store.enterprise
    private val reader = sync.access
    private val epoch = sync.authEpoch
    private val session = store.objects
    private val workspace = store.workspaceId
    private fun active() = reader != null && reader.isActive && sync.access === reader &&
        !sync.authDenied && !sync.catalogStale && sync.authEpoch == epoch && sync.catalog === directory &&
        store.workspaceId == workspace && store.objects === session
    fun ready() = active() && !sync.busy && sync.directoryCurrent
    suspend fun load(item: BridgeResource): Boolean {
        val issuer = reader?.issuer ?: return false
        if (!ready() || !directory.allows(item) || item.isolated != directory.isolated || !item.dailyReport) return false
        if (store.readonly.official(issuer, item) == null) sync.readOfficial(item, ::active)
        return ready() && store.readonly.official(issuer, item) != null
    }
}

/** Called only by the user's explicit verification or task restore command. The live catalog
 * omits reverse task IDs, so check each still-unread authorized report without opening it. */
internal suspend fun WorkspaceStore.readTaskLinks(expected: String): List<BridgeResource>? {
    val directory = enterprise.dailyDirectory() ?: return null
    val guard = DailyRead(this, directory)
    fun current() = guard.ready() && desk.daily.taskKey == expected && currentDailyTaskKey() == expected
    if (!current()) return null
    for (item in directory.resources) {
        if (!item.dailyReport || item.isolated != directory.isolated) continue
        if (!guard.load(item) || !current()) return null
    }
    return dailyTaskLinks()
}

@Composable
internal fun DailyReports(store: WorkspaceStore, directory: BridgeCatalog) {
    val sync = store.enterprise
    val events = sync.officialEvents?.takeIf { directory.eventsAvailable }
    val grouped = remember(directory, events) { directory.reportEvents(events.orEmpty()) }
    val all = directory.resources.filter { it.dailyReport && it.isolated == directory.isolated }
    fun has(item: BridgeResource, state: String?) = grouped[item].orEmpty().any {
        sync.eventState("bridge002", it.id) == state
    }
    val pending = all.filter { has(it, null) }
    val deferred = all.filter { has(it, "later") }
    // A user can start reading before the event list arrives. Keep their card mounted
    // instead of replacing the list with unread items halfway through opening the detail.
    var chosen by remember(directory) { mutableStateOf<String?>(null) }
    val filter = if (events == null) "全部" else chosen ?: "未读"
    val scope = rememberCoroutineScope()
    if (events == null) {
        DailyNote(sync.missingMessageLabel())
        if (sync.eventsIssue != null && directory.eventsAvailable && !sync.loadingEvents) {
            SmallButton("重试历史消息", !sync.busy) { scope.launch { sync.readOfficialEvents() } }
        }
    } else {
        // Keep the three report filters on one row while preserving inward-edge visibility.
        FlowRow(Modifier.fillMaxWidth(), maxItemsInEachRow = 3,
            horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            OfficeChoice("未读 · ${pending.size} 份", filter == "未读") { chosen = "未读" }
            OfficeChoice("稍后 · ${deferred.size} 份", filter == "稍后") { chosen = "稍后" }
            OfficeChoice("全部报告", filter == "全部") { chosen = "全部" }
        }
        DailyNote("按报告版本计数，每份可关联多条消息。标记仅本机有效。")
    }
    val items = when (filter) {
        "未读" -> pending
        "稍后" -> deferred
        else -> all
    }
    if (items.isEmpty()) DailyNote(if (all.isEmpty()) "暂无获准的研究报告。" else "当前分类没有报告。")
    for (item in items) key(item) {
        ReportCard(store, directory, item, grouped[item].orEmpty()) {
            if (events == null) chosen = "全部"
        }
    }
    DailyPage(store, "打开企业消息", OfficePage.MESSAGES)
}

// Distinct events for one version can be in different local states. Both lists
// include the version once. Do not hide a deferral when another event arrives.
internal fun reportEventLabel(unread: Int, later: Int) = when {
    unread > 0 && later > 0 -> "未读 $unread 条 · 稍后 $later 条"
    unread > 0 -> "未读 $unread 条"
    later > 0 -> "稍后处理 $later 条"
    else -> "已读"
}

@Composable
internal fun ReportCard(store: WorkspaceStore, directory: BridgeCatalog, item: BridgeResource, events: List<BridgeEvent>,
                        onOpening: () -> Unit = {}) {
    val sync = store.enterprise
    val issuer = sync.access?.issuer ?: return
    val guard = DailyRead(store, directory)
    val scope = rememberCoroutineScope()
    val navigator = LocalSpatialNavigator.current
    val outstanding = events.filter { sync.eventState("bridge002", it.id) != "read" }
    val unread = outstanding.filter { sync.eventState("bridge002", it.id) == null }
    var blocked by remember(item) { mutableStateOf(false) }
    fun open(separate: Boolean) {
        onOpening()
        val visit = EventVisit(store, "bridge002", outstanding.map { it.id }) {
            sync.catalog === directory && directory.allows(item) && outstanding.all { it in sync.officialEvents.orEmpty() }
        }
        scope.launch {
            if (!guard.load(item)) return@launch
            val record = store.readonly.official(issuer, item) ?: return@launch
            blocked = !visit.open(navigator, record, separate)
        }
    }
    OfficeCard(Modifier.fillMaxWidth()) {
        DailyTitle(item.title)
        val stamp = item.updatedAt ?: store.readonly.official(issuer, item)?.updatedAt
        DailyNote("版本 ${item.version}" + (stamp?.let { "\n更新  ${localDeskStamp(it)}" } ?: ""))
        if (events.isNotEmpty()) {
            val state = reportEventLabel(unread.size, outstanding.size - unread.size)
            DailyNote("关联消息 · $state\n最近一条 · ${localDeskStamp(events.first().at)}")
        }
        ChoiceStrip {
            SmallButton("确认打开", guard.ready()) { open(false) }
            SmallButton("另开一窗", guard.ready()) { open(true) }
            if (unread.isNotEmpty()) SmallButton("稍后处理", guard.ready()) {
                if (guard.ready()) unread.forEach { sync.mark("bridge002", it.id, "later") }
            }
        }
        store.readonly.official(issuer, item)?.let { report ->
            DailyNote(report.reportTaskId?.let { "来源工单 · $it" } ?: "报告未提供关联工单")
        }
        sync.problem(item)?.let { DailyNote(it) }
        if (blocked) DailyNote("未能打开报告，请检查工作区或重新同步。")
    }
}

@Composable
internal fun TaskReports(store: WorkspaceStore, directory: BridgeCatalog, selected: BridgeTask) {
    val sync = store.enterprise
    val issuer = sync.access?.issuer ?: return
    val scope = rememberCoroutineScope()
    val guard = DailyRead(store, directory)
    val pending = directory.resources.filter {
        it.dailyReport && it.isolated == directory.isolated && store.readonly.official(issuer, it) == null
    }
    val reports = directory.dailyLinks(selected) { store.readonly.official(issuer, it)?.reportTaskId }
        .filter { it.dailyReport && it !in pending }
    DailyTitle("关联报告与依据")
    if (pending.isNotEmpty()) {
        DailyNote("还有 ${pending.size} 份已授权报告可核对来源。核对不会打开报告或修改未读状态。")
        SmallButton("核对报告关联", guard.ready()) {
            val expected = selected.dailyKey(store.workspaceId, issuer)
            scope.launch { store.readTaskLinks(expected) }
        }
    }
    if (reports.isEmpty()) DailyNote(if (pending.isEmpty()) "未找到与此任务编号匹配的获准报告。"
        else "任务未匹配到已核对的研究报告。")
    ReportList(store, directory, reports)
    Deliveries(selected)
    DailyPage(store, "浏览全部研究报告", OfficePage.REPORTS)
}

@Composable
internal fun EmployeeWork(store: WorkspaceStore, directory: BridgeCatalog, owner: DailyMember?, task: BridgeTask?) {
    val assignments = task?.takeIf { owner == null || owner.id == it.ownerId }
    val reports = directory.resources.filter {
        it.dailyReport && it.isolated == directory.isolated && (owner == null || it.scope == owner.reportScope)
    }
    if (owner != null && assignments != null) {
        val issuer = store.enterprise.access?.issuer ?: return
        val scope = rememberCoroutineScope()
        val guard = DailyRead(store, directory)
        val pending = directory.resources.filter { it.dailyReport && it.isolated == directory.isolated &&
            store.readonly.official(issuer, it) == null }
        val linked = directory.dailyLinks(assignments) { store.readonly.official(issuer, it)?.reportTaskId }
        DailyTitle("当前任务 · ${assignments.title}")
        DailyNote("${assignments.id} · 修订 ${assignments.revision}")
        if (pending.isNotEmpty()) SmallButton("核对报告归属", guard.ready()) {
            val key = store.desk.daily.ownerKey
            scope.launch {
                for (source in pending) {
                    if (store.desk.daily.ownerKey != key || store.enterprise.officialTask != assignments) break
                    guard.load(source)
                }
            }
        }
        val confirmed = linked.filter { it.dailyReport && it !in pending }
        ReportList(store, directory, confirmed)
        for (run in linked.filter { it.scope == "rc" }) OfficialResources(store, "rc", run)
        if (assignments.assets.any { ref -> directory.resources.none { it.id == ref || it.assetId == ref } })
            DailyNote("部分成果编号不在当前授权目录，无法打开。")
        if (linked.isEmpty()) DailyNote(when {
            pending.isNotEmpty() -> "还有报告待核对，暂不能判断归属。"
            assignments.assets.isEmpty() -> "工单未提供直接关联，已核对报告也未指向此任务。"
            else -> "当前没有匹配的可读成果。"
        })
        Deliveries(assignments)
        val other = reports.filter { it !in confirmed }
        if (other.isNotEmpty()) {
            DailyTitle("员工报告 · 未列入当前任务")
            ReportList(store, directory, other)
        }
    } else {
        DailyTitle(if (owner == null) "工作报告" else "${owner.name} · 工作报告")
        if (reports.isEmpty()) DailyNote("当前范围没有匹配的授权报告。")
        ReportList(store, directory, reports)
        if (assignments != null) Deliveries(assignments)
    }
    DailyTitle("待验收事项")
    DailyNote("未接入验收列表，执行记录仅反映当次交付。")
}

@Composable
private fun ReportList(store: WorkspaceStore, directory: BridgeCatalog, reports: List<BridgeResource>) {
    val events = store.enterprise.officialEvents
    val grouped = remember(directory, events) { directory.reportEvents(events.orEmpty()) }
    for (item in reports) key(item) { ReportCard(store, directory, item, grouped[item].orEmpty()) }
}

@Composable
private fun Deliveries(task: BridgeTask) {
    OfficeCard(Modifier.fillMaxWidth()) {
        DailyTitle("任务交付")
        Text(task.title)
        var expanded by remember(task.id, task.revision) { mutableStateOf(false) }
        if (task.executions.isEmpty()) DailyNote("未提供执行记录。")
        else SmallButton(if (expanded) "收起执行记录" else "查看执行记录 · ${task.executions.size}") { expanded = !expanded }
        if (expanded) for (execution in task.executions) DailyNote(execution)
    }
}
