package com.mosenro.one.lab.office

import com.mosenro.one.lab.integration.AssetRecord
import com.mosenro.one.lab.integration.AssetType
import com.mosenro.one.lab.integration.BridgeResource
import com.mosenro.one.lab.integration.BridgeTask
import com.mosenro.one.lab.integration.GatewayProfile
import com.mosenro.one.lab.integration.assistantReportExcerpt
import com.mosenro.one.lab.workspace.WorkspaceStore
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime

/** Resolve against the active allowlist, never use a name or identifier returned by a model. */
internal fun newestReport(
    candidates: List<BridgeResource>,
    loadedAt: (BridgeResource) -> String?,
): BridgeResource? {
    if (candidates.size < 2) return candidates.singleOrNull()
    val times = candidates.associateWith { resource ->
        val raw = resource.updatedAt ?: loadedAt(resource) ?: return null
        runCatching { Instant.parse(raw) }.getOrNull() ?: return null
    }
    val newest = times.values.maxOrNull()
    return times.filterValues { it == newest }.keys.singleOrNull()
}

internal fun taskAnswer(task: BridgeTask, now: ZonedDateTime): String {
    // A completed execution does not imply that the parent task was accepted.
    val state = task.state?.takeIf(String::isNotBlank)?.let(::officeStatus) ?: "总状态未提供"
    val due = composeBrief("", task, false, null, now).deadline
    val owner = task.owner?.takeIf(String::isNotBlank) ?: "未提供"
    return buildString {
        append("本次获准读取的任务「${task.title}」 · ${state}。")
        append("负责人 ${owner}，${due}。")
        if (task.state.isNullOrBlank()) append("无法判断是否已完成。")
        append("\nOffice · 修订 ${task.revision} · ${task.updatedAt}")
    }
}

internal fun comparisonAnswer(records: List<AssetRecord>, isolated: Boolean = false): String? {
    if (records.size != 2 || records.any { it.simulated != isolated || it.type != AssetType.BACKTEST }) return null
    val (first, second) = records
    if (first.id == second.id && first.version == second.version) return null
    val differences = (first.parameters.keys + second.parameters.keys).count {
        it != "正式运行" && first.parameters[it] != second.parameters[it]
    }
    val range = when {
        records.any { it.rangeStart.isNullOrBlank() || it.rangeEnd.isNullOrBlank() } -> "原始区间不完整"
        first.rangeStart == second.rangeStart && first.rangeEnd == second.rangeEnd -> "原始区间相同"
        else -> "原始区间不同，保留各自全期指标"
    }
    return buildString {
        append("RC 历史回测 · ${range} · ${differences} 项配置差异")
        val right = second.experimentPool()
        val changes = if (right != null) first.experimentPool()?.compare(right) else null
        if (!changes.isNullOrEmpty()) {
            val groups = changes.mapNotNull { it.group }.distinct().joinToString("、")
            append("\n策略池第 ${groups} 组按位置有 ${changes.size} 处不同。可在科研中窗点「定位子项」核对原值。")
        }
        for (record in records) {
            fun metric(name: String) = record.nativeMetrics[name]?.takeIf { it.isNotBlank() } ?: "未提供"
            append("\n${record.id} v${record.version} · 净值 ${metric("累积净值")}")
            append(" · 年化 ${metric("年化收益")} · 最大回撤 ${metric("最大回撤")}")
        }
    }
}

internal const val STRATEGY_PENDING = "中窗策略尚未核验，请先读取所选版本并核对策略组。"

/** Bind to the same ordered experiment(s), mode, pool and one-based indices as ResearchTable.
 * Do not infer a selection from another detail window, an asset label or a catalog default. */
internal fun AssistantTarget.strategyText(
    records: List<AssetRecord>, question: StrategyQuestion = StrategyQuestion.POSITION,
): String? {
    val position = page?.takeIf { it.view == ParameterView.POOL } ?: return null
    val token = checkpoint ?: return null
    if (records.isEmpty() || records.size != sources.size ||
        sources.indices.any { !sources[it].matchesRun(records[it]) } ||
        ResearchPage.bind(token, mode, records) != position.binding) return null
    val primary = records.first()
    val choice = PoolViews.of(issuer, primary)?.selections()?.firstOrNull {
        it.group == position.group && it.index == position.strategy && it.factor == null
    } ?: return null
    return buildString {
        append("中窗选中 · ${choice.label} · 所属回测 ${primary.id} v${primary.version}")
        when (question) {
            StrategyQuestion.POSITION -> append("\n可问「当前策略参数」或「当前策略用了哪些因子」。")
            StrategyQuestion.PARAMETERS -> {
                choice.groupName?.let { append("\n组名 · ").append(it) }
                append("\n策略配置原文\n").append(choice.term.raw)
            }
            StrategyQuestion.FACTORS -> {
                val field = choice.term["factor_list"]
                if (field == null) append("\n原配置未提供 factor_list。")
                else append("\nfactor_list 原文\n").append(field.raw)
                append("\n仅显示历史配置，未接入因子库分析。")
            }
        }
    }
}

