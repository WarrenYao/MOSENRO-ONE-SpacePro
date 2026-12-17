package com.mosenro.one.lab.office

import android.util.Log
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mosenro.one.lab.integration.ConnectionHealth
import com.mosenro.one.lab.objects.ObjectPose
import com.mosenro.one.lab.workspace.SmallButton
import com.mosenro.one.lab.workspace.WorkspaceStore
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.AnchorComponent
import com.pico.spatial.core.ecs.AttachmentPanelComponent
import com.pico.spatial.core.ecs.CollisionComponent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.InteractableComponent
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.PhysicsMaterialResource
import com.pico.spatial.core.ecs.resource.ShapeResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.ecs.resource.PhysicallyBasedMaterial
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.foundation.content.SpatialView
import com.pico.spatial.ui.foundation.content.attachmentPanelComponent
import com.pico.spatial.ui.foundation.gesture.TargetEntity
import com.pico.spatial.ui.foundation.gesture.detectSpatialTapGesture
import com.pico.spatial.ui.foundation.gesture.detectSpatialTransformGesture
import com.pico.spatial.ui.platform.LengthUnit
import com.pico.spatial.ui.platform.LocalPhysicalLengthConverter
import com.pico.spatial.ui.platform.containers.LocalSpatialNavigator

@Composable
internal fun AssistantOrb(store: WorkspaceStore) {
    val office = store.office
    if (office.hidden) return
    val navigator = LocalSpatialNavigator.current
    val context = LocalContext.current
    val density = LocalDensity.current
    val converter = LocalPhysicalLengthConverter.current
    var drag by remember(store.workspaceId) { mutableStateOf<ObjectPose?>(null) }
    var content by remember { mutableStateOf<SpatialViewContent?>(null) }
    val following = office.follow
    val health = store.enterprise.health
    val showcaseActive = store.showcase.isActive(store)
    val openMenu = {
        if (store.officeBreak.active) {
            if (!store.arranging && !store.enterprise.busy) store.officeBreak.requested = false
        } else if (showcaseActive) {
            val sc = store.showcase
            sc.bubbleVisible = true
            if (sc.speech.listening) {
                sc.speech.finish()
            } else {
                sc.bubbleListening = true
                sc.bubbleReplyText = "正在离线聆听… 请直接说话（如“打开科特勒”“打开策略报告”“对比回测”）"
                sc.speech.listen(null) { spoken ->
                    sc.bubbleListening = false
                    val res = sc.dispatchJarvis(spoken, store, navigator)
                    sc.speech.speakShowcase(res.answer)
                }
            }
        } else navigator.openWindowContainer(ASSISTANT_MENU_ID, "assistant")
        Unit
    }
    val panel = attachmentPanelComponent {
        val now = localMinute().atZone(java.time.ZoneId.systemDefault())
        val alert = assistantReminder(store, now, quiet = true)
        val brief = if (store.officeBreak.active || store.enterprise.dailyDirectory() == null) null else dayBrief(store)
        val notice = PicoTheme.typography.titleMedium.copy(fontSize = 20.sp, lineHeight = 26.sp)
        val sc = store.showcase
        val light = store.design.isCurrentlyLight()
        val bubbleBg = if (light) Color(0xF5F6FAF9) else Color(0xEE162730)
        val bubbleInk = if (light) Color(0xFF142833) else Color(0xFFEDF6F5)
        val bubbleAccent = if (sc.speech.listening) Color(0xFFE0984B) else if (light) Color(0xFF177E6A) else Color(0xFF64D2B4)

        if (showcaseActive && !store.officeBreak.active) {
            Column(
                Modifier.widthIn(min = 260.dp, max = 460.dp)
                    .background(bubbleBg, RoundedCornerShape(18.dp))
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        if (sc.speech.listening) "● 贾维斯 · 正在聆听" else "● 贾维斯 · 语音控窗",
                        color = bubbleAccent,
                        style = notice,
                    )
                    SmallButton("菜单") { navigator.openWindowContainer(ASSISTANT_MENU_ID, "assistant") }
                }
                if (sc.bubbleUserText.isNotBlank()) {
                    Text("我：${sc.bubbleUserText}", color = bubbleInk.copy(alpha = 0.72f), style = PicoTheme.typography.bodySmall)
                }
                Text(
                    if (sc.speech.notice.isNotBlank()) sc.speech.notice else sc.bubbleReplyText,
                    color = bubbleInk,
                    style = PicoTheme.typography.bodyMedium,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    SmallButton(if (sc.speech.listening) "停止" else "说话", onClick = openMenu)
                    SmallButton("打开科特勒") {
                        val res = sc.dispatchJarvis("帮我打开科特勒", store, navigator)
                        sc.speech.speakShowcase(res.answer)
                    }
                    SmallButton("策略报告") {
                        val res = sc.dispatchJarvis("打开策略报告", store, navigator)
                        sc.speech.speakShowcase(res.answer)
                    }
                    SmallButton("对比回测") {
                        val res = sc.dispatchJarvis("对比回测", store, navigator)
                        sc.speech.speakShowcase(res.answer)
                    }
                }
            }
        } else {
            Column(Modifier.background(Color(0xFF203B39), RoundedCornerShape(14.dp, 14.dp, 14.dp, 4.dp))
                .padding(6.dp)) {
                if (store.enterprise.health == ConnectionHealth.ISSUE) {
                    Text("连接异常", color = Color(0xFFFFC293), style = notice)
                }
                if (alert.isNotBlank()) {
                    Text(alert, color = Color(0xFFFFE2AE), style = notice)
                } else if (brief?.unread != null && brief.unread > 0) {
                    Text("历史消息未读 ${brief.unread} 条", color = Color(0xFFE6FFF6), style = notice)
                }
                SmallButton(if (store.officeBreak.active) "结束休息" else "打开光球菜单", onClick = openMenu)
            }
        }
    }
    val root = remember(panel) { Entity() }
    // Only the outer shell participates in selection. Static geometry needs no frame loop.
    val glow = remember(root) { UnlitMaterial.create() }
    val material = remember(root) {
        PhysicallyBasedMaterial.create(BlendingMode.TRANSPARENT).apply {
            setOpacity(0.65f)
            setMetallic(0.22f)
            setRoughness(0.22f)
        }
    }
    val sphere = remember(root) {
        ModelEntity(mesh = MeshResource.createSphere(0.065f), material = material).apply {
            components.set(InteractableComponent())
            components.set(CollisionComponent(collisionShape = listOf(ShapeResource.createSphere(0.065f)),
                physicsMaterial = PhysicsMaterialResource()))
            root.addChild(this)
            val core = ModelEntity(mesh = MeshResource.createSphere(0.043f), material = glow)
            core.components[TransformComponent::class.java]?.setPosition(Vector3(-0.009f, 0.011f, 0.004f))
            root.addChild(core)
        }
    }
    val handle = remember(root) {
        val shape = Vector3(0.13f, 0.025f, 0.026f)
        val rail = UnlitMaterial.create().apply { setBaseColor(Color4.fromLinearHex("76BAA6FF")) }
        ModelEntity(mesh = MeshResource.createBox(shape), material = rail).apply {
            components.set(InteractableComponent())
            components.set(CollisionComponent(collisionShape = listOf(ShapeResource.createBox(shape)),
                physicsMaterial = PhysicsMaterialResource()))
            components[TransformComponent::class.java]?.setPosition(Vector3(0f, 0.087f, 0f))
            root.addChild(this)
        }
    }
    remember(root) {
        Entity().apply {
            components.set(panel)
            components.set(TransformComponent().setPosition(Vector3(0f, -0.13f, 0f)))
            root.addChild(this)
        }
    }
    DisposableEffect(root) {
        onDispose {
            content?.removeEntity(root)
            root.destroy()
        }
    }
    LaunchedEffect(root, health) {
        val color = when (health) {
            ConnectionHealth.CONNECTED -> "67CDB5FF"
            ConnectionHealth.ISSUE -> "FFB675FF"
            ConnectionHealth.DISCONNECTED, ConnectionHealth.CONNECTING -> "7EABB4FF"
        }
        material.setBaseColor(Color4.fromLinearHex(color))
        material.setEmissiveColor(Color4.fromLinearHex(when (health) {
            ConnectionHealth.CONNECTED -> "031913FF"
            ConnectionHealth.ISSUE -> "240E04FF"
            else -> "04121CFF"
        }))
        glow.setBaseColor(Color4.fromLinearHex(when (health) {
            ConnectionHealth.CONNECTED -> "BEFFF2FF"
            ConnectionHealth.ISSUE -> "FFF0CFFF"
            else -> "BCD7F3FF"
        }))
    }
    LaunchedEffect(content, following) {
        if (content == null) return@LaunchedEffect
        if (following) {
            drag = null
            root.components.set(AnchorComponent().apply { positionOffset = Vector3(-0.53f, -0.23f, -1.35f) })
        } else {
            root.components.remove(AnchorComponent::class.java)
        }
        Log.i("OfficeOrb", "mode ${if (following) "camera_preview" else "fixed"}")
    }
    // Route around the central Planar area only while it is occupied. Never overwrite saved placement.
    val business = store.officeBreak.businessVisible
    var manuallySet by remember(store.workspaceId, business) { mutableStateOf(false) }
    val rest = office.pose
    val sideOpen = WorkDesk.sides.any { store.officeBreak.showing(it.window) }
    val fixed = office.pinned || manuallySet || following
    val dock = if (sideOpen && !fixed && !office.customPlacement)
        rest.copy(x = -.49f, y = 1.08f, z = -1.28f)
    else assistantPosition(rest, business, fixed || office.customPlacement)
    val pose = drag ?: dock
    val visiblePose by androidx.compose.runtime.rememberUpdatedState(pose)
    LaunchedEffect(content, pose, following) {
        if (content == null || following) return@LaunchedEffect
        root.components[TransformComponent::class.java]?.setPosition(Vector3(pose.x, pose.y, pose.z))
    }
    LaunchedEffect(office.pinned) {
        if (office.pinned) drag = null
    }
    val metersPerPixel by androidx.compose.runtime.rememberUpdatedState(with(density) {
        converter.dpToLength(1f.toDp(), LengthUnit.Meters)
    })
    fun meters(px: Float) = px * metersPerPixel
    SpatialView(
        modifier = Modifier.pointerInput(sphere) {
            detectSpatialTapGesture(context, TargetEntity.any { it === sphere }) { openMenu() }
        }.pointerInput(handle, store.workspaceId) {
            detectSpatialTransformGesture(
                context = context,
                targetedToEntity = TargetEntity.any { it === handle },
                onTransformBegin = {
                    if (!office.pinned && !office.follow) {
                        drag = visiblePose
                        Log.i("OfficeOrb", "grab started")
                    }
                },
                onTransformEnd = {
                    drag?.let {
                        manuallySet = true
                        office.move(it)
                        Log.i("OfficeOrb", "grab released ${office.pose.values().take(3)}")
                    }
                    drag = null
                },
                onTransformCancel = { drag = null },
            ) { event ->
                val amount = event.dragAmount
                drag = drag?.translated(meters(amount.x), meters(-amount.y), meters(amount.z))
            }
        },
        initial = { view, _ ->
            root.components.set(TransformComponent())
            view.addEntity(root)
            content = view
        },
    )
}

// Only guide the initial placement of a newly extracted chart. The system owns its eventual pose.
internal fun chartStartsLeft(rest: ObjectPose, following: Boolean, hidden: Boolean): Boolean =
    !hidden && !following && rest.x > 0f

internal fun assistantPosition(rest: ObjectPose, businessVisible: Boolean, fixed: Boolean): ObjectPose {
    // Approximate centre using Stage coordinates. It never claims to know a Planar window's actual pose.
    if (!businessVisible || fixed || rest.z >= 0f) return rest
    val depth = -rest.z
    if (kotlin.math.abs(rest.x) / depth >= 0.56f || kotlin.math.abs(rest.y - 1.65f) / depth > 0.5f) return rest
    return rest.copy(x = (if (rest.x > 0) .59f else -.59f) * depth)
}
