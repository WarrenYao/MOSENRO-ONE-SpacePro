package com.mosenro.one.lab.office

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Alignment
import java.time.LocalDate
import java.time.LocalTime
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.mosenro.one.lab.design.ChoiceStrip
import com.mosenro.one.lab.design.OfficeCard
import com.mosenro.one.lab.design.OfficeChoice
import com.mosenro.one.lab.integration.projectionDigest
import com.mosenro.one.lab.workspace.SmallButton
import com.mosenro.one.lab.workspace.WorkspaceStore
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.design.TextField
import com.pico.spatial.ui.design.TextFieldDefaults
import androidx.compose.ui.graphics.Color
import com.pico.spatial.ui.platform.containers.LocalSpatialNavigator
import kotlinx.coroutines.launch

// Local user entries remain available offline but do not follow a change of corporate endpoint.
internal fun WorkspaceStore.agendaOwner() = agendaKey(workspaceId, enterprise.profile.name, enterprise.endpoint)

internal fun WorkspaceStore.inboxSource(): String? {
    val directory = enterprise.dailyDisplayDirectory()?.takeIf { it.eventsAvailable } ?: return null
    val issuer = enterprise.access?.issuer ?: return null
    return projectionDigest("assistant-events", issuer, directory.isolated.toString())
}

/** Observe existing reads only. No polling, additional permissions or background requests. */
@Composable
internal fun ObserveSecretary(store: WorkspaceStore) {
    val book = store.office.secretary
    val key = store.agendaOwner()
    LaunchedEffect(book, key) { book.activate(key) }
    val sync = store.enterprise
    val source = store.inboxSource()
    val events = sync.officialEvents
    val session = source?.let { InboxSession(it, sync.authEpoch) }
    val grant = sync.access?.isActive == true && sync.catalog?.eventsAvailable == true && !sync.authDenied
    LaunchedEffect(book, sync.access, session, grant, sync.eventsReadAt) {
        // A temporary empty view while reading is not an acknowledgement or a logout.
        if (!grant) book.observe(null, emptySet())
        else if (session != null && sync.eventsReadAt != null && events != null) {
            book.observe(session, events.map { projectionDigest(session.source, it.id) }.toSet())
        }
    }
}

// This entry point remains usable even while the approved enterprise directory is loading.
internal fun agendaEntryLabel(overdue: Boolean, count: Int?, failed: Boolean): String? = when {
    overdue -> if (count != null && count > 0) "本机遗留 · $count 项" else null
    count == null -> if (failed) "本机安排 · 读取失败" else "本机安排 · 读取中"
    count == 0 -> "安排今天"
    else -> "本机安排 · $count 项"
}

@Composable
internal fun SecretarySummary(store: WorkspaceStore, overdue: Boolean) {
    val today = localMinute().toLocalDate()
    val book = store.office.secretary
    val owner = store.agendaOwner()
    val outstanding = book.agenda(owner)?.entries?.count { it.due(today, overdue) }
    val label = agendaEntryLabel(overdue, outstanding, book.error != null) ?: return
    val nav = LocalSpatialNavigator.current
    SmallButton(label) {
        if (store.agendaOwner() != owner) return@SmallButton
        store.office.openAgenda(if (overdue) AgendaFilter.EARLIER else AgendaFilter.TODAY)
        nav.openWindowContainer(ASSISTANT_MENU_ID, "assistant")
    }
}

