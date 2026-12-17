package com.mosenro.one.lab.workspace

import android.os.Bundle
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import com.mosenro.one.lab.office.OfficeAction
import com.mosenro.one.lab.office.OfficePage
import com.mosenro.one.lab.office.officeAction
import com.mosenro.one.lab.integration.ConnectionHealth
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import com.mosenro.one.lab.office.DeskPane
import com.mosenro.one.lab.office.DeskWindow
import com.mosenro.one.lab.office.DeskMonitor
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.mosenro.one.lab.CONSOLE_ID
import com.mosenro.one.lab.SETTINGS_ID
import com.mosenro.one.lab.objects.OBJECT_INSPECTOR
import com.mosenro.one.lab.objects.OBJECT_LIBRARY
import com.mosenro.one.lab.objects.OBJECT_STAGE
import com.mosenro.one.lab.objects.OBJECT_STAGE_FULL
import com.mosenro.one.lab.office.ASSISTANT_MENU_ID
import com.mosenro.one.lab.office.OFFICE_STAGE
import com.mosenro.one.lab.office.AssistantBadge
import com.pico.spatial.ui.design.Button
import com.pico.spatial.ui.design.ButtonDefaults
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.platform.containers.LocalSpatialNavigator
import com.pico.spatial.ui.platform.containers.OpenStageResult
import com.pico.spatial.ui.platform.containers.SpatialNavigator
import com.pico.spatial.ui.platform.containers.StageStyle
import com.pico.spatial.ui.platform.resize.SpatialContainerUtils
import java.util.Locale
import kotlin.math.sin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

private val surface = Color(0xFF14211D)
private val chartSurface = Color(0xFF0C1714)
private val ink = Color(0xFFF2F7F2)
private val secondary = Color(0xFFB2C8BD)
private val mint = Color(0xFF96DEB1)
private val order = listOf(Panel.B, Panel.A, Panel.C)

// A future voice adapter can issue the same local actions as these controls.
internal sealed interface WorkspaceAction {
    data class Focus(val panel: Panel) : WorkspaceAction
    data object Arrange : WorkspaceAction
}

@Composable
internal fun WorkspaceHome(store: WorkspaceStore) {
    val navigator = LocalSpatialNavigator.current
    var startupMessage by remember { mutableStateOf<String?>(null) }
    DeskMonitor(store, navigator)

    LaunchedEffect(store, store.showcase.enabled) {
        if (store.showcase.isActive(store)) {
            store.started = true
            val opened = navigator.openStage(com.mosenro.one.lab.showcase.SHOWCASE_STAGE, StageStyle.Mixed)
            if (opened is OpenStageResult.Allowed) {
                navigator.closeWindowContainer()
                return@LaunchedEffect
            }
        }
        if (!store.started) {
            store.started = true
            store.arranging = true
            try {
                val initial = store.state
                // DeskMonitor opens the two daily panes and checks their actual mounts.
                switchEnvironment(navigator, store, initial.environment)?.let { startupMessage = it }
            } finally {
                store.arranging = false
            }
        }
    }
    val enterprise = store.enterprise
    LaunchedEffect(enterprise.health, enterprise.access, enterprise.authDenied, store.objects, store.objects.grabbed) {
        val reader = enterprise.access
        if (enterprise.health == ConnectionHealth.CONNECTED && !enterprise.authDenied &&
            reader?.isActive == true && store.objects.grabbed == null) {
            store.objects.restoreSource(reader.issuer)
            store.office.restoreSource(reader.issuer)
            enterprise.restoreSource(reader.issuer)
        }
    }
    val pause = store.officeBreak
    // Open from the home navigator only after the inspector has left the window tree.
    LaunchedEffect(pause.widgetReturn, pause.inspectorVisible, store.workspaceId) {
        val owner = pause.widgetReturn ?: return@LaunchedEffect
        if (!pause.inspectorVisible) {
            pause.widgetReturn = null
            if (owner == store.workspaceId && !pause.requested && !pause.active && !store.arranging) {
                navigator.openWindowContainer(com.mosenro.one.lab.design.WIDGETS_ID, "widgets",
                    android.os.Bundle().apply { putBoolean("manage", true) })
            }
        }
    }
    LaunchedEffect(pause.requested) {
        if (pause.requested != pause.active) {
            startupMessage = pause.update(navigator, store)
            pause.requested = pause.active
        }
    }
    DeskWindow(store, DeskPane.CENTER, startupMessage)
}

