package com.mosenro.one.lab.design

import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.mosenro.one.lab.objects.DropAction
import com.mosenro.one.lab.objects.OBJECT_INSPECTOR
import com.mosenro.one.lab.objects.ObjectKind
import com.mosenro.one.lab.objects.WidgetKind
import com.mosenro.one.lab.objects.displayName
import com.mosenro.one.lab.objects.referenceLabel
import com.mosenro.one.lab.office.OfficeAction
import com.mosenro.one.lab.office.OfficePage
import com.mosenro.one.lab.office.inOffice
import com.mosenro.one.lab.office.officeAction
import com.mosenro.one.lab.office.officeFileShelves
import com.mosenro.one.lab.workspace.Environment
import com.mosenro.one.lab.workspace.SmallButton
import com.mosenro.one.lab.workspace.WorkspaceStore
import com.mosenro.one.lab.workspace.isOffice
import com.mosenro.one.lab.workspace.switchEnvironment
import com.pico.spatial.ui.design.Button
import com.pico.spatial.ui.design.ButtonDefaults
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.ScrollIndicator
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.design.TextField
import com.pico.spatial.ui.platform.containers.LocalSpatialNavigator
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal const val WIDGETS_ID = "OfficeWidgets"

private enum class LibrarySection(val label: String) {
    ADD("添加组件"), MANAGE("当前布局"), OPEN("业务入口")
}

@Composable
internal fun SpatialWidgets(store: WorkspaceStore, manage: Boolean = false) {
    val navigator = LocalSpatialNavigator.current
    val scope = rememberCoroutineScope()
    val session = store.objects
    val layout = session.layout
    var status by remember(session) { mutableStateOf("") }
    val previous = remember(session) { mutableStateOf(session.status) }
    LaunchedEffect(session, session.status) {
        if (previous.value != session.status) {
            previous.value = session.status
            status = session.status
            delay(3500)
            status = ""
        }
    }
    var section by remember(session) {
        mutableStateOf(if (manage) LibrarySection.MANAGE else LibrarySection.ADD)
    }
    var appearance by remember { mutableStateOf(false) }
    var calibration by remember { mutableStateOf(false) }
    val appliedCm = layout.deskHeightCm ?: store.design.deskHeight(store.workspaceId)
    var deskText by remember(store.workspaceId, appliedCm) { mutableStateOf(appliedCm.toString()) }
    var placementError by remember(store.workspaceId) { mutableStateOf(false) }
    var note by remember { mutableStateOf<String?>(null) }
    fun switch(target: Environment) {
        calibration = false
        scope.launch {
            store.arranging = true
            try { note = switchEnvironment(navigator, store, target) }
            finally { store.arranging = false }
        }
    }
    Column(
        Modifier.fillMaxSize().padding(OfficeDesign.inset),
        verticalArrangement = Arrangement.spacedBy(OfficeDesign.gap),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween) {
            Text("空间组件", style = PicoTheme.typography.titleMedium)
            for (tab in LibrarySection.entries) OfficeChoice(tab.label, tab == section && !appearance && !calibration) {
                section = tab
                appearance = false
                calibration = false
            }
            SmallButton("关闭组件库") { navigator.closeWindowContainer() }
        }
        ChoiceStrip {
            SmallButton("添加文件夹") {
                val name = generateSequence(1) { it + 1 }.map { "文件夹 $it" }
                    .first { candidate -> layout.objects.values.none { it.title == candidate } }
                session.createLocal(ObjectKind.FOLDER, name)
            }
            for ((mode, label) in listOf(Environment.OFFICE_MIXED to "桌面透视", Environment.OFFICE_FOREST to "全景办公")) {
                val current = store.activeEnvironment == mode
                OfficeChoice(if (current) "当前 · $label" else "进入$label", current) {
                    if (!current && !store.arranging) switch(mode)
                }
            }
            if (store.activeEnvironment == Environment.OFFICE_MIXED) {
                SmallButton(if (calibration) "关闭桌面校准" else "桌面校准") {
                    calibration = !calibration
                    appearance = false
                }
            }
            SmallButton(if (appearance) "收起外观" else "外观") {
                appearance = !appearance
                calibration = false
            }
        }
        note?.let { Text(it) }
        if (!store.activeEnvironment.isOffice) Text("进入全景办公或桌面透视后，可看到已添加的空间组件。",
            style = PicoTheme.typography.bodySmall)
        if (!appearance && !(calibration && store.activeEnvironment == Environment.OFFICE_MIXED)) {
            when (section) {
                LibrarySection.ADD -> return@Column WidgetCatalogue(store, status)
                LibrarySection.MANAGE -> return@Column CurrentLayout(store, status)
                LibrarySection.OPEN -> Unit
            }
        }
        val scroll = key(section, appearance, calibration) { rememberScrollState() }
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(scroll),
            verticalArrangement = Arrangement.spacedBy(OfficeDesign.gap)) {
            if (appearance) {
                com.mosenro.one.lab.workspace.OfficeBackdropChoices(store)
                ThemeOptions("全局", store.design.global) { store.design.set(null, it) }
                SmallButton(if (store.design.redForGains) "切换为绿涨红跌" else "切换为红涨绿跌") {
                    store.design.updateMarketColors(!store.design.redForGains)
                }
                for (surface in OfficeSurface.entries) {
                    ThemeOptions(surface.label, store.design.selection(surface)) { store.design.set(surface, it) }
                }
            }
            if (calibration && store.activeEnvironment == Environment.OFFICE_MIXED) OfficeCard {
                Text("桌面高度（相对当前 Stage 原点，厘米）")
                val draft = parseDeskHeight(deskText)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SmallButton("降低 1 cm", draft != null && draft > 1) { deskText = ((draft ?: appliedCm) - 1).toString() }
                    TextField(value = deskText, onValueChange = { deskText = it; placementError = false },
                        modifier = Modifier.weight(1f).semantics { contentDescription = "桌面高度输入" }, singleLine = true)
                    SmallButton("升高 1 cm", draft != null && draft < Int.MAX_VALUE) { deskText = ((draft ?: appliedCm) + 1).toString() }
                }
                Text(when {
                    draft == null -> "请输入正整数厘米。当前设置 $appliedCm cm"
                    placementError -> "未能摆放。请先松手并恢复默认文件夹和垃圾桶。"
                    draft != appliedCm -> "当前设置 $appliedCm cm · 待应用 $draft cm"
                    else -> "当前设置 $appliedCm cm"
                })
                SmallButton("按此高度摆放默认文件夹和垃圾桶", draft != null && store.objectRuntime != null) {
                    val value = parseDeskHeight(deskText) ?: return@SmallButton
                    placementError = !session.placeDeskContainers(value)
                    if (!placementError) {
                        store.objectRuntime?.apply(ObjectKind.FOLDER.name)
                        store.objectRuntime?.apply(ObjectKind.BIN.name)
                    }
                }
            }
            if (!appearance && !(calibration && store.activeEnvironment == Environment.OFFICE_MIXED)) OfficeLinks(store)
        }
        if (status.isNotBlank()) Text(status, style = PicoTheme.typography.bodySmall)
    }
}

