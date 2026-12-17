package com.mosenro.one.lab.showcase

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mosenro.one.lab.design.ChoiceStrip
import com.mosenro.one.lab.design.OfficeChoice
import com.mosenro.one.lab.design.OfficeMaterial
import com.mosenro.one.lab.design.OfficeSurface
import com.mosenro.one.lab.design.OfficeTheme
import com.mosenro.one.lab.office.DeskMode
import com.mosenro.one.lab.office.DeskPane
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
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.PhysicallyBasedMaterial
import com.pico.spatial.core.ecs.resource.PhysicsMaterialResource
import com.pico.spatial.core.ecs.resource.ShapeResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.foundation.content.SpatialView
import com.pico.spatial.ui.foundation.content.attachmentPanelComponent
import com.pico.spatial.ui.foundation.gesture.TargetEntity
import com.pico.spatial.ui.foundation.gesture.detectSpatialScaleGesture
import com.pico.spatial.ui.foundation.gesture.detectSpatialTapGesture
import com.pico.spatial.ui.foundation.gesture.detectSpatialTransformGesture
import com.pico.spatial.ui.platform.LengthUnit
import com.pico.spatial.ui.platform.LocalPhysicalLengthConverter

/**
 * Full-Space (StageStyle.Mixed) MOSENRO ONE 3D Executive Office for PICO Space Pro.
 * Owns true 3D world coordinates for:
 * - 3 curved 4K base desk panels (Left / Center / Right) with top 3D grab rails
 * - Unlimited pulled-out 6DoF 4K floating panels (free move, two-hand pinch zoom)
 * - Physical 3D Trash Zone (drag floating panel down to delete)
 * - Physical 3D Proximity Merge (drag two quote or backtest panels together to combine up to 3)
 * - 3D Glowing Siri Orb (always present from launch, toggleable head-follow, drag panel onto orb to summarize)
 */
@Composable
internal fun ShowcaseFullStage(store: WorkspaceStore) {
    val sc = store.showcase
    val space = sc.space

    DisposableEffect(store) {
        sc.fullSpaceActive = true
        onDispose {
            sc.fullSpaceActive = false
            sc.speech.stop()
        }
    }

    // 1. Three curved 4K Base Desk Panels in native SpaceOS Mixed-Reality Space
    ShowcaseDeskPanel3D(store, DeskPane.LEFT, widthDp = 500.dp, heightDp = 640.dp)
    ShowcaseDeskPanel3D(store, DeskPane.CENTER, widthDp = 820.dp, heightDp = 640.dp)
    ShowcaseDeskPanel3D(store, DeskPane.RIGHT, widthDp = 500.dp, heightDp = 640.dp)

    // 2. All Pulled-Out 6DoF 4K Floating Panels
    space.floatingPanels.forEach { panel ->
        key(panel.uid) {
            ShowcaseFloatingPanel3D(store, panel)
        }
    }

    // 3. Pre-mounted Physical 3D Trash Zone (scales 0 <-> 1 on drag start for zero spawn hitch)
    ShowcaseTrash3D(visible = space.draggingUid != null, armed = space.hoverTrash)

    // 4. Always-Present 3D Glowing Siri Orb (offline Vosk voice + head-follow + drop-to-read)
    ShowcaseOrb3D(store)
}

private fun applyPose3D(transform: TransformComponent, pose: SpatialPose3D) {
    val yawQ = Quat(Vector3(0f, 1f, 0f), Math.toRadians(pose.yawDeg.toDouble()).toFloat())
    val pitchQ = Quat(Vector3(1f, 0f, 0f), Math.toRadians(pose.pitchDeg.toDouble()).toFloat())
    transform
        .setPosition(Vector3(pose.x, pose.y, pose.z))
        .setQuaternion((yawQ * pitchQ).normalize())
        .setScaleVector(Vector3(pose.scale, pose.scale, pose.scale))
}