@Composable
internal fun WorkspaceConsole(store: WorkspaceStore) {
    val navigator = LocalSpatialNavigator.current
    val coroutine = rememberCoroutineScope()
    val state = store.state
    var status by remember { mutableStateOf("") }

    fun dispatch(action: WorkspaceAction) {
        if (store.arranging) return
        when (action) {
            is WorkspaceAction.Focus -> openOrFocus(navigator, store, action.panel)
            WorkspaceAction.Arrange -> {
                store.arranging = true
                coroutine.launch {
                    store.placeRelated(nearConsole = false)
                    val snapshot = store.state
                    try {
                        for (panel in order) {
                            if (snapshot.panels.getValue(panel).open) {
                                navigator.closeWindowContainer(panel.id, panel.name)
                            }
                        }
                        val closed = withTimeoutOrNull(2_000) {
                            snapshotFlow { store.mounted.isEmpty() }.first { it }
                        } == true
                        status = if (!closed) "Some windows could not close"
                        else if (openSavedWindows(navigator, store, snapshot)) "Layout applied"
                        else "Some windows did not reopen"
                    } finally {
                        store.arranging = false
                    }
                }
            }
        }
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("工作台", style = PicoTheme.typography.titleMedium)
            Text(
                when (store.activeEnvironment) {
                    Environment.SYSTEM -> "Shared Space · System"
                    Environment.FOREST_PREVIEW -> "Full Space · PICO forest"
                    Environment.INTERACTION_LAB -> "Full Space · Mixed lab"
                    Environment.OBJECTS_MIXED -> "Full Space · Mixed objects"
                    Environment.OBJECTS_FULL -> "Full Space · Forest objects"
                    Environment.OFFICE_MIXED -> "透视办公"
                    Environment.OFFICE_FOREST -> "森林办公"
                },
                style = PicoTheme.typography.bodyMedium,
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for ((mode, label) in listOf(Environment.OBJECTS_MIXED to "空间对象 · 透视", Environment.OBJECTS_FULL to "空间对象 · 森林")) {
                SmallButton(label, !store.arranging && mode != store.activeEnvironment) {
                    store.arranging = true
                    coroutine.launch {
                        try { status = switchEnvironment(navigator, store, mode).orEmpty() }
                        finally { store.arranging = false }
                    }
                }
            }
            if (store.objectRuntime != null) SmallButton("替代输入面板") { navigator.openWindowContainer(OBJECT_INSPECTOR, "inspector") }
            SmallButton("打开对象目录") { navigator.openWindowContainer(OBJECT_LIBRARY, "library") }
            SmallButton("打开对照图", !store.arranging) {
                store.comparison()?.let { navigator.openComparison(it) }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Panel.entries.forEach { panel ->
                val memory = state.panels.getValue(panel)
                val label = when {
                    !memory.open -> "Open ${panel.name}"
                    memory.minimized -> "Restore ${panel.name}"
                    else -> "Focus ${panel.name}"
                }
                SmallButton(label, !store.arranging) { dispatch(WorkspaceAction.Focus(panel)) }
            }
            SmallButton("Arrange", !store.arranging) { dispatch(WorkspaceAction.Arrange) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SmallButton(if (state.linked) "Turn link off" else "Turn link on", !store.arranging) {
                store.toggleLink()
            }
            val modes = listOf(
                Environment.SYSTEM to "System space",
                Environment.FOREST_PREVIEW to "PICO forest",
                Environment.INTERACTION_LAB to "Interaction lab",
            )
            for ((mode, label) in modes) {
                SmallButton(label, !store.arranging && mode != store.activeEnvironment) {
                    store.arranging = true
                    coroutine.launch {
                        try {
                            status = switchEnvironment(navigator, store, mode).orEmpty()
                        } finally {
                            store.arranging = false
                        }
                    }
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (store.activeEnvironment == Environment.FOREST_PREVIEW) {
                SmallButton(if (state.panorama) "Hide panorama" else "Show panorama", !store.arranging) {
                    store.togglePanorama()
                }
            }
            val related = state.panels.getValue(Panel.C)
            SmallButton(
                if (state.relatedNearConsole) "Preset C by chart" else "Preset C by launcher",
                !store.arranging && related.open && !related.minimized,
            ) {
                store.arranging = true
                coroutine.launch {
                    try {
                        navigator.closeWindowContainer(Panel.C.id, Panel.C.name)
                        val closed = withTimeoutOrNull(2_000) {
                            snapshotFlow { Panel.C !in store.mounted }.first { it }
                        } == true
                        if (closed) {
                            store.placeRelated(!store.state.relatedNearConsole)
                            openOrFocus(navigator, store, Panel.C)
                            status = if (store.state.relatedNearConsole) {
                                "C placed beside launcher"
                            } else "C placed beside chart"
                        } else status = "C could not move"
                    } finally {
                        store.arranging = false
                    }
                }
            }
            SmallButton("工作区设置") { navigator.openWindowContainer(SETTINGS_ID) }
            SmallButton("关闭工作台") { navigator.closeWindowContainer() }
        }
        Text(
            when {
                store.arranging -> "Opening workspace…"
                else -> "Primary ${state.primary.name} · Link ${if (state.linked) "on" else "off"}"
            },
            style = PicoTheme.typography.bodySmall,
        )
        val note = status.ifEmpty {
            if (store.activeEnvironment == Environment.FOREST_PREVIEW) "Forest panorama © PICO · CC BY 4.0" else ""
        }
        if (note.isNotEmpty()) Text(note, style = PicoTheme.typography.bodySmall)
    }
}

internal suspend fun switchEnvironment(
    navigator: SpatialNavigator,
    store: WorkspaceStore,
    target: Environment,
    save: Boolean = true,
): String? {
    if (store.activeEnvironment == target) return null
    if (store.stageVisible) {
        navigator.closeStage()
        val exited = withTimeoutOrNull(2_000) {
            snapshotFlow { store.stageVisible }.first { !it }
        } == false
        if (!exited) return "当前空间未能关闭。"
    }
    if (save) store.environment(Environment.SYSTEM)
    val result = when (target) {
        Environment.FOREST_PREVIEW -> navigator.openStage(FOREST_STAGE, StageStyle.Full)
        Environment.INTERACTION_LAB -> navigator.openStage(INTERACTION_STAGE, StageStyle.Mixed)
        Environment.OBJECTS_MIXED -> navigator.openStage(OBJECT_STAGE, StageStyle.Mixed)
        Environment.OBJECTS_FULL -> navigator.openStage(OBJECT_STAGE_FULL, StageStyle.Full)
        Environment.OFFICE_MIXED -> navigator.openStage(OFFICE_STAGE, StageStyle.Mixed)
        Environment.OFFICE_FOREST -> navigator.openStage(com.mosenro.one.lab.office.OFFICE_FOREST_STAGE, StageStyle.Full)
        Environment.SYSTEM -> {
            for (panel in order) {
                if (store.state.panels.getValue(panel).minimized) navigator.closeWindowContainer(panel.id, panel.name)
            }
            return null
        }
    }
    if (result !is OpenStageResult.Allowed) return "空间未能打开（${result.javaClass.simpleName}）。"
    if (save) store.environment(target)
    return null
}

// Keep diagnostic window IDs, selections and viewport sizes in the original workspace.
// Only their native containers are suspended. A failed suspension restores the saved layout.
internal suspend fun focusOffice(navigator: SpatialNavigator, store: WorkspaceStore, focus: Boolean): Boolean {
    if (store.arranging) return false
    store.arranging = true
    try {
        if (focus) {
            for (panel in store.mounted) navigator.closeWindowContainer(panel.id, panel.name)
            for (tag in store.mountedComparisons) navigator.closeWindowContainer(Panel.B.id, tag)
            val suspended = withTimeoutOrNull(3000) {
                snapshotFlow { store.mounted.isEmpty() && store.mountedComparisons.isEmpty() }.first { it }
            } == true
            if (!suspended) {
                openSavedWindows(navigator, store, store.state)
                return false
            }
            store.office.focus(true)
            return true
        }
        store.office.focus(false)
        return openSavedWindows(navigator, store, store.state)
    } finally {
        store.arranging = false
    }
}

internal suspend fun openSavedWindows(
    navigator: SpatialNavigator,
    store: WorkspaceStore,
    snapshot: Workspace,
): Boolean {
    if (store.office.focused) return true
    var success = true
    for (panel in order) {
        val memory = snapshot.panels.getValue(panel)
        if (!memory.open || memory.minimized) continue
        navigator.openWindowContainer(panel.id, panel.name)
        val mounted = withTimeoutOrNull(2_500) {
            snapshotFlow { panel in store.mounted }.first { it }
        } == true
        success = success && mounted
    }
    if (snapshot.panels.getValue(snapshot.primary).open &&
        !snapshot.panels.getValue(snapshot.primary).minimized
    ) {
        navigator.openWindowContainer(snapshot.primary.id, snapshot.primary.name)
    }
    for (item in snapshot.comparisons) {
        navigator.openComparison(item)
        val mounted = withTimeoutOrNull(2_500) {
            snapshotFlow { item.tag in store.mountedComparisons }.first { it }
        } == true
        success = success && mounted
    }
    return success
}

internal fun SpatialNavigator.openComparison(item: Comparison) {
    openWindowContainer(Panel.B.id, item.tag, Bundle().apply { putString("comparison", item.tag) })
}

private fun openOrFocus(navigator: SpatialNavigator, store: WorkspaceStore, panel: Panel) {
    if (store.state.panels.getValue(panel).minimized) {
        navigator.restoreWindowContainer(panel.id, panel.name)
    }
    navigator.openWindowContainer(panel.id, panel.name)
    store.opening(panel)
}

@Composable
internal fun ResearchWindow(panel: Panel, store: WorkspaceStore) {
    val navigator = LocalSpatialNavigator.current
    val context = LocalContext.current
    val density = LocalDensity.current
    val owner = LocalLifecycleOwner.current
    val state = store.state
    val selection = state.research(panel)
    var measured by remember { mutableStateOf(IntSize.Zero) }
    var measureReady by remember { mutableStateOf(false) }
    var resizeMessage by remember { mutableStateOf("") }
    val compact = state.density.compact(with(density) { measured.width.toDp().value })

    DisposableEffect(owner, panel) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_DESTROY && !store.arranging &&
                !store.state.panels.getValue(panel).minimized && !ownerIsReconfiguring(context)
            ) {
                store.closing(panel)
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose {
            owner.lifecycle.removeObserver(observer)
            store.unmount(panel)
        }
    }

    LaunchedEffect(panel) {
        val firstSize = snapshotFlow { measured }.first { it != IntSize.Zero }
        val saved = store.state.panels.getValue(panel).viewport
        if (saved != null && saved != firstSize) {
            val accepted = try {
                SpatialContainerUtils.resizeCurrentWindowContainer(context, saved.width, saved.height)
            } catch (_: RuntimeException) {
                false
            }
            if (!accepted) resizeMessage = "系统未能恢复已存尺寸，使用当前窗口大小。"
            delay(400)
        }
        measureReady = true
        store.mount(panel)
    }

    LaunchedEffect(measured, measureReady) {
        if (measureReady && measured != IntSize.Zero) {
            delay(220)
            store.viewport(panel, measured)
        }
    }

    Column(
        Modifier.fillMaxSize().onSizeChanged { measured = it }.background(surface)
            .verticalScroll(rememberScrollState()).padding(if (compact) 10.dp else 16.dp),
        verticalArrangement = Arrangement.spacedBy(if (compact) 5.dp else 8.dp),
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("${panel.name} · ${panel.title}", color = ink, style = PicoTheme.typography.titleSmall)
            if (state.primary == panel) Text("Primary", color = mint, style = PicoTheme.typography.bodySmall)
        }
        Text("${selection.subject.label} · ${selection.period.label}", color = mint, style = PicoTheme.typography.bodyMedium)
        when (panel) {
            Panel.A -> SubjectPicker(selection) { store.research(panel, it) }
            Panel.B -> ChartPanel(selection, compact)
            Panel.C -> RelatedPanel(selection)
        }
        if (panel != Panel.A && !state.linked) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                SmallButton("Next ${panel.name} object") {
                    val next = Subject.entries[(selection.subject.ordinal + 1) % Subject.entries.size]
                    store.research(panel, selection.copy(subject = next))
                }
                SmallButton("Next ${panel.name} period") {
                    val next = Period.entries[(selection.period.ordinal + 1) % Period.entries.size]
                    store.research(panel, selection.copy(period = next))
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            SmallButton("Make ${panel.name} primary", !store.arranging) {
                store.primary(panel)
                openOrFocus(navigator, store, panel)
            }
            SmallButton("Resize ${panel.name}", !store.arranging) {
                val larger = measured.width < with(density) { (panel.width + 35).dp.roundToPx() }
                val width = with(density) { (panel.width + if (larger) 82 else 0).dp.roundToPx() }
                val height = with(density) { (panel.height + if (larger) 54 else 0).dp.roundToPx() }
                resizeMessage = if (SpatialContainerUtils.resizeCurrentWindowContainer(context, width, height)) {
                    "Resize requested"
                } else "Resize unavailable"
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            SmallButton("Minimize ${panel.name}", !store.arranging) {
                if (store.stageVisible) {
                    if (navigator.minimizeWindowContainer(panel.id, panel.name)) store.minimized(panel)
                } else {
                    store.minimized(panel)
                    navigator.closeWindowContainer(panel.id, panel.name)
                }
            }
            SmallButton("Close ${panel.name}", !store.arranging) {
                store.closing(panel)
                navigator.closeWindowContainer(panel.id, panel.name)
            }
        }
        val viewport = with(density) {
            "${measured.width.toDp().value.toInt()} × ${measured.height.toDp().value.toInt()} dp"
        }
        Text(
            if (resizeMessage.isEmpty()) viewport else "$viewport · $resizeMessage",
            color = secondary,
            style = PicoTheme.typography.bodySmall,
        )
        Text("密度 · ${if (compact) "紧凑" else "舒展"}", color = secondary, style = PicoTheme.typography.bodySmall)
    }
}

internal fun ownerIsReconfiguring(context: android.content.Context): Boolean {
    var current = context
    while (current is android.content.ContextWrapper) {
        if (current is android.app.Activity) return current.isChangingConfigurations
        val base = current.baseContext
        if (base === current) break
        current = base
    }
    return false
}

@Composable
internal fun SubjectPicker(selection: Research, onSelect: (Research) -> Unit) {
    Text("Object", color = secondary, style = PicoTheme.typography.bodySmall)
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Subject.entries.forEach { subject ->
            SmallButton(subject.label, subject != selection.subject) { onSelect(selection.copy(subject = subject)) }
        }
    }
    Text("Period", color = secondary, style = PicoTheme.typography.bodySmall)
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Period.entries.forEach { period ->
            SmallButton(period.label, period != selection.period) { onSelect(selection.copy(period = period)) }
        }
    }
    Text("Local simulated series", color = secondary, style = PicoTheme.typography.bodySmall)
}

@Composable
internal fun ChartPanel(selection: Research, compact: Boolean = false) {
    val values = remember(selection) { series(selection) }
    val delta = (values.last() - values.first()) / values.first() * 100
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text("Index ${oneDecimal(values.last())}", color = ink, style = PicoTheme.typography.titleMedium)
        Text(String.format(Locale.US, "%+.1f%%", delta), color = mint, style = PicoTheme.typography.bodyMedium)
    }
    Canvas(Modifier.fillMaxWidth().height(if (compact) 62.dp else 96.dp).background(chartSurface)) {
        val inset = 8.dp.toPx()
        val min = values.min()
        val span = (values.max() - min).coerceAtLeast(1.0)
        val points = values.mapIndexed { index, value ->
            Offset(
                inset + (size.width - inset * 2) * index / values.lastIndex,
                size.height - inset - (size.height - inset * 2) * ((value - min) / span).toFloat(),
            )
        }
        for (step in 1..3) {
            val y = size.height * step / 4
            drawLine(Color(0xFF2B4037), Offset(inset, y), Offset(size.width - inset, y), 1.dp.toPx())
        }
        val line = Path().apply {
            moveTo(points.first().x, points.first().y)
            points.drop(1).forEach { lineTo(it.x, it.y) }
        }
        val area = Path().apply {
            addPath(line)
            lineTo(points.last().x, size.height)
            lineTo(points.first().x, size.height)
            close()
        }
        drawPath(area, Brush.verticalGradient(listOf(mint.copy(alpha = 0.30f), Color.Transparent)))
        drawPath(line, mint, style = Stroke(2.dp.toPx()))
        drawCircle(mint, 3.dp.toPx(), points.last())
    }
    Text("Simulated data · ${selection.period.days} days", color = secondary, style = PicoTheme.typography.bodySmall)
}

