package com.mosenro.one.lab.objects

import android.os.Bundle
import android.util.Log
import com.mosenro.one.lab.design.LiveWidget
import com.mosenro.one.lab.design.AssetTile
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.key
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.mosenro.one.lab.workspace.ChartPanel
import com.mosenro.one.lab.office.AssistantOrb
import com.mosenro.one.lab.office.inOffice
import com.mosenro.one.lab.office.currentComparison
import com.mosenro.one.lab.office.ComparisonFocus
import com.mosenro.one.lab.office.deskSection
import com.pico.spatial.ui.platform.containers.SpatialNavigator
import com.mosenro.one.lab.office.OfficeAction
import com.mosenro.one.lab.office.OfficePage
import com.mosenro.one.lab.office.officeAction
import com.mosenro.one.lab.workspace.Environment
import com.mosenro.one.lab.workspace.isOffice
import com.mosenro.one.lab.workspace.ForestEnvironment
import com.mosenro.one.lab.workspace.Panel
import com.mosenro.one.lab.workspace.Period
import com.mosenro.one.lab.workspace.Research
import com.mosenro.one.lab.workspace.SmallButton
import com.mosenro.one.lab.workspace.Subject
import com.mosenro.one.lab.workspace.WorkspaceStore
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.AttachmentPanelComponent
import com.pico.spatial.core.ecs.CollisionComponent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.InteractableComponent
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.ViewCoordinateSpace
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.PhysicsMaterialResource
import com.pico.spatial.core.ecs.resource.ShapeResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.design.TextField
import com.pico.spatial.ui.foundation.content.SpatialView
import com.pico.spatial.ui.foundation.content.attachmentPanelComponent
import com.pico.spatial.ui.foundation.gesture.TargetEntity
import com.pico.spatial.ui.foundation.gesture.detectSpatialTransformGesture
import com.pico.spatial.ui.platform.LengthUnit
import com.pico.spatial.ui.platform.LocalPhysicalLengthConverter
import com.pico.spatial.ui.platform.containers.LocalSpatialNavigator

internal const val OBJECT_STAGE = "OfficeObjects"
internal const val OBJECT_STAGE_FULL = "OfficeObjectsFull"
internal const val OBJECT_INSPECTOR = "OfficeObjectInspector"

private fun SpatialObject.shownIn(store: WorkspaceStore, mode: Environment) =
    !mode.isOffice || (store.desk.readingFocus == null && store.desk.look == null && inOffice() &&
        (store.desk.itemsVisible || id !in store.desk.sheltered))

internal class ObjectRuntime(store: WorkspaceStore, mode: Environment) {
    val session = store.objects
    private val transforms = session.Mounts<TransformComponent> { item ->
        store.objectRuntime === this && store.objects === session && store.activeEnvironment == mode &&
            !store.officeBreak.active && !store.officeBreak.requested && !store.arranging &&
            item.shownIn(store, mode)
    }

    fun bind(kind: String, transform: TransformComponent) {
        transforms.bind(kind, transform)
        apply(kind)
        Log.i("ObjectLab", "restored $kind ${transform.pose().values()}")
    }

    fun unbind(kind: String, transform: TransformComponent) = transforms.unbind(kind, transform)
    fun owns(kind: String, transform: TransformComponent) = transforms[kind] === transform
    fun dispose() = transforms.dispose()
    fun mounted(kind: String) = transforms.present(kind)
    fun begin(kind: String, input: DragInput) = transforms.begin(kind, input)

    fun previewReadingSpot(id: String, assistant: ObjectPose?) {
        if (transforms.previewReadingSpot(id, assistant)) apply(id)
    }

    fun move(input: DragInput, dx: Float, dy: Float, dz: Float, rotation: Quat, scale: Float) {
        if (session.input != input) return
        val kind = session.grabbed ?: return
        val current = transforms[kind]?.pose() ?: return
        val nextRotation = (rotation * current.quaternion()).normalize()
        transforms.update(input, current.copy(
            x = current.x + dx, y = current.y + dy, z = current.z + dz,
            scale = current.scale * scale,
            qx = nextRotation.x, qy = nextRotation.y, qz = nextRotation.z, qw = nextRotation.w,
        ))
        apply(kind)
    }

    fun release(input: DragInput) {
        val kind = session.grabbed ?: return
        val actual = transforms[kind]?.pose() ?: return
        transforms.release(input, actual)
        apply(kind)
    }

    fun cancel(input: DragInput) {
        val kind = session.grabbed ?: return
        transforms.cancel(input)
        apply(kind)
    }