/**
 * Builds a sleek 4-edge grabbable 3D perimeter frame (top, bottom, left, right) hugging the panel
 * so the user can grab ANY edge of a window to move or two-hand zoom it, while keeping the interior
 * 100% unobstructed for scrolling, buttons, chart probing, and Spatial Ink handwriting.
 */
private fun attachGrabFrame3D(
    root: Entity,
    widthMeters: Float,
    heightMeters: Float,
    material: PhysicallyBasedMaterial,
    thickness: Float = 0.022f,
    depth: Float = 0.016f,
): Set<Entity> {
    val halfW = widthMeters / 2f
    val halfH = heightMeters / 2f
    val edgeOffset = thickness / 2f + 0.004f
    val specs = listOf(
        Vector3(widthMeters + thickness, thickness, depth) to Vector3(0f, halfH + edgeOffset, 0f),     // Top edge
        Vector3(widthMeters + thickness, thickness, depth) to Vector3(0f, -(halfH + edgeOffset), 0f),  // Bottom edge
        Vector3(thickness, heightMeters, depth) to Vector3(-(halfW + edgeOffset), 0f, 0f),             // Left edge
        Vector3(thickness, heightMeters, depth) to Vector3(halfW + edgeOffset, 0f, 0f),                // Right edge
    )
    return specs.map { (box, pos) ->
        ModelEntity(mesh = MeshResource.createBox(box), material = material).apply {
            components.set(InteractableComponent())
            components.set(
                CollisionComponent(
                    collisionShape = listOf(ShapeResource.createBox(box)),
                    physicsMaterial = PhysicsMaterialResource(),
                ),
            )
            components[TransformComponent::class.java]?.setPosition(pos)
            root.addChild(this)
        }
    }.toSet()
}

private fun makeGlassFrameMaterial(): PhysicallyBasedMaterial =
    PhysicallyBasedMaterial.create(BlendingMode.TRANSPARENT).apply {
        setBaseColor(Color4.fromLinearHex("6BA9A0FF"))
        setOpacity(0.05f)
        setMetallic(0.1f)
        setRoughness(0.3f)
    }

