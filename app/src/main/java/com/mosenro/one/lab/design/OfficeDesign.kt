package com.mosenro.one.lab.design

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.LocalContentColor
import com.pico.spatial.ui.design.defaultColorScheme
import com.pico.spatial.ui.foundation.dsl.WindowContainerSize

internal enum class OfficeTheme(val label: String) {
    AUTO("自动"), LIGHT("浅色玻璃"), DARK("深色玻璃"), HOLOGRAPHIC("透明全息")
}

internal enum class OfficeSurface(val label: String, val preferred: OfficeTheme) {
    GENERAL("企业办公", OfficeTheme.LIGHT), REPORT("报告阅读", OfficeTheme.LIGHT),
    RESEARCH("科研与回测", OfficeTheme.DARK), ASSISTANT("智能光球", OfficeTheme.HOLOGRAPHIC)
}

internal object OfficeDesign {
    val main = WindowContainerSize(width = 1000.dp, height = 720.dp)
    val research = WindowContainerSize(width = 1280.dp, height = 800.dp)
    val reader = WindowContainerSize(width = 760.dp, height = 900.dp)
    val supporting = WindowContainerSize(width = 760.dp, height = 660.dp)
    val chartWindow = WindowContainerSize(width = 720.dp, height = 440.dp)
    val small = WindowContainerSize(width = 530.dp, height = 520.dp)
    val inset = 16.dp
    val gap = 12.dp
    val corner = 16.dp
    val mint = Color(0xFF83D0B3)
    val coral = Color(0xFFCE8C93)
    val chart = Color(0xFF202E38)
}

internal class OfficeDesignSettings(context: Context) {
    private val preferences = context.getSharedPreferences("mos_one_design", Context.MODE_PRIVATE)
    var global by mutableStateOf(read("global"))
        private set
    private var overrides by mutableStateOf(OfficeSurface.entries.associateWith { read(it.name) })

    var redForGains by mutableStateOf(preferences.getBoolean("red_for_gains", false))
        private set

    fun updateMarketColors(value: Boolean) {
        redForGains = value
        preferences.edit().putBoolean("red_for_gains", value).apply()
    }

    fun deskHeight(workspace: String) = preferences.getInt("desk_cm_$workspace", 75)

    private fun read(key: String) =
        OfficeTheme.entries.firstOrNull { it.name == preferences.getString(key, null) } ?: OfficeTheme.AUTO

    fun selection(surface: OfficeSurface) = overrides.getValue(surface)
    fun theme(surface: OfficeSurface): OfficeTheme {
        val explicit = selection(surface).takeUnless { it == OfficeTheme.AUTO }
            ?: global.takeUnless { it == OfficeTheme.AUTO }
        if (explicit != null) return explicit
        if (surface == OfficeSurface.ASSISTANT) return OfficeTheme.HOLOGRAPHIC
        val hr = java.time.LocalTime.now().hour
        return if (hr in 6..18) OfficeTheme.LIGHT else OfficeTheme.DARK
    }

    fun isCurrentlyLight(): Boolean = theme(OfficeSurface.GENERAL) == OfficeTheme.LIGHT

    fun toggleDayNight() {
        set(null, if (isCurrentlyLight()) OfficeTheme.DARK else OfficeTheme.LIGHT)
    }

    fun set(surface: OfficeSurface?, theme: OfficeTheme) {
        if (surface == null) global = theme else overrides = overrides + (surface to theme)
        preferences.edit().putString(surface?.name ?: "global", theme.name).apply()
    }
}

@Composable
internal fun OfficeMaterial(settings: OfficeDesignSettings, surface: OfficeSurface, content: @Composable () -> Unit) {
    val theme = settings.theme(surface)
    val light = theme == OfficeTheme.LIGHT
    val glass = when (theme) {
        OfficeTheme.LIGHT -> Color(0xEAF5F7F5)
        OfficeTheme.DARK -> Color(0xF018232B)
        else -> Color(0xD51B303A)
    }
    // A menu floats in front of other text. Keep its backdrop legible over light and dark pages.
    val panel = when (surface) {
        OfficeSurface.REPORT -> glass.copy(alpha = 1f)
        OfficeSurface.ASSISTANT -> glass.copy(alpha = 0.99f)
        else -> glass
    }
    val text = if (light) Color(0xFF162226) else Color(0xFFF1F7F7)
    val secondary = if (light) Color(0xFF43575A) else Color(0xFFB6CACB)
    val button = if (light) Color(0xFF3A5968) else Color(0xFF355059)
    val card = if (light) Color(0xFFE2ECEA) else Color(0xFF293A45)
    PicoTheme(colorScheme = defaultColorScheme(
        fillPrimary = button, fillSecondary = button, fillTertiary = card,
        labelPrimary = text, labelSecondary = secondary, labelTertiary = secondary,
    )) {
        CompositionLocalProvider(LocalContentColor provides text) {
            Box(Modifier.fillMaxSize().background(panel)) { content() }
        }
    }
}
