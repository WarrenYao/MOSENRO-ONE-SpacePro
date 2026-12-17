package com.mosenro.one.lab.office

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import com.mosenro.one.lab.design.ChoiceStrip
import com.mosenro.one.lab.design.OfficeCard
import com.mosenro.one.lab.design.OfficeChoice
import com.mosenro.one.lab.integration.BridgeCatalog
import com.mosenro.one.lab.integration.BridgeTask
import com.mosenro.one.lab.integration.ConnectionHealth
import com.mosenro.one.lab.integration.GatewayProfile
import com.mosenro.one.lab.integration.acceptanceAvailable
import com.mosenro.one.lab.integration.standaloneDatasets
import com.mosenro.one.lab.workspace.SmallButton
import com.mosenro.one.lab.workspace.WorkspaceStore
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.platform.containers.LocalSpatialNavigator
import java.time.ZoneId
import kotlinx.coroutines.launch

@Composable
internal fun DailyDesk(store: WorkspaceStore, mode: DeskMode, pane: DeskPane) {
    val sync = store.enterprise
    val directory = sync.dailyDisplayDirectory()
    val issuer = sync.access?.issuer
    if (directory == null || issuer == null) {
        DailyOffline(store, mode, pane)
        return
    }
    if (directory.isolated) DailyNote("隔离模拟 · 仅用于联调")
    val task = directory.dailyTask(sync.officialTask)
    val daily = store.desk.daily
    key(store.workspaceId, issuer, sync.authEpoch, mode, pane) {
        if (mode == DeskMode.STAFF || mode == DeskMode.COMPANY) {
            val members = remember(directory, task) { directory.dailyMembers(task) }
            val owner = remember(members, daily.ownerKey, mode) {
                members.singleOrNull { it.key(store.workspaceId, issuer) == daily.ownerKey }
                    ?: if (mode == DeskMode.STAFF) members.firstOrNull() else null
            }
            when (pane) {
                DeskPane.LEFT -> MemberList(store, members, owner, issuer)
                DeskPane.CENTER -> CompanyOverview(store, directory, if (mode == DeskMode.COMPANY) null else owner, task)
                DeskPane.RIGHT -> EmployeeWork(store, directory, owner, task)
            }
        } else {
            val taskKey = remember(task) { task?.dailyKey(store.workspaceId, issuer) }
            val selected = task?.takeIf { taskKey == daily.taskKey }
            when (pane) {
                DeskPane.LEFT -> if (selected == null) MarketWindow(store, directory)
                    else TaskMarket(store, directory, selected)
                DeskPane.CENTER -> if (selected == null) DailyAgenda(store, directory, task, taskKey)
                    else TaskCenter(store)
                DeskPane.RIGHT -> if (selected == null) DailyReports(store, directory)
                    else TaskReports(store, directory, selected)
            }
        }
    }
}

@Composable
internal fun DailyNote(text: String) {
    Text(text, style = PicoTheme.typography.bodyMediumMultiline, color = PicoTheme.colorScheme.labelSecondary)
}

@Composable
internal fun DailyTitle(text: String) {
    Text(text, style = PicoTheme.typography.titleSmall)
}

@Composable
internal fun DailyPage(store: WorkspaceStore, label: String, page: OfficePage) {
    val navigator = LocalSpatialNavigator.current
    SmallButton(label) { navigator.officeAction(store, OfficeAction.Open(page)) }
}

@Composable
private fun DailyOffline(store: WorkspaceStore, mode: DeskMode, pane: DeskPane) {
    val sync = store.enterprise
    val message = when {
        sync.authDenied -> "授权已失效，请重新连接。"
        sync.busy -> "正在核对授权目录…"
        sync.health == ConnectionHealth.ISSUE -> "连接异常，重新同步后显示。"
        sync.profile != GatewayProfile.BRIDGE || sync.endpoint.isBlank() -> "请先设置企业连接。"
        else -> "同步后查看已授权内容。"
    }
    if (pane != DeskPane.CENTER) {
        DailyNote(message)
        return
    }
    // Show the connection state once, outside work cards. Keep local plans accessible offline.
    if (sync.health != ConnectionHealth.ISSUE) DailyNote(message)
    if (!sync.busy) DailyPage(store, "查看连接设置", OfficePage.CONNECTION)
    if (mode == DeskMode.DAY) {
        for ((title, overdue) in listOf("科研任务" to null, "今日待办" to false, "历史遗留待办" to true)) {
            OfficeCard(Modifier.fillMaxWidth()) {
                DailyTitle(title)
                when (overdue) {
                    null -> DailyNote("核对授权后显示 Office 任务。")
                    false -> {
                        SecretarySummary(store, overdue = false)
                        DailyNote("可先安排本机工作，企业待办待核对。")
                    }
                    true -> SecretarySummary(store, overdue = true)
                }
            }
        }
    } else {
        DailyTitle("公司经营总览")
    }
}