@Composable
private fun ShowcaseDeskPanel3D(
    store: WorkspaceStore,
    pane: DeskPane,
    widthDp: Dp,
    heightDp: Dp,
) {
    val sc = store.showcase
    val space = sc.space
    val desk = store.desk
    val mode = desk.mode
    val context = LocalContext.current
    val density = LocalDensity.current
    val converter = LocalPhysicalLengthConverter.current
    val widthMeters = converter.dpToLength(widthDp, LengthUnit.Meters)
    val heightMeters = converter.dpToLength(heightDp, LengthUnit.Meters)
    val pose = space.deskPose(pane)

    val panel = attachmentPanelComponent {
        val surface = OfficeSurface.REPORT
        val light = store.design.theme(surface) == OfficeTheme.LIGHT
        val accent = if (light) ShowcasePalette.tealDark else ShowcasePalette.teal
        val shape = RoundedCornerShape(22.dp)
        val inline = space.inlineViews[pane]
        Box(
            Modifier
                .size(widthDp, heightDp)
                .clip(shape)
                .border(1.dp, accent.copy(alpha = if (light) 0.18f else 0.30f), shape),
        ) {
            if (inline != null) {
                ShowcaseDetailWindow(
                    store = store,
                    kind = inline.first,
                    id = inline.second,
                    initialTab = null,
                    isInline = true,
                    onClose = { space.closeInline(pane) },
                )
            } else {
                OfficeMaterial(store.design, surface) {
                    Column(
                        Modifier
                            .fillMaxSize()
                            .padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        if (pane == DeskPane.CENTER) {
                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        "MOSENRO ONE",
                                        style = PicoTheme.typography.titleMedium.copy(fontSize = 24.sp, fontWeight = FontWeight.Bold),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    if (space.statusBanner.isNotBlank()) {
                                        Text(
                                            space.statusBanner,
                                            color = accent,
                                            style = PicoTheme.typography.bodySmall,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    SmallButton(if (store.design.isCurrentlyLight()) "深色" else "浅色") {
                                        store.design.toggleDayNight()
                                    }
                                    SmallButton("复位") { space.resetDeskLayout() }
                                    SmallButton("?") {
                                        space.openOrFocusFloating("guide", "guide-01", pullDir = "center")
                                    }
                                    if (space.floatingPanels.isNotEmpty()) {
                                        SmallButton("清浮窗(${space.floatingPanels.size})") { space.clearAllFloating() }
                                    }
                                }
                            }
                            ChoiceStrip {
                                for (option in DeskMode.entries) {
                                    OfficeChoice(option.caption, mode == option) {
                                        space.closeInline(DeskPane.CENTER)
                                        desk.choose(option)
                                    }
                                }
                            }
                        } else {
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    if (pane == DeskPane.LEFT) "全球行情" else "研报与简报",
                                    style = PicoTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = accent,
                                    maxLines = 1,
                                )
                                if (pane == DeskPane.LEFT) {
                                    SmallButton("数据中心") { space.openInline(DeskPane.LEFT, "datacenter", "dc-01") }
                                }
                            }
                        }

                        Column(
                            Modifier
                                .fillMaxWidth()
                                .weight(1f)
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            ShowcaseDeskPane(store, mode, pane)
                        }
                    }
                }
            }
        }
    }

    val root = remember(panel) {
        Entity().apply {
            components[AttachmentPanelComponent::class.java] = panel
        }
    }
    val railMat = remember(root) { makeGlassFrameMaterial() }
    val handles = remember(root, widthMeters, heightMeters) {
        attachGrabFrame3D(root, widthMeters, heightMeters, railMat, thickness = 0.020f, depth = 0.014f)
    }
    val transform = remember(root) { TransformComponent() }
    var host by remember(root) { mutableStateOf<SpatialViewContent?>(null) }

    DisposableEffect(root) {
        onDispose {
            host?.removeEntity(root)
            root.destroy()
        }
    }

    LaunchedEffect(transform, pose) {
        applyPose3D(transform, pose)
    }

    val metersPerPixel by rememberUpdatedState(with(density) { converter.dpToLength(1f.toDp(), LengthUnit.Meters) })

    SpatialView(
        modifier = Modifier.pointerInput(handles, pane) {
            detectSpatialTransformGesture(
                context = context,
                targetedToEntity = TargetEntity.any { it in handles },
                onTransformBegin = {
                    railMat.setBaseColor(Color4.fromLinearHex("8FF2D4FF"))
                    railMat.setOpacity(0.45f)
                    true
                },
                onTransformEnd = {
                    railMat.setOpacity(0.05f)
                    space.commitDesk(pane)
                },
                onTransformCancel = {
                    railMat.setOpacity(0.05f)
                    space.commitDesk(pane)
                },
            ) { event ->
                val d = event.dragAmount
                val scale = event.scaleValue.takeIf { it.isFinite() && it > 0f } ?: 1f
                val next = space.moveDeskLive(
                    pane = pane,
                    dx = d.x * metersPerPixel,
                    dy = -d.y * metersPerPixel,
                    dz = d.z * metersPerPixel,
                    scaleFactor = scale,
                )
                applyPose3D(transform, next)
            }
        },
        initial = { view, _ ->
            root.components[TransformComponent::class.java] = transform
            applyPose3D(transform, pose)
            view.addEntity(root)
            host = view
        },
    )
}