internal sealed interface AssistantEffect {
    data class SwitchDesk(val mode: DeskMode) : AssistantEffect
    data class SaveLocal(val owner: String, val text: String, val date: LocalDate?, val at: LocalTime? = null) : AssistantEffect
    data class OpenAgenda(val owner: String, val filter: AgendaFilter, val today: LocalDate) : AssistantEffect
    data class Navigate(val action: OfficeAction) : AssistantEffect
    data class Report(val source: BridgeResource, val reader: Pair<String, String?>? = null) : AssistantEffect
    data class Chart(val pair: List<BridgeResource>) : AssistantEffect
    data class Draft(val source: BridgeResource) : AssistantEffect
    data object HideOffice : AssistantEffect
    data object Organize : AssistantEffect
}

internal data class AssistantAnswer(
    val text: String,
    val label: String = "",
    val effect: AssistantEffect? = null,
    val selectionChanged: Boolean = false,
)

/** Only the user's own text is shown here. Never resolve the optional business reference. */
internal fun personalAnswer(turn: AssistantTurn, owner: String, agenda: PersonalAgenda?, today: LocalDate): AssistantAnswer? {
    if (turn.model || !turn.personal) return null
    if (agenda == null) return AssistantAnswer("请先在「想法与安排」核对本机记录。")
    turn.journal?.let { entry ->
        val date = entry.dayOffset?.let(today::plusDays)
        val title = date?.let { "工作安排 · $it" } ?: "想法"
        val time = entry.at?.let { " $it" }.orEmpty()
        return AssistantAnswer("$title$time · 仅本机保存\n" + entry.text, "确认保存到本机",
            AssistantEffect.SaveLocal(owner, entry.text, date, entry.at))
    }
    val filter = requireNotNull(turn.agendaFilter)
    val pending = agenda.filtered(filter, today).filterNot { it.finished }
    val summary = buildString {
        append("本机 · ${filter.title}个人安排 · 未完成 ${pending.size} 项")
        for (item in pending.take(3)) {
            append("\n")
            if (filter == AgendaFilter.ALL || filter == AgendaFilter.EARLIER) append("${item.date} ")
            item.at?.let { append("$it ") }
            val line = item.text.lineSequence().first().take(32)
            append(line)
            if (line.length < item.text.length) append("…")
        }
        if (pending.size > 3) append("\n还有 ${pending.size - 3} 项")
    }
    return AssistantAnswer(summary, "确认打开本机安排", AssistantEffect.OpenAgenda(owner, filter, today))
}

internal fun reportAnswer(text: String, source: BridgeResource, target: AssistantTarget?): AssistantAnswer {
    val windows = target?.windows.orEmpty()
    if (windows.size > 1) {
        return AssistantAnswer("$text\n同一份报告已打开 ${windows.size} 个窗口，请在需要的窗口继续阅读。")
    }
    val reader = windows.singleOrNull()
    return AssistantAnswer(text, if (reader != null) "返回该阅读窗" else "确认打开报告",
        AssistantEffect.Report(source, reader))
}

private fun WorkspaceStore.approved(scope: String): List<BridgeResource> {
    val catalog = enterprise.catalog ?: return emptyList()
    if (enterprise.access?.isActive != true || enterprise.profile != GatewayProfile.BRIDGE || enterprise.authDenied) return emptyList()
    return catalog.resources.filter { it.scope == scope && it.isolated == catalog.isolated }
}

private fun WorkspaceStore.record(resource: BridgeResource): AssetRecord? {
    val issuer = enterprise.access?.issuer ?: return null
    if (resource !in approved(resource.scope)) return null
    return readonly.official(issuer, resource)?.takeIf {
        it.simulated == resource.isolated && it.module == resource.module && it.id == resource.assetId && it.version == resource.version
    }
}

private fun WorkspaceStore.report(scope: String, turn: AssistantTurn): BridgeResource? {
    if (turn.reference == AssistantReference.OPEN_REPORT) {
        return turn.target?.sources?.singleOrNull()?.takeIf { it in approved(scope) }
    }
    return newestReport(approved(scope)) { record(it)?.updatedAt }
}

private fun OfficeIntent.reportScope() = when (this) {
    OfficeIntent.ANTIGRAVITY -> "baw"
    OfficeIntent.KOTLER, OfficeIntent.DRAFT -> "kotler"
    else -> null
}