    fun undo() {
        session.undoDrop()
        applyAll()
    }

    fun redo() {
        session.redoDrop()
        applyAll()
    }

    private fun applyAll() = transforms.keys.forEach(::apply)

    fun apply(kind: String) {
        val transform = transforms[kind] ?: return
        val pose = session.layout.poses[kind] ?: return
        transform.setPosition(Vector3(pose.x, pose.y, pose.z))
            .setQuaternion(pose.quaternion()).setScaleVector(Vector3(pose.scale, pose.scale, pose.scale))
    }

    private fun TransformComponent.pose(): ObjectPose {
        val p = position
        val q = quaternion
        return ObjectPose(p.x, p.y, p.z, scaleVector.x, q.x, q.y, q.z, q.w)
    }

    private fun ObjectPose.quaternion() = Quat(qx, qy, qz, qw)
}

@Composable
internal fun ObjectStage(store: WorkspaceStore, mode: Environment) {
    val runtime = remember(store, store.objects, mode) { ObjectRuntime(store, mode) }

    DisposableEffect(store, runtime) {
        store.objectRuntime = runtime
        store.activeEnvironment = mode
        onDispose {
            runtime.dispose()
            if (store.objectRuntime === runtime) {
                store.objectRuntime = null
                if (store.activeEnvironment == mode) store.activeEnvironment = Environment.SYSTEM
            }
        }
    }
    if (mode == Environment.OBJECTS_FULL || mode == Environment.OFFICE_FOREST) ForestEnvironment(store, trackEnvironment = false)
    val officeMode = mode.isOffice
    if (officeMode) AssistantOrb(store)
    if (officeMode && store.officeBreak.active) return
    // A temporary inspection gets its own unbound view of the same attachment.
    // No grip, collision, drop target or readback can deliver this pose to the journal.
    val look = store.desk.look
    if (officeMode && look != null) {
        val layout = runtime.session.layout
        val item = layout.objects[look.id]
        if (store.desk.readingFocus == null && item != null && layout.deskSection(item) != null) {
            key(runtime, item.id, look.above) { ObjectCard(item, store, runtime, look.pose) }
        }
        return
    }
    // A pose tick must not invalidate the SpatialView hosting the active gesture.
    val visible by remember(runtime, officeMode) {
        derivedStateOf {
            val layout = runtime.session.layout
            layout.objects.values.filter { layout.visible(it.id) && it.shownIn(store, mode) }
        }
    }
    for (item in visible) {
        key(runtime, item.id) { ObjectCard(item, store, runtime) }
    }
}

internal fun SpatialNavigator.openOfficeItem(store: WorkspaceStore, item: SpatialObject) {
    val session = store.objects
    val layout = session.layout
    if (layout.objects[item.id] != item || !layout.visible(item.id) || session.grabbed != null ||
        !store.activeEnvironment.isOffice || store.desk.restoring) return
    session.select(item.id)
    if (item.reference.provenance == Provenance.AUTHORIZED) {
        openWindowContainer(OBJECT_DETAIL, "${store.workspaceId}:${item.id}", Bundle().apply {
            putString("object", item.id)
            putString("workspace", store.workspaceId)
        })
    } else {
        val pair = if (item.isAssetGroup) store.currentComparison(item.id) else null
        officeAction(store, OfficeAction.Open(OfficePage.FILES),
            pair?.let { ComparisonFocus(store.workspaceId, store.enterprise.authEpoch, it) })
    }
}