@Composable
private fun DailyAgenda(store: WorkspaceStore, directory: BridgeCatalog, task: BridgeTask?, taskKey: String?) {
    val daily = store.desk.daily
    val sync = store.enterprise
    val now = localMinute().atZone(ZoneId.systemDefault())
    val day = task?.taskDay(now)
    val pending = dayBrief(store, now)
    val tasks = directory.resources.filter { it.scope == "office" }
    val scope = rememberCoroutineScope()
    // Selection changes only the three local panes. Asset access and restoration still
    // require a fresh, idle dailyDirectory. Recheck the same visible revision on click.
    val reader = sync.access
    val epoch = sync.authEpoch
    fun selectable() = taskKey != null && sync.access === reader && epoch == sync.authEpoch &&
        sync.dailyDisplayDirectory() === directory && store.displayedTaskKey() == taskKey &&
        !sync.busy
    val canChoose = selectable()
    val choose = { if (canChoose && selectable()) daily.selectTask(taskKey) }
    if (task != null && canChoose && com.mosenro.one.lab.BuildConfig.DEBUG) {
        androidx.compose.runtime.LaunchedEffect(taskKey) {
            androidx.compose.runtime.withFrameNanos { }
            if (selectable()) logDeskReady("selectable", sync.refreshing)
        }
    }
    if (daily.taskKey != null && daily.taskKey != taskKey) {
        DailyNote("已保存任务的原修订尚未匹配，未自动切换到其他任务。")
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically) {
        DailyTitle("科研任务")
        DailyNote("Office   ·   ${now.monthValue} 月 ${now.dayOfMonth} 日")
    }
    OfficeCard(Modifier.fillMaxWidth()) {
        if (task != null) {
            Text(task.title, style = PicoTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            DailyNote("${task.owner ?: "负责人未提供"}    ·    总状态 ${officeStatusWithSource(task.state)}    ·    ${pending.deadline}")
            ChoiceStrip {
                SmallButton("选择任务", canChoose, onClick = choose)
                DailyPage(store, "打开 Office 待办", OfficePage.TASKS)
            }
        } else DailyNote(when {
            tasks.isEmpty() -> "当前目录未授权任务。"
            sync.loadingOffice && tasks.size == 1 -> "正在读取 Office 任务…"
            else -> "选择一项已授权的 Office 任务。"
        })
        tasks.filterNot { sync.loadingOffice && tasks.size == 1 ||
            task != null && it.id == task.id && it.version == task.revision.toString() }.forEach { entry ->
            val session = store.objects
            val reader = sync.access
            SmallButton("读取 ${entry.title} · v${entry.version}", !sync.busy) {
                scope.launch {
                    sync.readOfficialTask(entry)
                    if (sync.access === reader && store.objects === session && sync.catalog === directory &&
                        sync.officialTask?.id == entry.id && sync.officialTask?.revision?.toString() == entry.version) {
                        store.currentDailyTaskKey()?.let(daily::selectTask)
                    }
                }
            }
        }
    }
    OfficeCard(Modifier.fillMaxWidth()) {
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
            DailyTitle("今日待办")
            SecretarySummary(store, overdue = false)
        }
        when {
            day == TaskDay.TODAY -> {
                Text(task.title)
                SmallButton("查看今日到期任务", canChoose, onClick = choose)
            }
            day == TaskDay.UNDATED -> DailyNote("任务未提供可用截止日期，暂不归入今日。")
            task == null -> if (!sync.loadingOffice) DailyNote("尚未读取获准任务。")
            else -> DailyNote("当前任务没有今日到期事项。")
        }
        if (pending.pending == 1 && day != TaskDay.TODAY && day != TaskDay.EARLIER) {
            SmallButton("本机待处理 · 查看任务", canChoose, onClick = choose)
        }
    }
    OfficeCard(Modifier.fillMaxWidth()) {
        DailyTitle("历史遗留待办")
        SecretarySummary(store, overdue = true)
        when {
            day == TaskDay.EARLIER -> {
                Text(task.title)
                DailyNote("${pending.deadline} · 以任务总状态为准")
                SmallButton("查看历史到期任务", canChoose, onClick = choose)
            }
            task == null -> if (!sync.loadingOffice) DailyNote("尚未读取获准任务。")
            day == TaskDay.UNDATED -> DailyNote("缺少日期，无法判断是否逾期。")
            else -> DailyNote("当前任务未发现过往到期事项。")
        }
        if ((pending.later ?: 0) > 0) DailyPage(store, "本机稍后处理 · ${pending.later} 条历史消息", OfficePage.MESSAGES)
    }
    DailyNote("你好，今天想从哪里开始？")
}

