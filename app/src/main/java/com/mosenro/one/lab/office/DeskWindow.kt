package com.mosenro.one.lab.office

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mosenro.one.lab.design.*
import com.mosenro.one.lab.integration.ConnectionHealth
import com.mosenro.one.lab.objects.ObjectRelationship
import com.mosenro.one.lab.objects.displayName
import com.mosenro.one.lab.workspace.*
import com.mosenro.one.lab.SETTINGS_ID
import com.mosenro.one.lab.showcase.SHOWCASE_GUIDE_ID
import com.mosenro.one.lab.showcase.ShowcaseDeskPane
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.ScrollIndicator
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.platform.containers.LocalSpatialNavigator
import com.pico.spatial.ui.platform.resize.SpatialContainerUtils
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.launch

internal fun logDeskReady(stage: String, busy: Boolean) {
    val elapsed = android.os.SystemClock.elapsedRealtime() - android.os.Process.getStartElapsedRealtime()
    android.util.Log.i("DeskReady", "stage=$stage busy=$busy processMs=$elapsed")
}

/** Observe committed relationships across the detail window, files and spatial drops.
 * Keep only the prior local relationship map for the short-lived header receipt. */
@Composable
private fun excerptMove(store: WorkspaceStore): String? {
    val session = store.objects
    val sync = store.enterprise
    return key(store.workspaceId, session, sync.authEpoch, sync.access, sync.authDenied) {
        var from by remember { mutableStateOf<Map<String, ObjectRelationship>?>(null) }
        LaunchedEffect(Unit) {
            var last = session.layout.relationships
            snapshotFlow { session.layout.relationships }.collectLatest { current ->
                val previous = last
                last = current
                if (previous != current) {
                    from = previous
                    delay(8_000)
                    from = null
                }
            }
        }
        val message by remember {
            derivedStateOf {
                from?.let { session.layout.excerptMoveNotice(it) { item -> store.excerptReady(item) } }
            }
        }
        message
    }
}