@Composable
internal fun SecretaryRest(store: WorkspaceStore) {
    val message = assistantReminder(store, localMinute().atZone(java.time.ZoneId.systemDefault()), quiet = true)
    if (message.isNotBlank()) Text(message, style = PicoTheme.typography.bodyMedium)
    val session = store.enterprise
    val access = session.access ?: return
    val directory = session.dailyDisplayDirectory() ?: return
    if (!directory.eventsAvailable) return
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    var watching by remember(store.workspaceId, access) { mutableStateOf(false) }
    // Rest is an in-app scene, not an always-on service. Only check the granted inbox
    // after an explicit opt-in. Leaving the scene also cancels pending work.
    val paused = store.officeBreak
    ChoiceStrip {
        SmallButton(if (watching) "停止检查" else "休息时检查交付") { watching = !watching }
        Text(if (watching) "每 3 分钟核对已授权消息，返回办公后停止。" else "当前只显示最近同步的提醒。",
            style = PicoTheme.typography.bodySmall)
    }
    LaunchedEffect(watching, access, directory) {
        if (!watching) return@LaunchedEffect
        while (paused.active && paused.requested && session.access === access && access.isActive) {
            if (session.dailyDirectory() === directory &&
                lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)) {
                session.readOfficialEvents()
                if (!session.directoryCurrent) break
            }
            kotlinx.coroutines.delay(180_000)
        }
    }
}

private data class JournalDraft(
    val original: PersonalEntry?,
    val idea: Boolean,
    val text: String,
    val date: String,
    val time: String,
    val source: String?,
)