// Fit whole rows to the actual viewport. Taller content can still grow and scroll, even at
// large font scales. Keep the footer in place when a transient action result replaces the count.
@Composable
private fun <T> ColumnScope.LibraryRows(
    rows: List<T>, rowKey: (T) -> String, minRow: Dp, summary: String,
    content: @Composable (T) -> Unit,
) {
    val state = rememberLazyListState()
    val scope = rememberCoroutineScope()
    BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
        val rowHeight = with(LocalDensity.current) {
            val available = constraints.maxHeight
            val slots = (available / minRow.roundToPx()).coerceAtLeast(1)
            (available / slots).toDp()
        }
        LazyColumn(Modifier.fillMaxSize().padding(end = OfficeDesign.inset), state = state) {
            items(rows, key = rowKey) { entry ->
                Box(Modifier.fillMaxWidth().heightIn(min = rowHeight), contentAlignment = Alignment.CenterStart) {
                    content(entry)
                }
            }
        }
        ScrollIndicator(state = state)
    }
    Row(Modifier.fillMaxWidth().heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(summary, Modifier.weight(1f), style = PicoTheme.typography.bodySmall)
        if (state.canScrollBackward || state.canScrollForward) {
            SmallButton("上一屏", state.canScrollBackward) {
                scope.launch { state.animateScrollBy(-state.layoutInfo.viewportSize.height.toFloat()) }
            }
            SmallButton("下一屏", state.canScrollForward) {
                scope.launch { state.animateScrollBy(state.layoutInfo.viewportSize.height.toFloat()) }
            }
        }
    }
}