@Composable
private fun ObjectCard(item: SpatialObject, store: WorkspaceStore, runtime: ObjectRuntime, look: ObjectPose? = null) {
    val kind = item.id
    val navigator = LocalSpatialNavigator.current
    val context = LocalContext.current
    val density = LocalDensity.current
    val converter = LocalPhysicalLengthConverter.current
    val session = runtime.session
    val report = kind == ObjectKind.REPORT.name
    val stock = item.stock
    val large = report || stock != null || item.kind == ObjectKind.GROUP || item.widget != null
    val official = item.reference.provenance == Provenance.AUTHORIZED &&
        item.kind in setOf(ObjectKind.REPORT, ObjectKind.BACKTEST, ObjectKind.RC_RESULT, ObjectKind.TASK)
    val width = when {
        official -> 272.dp
        large -> 320.dp
        else -> 190.dp
    }
    val height = when {
        official -> 196.dp
        item.widget != null -> 240.dp
        report -> 244.dp
        large -> 168.dp
        else -> 120.dp
    }
    val widthMeters = converter.dpToLength(width, LengthUnit.Meters)
    val heightMeters = converter.dpToLength(height, LengthUnit.Meters)
    var note by remember { mutableStateOf("") }

    val card = attachmentPanelComponent {
        val item = session.layout.objects[kind] ?: return@attachmentPanelComponent
        val widget = item.widget
        if (widget != null) {
            LiveWidget(store, item, widget, Modifier.size(width, height), allowEditing = look == null) { page ->
                if (store.objects !== session || session.layout.objects[kind] != item ||
                    look != null && store.desk.look?.id != kind) return@LiveWidget
                session.select(kind)
                navigator.officeAction(store, OfficeAction.Open(page))
            }
            return@attachmentPanelComponent
        }
        val stock = item.stock
        val target = session.target == kind
        val compatible = session.evaluation?.allowed == true
        fun openItem() {
            if (store.objects !== session || look != null && store.desk.look?.id != kind) return
            if (store.activeEnvironment.isOffice) navigator.openOfficeItem(store, item)
            else {
                session.select(kind)
                navigator.openWindowContainer(OBJECT_LIBRARY, "library")
            }
        }
        if (official) {
            val receiving = target || (session.grabbed == kind && session.target != null)
            val feedback = when {
                !receiving -> null
                compatible -> "松手 · ${session.evaluation?.policy?.action?.label}"
                else -> "拒绝 · ${session.evaluation?.rejection}"
            }
            AssetTile(store, item, Modifier.size(width, height), session.selected == kind,
                feedback, compatible, ::openItem)
            return@attachmentPanelComponent
        }
        val background = when {
            target && compatible -> Color(0xFF28583C)
            target -> Color(0xFF662E2F)
            session.selected == kind -> Color(0xFF203D3B)
            else -> Color(0xFF172521)
        }
        Column(
            Modifier.size(width, height).background(background).padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Text(item.displayName(store), color = Color.White, style = PicoTheme.typography.titleSmall, maxLines = 1)
            if (report) {
                val selection = store.state.research(Panel.B)
                val destination = session.target.takeIf { session.grabbed == kind }
                val description = when {
                    destination == null -> "${selection.subject.label} · ${selection.period.label}"
                    session.evaluation?.allowed == true -> "松手投到${session.layout.objects.getValue(destination).displayName(store)}"
                    else -> "拒绝 · ${session.evaluation?.rejection}"
                }
                Text(description, color = Color.White)
                ChartPanel(selection, compact = true)
                SmallButton("切换报告对象") {
                    val subject = Subject.entries[(selection.subject.ordinal + 1) % Subject.entries.size]
                    store.research(Panel.B, selection.copy(subject = subject))
                }
                TextField(
                    value = note,
                    onValueChange = { note = it },
                    modifier = Modifier.fillMaxWidth().semantics { contentDescription = "报告测试备注" },
                    singleLine = true,
                    placeholder = { Text("测试备注") },
                )
            } else {
                val children = session.layout.children(kind)
                val label = when {
                    target && compatible -> "松手 · ${session.evaluation?.policy?.action?.label}"
                    target -> "拒绝 · ${session.evaluation?.rejection}"
                    item.kind == ObjectKind.BIN -> "已忽略 ${children.size} 项"
                    item.kind == ObjectKind.FOLDER || item.kind == ObjectKind.GROUP -> "${children.size} 项 · ${item.mode?.label ?: "本地引用"}"
                    stock != null -> "${stock.intervalLabel} · 模拟 · v${item.reference.version}"
                    else -> "${item.reference.provenance.label} · v${item.reference.version}"
                }
                Text(label, color = Color.White)
                if (stock != null) {
                    val subject = Subject.entries[Math.floorMod(stock.ticker.hashCode(), Subject.entries.size)]
                    ChartPanel(Research(subject, Period.entries.first { it.days == stock.days }), compact = true)
                }
                if (item.showRelations && children.isNotEmpty()) {
                    Text(children.take(3).joinToString(" / ") { session.layout.objects.getValue(it).displayName(store) },
                        color = Color.White, maxLines = 2)
                }
                SmallButton("查看${item.displayName(store)}", onClick = ::openItem)
            }
        }
    }

    val root = remember(card, widthMeters, heightMeters) {
        Entity().apply {
            components[AttachmentPanelComponent::class.java] = card
            if (item.kind == ObjectKind.FOLDER || item.kind == ObjectKind.BIN) {
                val folder = item.kind == ObjectKind.FOLDER
                val tint = if (folder) "C9A271FF" else "75918AFF"
                val material = UnlitMaterial.create().apply { setBaseColor(Color4.fromLinearHex(tint)) }
                val body = if (folder) Vector3(0.15f, 0.068f, 0.043f) else Vector3(0.087f, 0.082f, 0.083f)
                val cap = if (folder) Vector3(0.058f, 0.018f, 0.035f) else Vector3(0.101f, 0.012f, 0.093f)
                addChild(ModelEntity(MeshResource.createBox(body), material).apply {
                    components[TransformComponent::class.java]?.setPosition(Vector3(0f, -heightMeters / 2 - 0.048f, 0f))
                })
                addChild(ModelEntity(MeshResource.createBox(cap), material).apply {
                    val x = if (folder) -0.033f else 0f
                    components[TransformComponent::class.java]?.setPosition(Vector3(x, -heightMeters / 2 - 0.007f, 0f))
                })
            }
        }
    }
    if (look != null) {
        var host by remember(root) { mutableStateOf<SpatialViewContent?>(null) }
        DisposableEffect(root) {
            onDispose {
                host?.removeEntity(root)
                root.destroy()
            }
        }
        SpatialView(modifier = Modifier, initial = { view, _ ->
            root.components[TransformComponent::class.java] = TransformComponent().apply {
                setPosition(Vector3(look.x, look.y, look.z))
                setScaleVector(Vector3(look.scale, look.scale, look.scale))
            }
            view.addEntity(root)
            host = view
        })
        return
    }
    val rail = remember(root) { UnlitMaterial.create() }
    LaunchedEffect(rail, item.pinned) {
        rail.setBaseColor(Color4.fromLinearHex(if (item.pinned) "77919AFF" else "8ED3A8FF"))
    }
    val handle = remember(root) {
        val bar = Vector3(widthMeters * 0.88f, 0.032f, 0.022f)
        ModelEntity(mesh = MeshResource.createBox(bar), material = rail).apply {
            components.set(InteractableComponent())
            components.set(CollisionComponent(
                collisionShape = listOf(ShapeResource.createBox(bar)), physicsMaterial = PhysicsMaterialResource(),
            ))
            components[TransformComponent::class.java]?.setPosition(Vector3(0f, heightMeters / 2 + 0.026f, 0f))
            root.addChild(this)
        }
    }
    var content by remember(root) { mutableStateOf<SpatialViewContent?>(null) }
    val transform = remember(root) { TransformComponent() }
    DisposableEffect(runtime, root) {
        onDispose {
            runtime.unbind(kind, transform)
            content?.removeEntity(root)
            root.destroy()
        }
    }

    val metersPerPixel by rememberUpdatedState(with(density) {
        converter.dpToLength(1f.toDp(), LengthUnit.Meters)
    })
    fun meters(px: Float) = px * metersPerPixel
    LaunchedEffect(runtime, root, kind) {
        snapshotFlow { session.layout.poses[kind] }.collect { runtime.apply(kind) }
    }
    SpatialView(
        modifier = Modifier.pointerInput(handle, runtime) {
            fun holding() = runtime.owns(kind, transform) && session.grabbed == kind
            try {
                detectSpatialTransformGesture(
                    context = context,
                    targetedToEntity = TargetEntity.any { it === handle },
                    onTransformBegin = {
                        runtime.owns(kind, transform) && runtime.begin(kind, DragInput.SPATIAL_GESTURE)
                    },
                    onTransformEnd = { if (holding()) runtime.release(DragInput.SPATIAL_GESTURE) },
                    onTransformCancel = { if (holding()) runtime.cancel(DragInput.SPATIAL_GESTURE) },
                ) { event ->
                    val delta = event.dragAmount
                    val scale = event.scaleValue.takeIf { it.isFinite() && it > 0f } ?: 1f
                    val rotation = content?.let {
                        it.convertRotation(event.rotation.toQuaternion(), ViewCoordinateSpace.Global, it.localSpatialCoordinateSpace)
                    } ?: Quat.identity()
                    if (holding()) {
                        runtime.move(DragInput.SPATIAL_GESTURE, meters(delta.x), meters(-delta.y), meters(delta.z), rotation, scale)
                    }
                }
            } finally {
                if (holding() && session.input == DragInput.SPATIAL_GESTURE) {
                    runtime.cancel(DragInput.SPATIAL_GESTURE)
                }
            }
        },
        initial = { view, _ ->
            root.components[TransformComponent::class.java] = transform
            view.addEntity(root)
            content = view
            runtime.bind(kind, transform)
        },
    )
}
