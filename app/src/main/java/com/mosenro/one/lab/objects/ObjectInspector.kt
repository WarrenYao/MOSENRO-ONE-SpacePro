package com.mosenro.one.lab.objects

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mosenro.one.lab.workspace.SmallButton
import com.mosenro.one.lab.workspace.WorkspaceStore
import com.pico.spatial.core.math.Quat
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.platform.containers.LocalSpatialNavigator
import java.util.Locale
import kotlin.math.cos
import kotlin.math.sin

@Composable
internal fun ObjectInspector(store: WorkspaceStore, fromWidgets: String? = null) {
    val runtime = store.objectRuntime
    val navigator = LocalSpatialNavigator.current
    Column(
        Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("空间对象 · 替代输入", style = PicoTheme.typography.titleMedium)
            Spacer(Modifier.weight(1f))
            SmallButton("关闭替代输入") {
                runtime?.cancel(DragInput.ALTERNATIVE)
                if (fromWidgets == store.workspaceId) {
                    store.officeBreak.widgetReturn = fromWidgets
                }
                navigator.closeWindowContainer()
            }
        }
        if (runtime == null) {
            Text("从工作台打开空间对象场景。")
            return@Column
        }
        DisposableEffect(runtime) {
            onDispose { runtime.cancel(DragInput.ALTERNATIVE) }
        }
        val session = runtime.session
        val pose = session.layout.poses.getValue(session.selected)
        val moving = session.input == DragInput.ALTERNATIVE
        val previewing = session.previewing
        val idle = session.grabbed == null
        val mounted = session.layout.objects.keys.filter(runtime::mounted)
        val visible = session.selected in mounted

        fun move(dx: Float = 0f, dy: Float = 0f, dz: Float = 0f, angle: Double = 0.0, scale: Float = 1f) {
            val half = Math.toRadians(angle / 2)
            runtime.move(DragInput.ALTERNATIVE, dx, dy, dz, Quat(0f, sin(half).toFloat(), 0f, cos(half).toFloat()), scale)
        }

        // Keep the placement decision and its result in view even after scrolling the manual controls.
        val item = session.layout.objects.getValue(session.selected)
        Text("当前对象 · ${item.displayName(store)}", maxLines = 1, overflow = TextOverflow.Ellipsis)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (previewing) {
                SmallButton("保存摆放") { runtime.release(DragInput.ALTERNATIVE) }
                SmallButton("取消预览") { runtime.cancel(DragInput.ALTERNATIVE) }
            } else {
                SmallButton("预览移到前方下侧", idle && visible && !item.pinned) {
                    runtime.previewReadingSpot(item.id, store.office.pose.takeUnless { store.office.hidden })
                }
            }
            Spacer(Modifier.weight(1f))
            SmallButton("撤销对象操作", idle && session.canUndo) { runtime.undo() }
            SmallButton("重做投递", idle && session.canRedo) { runtime.redo() }
        }
        Text(session.status, maxLines = 2, overflow = TextOverflow.Ellipsis)
        session.target?.let {
            Text("接近 · ${session.layout.objects.getValue(it).displayName(store)}", maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (kind in ObjectKind.originals) {
                    SmallButton("选${kind.title}", idle && kind.name in mounted) { session.select(kind.name) }
                }
                SmallButton("下一对象", idle && mounted.isNotEmpty()) {
                    val next = mounted[(mounted.indexOf(session.selected) + 1) % mounted.size]
                    if (runtime.mounted(next)) session.select(next)
                }
            }
            if (!visible) Text("此对象未显示。请先展开物品，或选择其他已显示的对象。")
            if (item.widget != null && visible) SmallButton(if (item.pinned) "解锁组件" else "固定组件", idle) {
                session.pinWidget(item.id, !item.pinned)
            }
            if (!previewing) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    SmallButton("开始替代抓取", idle && visible && !item.pinned) { runtime.begin(session.selected, DragInput.ALTERNATIVE) }
                    SmallButton("替代松手", moving) { runtime.release(DragInput.ALTERNATIVE) }
                    SmallButton("取消抓取", moving) { runtime.cancel(DragInput.ALTERNATIVE) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    SmallButton("向左", moving) { move(dx = -0.1f) }
                    SmallButton("向右", moving) { move(dx = 0.1f) }
                    SmallButton("向上", moving) { move(dy = 0.1f) }
                    SmallButton("向下", moving) { move(dy = -0.1f) }
                    SmallButton("拉近", moving) { move(dz = 0.1f) }
                    SmallButton("推远", moving) { move(dz = -0.1f) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    SmallButton("旋转左", moving) { move(angle = -15.0) }
                    SmallButton("旋转右", moving) { move(angle = 15.0) }
                    SmallButton("放大", moving) { move(scale = 1.1f) }
                    SmallButton("缩小", moving) { move(scale = 1f / 1.1f) }
                }
            }
            Text(String.format(Locale.US, "X %.2f · Y %.2f · Z %.2f m · %.2f×", pose.x, pose.y, pose.z, pose.scale))
            Text(String.format(Locale.US, "旋转 %.3f / %.3f / %.3f / %.3f", pose.qx, pose.qy, pose.qz, pose.qw))
        }
    }
}