@Composable
private fun ColumnScope.WidgetCatalogue(store: WorkspaceStore, status: String) {
    val session = store.objects
    LibraryRows(WidgetKind.entries.chunked(2), { it.first().name }, 78.dp,
        status.ifBlank { "共 ${WidgetKind.entries.size} 种组件  ·  可重复添加，在「当前布局」中摆放或收纳" }) { row ->
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(OfficeDesign.gap)) {
            for (type in row) OfficeCard(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text(type.label, style = PicoTheme.typography.titleSmall)
                        Text(when (type) {
                            WidgetKind.CLOCK -> "本地时间、本周与月历"
                            WidgetKind.TASKS -> "获准任务和本地待办状态"
                            WidgetKind.MESSAGES -> "历史未读和稍后处理"
                            WidgetKind.STATUS -> "企业入口和最近同步"
                            WidgetKind.MARKET -> "同业标的、日期与关联研究"
                            WidgetKind.DATASETS -> "已发布的市场数据版本"
                            WidgetKind.PROGRESS -> "任务状态与执行记录"
                            WidgetKind.REPORTS -> "授权报告与版本"
                            WidgetKind.TEAM -> "已登记模块，员工状态需独立授权"
                            WidgetKind.NET -> "原始净值 · 同一份核验曲线"
                            WidgetKind.DRAWDOWN -> "原始回撤 · 同一份核验曲线"
                        }, style = PicoTheme.typography.bodySmall)
                    }
                    Button(onClick = { session.createWidget(type) }, size = ButtonDefaults.Small,
                        modifier = Modifier.semantics { contentDescription = "添加${type.label}" }) { Text("添加") }
                }
            }
            if (row.size == 1) Spacer(Modifier.weight(1f))
        }
    }
}

@Composable
private fun OfficeLinks(store: WorkspaceStore) {
    val navigator = LocalSpatialNavigator.current
    for (group in listOf(
        listOf(OfficePage.TASKS to "正式任务与待处理", OfficePage.MESSAGES to "企业历史事件"),
        listOf(OfficePage.RC to "净值、回撤与回测比较", OfficePage.REPORTS to "获准研究与产业情报"),
    )) Row(horizontalArrangement = Arrangement.spacedBy(OfficeDesign.gap)) {
        for ((page, purpose) in group) OfficeCard(Modifier.weight(1f)) {
            Text(page.label, style = PicoTheme.typography.titleSmall)
            Text(purpose, style = PicoTheme.typography.bodySmall)
            SmallButton("打开${page.label}") { navigator.officeAction(store, OfficeAction.Open(page)) }
        }
    }
}

