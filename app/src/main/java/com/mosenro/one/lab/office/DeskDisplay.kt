package com.mosenro.one.lab.office

import android.os.SystemClock
import android.util.Log
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import com.pico.spatial.ui.platform.LocalSpatialContainerStateManager
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.input.pointer.pointerInput
import com.pico.spatial.ui.foundation.gesture.detectSpatialScaleGesture
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.mosenro.one.lab.BuildConfig
import com.mosenro.one.lab.design.ChoiceStrip
import com.mosenro.one.lab.design.OfficeCard
import com.mosenro.one.lab.design.OfficeChoice
import com.mosenro.one.lab.workspace.SmallButton
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.platform.resize.SpatialContainerUtils
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.roundToInt

internal enum class DeskText(val label: String, val factor: Float) {
    NORMAL("标准字号", 1f), LARGE("大字号", 1.3f), LARGER("特大字号", 1.55f);
    companion object {
        fun read(value: String?) = entries.firstOrNull { it.name == value } ?: NORMAL
    }
}

internal class DeskDisplays {
    val sizes = mutableStateMapOf<DeskPane, PaneSize>()
}

// PICO's recommended seated envelope is for this shortcut alone. Leave manual
// system controls and previous custom viewports intact, including exact restore.
internal enum class ResizeMode(val label: String) {
    HEIGHT("只调高度"), PROPORTIONAL("等比缩放")
}

internal fun IntSize.scaledView(ratio: Double, density: Float, mode: ResizeMode): IntSize? {
    if (!ratio.isFinite() || ratio <= 0 || !density.isFinite() || density <= 0) return null
    if (width <= 0 || height <= 0) return null
    // Neighboring Planars are placed on opening. Growing only vertically leaves
    // their shared horizontal edges intact without moving any other container.
    val keepWidth = mode == ResizeMode.HEIGHT
    if (width.toDouble() !in 320.0 * density..2700.0 * density) return null
    val min = maxOf(if (keepWidth) 0.0 else 320.0 * density / width, 180.0 * density / height)
    val max = minOf(if (keepWidth) Double.POSITIVE_INFINITY else 2700.0 * density / width, 1800.0 * density / height)
    if (min > max || min > 1 || max < 1) return null
    val multiplier = ratio.coerceIn(min, max)
    if (ratio > 1 && multiplier <= 1 || ratio < 1 && multiplier >= 1 || ratio == 1.0) return null
    fun scaled(value: Int) = (value * multiplier).roundToInt()
    if ((!keepWidth && width * multiplier > Int.MAX_VALUE) || height * multiplier > Int.MAX_VALUE) return null
    return IntSize(if (keepWidth) width else scaled(width), scaled(height)).takeIf { it != this && it.width > 0 && it.height > 0 }
}

private val DeskPane.title get() = when (this) {
    DeskPane.LEFT -> "左窗"
    DeskPane.CENTER -> "中窗"
    DeskPane.RIGHT -> "右窗"
}

// One controller per mounted Planar. A closed or remounted pane never inherits a stale command.
internal class PaneSize {
    var actual by mutableStateOf(IntSize.Zero)
    var original by mutableStateOf<IntSize?>(null)
        private set
    var pending by mutableStateOf<IntSize?>(null)
        private set
    var feedback by mutableStateOf("")
        private set
    var started = 0L
        private set

    fun request(target: IntSize?, at: Long) {
        if (pending != null || target == null || actual.width <= 0 || actual.height <= 0 ||
            target.width <= 0 || target.height <= 0 || target == actual) return
        started = at
        if (original == null) original = actual
        pending = target
        feedback = "正在调整…"
    }

    fun finish(accepted: Boolean) {
        val expected = pending ?: return
        feedback = when {
            actual == expected -> "已调整"
            !accepted -> "系统未接受调整"
            else -> "未达到请求尺寸，以实测为准"
        }
        if (original == actual) original = null
        pending = null
    }
}

/**
 * Tracks pre-rest viewport restoration without ever getting permanently stuck when
 * the window manager rejects a resize or times out (ONE-14).
 *
 * - Entering rest records [beforeRest] only if the container actually accepted shrinking.
 * - Exiting rest always releases [beforeRest] so future user resizes remain persistable;
 *   if restore was rejected, only the transient rest pill dimensions are suppressed until
 *   the window changes to any non-rest size.
 */