@Composable
private fun ShowcaseFloatingPanel3D(store: WorkspaceStore, item: FloatingPanelItem) {
    val sc = store.showcase
    val space = sc.space
    val context = LocalContext.current
    val density = LocalDensity.current
    val converter = LocalPhysicalLengthConverter.current

    val widthDp = if (item.kind == "guide") 660.dp else 760.dp
    val heightDp = if (item.kind == "guide") 600.dp else 620.dp
    val widthMeters = converter.dpToLength(widthDp, LengthUnit.Meters)
    val heightMeters = converter.dpToLength(heightDp, LengthUnit.Meters)

    val isDragging = space.draggingUid == item.uid
    val isMergePartner = space.hoverMergeTargetUid == item.uid || (isDragging && space.hoverMergeTargetUid != null)
    val isArmedTrash = isDragging && space.hoverTrash
    val isArmedOrb = isDragging && space.hoverOrb

    val transform = remember(item.uid) { TransformComponent() }
    val uidState by rememberUpdatedState(item.uid)

    val panel = attachmentPanelComponent {
        val borderCol = when {
            isArmedTrash -> Color(0xFFE06D6D)
            isMergePartner -> Color(0xFF42D6A4)
            isArmedOrb -> Color(0xFFF3B75E)
            isDragging -> ShowcasePalette.teal
            else -> ShowcasePalette.teal.copy(alpha = 0.30f)
        }
        val shape = RoundedCornerShape(22.dp)
        Box(
            Modifier
                .size(widthDp, heightDp)
                .clip(shape)
                .border(if (isDragging || isMergePartner) 3.dp else 1.dp, borderCol, shape)
                // Native two-hand pinch-to-zoom works ANYWHERE on the window surface!
                .pointerInput(context, uidState) {
                    detectSpatialScaleGesture(context) { event ->
                        val s = event.scaleValue.takeIf { it.isFinite() && it > 0f } ?: return@detectSpatialScaleGesture
                        space.moveFloatingLive(uidState, 0f, 0f, 0f, scaleFactor = s)?.let { next ->
                            applyPose3D(transform, next)
                        }
                    }
                },
        ) {
            if (item.kind == "guide") {
                ShowcaseGuideWindow(
                    store = store,
                    onClose = { space.closeFloating(item.uid) },
                )
            } else {
                ShowcaseDetailWindow(
                    store = store,
                    kind = item.kind,
                    id = item.itemId,
                    initialTab = item.initialTab,
                    floatingUid = item.uid,
                    dragBanner = when {
                        isArmedTrash -> "🗑 松手删除窗口"
                        isMergePartner -> "✦ 松手合并对比"
                        isArmedOrb -> "✦ 松手交贾维斯解读"
                        else -> null
                    },
                    onClose = { space.closeFloating(item.uid) },
                )
            }
        }
    }

    val root = remember(panel) {
        Entity().apply {
            components[AttachmentPanelComponent::class.java] = panel
        }
    }
    val railMat = remember(root) { makeGlassFrameMaterial() }
    LaunchedEffect(railMat, isDragging, isMergePartner, isArmedTrash, isArmedOrb) {
        val (hex, alpha) = when {
            isArmedTrash -> "EF6B6BFF" to 0.75f
            isMergePartner -> "4CE0B3FF" to 0.75f
            isArmedOrb -> "F6BE65FF" to 0.70f
            isDragging -> "93F5DCFF" to 0.45f
            else -> "78CBB8FF" to 0.05f
        }
        railMat.setBaseColor(Color4.fromLinearHex(hex))
        railMat.setOpacity(alpha)
    }

    // Frameless transparent 4-edge 3D perimeter collider (grab ANY edge to move or pinch-zoom!)
    val handles = remember(root, widthMeters, heightMeters) {
        attachGrabFrame3D(root, widthMeters, heightMeters, railMat, thickness = 0.026f, depth = 0.018f)
    }

    var host by remember(root) { mutableStateOf<SpatialViewContent?>(null) }

    DisposableEffect(root) {
        onDispose {
            host?.removeEntity(root)
            root.destroy()
        }
    }

    val entrance = remember(item.uid) { Animatable(0.76f) }
    LaunchedEffect(item.uid) {
        entrance.animateTo(
            targetValue = 1f,
            animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMedium),
        )
    }

    LaunchedEffect(transform, item.pose, entrance.value) {
        val s = entrance.value
        val p = item.pose
        applyPose3D(transform, p.copy(scale = p.scale * s, z = p.z - (1f - s) * 0.14f))
    }

    val metersPerPixel by rememberUpdatedState(with(density) { converter.dpToLength(1f.toDp(), LengthUnit.Meters) })

    SpatialView(
        modifier = Modifier.pointerInput(handles, item.uid) {
            detectSpatialTransformGesture(
                context = context,
                targetedToEntity = TargetEntity.any { it in handles },
                onTransformBegin = {
                    space.beginDrag(uidState)
                    true
                },
                onTransformEnd = {
                    val result = space.endDrag(uidState, sc)
                    if (result.outcome == DropOutcome.ASK_JARVIS) {
                        val res = sc.dispatchJarvis("解读当前", store, null)
                        sc.speech.speakShowcase(res.answer)
                    }
                },
                onTransformCancel = {
                    space.cancelDrag()
                    applyPose3D(transform, item.pose)
                },
            ) { event ->
                val d = event.dragAmount
                val scale = event.scaleValue.takeIf { it.isFinite() && it > 0f } ?: 1f
                space.moveFloatingLive(
                    uid = uidState,
                    dx = d.x * metersPerPixel,
                    dy = -d.y * metersPerPixel,
                    dz = d.z * metersPerPixel,
                    scaleFactor = scale,
                )?.let { next -> applyPose3D(transform, next) }
            }
        },
        initial = { view, _ ->
            root.components[TransformComponent::class.java] = transform
            applyPose3D(transform, item.pose)
            view.addEntity(root)
            host = view
        },
    )
}

