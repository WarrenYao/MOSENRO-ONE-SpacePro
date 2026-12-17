package com.mosenro.one.lab.workspace

import android.os.Bundle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.unit.IntSize
import com.mosenro.one.lab.objects.OBJECT_DETAIL
import com.mosenro.one.lab.objects.OFFICIAL_CHART
import com.pico.spatial.ui.platform.containers.SpatialNavigator
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

internal const val DESK_RESIZE_SETTLE_MS = 450L

/** Descriptors only. No WebView, Activity, auth header, report text or scene graph is retained. */
internal data class SuspendedWindow(val id: String, val tag: String?, val args: Bundle?)

internal class OfficeBreak {
    var requested by mutableStateOf(false)
    var active by mutableStateOf(false)
        private set
    var widgetReturn by mutableStateOf<String?>(null)
    val inspectorVisible get() = (com.mosenro.one.lab.objects.OBJECT_INSPECTOR to "inspector") in open
    var measuredHome by mutableStateOf(IntSize.Zero)
    private var previousHome = IntSize.Zero
    private var scene = Environment.SYSTEM
    private var snapshot = emptyList<SuspendedWindow>()
    private var origin: String? = null
    private val open = mutableStateMapOf<Pair<String, String?>, SuspendedWindow>()

    fun windows() = open.values.toList()
    fun showing(id: String) = open.values.any { it.id == id }
    private var diagnostics = false

    fun chartVisible(tag: String) = (com.mosenro.one.lab.objects.OFFICIAL_CHART to tag) in open

    val businessVisible get() = open.values.any { it.id in setOf(
        com.mosenro.one.lab.office.DeskPane.LEFT.window, com.mosenro.one.lab.office.DeskPane.RIGHT.window,
        com.mosenro.one.lab.office.OFFICE_ID, com.mosenro.one.lab.office.RESEARCH_FOCUS,
        com.mosenro.one.lab.objects.REPORT_FOCUS, com.mosenro.one.lab.objects.OBJECT_DETAIL,
        com.mosenro.one.lab.objects.OFFICIAL_CHART
    ) }

    @Composable
    fun Track(id: String, tag: String? = null, args: Bundle? = null) {
        DisposableEffect(id, tag) {
            val key = id to tag
            val item = SuspendedWindow(id, tag, args?.let { Bundle(it) })
            open[key] = item
            onDispose { if (open[key] === item) open.remove(key) }
        }
    }

    suspend fun update(navigator: SpatialNavigator, store: WorkspaceStore): String? {
        if (requested == active) return null
        if (store.desk.aligning) return "请等两侧窗口归位后再休息。"
        if (store.arranging || store.objects.grabbed != null) return "请先结束抓取或布局切换。"
        store.arranging = true
        try {
            if (requested) {
                scene = store.activeEnvironment
                if (!scene.isOffice && scene != Environment.SYSTEM) return "请先返回办公环境。"
                origin = store.workspaceId
                diagnostics = store.mounted.isNotEmpty() || store.mountedComparisons.isNotEmpty()
                snapshot = open.values.toList()
                // Close our own Planars by identity. No attempt to read system poses or hide other apps.
                for (window in snapshot) navigator.closeWindowContainer(window.id, window.tag)
                for (panel in store.mounted) navigator.closeWindowContainer(panel.id, panel.name)
                for (tag in store.mountedComparisons) navigator.closeWindowContainer(Panel.B.id, tag)
                val gone = withTimeoutOrNull(3000) {
                    snapshotFlow {
                        store.mounted.isEmpty() && store.mountedComparisons.isEmpty() &&
                            snapshot.none { (it.id to it.tag) in open }
                    }.first { it }
                } == true
                if (!gone) {
                    reopen(navigator, store)
                    return "有窗口尚未收起。"
                }
                previousHome = measuredHome
                active = true
                val failure = switchEnvironment(navigator, store, Environment.OFFICE_MIXED, save = false)
                if (failure != null) return "透视不可用。$failure"
            } else {
                if (store.workspaceId != origin) {
                    active = false
                    snapshot = emptyList()
                    return "工作区已改变，未打开上一工作区的窗口。"
                }
                val failure = switchEnvironment(navigator, store, scene, save = false)
                active = false
                // PICO anchors new Planars to the size at open time. Opening at the rest
                // viewport (560 dp) leaves both sides behind the expanded home.
                val aligned = previousHome == IntSize.Zero || withTimeoutOrNull(2200) {
                    snapshotFlow { measuredHome }.first { it == previousHome }
                    // onSizeChanged precedes the compositor's Planar transition. At 89 ms
                    // the left pane could still anchor behind the restored window on OS 6.3.
                    // Reuse the desk's observed settling interval, then recheck the size.
                    delay(DESK_RESIZE_SETTLE_MS)
                    withFrameNanos { }
                    measuredHome == previousHome
                } == true
                val restored = reopen(navigator, store)
                if (!restored || failure != null) return failure ?: "部分窗口未能恢复，可从光球重新打开。"
                if (!aligned) return "主窗尺寸未确认。若有遮挡，请收起侧窗，再从工作台补齐两侧窗口。"
            }
            return null
        } finally {
            store.arranging = false
        }
    }

    private suspend fun reopen(navigator: SpatialNavigator, store: WorkspaceStore): Boolean {
        val restored = !diagnostics || openSavedWindows(navigator, store, store.state)
        snapshot = snapshot.filterNot { it.id == com.mosenro.one.lab.office.ASSISTANT_MENU_ID }
        val (charts, others) = snapshot.partition { it.id == OFFICIAL_CHART }
        for (window in others) navigator.openWindowContainer(window.id, window.tag, window.args)
        // Snapshot order is not presentation order. Give original detail anchors a chance to
        // mount, but keep standalone charts independent if the user closed their parents.
        val parents = others.filter { it.id == OBJECT_DETAIL && charts.any { chart -> chart.tag == it.tag } }
        if (parents.isNotEmpty()) withTimeoutOrNull(2500) {
            snapshotFlow { parents.all { (it.id to it.tag) in open } }.first { it }
        }
        for (window in charts) store.desk.openChart(navigator, window.tag, window.args)
        val attached = withTimeoutOrNull(3500) {
            snapshotFlow { snapshot.all { (it.id to it.tag) in open } }.first { it }
        } == true
        snapshot = emptyList()
        return restored && attached
    }
}