@Composable
private fun TaskCenter(store: WorkspaceStore) {
    val daily = store.desk.daily
    if (com.mosenro.one.lab.BuildConfig.DEBUG) {
        androidx.compose.runtime.LaunchedEffect(daily.taskKey) {
            androidx.compose.runtime.withFrameNanos { }
            logDeskReady("selected", store.enterprise.refreshing)
        }
    }
    ChoiceStrip {
        SmallButton("返回今日总览") { daily.selectTask(null) }
        DailyPage(store, "独立查看待办", OfficePage.TASKS)
    }
    OfficeCard(Modifier.fillMaxWidth()) { OfficialOfficeTask(store) }
    DailyNote("左侧查看关联数据，右侧核对报告与交付。待处理标记仅保存在本机。")
}

@Composable
private fun MarketWindow(store: WorkspaceStore, directory: BridgeCatalog) {
    val sync = store.enterprise
    if (directory.market != null) {
        DailyTitle("同业观察 · 隔离模拟")
        DailyPage(store, "查看隔离行情", OfficePage.DATA)
    } else Text("全球行情   ·   实时报价未接入", Modifier.fillMaxWidth(),
        textAlign = androidx.compose.ui.text.style.TextAlign.End, color = PicoTheme.colorScheme.labelSecondary)
    val scope = rememberCoroutineScope()
    val available = directory.acceptanceAvailable || directory.standaloneDatasets
    val datasets = (if (directory.standaloneDatasets) sync.independentDatasets else sync.bridge?.datasets)?.takeIf { available &&
        !sync.acceptanceStale && !sync.loadingAcceptance }
    if (datasets != null) {
        Text("数据中心已发布版本", Modifier.fillMaxWidth(), textAlign = androidx.compose.ui.text.style.TextAlign.End,
            style = PicoTheme.typography.titleSmall)
        for (data in datasets) key(data.id, data.version) {
            var expanded by remember { mutableStateOf(false) }
            OfficeCard(Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    DailyTitle("${data.market}   ·   ${data.frequency}   ·   ${data.offset}")
                    DailyNote("发布  ${localDeskStamp(data.published)}")
                }
                if (expanded) {
                    Text(data.name)
                    DailyNote("${data.source}   ·   ${data.version}\n${data.start} – ${data.end} UTC")
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    SmallButton(if (expanded) "收起版本" else "版本详情 · ${data.offset}") { expanded = !expanded }
                }
            }
        }
    } else DailyNote(when {
        (sync.loadingOffice || sync.loadingAcceptance) && available -> "正在读取发布版本…"
        sync.acceptanceStale -> "数据中心   ·   " + sync.acceptanceLabel
        else -> "暂无获准的行情发布版本。"
    })
    if (sync.acceptanceStale && available && !sync.loadingAcceptance) {
        SmallButton("重试发布版本", !sync.busy) { scope.launch { sync.retryAcceptance() } }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
        DailyPage(store, "打开数据中心", OfficePage.DATA)
    }
}

@Composable
private fun TaskMarket(store: WorkspaceStore, directory: BridgeCatalog, task: BridgeTask) {
    DailyTitle("任务关联数据")
    Text(task.title)
    val results = directory.dailyLinks(task) { null }.filter { it.scope == "rc" }
    if (results.isEmpty()) DailyNote("当前任务未匹配到获准回测。")
    for (result in results) OfficialResources(store, "rc", result)
    DailyNote("策略、因子和市场关联尚未接入。")
    DailyPage(store, "浏览全部获准回测", OfficePage.RC)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
        DailyPage(store, "打开数据中心", OfficePage.DATA)
    }
}