@Composable
internal fun DeskWindow(store: WorkspaceStore, pane: DeskPane, startup: String? = null) {
    val desk = store.desk
    val center = pane == DeskPane.CENTER
    if (!center) {
        val arrival = desk.arrival
        DisposableEffect(arrival, pane) {
            arrival.mounted(pane)
            if (com.mosenro.one.lab.BuildConfig.DEBUG)
                android.util.Log.i("DeskMount", "pane=$pane stage=mounted")
            onDispose { }
        }
    }
    val mode = desk.mode
    val scope = rememberCoroutineScope()
    val nav = LocalSpatialNavigator.current
    val context = LocalContext.current
    val sync = store.enterprise
    val pause = store.officeBreak
    val canSwitch = !desk.restoring && !sync.busy && !store.arranging
    val surface = if (mode.scientific) OfficeSurface.RESEARCH else OfficeSurface.GENERAL
    var viewport by remember { mutableStateOf(IntSize.Zero) }
    var measured by remember(store.workspaceId) { mutableStateOf(false) }
    val restGuard = remember(store.workspaceId) { RestViewportGuard() }
    val initial = remember(store.workspaceId, pane) { desk.viewport(pane) }
    LaunchedEffect(viewport, store.workspaceId) {
        val size = viewport
        if (size == IntSize.Zero) return@LaunchedEffect
        if (!measured) {
            measured = true
            if (initial != null && initial != size) {
                val resized = runCatching {
                    SpatialContainerUtils.resizeCurrentWindowContainer(context, initial.width, initial.height)
                }.getOrDefault(false)
                if (!resized) desk.feedback = "系统未采用已存视口尺寸。"
                delay(DESK_RESIZE_SETTLE_MS)
            }
        }
        delay(350)
        if (restGuard.shouldRemember(size, pause.active, pause.requested)) desk.rememberSize(pane, size)
    }
    val fit = desk.arrangement
    val density = androidx.compose.ui.platform.LocalDensity.current
    TrackPaneSize(store, pane, viewport, pause.active || pause.requested || desk.restoring || store.arranging)
    var adjust by remember(desk.displays, mode, desk.more, desk.historyOpen, pause.requested) { mutableStateOf(false) }
    val initialFit = remember(store.workspaceId, pane) { fit }
    LaunchedEffect(pause.active, store.workspaceId) {
        if (!center) return@LaunchedEffect
        val target = if (pause.active) {
            val pill = with(density) { IntSize(560.dp.roundToPx(), 188.dp.roundToPx()) }
            restGuard.prepareEnter(viewport, pill) ?: return@LaunchedEffect
        } else restGuard.restoreTarget() ?: return@LaunchedEffect
        val resized = runCatching {
            SpatialContainerUtils.resizeCurrentWindowContainer(context, target.width, target.height)
        }.getOrDefault(false)
        if (pause.active) {
            restGuard.finishEnter(resized)
        } else {
            if (!resized) {
                desk.feedback = "未能恢复原视口，已保留上次尺寸。"
                restGuard.finishExit(accepted = false)
            } else {
                withTimeoutOrNull(1800) { snapshotFlow { viewport }.first { it == target } }
                restGuard.finishExit(accepted = true)
            }
        }
    }
    LaunchedEffect(fit, store.workspaceId) {
        if (fit == null || initialFit == fit) return@LaunchedEffect
        val target = deskViewport(pane, fit.second)
        val size = with(density) { IntSize(target.first.dp.roundToPx(), target.second.dp.roundToPx()) }
        if (size != viewport && !runCatching {
                SpatialContainerUtils.resizeCurrentWindowContainer(context, size.width, size.height)
            }.getOrDefault(false)) desk.feedback = "有窗口未能调整尺寸，可使用系统窗口控制器。"
    }
    if (com.mosenro.one.lab.BuildConfig.DEBUG && viewport != IntSize.Zero) {
        val connected = sync.workdayVerified
        LaunchedEffect(mode, pane, connected, pause.active, viewport) {
            // A scheduling boundary after layout. This does not measure HMD presentation or input latency.
            withFrameNanos { }
            val elapsed = android.os.SystemClock.elapsedRealtime() - android.os.Process.getStartElapsedRealtime()
            android.util.Log.i("DeskFrame", "pane=$pane mode=$mode synced=$connected rest=${pause.active} " +
                "width=${viewport.width} height=${viewport.height} processMs=$elapsed")
        }
    }
    if (center) {
        ObserveSecretary(store)
        FollowDeskWidth(store, viewport.width)
    }
    OfficeMaterial(store.design, surface) {
        Column(Modifier.fillMaxSize().onSizeChanged {
            viewport = it
            if (center) pause.measuredHome = it
        }.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (pause.active || pause.requested) {
                if (center) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        AssistantBadge(store) { if (!store.arranging && !sync.busy) pause.requested = false }
                        Text("休息中", style = PicoTheme.typography.titleMedium)
                        SmallButton("返回办公", !store.arranging && !sync.busy) { pause.requested = false }
                    }
                    SecretaryRest(store)
                    startup?.let { DailyNote(it) }
                }
                return@Column
            }
            if (center) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (store.office.hidden) SmallButton("召回光球") { store.office.show(true) }
                    else AssistantBadge(store) { nav.openWindowContainer(ASSISTANT_MENU_ID, "assistant") }
                    Column(Modifier.weight(1f)) {
                        Text("MOSENRO ONE", style = PicoTheme.typography.titleMedium.copy(fontSize = 25.sp),
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val state = when {
                            sync.authDenied -> "身份待确认"
                            sync.loadingOffice -> "同步今日工作"
                            sync.busy -> "读取中"
                            sync.loadingEvents && sync.loadingAcceptance -> "消息和发布版本同步中"
                            sync.loadingEvents -> "消息同步中"
                            sync.loadingAcceptance -> "发布版本同步中"
                            sync.directoryCurrent && sync.eventsIssue != null && sync.acceptanceStale -> "消息与发布版本不可用"
                            sync.directoryCurrent && sync.eventsIssue != null -> "历史消息不可用"
                            sync.directoryCurrent && sync.acceptanceStale -> "发布版本不可用"
                            sync.dailyDirectory()?.isolated == true -> "隔离模拟"
                            sync.directoryCurrent -> "已连接 · 只读"
                            sync.health == ConnectionHealth.ISSUE -> "连接异常"
                            store.showcase.isActive(store) -> "空间展示工作区 · 离线就绪"
                            else -> "离线"
                        }
                        val moved = excerptMove(store)
                        val subtitle = if (moved == null) "${store.state.preferences.name}    ·    $state"
                            else "$state    ·    $moved"
                        Text(subtitle, color = PicoTheme.colorScheme.labelSecondary,
                            style = PicoTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    SmallButton(if (store.design.isCurrentlyLight()) "深色模式" else "浅色模式") {
                        store.design.toggleDayNight()
                    }
                    if (!adjust && store.showcase.isActive(store)) SmallButton("交互指南") {
                        nav.openWindowContainer(SHOWCASE_GUIDE_ID, "guide")
                    }
                    SmallButton(if (adjust) "收起显示" else "显示", !desk.restoring && !store.arranging) {
                        adjust = !adjust
                    }
                    if (!adjust && !store.showcase.isActive(store)) SmallButton(if (sync.refreshing) "读取中" else "同步", !sync.refreshing && !desk.restoring) {
                        if (sync.endpoint.isBlank()) nav.officeAction(store, OfficeAction.Open(OfficePage.CONNECTION))
                        else scope.launch { sync.refreshOffice(true) }
                    }
                    if (!adjust) SmallButton(if (desk.historyOpen) "返回工作" else "恢复", canSwitch) {
                        desk.historyOpen = !desk.historyOpen; desk.more = false
                    }
                    if (!adjust) SmallButton(if (desk.more) "收起工具" else "工作台", canSwitch) {
                        desk.more = !desk.more; desk.historyOpen = false
                    }
                }
                if (adjust) DisplayOptions(desk, !desk.restoring && !store.arranging && !desk.aligning, desk::toggleLink)
                ChoiceStrip {
                    for (option in DeskMode.entries) OfficeChoice(option.caption, mode == option && !desk.historyOpen) {
                        if (canSwitch) {
                            desk.choose(option)
                            desk.openSides(nav, store)
                        }
                    }
                }
            } else {
                val selection = if (mode == DeskMode.DAY && desk.daily.taskKey != null &&
                    desk.daily.taskKey == store.displayedTaskKey()) {
                    if (pane == DeskPane.LEFT) "关联研究" else "研究依据"
                } else if (pane == DeskPane.LEFT) mode.left else mode.right
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    if (pane == DeskPane.LEFT) SmallButton("收起左窗", canSwitch) { nav.closeWindowContainer() }
                    Text(selection, Modifier.weight(1f), style = PicoTheme.typography.titleMedium, maxLines = 1,
                        textAlign = if (pane == DeskPane.LEFT) androidx.compose.ui.text.style.TextAlign.End
                            else androidx.compose.ui.text.style.TextAlign.Start)
                    if (pane == DeskPane.RIGHT) SmallButton("收起右窗", canSwitch) { nav.closeWindowContainer() }
                }
            }
            val type = desk.textSize
            // Change text layout only. Native px-to-dp, chart ranges and saved window sizes are unchanged.
            val contentDensity = remember(density, type) {
                androidx.compose.ui.unit.Density(density.density, density.fontScale * type.factor)
            }
            CompositionLocalProvider(androidx.compose.ui.platform.LocalDensity provides contentDensity) {
                var finding by remember(store.objects, mode, desk.more, desk.historyOpen) { mutableStateOf(false) }
                if (center && desk.more && finding) {
                    DeskFinder(store) { finding = false }
                    return@CompositionLocalProvider
                }
                key(mode, store.workspaceId, desk.historyOpen && center, desk.more && center) {
                    val table = if (mode.scientific && !(center && desk.historyOpen)) rememberResearchTable(store) else null
                    // Restart only the viewport. Replacing the whole desk would cancel the selected run's GET.
                    val experiment = if (center && mode.scientific) desk.research.checkpoint else null
                    val scroll = key(experiment, table?.view, table?.page?.group, table?.page?.strategy) {
                        rememberScrollState(if (center) 0 else desk.sideOffsets.remove(pane) ?: 0)
                    }
                    if (!center) DisposableEffect(scroll) {
                        onDispose { if (desk.aligning) desk.sideOffsets[pane] = scroll.value }
                    }
                    if (center && table != null && table.view != ParameterView.SUMMARY) {
                        ComparisonHeading(table, scroll)
                    }
                    Box(Modifier.fillMaxWidth().weight(1f)) {
                        Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(end = 8.dp, bottom = 6.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)) content@{
                            if (center) {
                                val feedback by remember(store, desk) { derivedStateOf { desk.currentFeedback(store) } }
                                listOfNotNull(startup, feedback, store.storageNotice,
                                    sync.status.takeIf { sync.health == ConnectionHealth.ISSUE }).distinct().forEach { DailyNote(it) }
                                if (desk.historyOpen) {
                                    ResumeDesk(store, scope)
                                    return@content
                                }
                                if (desk.more) {
                                    ChoiceStrip {
                                        SmallButton("逐件查看", canSwitch && store.objects.grabbed == null) {
                                            if (store.objects.grabbed == null && !desk.restoring) finding = true
                                        }
                                        SmallButton("工作资料") { nav.officeAction(store, OfficeAction.RestoreRecent) }
                                        SmallButton("业务文件") { nav.officeAction(store, OfficeAction.Open(OfficePage.FILES)) }
                                        SmallButton("连接设置") { nav.officeAction(store, OfficeAction.Open(OfficePage.CONNECTION)) }
                                        SmallButton("命名布局") { nav.openWindowContainer(SETTINGS_ID) }
                                        SmallButton("组件库") { nav.openWindowContainer(WIDGETS_ID, "widgets") }
                                    }
                                    ChoiceStrip {
                                        if (desk.readingFocus != null) SmallButton("还原桌面物品") { desk.readingFocus = null }
                                        else SmallButton(if (desk.itemsVisible) "收起原有物品" else "展开原有物品", store.objects.grabbed == null && !desk.restoring) {
                                            desk.itemsVisible = !desk.itemsVisible
                                        }
                                        SmallButton("补齐两侧窗口") { desk.openSides(nav, store) }
                                        SmallButton("保存现场", canSwitch && store.objects.grabbed == null) {
                                            if (desk.saveDesk(store)) desk.feedback = "已将当前窗口保存到本机。"
                                        }
                                        SmallButton("休息一下", !store.arranging && canSwitch) { pause.requested = true }
                                        SmallButton("结束本次办公", canSwitch && store.objects.grabbed == null) { scope.launch { desk.finish(store, nav) } }
                                    }
                                    ChoiceStrip {
                                        SmallButton(if (store.showcase.enabled) "切换企业实连模式" else "切换空间展示模式") {
                                            store.showcase.setShowcaseEnabled(!store.showcase.enabled)
                                        }
                                        SmallButton("紧凑三窗", canSwitch) { desk.fit(true) }
                                        SmallButton("宽屏三窗", canSwitch) { desk.fit(false) }
                                        DailyNote("只调整现有视口，空间位置可用系统把手调整。")
                                    }
                                }
                            }
                            if (store.showcase.isActive(store)) ShowcaseDeskPane(store, mode, pane)
                            else if (mode.scientific) ResearchDesk(store, mode, pane, table, scroll)
                            else DailyDesk(store, mode, pane)
                        }
                        ScrollIndicator(state = scroll, orientation = Orientation.Vertical)
                    }
                }
            }
        }
    }
}