@Composable
internal fun SecretaryPanel(store: WorkspaceStore) {
    val office = store.office
    val book = office.secretary
    val owner = store.agendaOwner()
    val now = localMinute()
    val today = now.toLocalDate()
    val navigator = LocalSpatialNavigator.current
    DisposableEffect(office) {
        onDispose { office.journalOpen = false }
    }
    key(owner) {
        val scope = rememberCoroutineScope()
        val agenda = book.agenda(owner)
        val plans = office.showPlans
        val filter = office.agendaFilter
        var draft by remember { mutableStateOf<JournalDraft?>(null) }
        var choosing by remember { mutableStateOf(false) }
        var busy by remember { mutableStateOf(false) }
        var notice by remember { mutableStateOf("") }
        fun edit(item: PersonalEntry? = null, convert: Boolean = false) {
            val day = item?.date ?: if (plans && filter == AgendaFilter.TOMORROW) today.plusDays(1) else today
            draft = JournalDraft(item, !plans && !convert, item?.text.orEmpty(), day.toString(),
                item?.at?.toString().orEmpty(), item?.sourceKey)
            notice = ""
        }
        fun save(next: PersonalAgenda, saved: PersonalEntry) {
            if (busy || agenda == null || owner != store.agendaOwner()) return
            busy = true
            notice = ""
            scope.launch {
                try {
                    if (book.save(owner, agenda, next)) {
                        draft = null
                        if (saved.date != null && office.journalOpen && owner == store.agendaOwner()) {
                            val target = when {
                                saved.finished -> AgendaFilter.DONE
                                saved.date < today -> AgendaFilter.EARLIER
                                saved.date == today -> AgendaFilter.TODAY
                                saved.date == today.plusDays(1) -> AgendaFilter.TOMORROW
                                else -> AgendaFilter.ALL
                            }
                            office.openAgenda(target)
                        }
                        notice = if (saved.finished) "已在本机完成。" else "已保存到本机。"
                    } else notice = book.error ?: "记录已变化，请重新核对。"
                } finally { busy = false }
            }
        }

        Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val current = draft
            if (current != null && agenda != null) {
                if (choosing) {
                    SourcePicker(store, current.source, { choosing = false }) {
                        draft = current.copy(source = it)
                        choosing = false
                        notice = ""
                    }
                    return@Column
                }
                JournalEditor(store, current, today, busy, notice,
                    change = { draft = it; notice = "" },
                    pick = { choosing = true }, cancel = { draft = null; notice = "" },
                ) { text, day, at ->
                    val item = current.original
                    if (item != null && item !in agenda.entries) {
                        notice = "记录已变化，请取消后重新编辑。"
                    } else if (current.source != null && current.source != item?.sourceKey &&
                        store.followUpLabel(current.source) == null) {
                        notice = "授权或版本已变化，请重新选择资料。"
                    } else if (item == null) {
                        val next = agenda.add(text, day, at, current.source)
                        save(next, next.entries.first())
                    } else {
                        val updated = item.copy(text = text, date = day, at = at, sourceKey = current.source)
                        save(agenda.update(updated), updated)
                    }
                }
                return@Column
            }
            ChoiceStrip {
                SmallButton("返回光球", !busy) { office.journalOpen = false }
                OfficeChoice("想法", !plans) { if (!busy) { office.showPlans = false; notice = "" } }
                OfficeChoice("工作安排", plans) {
                    if (!busy) { office.openAgenda(AgendaFilter.ALL); notice = "" }
                }
                SmallButton("关闭", !busy) {
                    office.journalOpen = false
                    navigator.closeWindowContainer()
                }
            }
            if (agenda == null) {
                Text(book.error ?: "正在读取本机记录…")
                if (book.error != null) SmallButton("重新读取") { scope.launch { book.activate(owner) } }
                return@Column
            }
            if (plans) ChoiceStrip {
                AgendaFilter.entries.forEach { option ->
                    OfficeChoice(option.title, option == filter) {
                        if (!busy) { office.openAgenda(option); notice = "" }
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                SmallButton(if (plans) "新增安排" else "新增想法", !busy) { edit() }
                Text(notice.ifBlank { "仅存本机当前工作区，完成后不改企业任务。" },
                    style = PicoTheme.typography.bodyMediumMultiline)
            }
            val visible = remember(agenda, plans, filter, today) {
                if (plans) agenda.filtered(filter, today) else agenda.entries.filter { it.date == null }
            }
            if (visible.isEmpty()) {
                Text(if (plans) "这个范围里没有安排。" else "记下想法，随时转为有日期的工作安排。")
            }
            key(plans, filter) {
                LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(visible, key = { it.id }) { entry ->
                        val source = entry.sourceKey
                        val label = source?.let(store::followUpLabel)
                        OfficeCard(Modifier.fillMaxWidth()) {
                            val group = when {
                                entry.date == null -> "想法"
                                entry.finished -> "已完成"
                                entry.date < today -> "遗留"
                                entry.dueSoon(now) -> if (entry.date.atTime(entry.at!!).isAfter(now)) "即将到点" else "已到点"
                                entry.date == today -> "今日"
                                entry.date == today.plusDays(1) -> "明天"
                                else -> "待办"
                            }
                            Text(listOfNotNull(group, entry.date, entry.at).joinToString(" · "),
                                style = PicoTheme.typography.bodySmall)
                            Text(entry.text, style = PicoTheme.typography.bodyMediumMultiline)
                            if (source != null) Text(label ?: "原版资料当前不可用，未更换版本。",
                                style = PicoTheme.typography.bodyMediumMultiline)
                            ChoiceStrip {
                                if (source != null) SmallButton("确认打开原版", !busy && label != null) {
                                    if (busy) return@SmallButton
                                    busy = true
                                    notice = "正在核对原版资料…"
                                    scope.launch {
                                        try {
                                            notice = store.openFollowUp(navigator, source) {
                                                office.journalOpen && store.agendaOwner() == owner &&
                                                    book.agenda(owner) === agenda
                                            } ?: "已打开原版资料。"
                                        } finally { busy = false }
                                    }
                                }
                                SmallButton("编辑", !busy) { edit(entry) }
                                if (entry.date == null) SmallButton("转为安排", !busy) { edit(entry, true) }
                                else SmallButton(if (entry.finished) "恢复安排" else "标记完成", !busy) {
                                    val updated = entry.copy(finished = !entry.finished)
                                    save(agenda.update(updated), updated)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SourcePicker(store: WorkspaceStore, selected: String?, cancel: () -> Unit, choose: (String?) -> Unit) {
    val choices = store.followUpSources()
    ChoiceStrip {
        SmallButton("返回编辑", onClick = cancel)
        if (selected != null) SmallButton("移除关联") { choose(null) }
    }
    Text("选择当前资料的原版本，仅在本机保存引用。", style = PicoTheme.typography.bodyMedium)
    if (choices.isEmpty()) Text("请先在办公窗口选择任务、历史实验或打开报告，并保持企业连接。",
        style = PicoTheme.typography.bodyMediumMultiline)
    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items(choices, key = { it.key }) { choice ->
            OfficeCard(Modifier.fillMaxWidth()) {
                Text(choice.label, style = PicoTheme.typography.bodyMediumMultiline)
                SmallButton(if (selected == choice.key) "保留关联" else "关联此资料") { choose(choice.key) }
            }
        }
    }
}

@Composable
private fun JournalEditor(
    store: WorkspaceStore,
    draft: JournalDraft,
    today: LocalDate,
    busy: Boolean,
    notice: String,
    change: (JournalDraft) -> Unit,
    pick: () -> Unit,
    cancel: () -> Unit,
    save: (String, LocalDate?, LocalTime?) -> Unit,
) {
    val idea = draft.idea
    val day = if (idea) null else PersonalEntry.parseDate(draft.date)
    val at = if (idea) null else PersonalEntry.parseTime(draft.time)
    val error = when {
        !idea && day == null -> "日期请用 $today 的格式"
        !idea && draft.time.isNotBlank() && at == null -> "时刻请用 00:00 至 23:59"
        else -> ""
    }
    val label = if (idea) "记录想法" else "填写工作安排"
    val fieldColors = TextFieldDefaults.textFieldColors(
        backgroundColor = Color(0xFFE3EEEE), focusedColor = Color(0xFFF6FAF9),
        textColor = Color(0xFF12292F), placeholderColor = Color(0xFF3B5359),
    )
    ChoiceStrip {
        val action = if (draft.original != null) "确认修改" else if (idea) "保存想法" else "保存安排"
        SmallButton(action, !busy && draft.text.isNotBlank() && error.isEmpty()) {
            save(draft.text.trim(), day, at)
        }
        SmallButton("取消修改", !busy, cancel)
    }
    Text(error.ifBlank { notice }.ifBlank { "仅存本机当前工作区和连接，不发送给公司或模型。" },
        style = PicoTheme.typography.bodyMediumMultiline)
    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        TextField(value = draft.text, colors = fieldColors, onValueChange = { change(draft.copy(text = it)) },
            modifier = Modifier.fillMaxWidth().heightIn(max = 96.dp).semantics { contentDescription = label },
            placeholder = { Text(label, color = Color(0xFF3B5359)) }, singleLine = false, enabled = !busy)
        if (!idea) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("安排日期", modifier = Modifier.weight(1f), style = PicoTheme.typography.bodySmall)
                Text("安排时刻（选填）", modifier = Modifier.weight(1f), style = PicoTheme.typography.bodySmall)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextField(value = draft.date, colors = fieldColors, onValueChange = { change(draft.copy(date = it)) },
                    modifier = Modifier.weight(1f).semantics { contentDescription = "安排日期" },
                    singleLine = true, enabled = !busy, placeholder = { Text("年-月-日", color = Color(0xFF3B5359)) })
                TextField(value = draft.time, colors = fieldColors, onValueChange = { change(draft.copy(time = it)) },
                    modifier = Modifier.weight(1f).semantics { contentDescription = "安排时刻" },
                    singleLine = true, enabled = !busy, placeholder = { Text("时:分", color = Color(0xFF3B5359)) })
            }
            ChoiceStrip {
                SmallButton("今天", !busy) { change(draft.copy(date = today.toString())) }
                SmallButton("明天", !busy) { change(draft.copy(date = today.plusDays(1).toString())) }
                SmallButton("不指定时刻", !busy) { change(draft.copy(time = "")) }
            }
            Text("按设备时间，应用内提前 30 分钟提示。", style = PicoTheme.typography.bodySmall)
        }
        SmallButton(if (draft.source == null) "关联当前资料" else "更换或移除关联", !busy, pick)
        if (draft.source != null) Text(store.followUpLabel(draft.source) ?: "原版资料当前不可用，未更换版本。",
            style = PicoTheme.typography.bodyMediumMultiline)
    }
}