@Composable
private fun MemberList(store: WorkspaceStore, members: List<DailyMember>, owner: DailyMember?, issuer: String) {
    val daily = store.desk.daily
    // The inner edge of the left Planar stays in view when facing the centre.
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.End) {
        OfficeChoice("公司总览", owner == null) { daily.selectOwner(null) }
        DailyTitle("AI 员工团队")
    }
    if (members.isEmpty()) DailyNote("当前读取范围没有员工记录。")
    for (member in members) key(member.id) {
        OfficeCard(Modifier.fillMaxWidth()) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                OfficeChoice(member.name, owner == member) { daily.selectOwner(member.key(store.workspaceId, issuer)) }
            }
            val registration = when (member.registration) {
                null -> "任务负责人"
                "registered_active" -> "在岗已启用"
                else -> member.registration
            }
            Text(registration,
                modifier = Modifier.align(Alignment.End), style = PicoTheme.typography.bodyMediumMultiline,
                color = PicoTheme.colorScheme.labelSecondary)
        }
    }
    DailyNote("部门及完整员工目录未接入。登记状态不代表在线或正在执行。")
}

@Composable
private fun CompanyOverview(store: WorkspaceStore, directory: BridgeCatalog, owner: DailyMember?, task: BridgeTask?) {
    if (owner == null) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically) {
            Text("公司经营总览", style = PicoTheme.typography.titleMedium)
            if (directory.webAvailable) CompanyPortal(store, directory)
        }
        if (store.desk.daily.ownerKey != null) DailyNote("上次选择的成员登记已变化或不在本次授权内。")
        OfficeCard(Modifier.fillMaxWidth()) {
            DailyTitle("财务与经营")
            DailyNote("公司资金规模、财务状况、实盘收益及经营汇总未接入。")
        }
        OfficeCard(Modifier.fillMaxWidth()) {
            DailyTitle("项目进度")
            val project = store.enterprise.bridge?.task?.takeIf {
                directory.acceptanceAvailable && !store.enterprise.acceptanceStale &&
                    task != null && it.id == task.id && it.revision == task.revision
            }
            if (task != null) {
                Text(listOfNotNull(project?.project, task.title).joinToString("   /   "))
                DailyNote("负责人 ${task.owner ?: "未提供"}   ·   修订 ${task.revision}   ·   总状态 ${officeStatusWithSource(task.state)}")
                task.roundStates.lastOrNull()?.let { DailyNote(officeRoundLabel(it, includeTime = true)) }
            } else DailyNote("尚未读取 Office 任务。")
            DailyPage(store, "查看项目任务", OfficePage.TASKS)
        }
        OfficeCard(Modifier.fillMaxWidth()) {
            DailyTitle("待决策事项")
            DailyNote("正式审批与员工实时状态未接入。")
            val registered = directory.dailyMembers(task).count { it.registration != null }
            if (registered > 0) DailyNote("当前可查看 $registered 位 Office 登记成员。选中成员后，右侧显示相应交付。")
            DailyPage(store, "查看企业消息", OfficePage.MESSAGES)
        }
    } else {
        ChoiceStrip {
            SmallButton("返回公司总览") { store.desk.daily.selectOwner(null) }
            DailyPage(store, "历史消息", OfficePage.MESSAGES)
        }
        Text(owner.name, style = PicoTheme.typography.titleMedium)
        DailyNote("交流与审批待接入，当前支持查看交付与任务。")
        OfficeCard(Modifier.fillMaxWidth()) {
            DailyTitle("工作任务")
            when {
                task == null -> {
                    DailyNote("尚未读取 Office 任务。")
                    DailyPage(store, "查看项目任务", OfficePage.TASKS)
                }
                task.ownerId == owner.id -> OfficialOfficeTask(store)
                else -> DailyNote("当前已读取的任务没有匹配这位负责人的编号。")
            }
        }
        if (directory.webAvailable) CompanyPortal(store, directory)
    }
}

@Composable
private fun CompanyPortal(store: WorkspaceStore, directory: BridgeCatalog) {
    val navigator = LocalSpatialNavigator.current
    val issuer = store.enterprise.access?.issuer ?: return
    SmallButton("打开企业只读门户", !store.enterprise.busy) {
        if (store.enterprise.dailyDirectory() === directory && store.enterprise.access?.issuer == issuer) {
            navigator.openWindowContainer(com.mosenro.one.lab.integration.ENTERPRISE_WEB,
                "${store.workspaceId}:${issuer}:bridge002",
                com.mosenro.one.lab.integration.enterpriseWindowArgs(issuer, "bridge002", store.workspaceId))
        }
    }
}
