package com.mosenro.one.lab.office

import androidx.compose.runtime.*
import com.mosenro.one.lab.integration.*
import com.mosenro.one.lab.objects.OBJECT_DETAIL
import com.mosenro.one.lab.objects.REPORT_FOCUS
import com.mosenro.one.lab.objects.ObjectKind
import com.mosenro.one.lab.workspace.SmallButton
import com.mosenro.one.lab.workspace.WorkspaceStore
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import java.time.ZonedDateTime

private fun WorkspaceStore.reportWindows(issuer: String, catalog: BridgeCatalog) =
    officeBreak.windows().mapNotNull { window ->
        if (window.id != REPORT_FOCUS && window.id != OBJECT_DETAIL) return@mapNotNull null
        val args = window.args ?: return@mapNotNull null
        if (args.getString("workspace") != workspaceId) return@mapNotNull null
        val id = args.getString("object") ?: return@mapNotNull null
        val item = objects.layout.objects[id]?.takeIf { it.kind == ObjectKind.REPORT } ?: return@mapNotNull null
        (window.id to window.tag) to catalog.reportFor(issuer, item.reference)
    }.toMap()

/** Only mounted detail Planars. An object in the shelf, an open group or a saved layout is not
 * a view of its members. Resolve again on every query so closing or revoking removes the source. */
internal fun WorkspaceStore.openDetailRecords(issuer: String, catalog: BridgeCatalog): AssistantDetails =
    catalog.detailsFor(issuer, buildList {
        for (window in officeBreak.windows()) {
            if (window.id != OBJECT_DETAIL) continue
            val args = window.args ?: continue
            if (args.getString("workspace") != workspaceId) continue
            val id = args.getString("object") ?: continue
            if (window.tag != "$workspaceId:$id") continue
            val item = objects.layout.objects[id] ?: continue
            add(item to readonly.preview(item.reference))
        }
    })

internal fun WorkspaceStore.assistantSelection(): AssistantSelection? {
    val catalog = enterprise.dailyDisplayDirectory() ?: return null
    val issuer = enterprise.access?.issuer ?: return null
    val visibleDesk = !desk.historyOpen && !desk.restoring && !arranging && !officeBreak.requested && !officeBreak.active
    return AssistantSelection(workspaceId, issuer, enterprise.authEpoch, desk.mode, catalog,
        desk.research.checkpoint, reportWindows(issuer, catalog),
        desk.research.page?.takeIf { visibleDesk },
        desk.daily.ownerKey?.takeIf { visibleDesk && (desk.mode == DeskMode.COMPANY || desk.mode == DeskMode.STAFF) })
}

/** Current verified selections, never inferred gaze or the content of another workspace. */
internal fun assistantContext(store: WorkspaceStore): String {
    val desk = store.desk
    val mode = desk.mode
    val label = "工作台 · " + mode.caption
    val session = store.enterprise
    val issuer = session.access?.issuer ?: return "$label · 企业未连接"
    val catalog = session.dailyDirectory() ?: return "$label · 授权资料暂不可用"
    val task = catalog.dailyTask(session.officialTask)
    val selectedTask = task?.takeIf { mode == DeskMode.DAY && desk.daily.taskKey == store.currentDailyTaskKey() }
    val selectedRuns = if (mode == DeskMode.STRATEGY || mode == DeskMode.BACKTEST)
        DeskRuns(store.workspaceId, issuer, catalog).resolve(desk.research.checkpoint) else emptyList()
    val selected = when (mode) {
        DeskMode.DAY -> selectedTask?.let {
            "Office · " + it.title + " · 修订 " + it.revision
        }
        DeskMode.COMPANY, DeskMode.STAFF -> catalog.dailyMembers(task).singleOrNull {
            it.key(store.workspaceId, issuer) == desk.daily.ownerKey
        }?.let { "企业成员 · " + it.name }
        DeskMode.FACTOR -> "当前授权未开放因子目录，不能确定具体因子。"
        DeskMode.STRATEGY, DeskMode.BACKTEST -> selectedRuns.takeIf { it.isNotEmpty() }
            ?.joinToString(" / ", prefix = "RC 历史实验 · ") { it.runContext(store.readonly.official(issuer, it)) }
    }
    val reports = store.reportWindows(issuer, catalog).values.filterNotNull().distinct()
    return buildString {
        if (catalog.isolated) append("隔离模拟 · ")
        append(label)
        if (selected != null) append("\n").append(selected)
        else append(" · 尚无已核验的选中项")
        if (selectedRuns.isNotEmpty()) store.assistantSelection()?.strategyTarget()?.let { current ->
            val records = current.sources.mapNotNull { store.readonly.official(issuer, it) }
            append("\n").append(current.strategyText(records) ?: STRATEGY_PENDING)
        }
        val opened = store.openDetailRecords(issuer, catalog)
        for ((source, record) in opened.whole) {
            val detail = record.task
            if (detail != null) {
                if (selectedTask == null || detail.id != selectedTask.id || detail.revision != selectedTask.revision) {
                    append("\n已开任务 · ").append(detail.title).append(" · 修订 ").append(detail.revision)
                }
            } else if (source !in selectedRuns) {
                append("\n已开实验 · ").append(source.runContext(record))
            }
        }
        opened.lines().forEach { append("\n").append(it) }
        reports.forEach { append("\n已开报告 · ").append(it.title).append(" v").append(it.version) }
    }
}