@Composable
private fun ResumeDesk(store: WorkspaceStore, scope: kotlinx.coroutines.CoroutineScope) {
    val desk = store.desk
    val nav = LocalSpatialNavigator.current
    val options = listOfNotNull(desk.saved?.let { "上次现场" to it },
        desk.retained?.let { "手动保存" to it }, desk.source?.let { "恢复前原件" to it }).distinctBy { it.second }
    var selection by remember(store.workspaceId) { mutableStateOf<DeskSnapshot?>(null) }
    val saved = selection?.takeIf { snap -> options.any { it.second == snap } } ?: options.firstOrNull()?.second
    val ready = !desk.restoring && !store.enterprise.busy
    Text("恢复办公现场", style = PicoTheme.typography.titleMedium)
    ChoiceStrip {
        SmallButton("打开左窗") { desk.openSides(nav, store, setOf(DeskPane.LEFT)) }
        SmallButton("打开右窗") { desk.openSides(nav, store, setOf(DeskPane.RIGHT)) }
        SmallButton("上次业务页") { nav.officeAction(store, OfficeAction.RestoreRecent) }
    }
    if (options.size > 1) ChoiceStrip {
        for ((caption, entry) in options) OfficeChoice(caption, saved == entry) {
            if (ready) selection = entry
        }
    }
    if (saved == null) {
        DailyNote("本工作区尚无上次现场。可从工作台保存当前窗口。")
        return
    }
    DailyNote("现场 · ${saved.mode.caption}    ${saved.windows.size} 个资料窗口    仅恢复获准的原始版本")
    ChoiceStrip {
        SmallButton("恢复整个现场", ready) { scope.launch { desk.resume(store, nav, saved) } }
        if (saved.task != null) SmallButton("恢复任务资料", ready) { scope.launch { desk.resume(store, nav, saved, taskOnly = true) } }
    }
    for ((i, handle) in saved.windows.withIndex()) {
        val label = desk.item(store, handle)?.displayName(store)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(listOfNotNull(handle.content.caption, label).joinToString(" · "), Modifier.weight(1f), maxLines = 2)
            SmallButton("恢复窗口 ${i+1}", ready) { scope.launch { desk.resume(store, nav, saved, one = handle) } }
        }
    }
}

