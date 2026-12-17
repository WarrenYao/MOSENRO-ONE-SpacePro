package com.mosenro.one.lab.workspace

import android.content.Context
import android.util.Log
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import com.mosenro.one.lab.objects.ObjectPose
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
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.ui.design.Button
import com.pico.spatial.ui.design.ButtonDefaults
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.foundation.content.SpatialView
import com.pico.spatial.ui.foundation.content.attachmentPanelComponent
import com.pico.spatial.ui.foundation.gesture.TargetEntity
import com.pico.spatial.ui.foundation.gesture.detectSpatialTransformGesture
import com.pico.spatial.ui.platform.LengthUnit
import com.pico.spatial.ui.platform.LocalPhysicalLengthConverter
import java.util.Locale
import org.json.JSONObject

internal const val INTERACTION_STAGE = "InteractionLab"

private val panelWidth = 424.dp
private val panelHeight = 160.dp

private val initialPanel = ObjectPose(0f, 1.85f, -1.45f)

private fun ObjectPose.applyTo(transform: TransformComponent) {
    transform.setPosition(Vector3(x, y, z)).setScaleVector(Vector3(scale, scale, scale))
}

private class PoseStorage(context: Context) {
    private val preferences = context.getSharedPreferences("pico_002_r1_lab", Context.MODE_PRIVATE)

    fun read(): ObjectPose = runCatching {
        val raw = preferences.getString("panel_pose", null) ?: return initialPanel
        val data = JSONObject(raw)
        val loaded = ObjectPose(
            data.getDouble("x").toFloat(), data.getDouble("y").toFloat(),
            data.getDouble("z").toFloat(), data.getDouble("scale").toFloat(),
        )
        if (loaded.scale > 0f && loaded.values().all(Float::isFinite)) loaded.inBounds() else initialPanel
    }.getOrDefault(initialPanel)

    fun readBackAndSave(transform: TransformComponent) {
        val p = transform.position
        val data = JSONObject().put("x", p.x).put("y", p.y).put("z", p.z)
            .put("scale", transform.scaleVector.x)
        if (preferences.edit().putString("panel_pose", data.toString()).commit()) {
            Log.i(INTERACTION_STAGE, "Saved local transform $data")
        } else Log.w(INTERACTION_STAGE, "Could not save the local transform")
    }
}

@Composable
internal fun InteractionLab(store: WorkspaceStore) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val converter = LocalPhysicalLengthConverter.current
    val widthMeters = converter.dpToLength(panelWidth, LengthUnit.Meters)
    val heightMeters = converter.dpToLength(panelHeight, LengthUnit.Meters)
    val storage = remember(context) { PoseStorage(context) }
    val transform = remember { TransformComponent() }
    var pose by remember(storage) { mutableStateOf(storage.read()) }
    var beforeGrab by remember { mutableStateOf(pose) }

    fun save(next: ObjectPose) {
        pose = next
        next.applyTo(transform)
        storage.readBackAndSave(transform)
    }

    val card = attachmentPanelComponent {
        Column(
            Modifier.size(panelWidth, panelHeight).background(Color(0xFF14211D)).padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text("App-managed panel", color = Color.White, style = PicoTheme.typography.titleSmall)
            Text("Grab the green bar. Pinch with both hands to scale.", color = Color(0xFFB2C8BD),
                style = PicoTheme.typography.bodySmall)
            Text(
                String.format(Locale.US, "X %.2f · Y %.2f · Z %.2f m · %.2f×", pose.x, pose.y, pose.z, pose.scale),
                color = Color.White, style = PicoTheme.typography.bodySmall,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Button(onClick = { save(pose.transform(0f, 0f, 0.12f, 1f)) }, size = ButtonDefaults.Small) {
                    Text("Nearer")
                }
                Button(onClick = { save(pose.transform(0f, 0f, -0.12f, 1f)) }, size = ButtonDefaults.Small) {
                    Text("Farther")
                }
                Button(onClick = { save(pose.transform(0f, 0f, 0f, 1.15f)) }, size = ButtonDefaults.Small) {
                    Text("Scale +")
                }
                Button(onClick = { save(pose.transform(0f, 0f, 0f, 1f / 1.15f)) }, size = ButtonDefaults.Small) {
                    Text("Scale −")
                }
                Button(onClick = { save(initialPanel) }, size = ButtonDefaults.Small) { Text("Reset") }
            }
        }
    }

    val root = remember(transform, card) {
        Entity().apply {
            components[TransformComponent::class.java] = transform
            components[AttachmentPanelComponent::class.java] = card
        }
    }
    val handle = remember(root, widthMeters, heightMeters) {
        val bar = Vector3(widthMeters * 0.88f, 0.024f, 0.014f)
        val material = UnlitMaterial.create().apply { setBaseColor(Color4.fromLinearHex("88CCA4FF")) }
        ModelEntity(mesh = MeshResource.createBox(bar), material = material).apply {
            components.set(InteractableComponent())
            components.set(CollisionComponent(
                collisionShape = listOf(ShapeResource.createBox(bar)),
                physicsMaterial = PhysicsMaterialResource(),
            ))
            components[TransformComponent::class.java]?.setPosition(Vector3(0f, heightMeters / 2 + 0.015f, 0f))
            root.addChild(this)
        }
    }

    DisposableEffect(store, root) {
        store.activeEnvironment = Environment.INTERACTION_LAB
        onDispose {
            root.destroy()
            if (store.activeEnvironment == Environment.INTERACTION_LAB) store.activeEnvironment = Environment.SYSTEM
        }
    }

    fun meters(pixels: Float) = with(density) { converter.dpToLength(pixels.toDp(), LengthUnit.Meters) }

    SpatialView(
        modifier = Modifier.pointerInput(handle, density, converter) {
            detectSpatialTransformGesture(
                context = context,
                targetedToEntity = TargetEntity.any { it === handle },
                onTransformBegin = {
                    beforeGrab = pose
                    Log.i(INTERACTION_STAGE, "SDK transform began")
                },
                onTransformEnd = { save(pose) },
                onTransformCancel = {
                    pose = beforeGrab
                    pose.applyTo(transform)
                },
            ) { value ->
                val delta = value.dragAmount
                val factor = value.scaleValue.takeIf { it.isFinite() && it > 0f } ?: 1f
                pose = pose.transform(meters(delta.x), meters(-delta.y), meters(delta.z), factor)
                pose.applyTo(transform)
            }
        },
        initial = { content, _ ->
            pose.applyTo(transform)
            content.addEntity(root)
            Log.i(INTERACTION_STAGE, "Restored local transform ${transform.position} at ${transform.scaleVector.x}×")
        },
    )
}