private fun BridgeResource.runContext(record: AssetRecord?): String {
    val strategy = record?.takeIf(this::matchesRun)?.strategyVersion
    return "$assetId v$version" + (strategy?.let { " · 策略版本 $it" } ?: "")
}

internal fun WorkspaceStore.localAgendaLabel(now: ZonedDateTime, includeEmpty: Boolean = false): String =
    office.secretary.agenda(agendaOwner()).agendaCounts(now, includeEmpty)

internal fun PersonalAgenda?.agendaCounts(now: ZonedDateTime, includeEmpty: Boolean): String {
    if (this == null) return if (includeEmpty) "本机安排 · 尚未读取" else ""
    val date = now.toLocalDate()
    val today = entries.count { it.due(date, false) }
    val earlier = entries.count { it.due(date, true) }
    return if (!includeEmpty && today == 0 && earlier == 0) "" else "本机安排 · 今日 $today 项 · 遗留 $earlier 项"
}

internal fun deadlineReminder(task: BridgeTask, now: ZonedDateTime): String? {
    val brief = composeBrief("", task, false, null, now)
    return when (task.taskDay(now)) {
        TaskDay.TODAY, TaskDay.EARLIER -> brief.deadline
        TaskDay.FUTURE -> if (task.taskDay(now.plusDays(1)) == TaskDay.TODAY) "明天到期" else null
        TaskDay.CLOSED -> if (brief.deadline == "任务已交付") brief.deadline else null
        TaskDay.UNDATED -> null
    }
}

/** Local unread state, a delta since a successful sync, and the event's original time are distinct. */
internal fun assistantReminder(store: WorkspaceStore, now: ZonedDateTime, quiet: Boolean): String {
    val personal = store.office.secretary.agenda(store.agendaOwner())?.alert(now.toLocalDateTime()).orEmpty()
    val sync = store.enterprise
    val directory = sync.dailyDirectory() ?: return personal
    val task = directory.dailyTask(sync.officialTask)
    val due = task?.let { deadlineReminder(it, now) }
    val events = sync.officialEvents?.takeIf { directory.eventsAvailable }
    val unread = events.orEmpty().filter { sync.eventState("bridge002", it.id) == null }
    val source = store.inboxSource()
    val added = if (source == null) emptyList() else {
        val latest = store.office.secretary.fresh(InboxSession(source, sync.authEpoch))
        unread.filter { projectionDigest(source, it.id) in latest }
    }
    val reports = directory.reportEvents(if (quiet) added else unread)
    val officeEvents = if (!quiet) 0 else added.count { directory.eventResource(it)?.scope == "office" }
    val labels = buildList {
        if (officeEvents > 0) add("Office 补读 $officeEvents 条")
        if (due != null && (!quiet || due != "任务已交付")) add("Office · $due")
        if (!quiet && task != null && dayBrief(store, now).pending == 1) add("本机跟进 1 项")
        if (reports.isNotEmpty()) add((if (quiet) "补读交付" else "交付未读") + " " + reports.size + " 份")
        if (!quiet) {
            if (events == null) add(sync.missingMessageLabel())
            else {
                val later = events.count { sync.eventState("bridge002", it.id) == "later" }
                add("全部历史消息 · 未读 ${unread.size} 条 · 稍后 $later 条")
                if (added.isNotEmpty()) add("未读中本次会话补读 ${added.size} 条")
            }
        }
    }
    if (labels.isEmpty()) return personal
    val company = (if (directory.isolated) "隔离模拟 · " else "") + labels.joinToString(" · ")
    return listOf(personal, company).filter(String::isNotEmpty).joinToString(" · ")
}

/** Each card keeps the same explicit confirmation, refreshed grant and local defer controls as DAY. */
@Composable
internal fun SecretaryDeliveries(store: WorkspaceStore) {
    val sync = store.enterprise
    val directory = sync.dailyDisplayDirectory() ?: return
    val events = sync.officialEvents ?: return
    val reports = remember(events, directory) { directory.reportEvents(events) }
    val unread = reports.filterValues { list -> list.any { sync.eventState("bridge002", it.id) == null } }
    if (unread.isEmpty()) return
    var expanded by remember(sync.access, sync.authEpoch, directory, store.workspaceId) { mutableStateOf(false) }
    SmallButton(if (expanded) "收起交付" else "查看未读交付 · ${unread.size} 份") { expanded = !expanded }
    if (expanded) {
        Text("按历史消息核对，补读不代表刚刚发生。", style = PicoTheme.typography.bodySmall)
        for ((item, related) in unread) key(item) { ReportCard(store, directory, item, related) }
    }
}