/** Read only on an explicit request. Editing, composing and receiving a voice result do no I/O. */
internal suspend fun loadAssistantFacts(store: WorkspaceStore, turn: AssistantTurn) {
    if (turn.hint != null || turn.needsReadConfirmation || turn.personal ||
        turn.reference == AssistantReference.SELECTED_EMPLOYEE_TASK) return
    val intent = turn.intent
    val sync = store.enterprise
    val epoch = sync.authEpoch
    val reader = sync.access ?: return
    val workspace = store.objects
    val catalog = sync.catalog ?: return
    fun current() = sync.access === reader && store.objects === workspace && sync.catalog === catalog &&
        sync.profile == GatewayProfile.BRIDGE && !sync.authDenied && sync.authEpoch == epoch &&
        (turn.target == null || turn.matches(store.assistantSelection()))
    if (!current() || sync.busy || !sync.directoryCurrent) return
    when (intent) {
        OfficeIntent.TASKS -> store.approved("office").singleOrNull()?.let { sync.readOfficialTask(it) }
        OfficeIntent.MESSAGES -> if (catalog.eventsAvailable) sync.readOfficialEvents()
        OfficeIntent.COMPARE -> {
            val pair = turn.target?.sources ?: return
            for (source in pair) {
                if (!current() || !sync.directoryCurrent) break
                sync.readOfficial(source, ::current)
            }
        }
        else -> intent.reportScope()?.let { scope ->
            store.report(scope, turn)?.let { sync.readOfficial(it, ::current) }
        }
    }
}

internal fun assistantProactive(store: WorkspaceStore, now: ZonedDateTime = ZonedDateTime.now()) =
    listOf(store.localAgendaLabel(now), assistantReminder(store, now, quiet = false))
        .filter(String::isNotBlank).joinToString("\n")

/** Only the task already visible on the selected employee's desk can be returned. Rebind
 * when rendering and on confirmation. Never fall back to the company-wide task screen. */
internal fun employeeTaskAnswer(
    turn: AssistantTurn, selection: AssistantSelection?, task: BridgeTask?, now: ZonedDateTime,
): AssistantAnswer {
    turn.hint?.let { return AssistantAnswer(it) }
    if (turn.reference != AssistantReference.SELECTED_EMPLOYEE_TASK || turn.model ||
        selection == null || task == null || !turn.matches(selection, task)) {
        return AssistantAnswer("员工选择、任务版本或授权已变化，请重新提问。", selectionChanged = true)
    }
    val label = selection.catalog.dailyMembers(task).singleOrNull { it.id == task.ownerId }?.name
        ?: return AssistantAnswer("无法核对当前员工，请重新选择。", selectionChanged = true)
    turn.taskPeriod?.let { period ->
        task.outsidePeriod(period, now)?.let { return AssistantAnswer("选中员工 · $label\n$it") }
    }
    return AssistantAnswer("选中员工 · $label\n" + taskAnswer(task, now), "返回这位员工的任务",
        AssistantEffect.SwitchDesk(DeskMode.COMPANY))
}