internal class RestViewportGuard {
    var beforeRest: IntSize? = null
        private set
    private var restTarget: IntSize? = null
    private var suppressedRestSize: IntSize? = null

    fun prepareEnter(current: IntSize, target: IntSize): IntSize? {
        if (current == IntSize.Zero || target == IntSize.Zero) return null
        beforeRest = current
        restTarget = target
        suppressedRestSize = null
        return target
    }

    fun finishEnter(accepted: Boolean) {
        if (!accepted) {
            beforeRest = null
            restTarget = null
        }
    }

    fun restoreTarget(): IntSize? = beforeRest

    fun finishExit(accepted: Boolean) {
        val transientRest = restTarget
        beforeRest = null
        restTarget = null
        suppressedRestSize = if (accepted) null else transientRest
    }

    fun shouldRemember(size: IntSize, restActive: Boolean, restRequested: Boolean): Boolean {
        if (size == IntSize.Zero || restActive || restRequested || beforeRest != null) return false
        val suppressed = suppressedRestSize
        if (suppressed != null) {
            if (size == suppressed) return false
            suppressedRestSize = null
        }
        return true
    }
}

@Composable
internal fun TrackPaneSize(store: com.mosenro.one.lab.workspace.WorkspaceStore, pane: DeskPane, viewport: IntSize, suspended: Boolean) {
    val desk = store.desk
    val nav = com.pico.spatial.ui.platform.containers.LocalSpatialNavigator.current
    if (BuildConfig.DEBUG) {
        val state = LocalSpatialContainerStateManager.current
        LaunchedEffect(state, pane) {
            snapshotFlow { Triple(state.isOnstage.value, state.isSighted.value, state.isFocused.value) }.collect {
                Log.i("DeskView", "pane=$pane onstage=${it.first} sighted=${it.second} focused=${it.third}")
            }
        }
    }
    val controller = remember(pane, desk.displays) { PaneSize() }
    val sizes = desk.displays.sizes
    val context = LocalContext.current
    DisposableEffect(desk.displays, pane, controller) {
        sizes[pane] = controller
        onDispose { if (sizes[pane] === controller) sizes.remove(pane) }
    }
    SideEffect { controller.actual = viewport }
    val next = controller.pending
    LaunchedEffect(controller, next, suspended) {
        if (next == null) return@LaunchedEffect
        if (suspended) {
            controller.finish(false)
            return@LaunchedEffect
        }
        var returned = controller.started
        suspend fun resize(): Boolean {
            val accepted = runCatching {
                SpatialContainerUtils.resizeCurrentWindowContainer(context, next.width, next.height)
            }.getOrDefault(false)
            returned = SystemClock.elapsedRealtime()
            if (accepted) withTimeoutOrNull(1800) { snapshotFlow { controller.actual }.first { it == next } }
            return accepted
        }
        val ok = if (pane == DeskPane.CENTER && desk.linked && next.width > controller.actual.width)
            alignSides(store, nav) {
                val accepted = resize()
                // Layout precedes the system anchor update. Opening immediately can
                // attach the first side to the previous center edge.
                if (accepted) kotlinx.coroutines.delay(com.mosenro.one.lab.workspace.DESK_RESIZE_SETTLE_MS)
                accepted
            } else resize()
        val measured = SystemClock.elapsedRealtime()
        if (BuildConfig.DEBUG) {
            withFrameNanos { }
            val t = controller.started
            Log.i("DeskDisplay", "pane=$pane accepted=$ok target=$next measured=${controller.actual} " +
                "sdkReturnMs=${returned - t} observedMs=${measured - t} frameMs=${SystemClock.elapsedRealtime() - t}")
        }
        controller.finish(ok)
    }
}

