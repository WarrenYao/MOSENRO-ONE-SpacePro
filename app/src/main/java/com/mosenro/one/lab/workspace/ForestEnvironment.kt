package com.mosenro.one.lab.workspace

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.MaterialCullingMode
import com.pico.spatial.core.ecs.resource.MaterialTextureParameter
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.PrimitiveSphereTopology
import com.pico.spatial.core.ecs.resource.SphereOption
import com.pico.spatial.core.ecs.resource.TextureResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.ui.foundation.content.SpatialView

internal const val FOREST_STAGE = "ForestOffice"

@Composable
internal fun ForestEnvironment(store: WorkspaceStore, trackEnvironment: Boolean = true) {
    if (trackEnvironment) DisposableEffect(store) {
        store.activeEnvironment = Environment.FOREST_PREVIEW
        onDispose {
            if (store.activeEnvironment == Environment.FOREST_PREVIEW) store.activeEnvironment = Environment.SYSTEM
        }
    }

    // Keep the original forest diagnostic stage as a known reference view.
    if (!store.state.panorama) return
    val choice = if (trackEnvironment) null else rememberBackdrop(store.workspaceId)
    val image = choice?.image ?: OfficeBackdrop.FOREST
    key(image) { PanoramaShell(image, choice?.yaw ?: 0) }
}

@Composable
private fun PanoramaShell(image: OfficeBackdrop, yaw: Int) {
    var shell by remember { mutableStateOf<ModelEntity?>(null) }
    DisposableEffect(Unit) {
        // SpatialView does not own entity destruction. Releasing the last model reference
        // releases the attached non-global mesh, material and texture via SDK reference counts.
        onDispose { shell?.destroy() }
    }
    SpatialView(
        initial = { content, _ ->
            val texture = TextureResource.load(image.asset)
            val material = UnlitMaterial.create().apply {
                setCullingMode(MaterialCullingMode.FRONT)
                setBaseColorTextureParameter(MaterialTextureParameter(texture))
            }
            val sphere = ModelEntity(
                mesh = MeshResource.createSphere(
                    SphereOption(24f).setTopology(PrimitiveSphereTopology.LATLON),
                ),
                material = material,
            )
            sphere.components[TransformComponent::class.java]?.setPosition(Vector3(0f, 1.2f, 0f))
            content.addEntity(sphere)
            shell = sphere
        },
        update = { _, _ ->
            shell?.components?.get(TransformComponent::class.java)?.setQuaternion(
                Quat(Vector3(0f, 1f, 0f), Math.toRadians(yaw.toDouble()).toFloat())
            )
        },
    )
}