/** Recomputed from live state for every render and again just before confirmation. */
internal fun assistantAnswer(
    store: WorkspaceStore, turn: AssistantTurn, now: ZonedDateTime = ZonedDateTime.now(),
): AssistantAnswer {
    val sync = store.enterprise
    val usable = sync.directoryCurrent
    fun open(text: String, page: OfficePage) =
        AssistantAnswer(text, "确认打开${page.label}", AssistantEffect.Navigate(OfficeAction.Open(page)))
    fun connect() = open("${sync.status}。请先连接并同步授权目录。", OfficePage.CONNECTION)
    turn.hint?.let { return AssistantAnswer(it) }
    if (turn.reference == AssistantReference.SELECTED_EMPLOYEE_TASK) {
        if (sync.dailyDirectory() == null) return AssistantAnswer("请先连接企业并同步当前任务。")
        return employeeTaskAnswer(turn, store.assistantSelection(), sync.officialTask, now)
    }
    if (turn.target != null && !turn.matches(store.assistantSelection())) {
        return AssistantAnswer("工作台选择、报告窗口或授权已变更，请重新提问。", selectionChanged = true)
    }
    if (turn.reference != null && turn.target == null) return connect()
    if (!turn.model && turn.personal) {
        val owner = store.agendaOwner()
        personalAnswer(turn, owner, store.office.secretary.agenda(owner), now.toLocalDate())?.let { return it }
    }
    if (!turn.model && turn.strategyQuestion != null) {
        val target = turn.target ?: return connect()
        if (sync.dailyDirectory() == null) return connect()
        val records = target.sources.mapNotNull { store.readonly.official(target.issuer, it) }
        return AssistantAnswer(target.strategyText(records, turn.strategyQuestion) ?: STRATEGY_PENDING)
    }
    if (!turn.model && turn.contextRequest) return AssistantAnswer(assistantContext(store))
    if (!turn.model) turn.mode?.let { mode ->
        return AssistantAnswer(assistantContext(store) + "\n切换工作台，保留已打开的资料。",
            "确认切换到" + mode.caption, AssistantEffect.SwitchDesk(mode))
    }
    if (turn.navigation != null && turn.intent == OfficeIntent.UNKNOWN) {
        val command = turn.navigation
        return AssistantAnswer("工作区 · ${store.state.preferences.name}", "确认${command.label}", AssistantEffect.Navigate(command.action))
    }
    return when (turn.intent) {
        OfficeIntent.CANCEL -> AssistantAnswer("已取消。")
        OfficeIntent.UNKNOWN -> AssistantAnswer("未匹配指令。试试「今天有哪些任务」或「两份回测有什么差别」。")
        OfficeIntent.STATUS -> open("${sync.status} · ${sync.freshnessLabel}", OfficePage.CONNECTION)
        OfficeIntent.RESTORE -> AssistantAnswer("回到${store.office.recent.label}。", "确认恢复最近办公",
            AssistantEffect.Navigate(OfficeAction.RestoreRecent))
        OfficeIntent.TASKS -> {
            turn.taskPeriod?.let { period ->
                return periodAnswer(period, now, sync.dailyDirectory(), sync.officialTask,
                    store.localAgendaLabel(now, includeEmpty = true))
            }
            val allowed = store.approved("office")
            val task = sync.officialTask?.takeIf { entry -> allowed.any { it.id == entry.id && it.version == entry.revision.toString() } }
            val text = when {
                task != null -> "${taskAnswer(task, now)}\n${sync.freshnessLabel}"
                allowed.size > 1 -> "目录有多条任务，请到待办选择。"
                else -> dayBrief(store, now).summary
            }
            val plans = store.localAgendaLabel(now)
            open(listOf(text, plans).filter(String::isNotBlank).joinToString("\n"), OfficePage.TASKS)
        }
        OfficeIntent.MESSAGES -> open(dayBrief(store, now).summary, OfficePage.MESSAGES)
        OfficeIntent.HIDE_OFFICE -> AssistantAnswer("收起企业办公主窗。业务引用和任务均保留。",
            "确认收起企业窗", AssistantEffect.HideOffice)
        OfficeIntent.ORGANIZE -> AssistantAnswer("重新摆放未固定的办公物品。可在组件库撤销。",
            "确认整理办公物品", AssistantEffect.Organize)
        OfficeIntent.KOTLER, OfficeIntent.ANTIGRAVITY, OfficeIntent.DRAFT -> {
            if (!usable) return connect()
            val scope = requireNotNull(turn.intent.reportScope())
            val allowed = store.approved(scope)
            val source = store.report(scope, turn) ?: return if (allowed.isEmpty())
                open("当前目录未授权这类报告。", OfficePage.REPORTS)
                else open("多份报告缺少可区分的更新时间，请在报告页指定。", OfficePage.REPORTS)
            val record = store.record(source)
            val sourceText = when {
                turn.target?.windows?.isNotEmpty() == true -> "已开报告"
                allowed.size > 1 -> "按获准目录更新时间选取"
                else -> "当前仅获准此份"
            }
            val date = record?.updatedAt ?: source.updatedAt ?: "待核验更新时间"
            val summary = "${source.title} v${source.version} · ${sourceText}\n更新 · ${date}"
            if (turn.intent == OfficeIntent.DRAFT) {
                if (record == null) return open("尚未读取科特勒原文。请核验来源后形成草稿。", OfficePage.REPORTS)
                AssistantAnswer("${summary}\n仅编辑本机委托草稿。不会提交到 Office。", "确认编辑本机草稿", AssistantEffect.Draft(source))
            } else {
                val excerpt = record?.assistantReportExcerpt() ?: "报告正文尚未读取，请核对连接后重试。"
                reportAnswer("$summary\n$excerpt", source, turn.target)
            }
        }
        OfficeIntent.COMPARE -> {
            if (!usable) return connect()
            val target = turn.target ?: return open("请重新核对要比较的两份记录。", OfficePage.RC)
            val pair = target.sources
            val records = pair.mapNotNull { source -> store.record(source)?.takeIf(source::matchesRun) }
            val comparison = comparisonAnswer(records, sync.catalog?.isolated == true)
                ?: return open("两份指标尚未完整读取，请核对连接后重试。", OfficePage.RC)
            val summary = if (!turn.model && target.page != null && sync.dailyDirectory() != null) {
                (target.strategyText(records) ?: STRATEGY_PENDING) + "\n" + comparison
            } else comparison
            if (records.any { it.curveSource?.allowedBy(sync.catalog) != true }) {
                return open("${summary}\n原始曲线暂不可读。", OfficePage.RC)
            }
            AssistantAnswer("${summary}\n${sync.freshnessLabel}", "确认打开对照图", AssistantEffect.Chart(pair))
        }
    }
}