@Composable
private fun ShowcaseTrash3D(visible: Boolean, armed: Boolean) {
    val trashPanel = attachmentPanelComponent {
        val bg = if (armed) Color(0xF2D94F57) else Color(0xE81E2B34)
        val border = if (armed) Color(0xFFFFB4B4) else Color(0xFF7FA3B0)
        Box(
            Modifier
                .clip(RoundedCornerShape(28.dp))
                .background(bg)
                .border(2.dp, border, RoundedCornerShape(28.dp))
                .padding(horizontal = 24.dp, vertical = 14.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                if (armed) "松手删除" else "🗑 删除",
                color = Color.White,
                style = PicoTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
            )
        }
    }

    val root = remember(trashPanel) {
        Entity().apply {
            components[AttachmentPanelComponent::class.java] = trashPanel
        }
    }
    val ringMat = remember(root) { UnlitMaterial.create() }
    val transform = remember(root) { TransformComponent() }
    LaunchedEffect(ringMat, armed) {
        ringMat.setBaseColor(Color4.fromLinearHex(if (armed) "FF686BFF" else "5B7885FF"))
    }
    LaunchedEffect(transform, visible) {
        val s = if (visible) 1f else 0.0001f
        val p = ShowcaseSpaceMath.TRASH_POSE
        transform.setPosition(Vector3(p.x, if (visible) p.y else -5f, p.z))
            .setScaleVector(Vector3(s, s, s))
    }
    remember(root) {
        ModelEntity(mesh = MeshResource.createSphere(0.046f), material = ringMat).apply {
            components[TransformComponent::class.java]?.setPosition(Vector3(0f, -0.075f, 0f))
            root.addChild(this)
        }
    }

    var host by remember(root) { mutableStateOf<SpatialViewContent?>(null) }
    DisposableEffect(root) {
        onDispose {
            host?.removeEntity(root)
            root.destroy()
        }
    }

    SpatialView(
        modifier = Modifier,
        initial = { view, _ ->
            root.components[TransformComponent::class.java] = transform
            val p = ShowcaseSpaceMath.TRASH_POSE
            val s = if (visible) 1f else 0.0001f
            transform.setPosition(Vector3(p.x, if (visible) p.y else -5f, p.z))
                .setScaleVector(Vector3(s, s, s))
            view.addEntity(root)
            host = view
        },
    )
}

