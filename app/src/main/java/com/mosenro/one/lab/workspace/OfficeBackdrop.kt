package com.mosenro.one.lab.workspace

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.mosenro.one.lab.design.ChoiceStrip
import com.mosenro.one.lab.design.OfficeChoice
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text

internal enum class OfficeBackdrop(val label: String, val asset: String) {
    FOREST("PICO 森林", "environments/pico-forest-8k.jpg"),
    STUDIO("窗景工作室", "environments/poly-haven-studio-8k.jpg");

    companion object {
        fun fromSaved(name: String?) = entries.firstOrNull { it.name == name } ?: FOREST
    }
}

// Preferences apply to panorama presentation only. Keep every object pose and MR calibration intact.
internal class BackdropChoice(private val settings: SharedPreferences, workspace: String) {
    private val imageKey = "image.$workspace"
    private val angleKey get() = "$imageKey.${image.name}.angle"
    var image by mutableStateOf(OfficeBackdrop.fromSaved(settings.getString(imageKey, null)))
        private set
    var yaw by mutableStateOf(settings.getInt(angleKey, 0).mod(360))
        private set

    val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == imageKey || key == angleKey || key == null) {
            image = OfficeBackdrop.fromSaved(settings.getString(imageKey, null))
            yaw = settings.getInt(angleKey, 0).mod(360)
        }
    }

    fun select(next: OfficeBackdrop) = settings.edit().putString(imageKey, next.name).apply()
    fun face(angle: Int) = settings.edit().putInt(angleKey, angle.mod(360)).apply()
}

@Composable
internal fun rememberBackdrop(workspace: String): BackdropChoice {
    val context = LocalContext.current.applicationContext
    val settings = remember(context) { context.getSharedPreferences("office_panorama", Context.MODE_PRIVATE) }
    val choice = remember(settings, workspace) { BackdropChoice(settings, workspace) }
    DisposableEffect(choice) {
        settings.registerOnSharedPreferenceChangeListener(choice.listener)
        onDispose { settings.unregisterOnSharedPreferenceChangeListener(choice.listener) }
    }
    return choice
}

@Composable
internal fun OfficeBackdropChoices(store: WorkspaceStore) {
    val choice = rememberBackdrop(store.workspaceId)
    Text("全景背景 · 8K", style = PicoTheme.typography.titleSmall)
    ChoiceStrip {
        for (image in OfficeBackdrop.entries) {
            OfficeChoice(image.label, image == choice.image) { choice.select(image) }
        }
        if (!store.state.panorama) SmallButton("显示全景") { store.togglePanorama() }
    }
    ChoiceStrip {
        SmallButton("左转 30°") { choice.face(choice.yaw - 30) }
        SmallButton("右转 30°") { choice.face(choice.yaw + 30) }
        SmallButton("恢复原方向", choice.yaw != 0) { choice.face(0) }
    }
    val origin = when (choice.image) {
        OfficeBackdrop.FOREST -> "PICO · CC BY 4.0"
        OfficeBackdrop.STUDIO -> "Poly Haven Studio · Greg Zaal · CC0"
    }
    Text("$origin · ${choice.yaw}° · 仅全景模式生效", style = PicoTheme.typography.bodySmall,
        color = PicoTheme.colorScheme.labelSecondary)
}