@Composable
private fun ColumnScope.CurrentLayout(store: WorkspaceStore, status: String) {
    val navigator = LocalSpatialNavigator.current
    val session = store.objects
    val layout = session.layout
    var targetFor by remember(session) { mutableStateOf<String?>(null) }
    var opened by remember(session) { mutableStateOf<String?>(null) }
    val shelves = remember(layout) { layout.officeFileShelves().associateBy { it.id } }
    val shelf = opened?.let(shelves::get)
    ChoiceStrip {
        if (shelf != null) SmallButton("返回全部物品") { opened = null }
        SmallButton("整理办公物品", session.grabbed == null) {
            session.arrangeOffice(store.office.pose.takeUnless { store.office.hidden })
        }
        if (session.canUndo) SmallButton("撤销布局操作") { session.undoDrop() }
        if (session.canRedo) SmallButton("重做布局操作") { session.redoDrop() }
    }
    val items = shelf?.entries ?: layout.objects.values.filter {
        it.inOffice() && (it.widget != null || it.id !in layout.relationships) &&
            (!it.isAssetGroup || layout.children(it.id).isNotEmpty())
    }.sortedBy {
        when {
            it.id == ObjectKind.FOLDER.name || it.kind == ObjectKind.BIN -> 0
            it.widget != null -> 1
            else -> 2
        }
    }
    val summary = if (shelf == null) "共 ${items.size} 件  ·  移除仅收起本地物品"
        else "${shelf.label}  ·  ${items.size} 件  ·  仅操作本地引用"
    if (shelf != null && items.isEmpty()) {
        val message = if (layout.objects[shelf.id]?.kind == ObjectKind.BIN) "暂无已忽略的办公物品"
            else "文件夹为空，可在全部物品中选择「投递」"
        Text("${shelf.label}  ·  $message", style = PicoTheme.typography.bodyMedium)
        if (status.isNotBlank()) Text(status, style = PicoTheme.typography.bodySmall)
        return
    }
    key(shelf?.id) {
        LibraryRows(items, { it.id }, 58.dp, status.ifBlank { summary }) { item ->
            val relation = layout.relationships[item.id]
            val title = item.displayName(store)
            val container = shelves[item.id]
            val detail = when {
                relation?.action == DropAction.IGNORE -> "已忽略  ·  可恢复"
                relation != null -> "已收纳  ·  ${layout.objects.getValue(relation.parent).displayName(store)}"
                item.closed -> "已移除  ·  可恢复"
                item.kind == ObjectKind.BIN -> "本地忽略  ·  ${container?.entries?.size ?: 0} 件"
                container != null -> "已收纳  ·  ${container.entries.size} 件"
                item.pinned -> "位置已固定"
                item.widget != null -> "工作组件"
                else -> "业务引用"
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(OfficeDesign.gap)) {
                Column(Modifier.weight(1f)) {
                    Text(title, style = PicoTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(detail, style = PicoTheme.typography.bodySmall, color = PicoTheme.colorScheme.labelSecondary,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Row(Modifier.widthIn(max = 420.dp).horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (container != null) LayoutAction("查看", title) {
                        opened = item.id
                        targetFor = null
                    }
                    if (relation != null) {
                        val label = if (relation.action == DropAction.IGNORE) "恢复" else "取出"
                        LayoutAction(label, title) { session.extract(item.id, true) }
                    } else if (targetFor == item.id && layout.visible(item.id) && !item.pinned) {
                        LayoutAction("收起", title) { targetFor = null }
                        for (target in layout.objects.values) {
                            if (!layout.visible(target.id) || target.kind !in setOf(ObjectKind.FOLDER, ObjectKind.BIN)) continue
                            val label = if (target.kind == ObjectKind.BIN) "暂时忽略" else "放入 ${target.title}"
                            SmallButton(label) {
                                session.transfer(item.id, target.id)
                                targetFor = null
                            }
                        }
                    } else {
                        if (item.reference.issuer != null) {
                            val access = store.enterprise.access
                            fun canCopy() = store.objects === session && session.layout.objects[item.id] == item &&
                                store.enterprise.access === access && store.enterprise.directoryCurrent &&
                                item.referenceLabel(store).verified &&
                                (item.kind != ObjectKind.TASK || store.readonly.preview(item.reference)?.task != null)
                            if (canCopy()) LayoutAction("添加副本", title) {
                                if (canCopy()) session.importReference(item.kind, item.title, item.reference, item.configPart)
                            }
                        }
                        if (item.widget != null && !item.closed) {
                            if (!item.pinned) LayoutAction("投递", title) { targetFor = item.id }
                            val pin = if (item.pinned) "解锁" else "固定"
                            LayoutAction(pin, title) { session.pinWidget(item.id, !item.pinned) }
                        }
                        if (item.kind != ObjectKind.BIN) {
                            val action = if (item.closed) "恢复" else "移除"
                            LayoutAction(action, title) { session.close(item.id, !item.closed) }
                        }
                        if (!item.closed && !item.pinned) LayoutAction("摆放", title, store.objectRuntime != null) {
                            store.desk.reveal(item.id)
                            session.startPlacement(item.id)
                            // Keep the selected object visible during placement. Return to this
                            // workspace's layout controls when the user finishes.
                            navigator.openWindowContainer(OBJECT_INSPECTOR, "inspector", android.os.Bundle().apply {
                                putString("fromWidgets", store.workspaceId)
                            })
                            navigator.closeWindowContainer(WIDGETS_ID, "widgets")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ThemeOptions(label: String, selected: OfficeTheme, onSelect: (OfficeTheme) -> Unit) {
    Text(label, style = PicoTheme.typography.titleSmall)
    ChoiceStrip {
        for (theme in OfficeTheme.entries) OfficeChoice("$label · ${theme.label}", selected == theme) { onSelect(theme) }
    }
}

@Composable
private fun LayoutAction(label: String, title: String, enabled: Boolean = true, action: () -> Unit) {
    Button(modifier = Modifier.semantics { contentDescription = "$label · $title" },
        onClick = action, enabled = enabled, size = ButtonDefaults.Small) { Text(label) }
}