// Placement is sampled at open. Wait for the final measured width before asking
// the system to face the existing pair toward the user again.
@Composable
private fun FollowDeskWidth(store: WorkspaceStore, width: Int) {
    val desk = store.desk
    val nav = LocalSpatialNavigator.current
    val current by rememberUpdatedState(width)
    LaunchedEffect(desk, store.workspaceId) {
        var previous = 0
        snapshotFlow { if (desk.linked) current else -1 }.collect { value ->
            if (value <= 0 || previous == 0) {
                previous = value
                return@collect
            }
            if (value == previous) return@collect
            // The explicit zoom path already owns this resize and both side windows.
            if (desk.aligning && desk.displays.sizes[DeskPane.CENTER]?.pending?.width == value) {
                previous = value
                return@collect
            }
            delay(180)
            if (!desk.linked || current != value) return@collect
            previous = value
            if (!desk.aligning) alignSides(store, nav) { true }
        }
    }
}

// For in-app enlargement, wait until the old side surfaces have gone before
// growing the center. System changes are observed retrospectively above.
internal suspend fun alignSides(
    store: WorkspaceStore,
    nav: com.pico.spatial.ui.platform.containers.SpatialNavigator,
    resize: suspend () -> Boolean,
): Boolean {
    val desk = store.desk
    val pause = store.officeBreak
    if (desk.restoring || desk.aligning || store.arranging || pause.active || pause.requested ||
        store.objects.grabbed != null) return false
    val visible = WorkDesk.sides.filter { pause.showing(it.window) }.toSet()
    if (visible.isEmpty()) return resize()
    val workspace = store.workspaceId
    desk.aligning = true
    try {
        val result = try {
            visible.forEach { nav.closeWindowContainer(it.window, it.name) }
            val closed = withTimeoutOrNull(1200) {
                snapshotFlow { visible.none { pause.showing(it.window) } }.first { it }
            }
            closed == true && workspace == store.workspaceId && resize()
        } finally {
            if (workspace == store.workspaceId && !pause.active) desk.openSides(nav, store, visible)
        }
        withTimeoutOrNull(1800) {
            snapshotFlow { visible.all { pause.showing(it.window) } }.first { it }
        } ?: run { desk.feedback = "侧窗未全部归位，请在工作台补齐。" }
        return result
    } finally {
        desk.aligning = false
    }
}