@Composable
private fun ShowcaseOrb3D(store: WorkspaceStore) {
    val sc = store.showcase
    val space = sc.space
    val context = LocalContext.current
    val density = LocalDensity.current
    val converter = LocalPhysicalLengthConverter.current
    val following = space.orbFollow
    val armedDrop = space.hoverOrb

    val triggerVoice = {
        sc.bubbleVisible = true
        if (sc.speech.listening) {
            sc.speech.finish()
        } else {
            sc.bubbleListening = true
            sc.bubbleReplyText = "正在离线聆听… 请直接说话（如“打开科特勒”“打开策略报告”“对比回测”）"
            sc.speech.listen(null) { spoken ->
                sc.bubbleListening = false
                val res = sc.dispatchJarvis(spoken, store, null)
                sc.speech.speakShowcase(res.answer)
            }
        }
    }

    val bubblePanel = attachmentPanelComponent {
        val light = store.design.isCurrentlyLight()
        val bubbleBg = if (light) Color(0xF7F6FAF9) else Color(0xF2152630)
        val bubbleInk = if (light) Color(0xFF142833) else Color(0xFFEDF6F5)
        val bubbleAccent = when {
            armedDrop -> Color(0xFFF3B75E)
            sc.speech.listening -> Color(0xFFE0984B)
            light -> ShowcasePalette.tealDark
            else -> ShowcasePalette.teal
        }

        if (sc.bubbleVisible || armedDrop || sc.speech.listening) {
            Column(
                Modifier
                    .widthIn(min = 290.dp, max = 460.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(bubbleBg)
                    .border(1.5.dp, bubbleAccent.copy(alpha = 0.65f), RoundedCornerShape(18.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        when {
                            armedDrop -> "✦ 松手让贾维斯解读该窗口"
                            sc.speech.listening -> "● 贾维斯 · 正在离线聆听"
                            else -> "● 贾维斯 · 语音控窗"
                        },
                        color = bubbleAccent,
                        style = PicoTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        SmallButton(if (following) "随行:开" else "随行:关") { space.orbFollow = !space.orbFollow }
                        SmallButton("收起") { sc.bubbleVisible = false }
                    }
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
                    SmallButton(if (sc.speech.listening) "停止" else "说话", onClick = triggerVoice)
                    SmallButton("打开科特勒") {
                        val res = sc.dispatchJarvis("帮我打开科特勒", store, null)
                        sc.speech.speakShowcase(res.answer)
                    }
                    SmallButton("策略报告") {
                        val res = sc.dispatchJarvis("打开策略报告", store, null)
                        sc.speech.speakShowcase(res.answer)
                    }
                    SmallButton("对比回测") {
                        val res = sc.dispatchJarvis("对比回测", store, null)
                        sc.speech.speakShowcase(res.answer)
                    }
                }
            }
        } else {
            // Pure glowing 3D orb when idle — zero floating label clutter!
            Box(Modifier.size(1.dp))
        }
    }

    val root = remember(bubblePanel) { Entity() }
    val glow = remember(root) { UnlitMaterial.create() }
    val shellMat = remember(root) {
        PhysicallyBasedMaterial.create(BlendingMode.TRANSPARENT).apply {
            setOpacity(0.68f)
            setMetallic(0.20f)
            setRoughness(0.18f)
        }
    }
    val sphere = remember(root) {
        ModelEntity(mesh = MeshResource.createSphere(0.068f), material = shellMat).apply {
            components.set(InteractableComponent())
            components.set(
                CollisionComponent(
                    collisionShape = listOf(ShapeResource.createSphere(0.068f)),
                    physicsMaterial = PhysicsMaterialResource(),
                ),
            )
            root.addChild(this)
            val core = ModelEntity(mesh = MeshResource.createSphere(0.045f), material = glow)
            core.components[TransformComponent::class.java]?.setPosition(Vector3(-0.008f, 0.010f, 0.004f))
            root.addChild(core)
        }
    }
    val handle = remember(root) {
        val bar = Vector3(0.14f, 0.024f, 0.024f)
        val rail = makeGlassFrameMaterial()
        ModelEntity(mesh = MeshResource.createBox(bar), material = rail).apply {
            components.set(InteractableComponent())
            components.set(
                CollisionComponent(
                    collisionShape = listOf(ShapeResource.createBox(bar)),
                    physicsMaterial = PhysicsMaterialResource(),
                ),
            )
            components[TransformComponent::class.java]?.setPosition(Vector3(0f, -0.095f, 0f))
            root.addChild(this)
        }
    }
    remember(root, bubblePanel) {
        Entity().apply {
            components.set(bubblePanel)
            components.set(TransformComponent().setPosition(Vector3(0f, 0.16f, 0f)))
            root.addChild(this)
        }
    }

    var host by remember(root) { mutableStateOf<SpatialViewContent?>(null) }
    DisposableEffect(root) {
        onDispose {
            host?.removeEntity(root)
            root.destroy()
        }
    }

    LaunchedEffect(root, sc.speech.listening, armedDrop) {
        when {
            armedDrop -> {
                shellMat.setBaseColor(Color4.fromLinearHex("F5BC62FF"))
                glow.setBaseColor(Color4.fromLinearHex("FFF3CEFF"))
            }
            sc.speech.listening -> {
                shellMat.setBaseColor(Color4.fromLinearHex("FF9F5BFF"))
                glow.setBaseColor(Color4.fromLinearHex("FFEAD2FF"))
            }
            else -> {
                shellMat.setBaseColor(Color4.fromLinearHex("67CDB5FF"))
                glow.setBaseColor(Color4.fromLinearHex("C5FFF2FF"))
            }
        }
    }

    LaunchedEffect(host, following) {
        if (host == null) return@LaunchedEffect
        if (following) {
            root.components.set(AnchorComponent().apply { positionOffset = Vector3(0.42f, -0.22f, -0.92f) })
        } else {
            root.components.remove(AnchorComponent::class.java)
            val p = space.orbPose
            root.components[TransformComponent::class.java]?.setPosition(Vector3(p.x, p.y, p.z))
        }
    }

    LaunchedEffect(host, space.orbPose, following) {
        if (host == null || following) return@LaunchedEffect
        val p = space.orbPose
        root.components[TransformComponent::class.java]?.setPosition(Vector3(p.x, p.y, p.z))
    }

    val metersPerPixel by rememberUpdatedState(with(density) { converter.dpToLength(1f.toDp(), LengthUnit.Meters) })

    SpatialView(
        modifier = Modifier
            .pointerInput(sphere) {
                detectSpatialTapGesture(context, TargetEntity.any { it === sphere }) { triggerVoice() }
            }
            .pointerInput(sphere, handle) {
                detectSpatialTransformGesture(
                    context = context,
                    targetedToEntity = TargetEntity.any { it === handle || it === sphere },
                    onTransformBegin = {
                        // Grabbing the orb or its base automatically unlocks head-follow so it ALWAYS drags freely!
                        if (space.orbFollow) space.orbFollow = false
                        true
                    },
                    onTransformEnd = { space.commitOrb() },
                    onTransformCancel = { space.commitOrb() },
                ) { event ->
                    val d = event.dragAmount
                    val next = space.moveOrbLive(d.x * metersPerPixel, -d.y * metersPerPixel, d.z * metersPerPixel)
                    root.components[TransformComponent::class.java]?.setPosition(Vector3(next.x, next.y, next.z))
                }
            },
        initial = { view, _ ->
            val p = space.orbPose
            root.components[TransformComponent::class.java] = TransformComponent().apply {
                setPosition(Vector3(p.x, p.y, p.z))
            }
            view.addEntity(root)
            host = view
        },
    )
}