@Composable
internal fun DisplayOptions(desk: WorkDesk, enabled: Boolean, toggleLink: () -> Unit) {
    var pane by remember(desk.displays, desk.linked) { mutableStateOf(DeskPane.CENTER) }
    var mode by remember(desk.displays, pane, desk.linked) { mutableStateOf(if (desk.linked) ResizeMode.PROPORTIONAL else ResizeMode.HEIGHT) }
    val controller = desk.displays.sizes[pane]
    val actual = controller?.actual
    val density = LocalDensity.current.density
    OfficeCard(Modifier.fillMaxWidth().heightIn(max = 292.dp).verticalScroll(rememberScrollState())) {
        ChoiceStrip {
            Text("三窗正文", Modifier.align(Alignment.CenterVertically))
            for (value in DeskText.entries) OfficeChoice(value.label, desk.textSize == value) {
                desk.changeText(value)
            }
        }
        ChoiceStrip {
            SmallButton(if (desk.linked) "改为独立摆放" else "开启环绕联动", enabled, onClick = toggleLink)
            if (!desk.linked) for (side in DeskPane.entries) OfficeChoice(side.title, side == pane) { pane = side }
            Spacer(Modifier.width(12.dp))
            for (option in ResizeMode.entries) OfficeChoice(option.label, option == mode) { mode = option }
        }
        ChoiceStrip {
            if (controller != null && actual != null && actual != IntSize.Zero) {
                val ready = enabled && controller.pending == null
                fun request(size: IntSize?) {
                    if (desk.displays.sizes[pane] === controller && actual == controller.actual && enabled)
                        controller.request(size, SystemClock.elapsedRealtime())
                }
                val taller = mode == ResizeMode.HEIGHT
                val up = actual.scaledView(1.15, density, mode)
                val down = actual.scaledView(1 / 1.15, density, mode)
                SmallButton(if (taller) "增加高度" else "放大窗口", ready && up != null) { request(up) }
                SmallButton(if (taller) "降低高度" else "缩小窗口", ready && down != null) { request(down) }
                SmallButton("还原窗口", ready && controller.original != null) { request(controller.original) }
                Text(if (desk.linked) "中窗调宽后，两侧重新环绕" else if (taller) "保留当前宽度" else "独立摆放，侧窗保持原位",
                    Modifier.align(Alignment.CenterVertically), style = PicoTheme.typography.bodyMedium)
            }
        }
        if (controller != null && actual != null && actual != IntSize.Zero && enabled && controller.pending == null) {
            key(controller, actual, mode) { ScaleStrip(controller, actual, pane, mode) }
        }
        val status = if (actual == null || actual == IntSize.Zero) "窗口尚未打开，请先在工作台补齐两侧窗口。"
        else "${pane.title}视口  ${(actual.width / density).roundToInt()} × ${(actual.height / density).roundToInt()} dp    " +
            controller.feedback.ifBlank { "拖动仍可用系统把手，字号单独调整。" }
        Text(status, style = PicoTheme.typography.bodyMediumMultiline)
    }
}

// Opt-in, separate from business scrolling and chart gestures. No per-frame OS calls.
@Composable
private fun ScaleStrip(controller: PaneSize, before: IntSize, pane: DeskPane, mode: ResizeMode) {
    val context = LocalContext.current
    val density = LocalDensity.current.density
    var preview by remember { mutableStateOf<IntSize?>(null) }
    val hint = preview?.let {
        "松手调整${pane.title}    ${(it.width / density).roundToInt()} × ${(it.height / density).roundToInt()} dp"
    } ?: "双手捏合此处，向外拉或向内收，松手调整${pane.title} · ${mode.label}"
    Box(Modifier.fillMaxWidth().heightIn(min = 56.dp)
        .background(PicoTheme.colorScheme.fillSecondary, RoundedCornerShape(16.dp))
        .pointerInput(context, controller, before, density) {
            var ratio = 1.0
            var tracking = false
            try {
                detectSpatialScaleGesture(context,
                    onScaleStart = { value ->
                        ratio = 1.0
                        preview = null
                        tracking = true
                        if (BuildConfig.DEBUG) Log.i("DeskScale", "start pane=$pane left=${value.leftInteractionKind} right=${value.rightInteractionKind}")
                    },
                    onScaleEnd = {
                        if (tracking && controller.actual == before) controller.request(preview, SystemClock.elapsedRealtime())
                        if (BuildConfig.DEBUG) Log.i("DeskScale", "end pane=$pane preview=$preview")
                        preview = null
                        tracking = false
                    },
                    onScaleCancel = {
                        preview = null
                        tracking = false
                    },
                ) { event ->
                    if (tracking) {
                        ratio *= event.scaleValue.toDouble()
                        tracking = ratio.isFinite() && ratio > 0
                        preview = if (tracking && kotlin.math.abs(ratio - 1.0) >= .02)
                            before.scaledView(ratio, density, mode) else null
                    }
                }
            } finally {
                preview = null
            }
        }.padding(10.dp), contentAlignment = Alignment.Center) {
        Text(hint, color = androidx.compose.ui.graphics.Color.White, style = PicoTheme.typography.bodyMedium)
    }
}