@Composable
private fun RelatedPanel(selection: Research) {
    val values = remember(selection) { series(selection) }
    Text(selection.subject.category, color = ink, style = PicoTheme.typography.titleSmall)
    Text(selection.subject.related, color = secondary, style = PicoTheme.typography.bodyMedium)
    Text(
        "Range ${oneDecimal(values.min())}–${oneDecimal(values.max())}",
        color = mint,
        style = PicoTheme.typography.bodyMedium,
    )
    Text("Simulated data · ${selection.period.days} days", color = secondary, style = PicoTheme.typography.bodySmall)
}

private fun series(selection: Research): List<Double> = List(28) { index ->
    val phase = selection.subject.ordinal + 1
    val cycle = selection.period.ordinal + 1
    selection.subject.baseline + index * (0.24 + 0.10 * phase * cycle) +
        4.0 * sin(index * (0.39 + phase * 0.11) + cycle) +
        2.2 * sin(index * 1.48 + phase * cycle)
}

private fun oneDecimal(value: Double) = String.format(Locale.US, "%.1f", value)

@Composable
internal fun SmallButton(label: String, enabled: Boolean = true, onClick: () -> Unit) {
    Button(onClick = onClick, enabled = enabled, size = ButtonDefaults.Small) { Text(label) }
}
