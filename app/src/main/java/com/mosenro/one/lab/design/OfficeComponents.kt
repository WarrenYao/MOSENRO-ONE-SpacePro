package com.mosenro.one.lab.design

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.pico.spatial.ui.design.Button
import com.pico.spatial.ui.design.ButtonDefaults
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.sp
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text

@Composable
internal fun OfficeCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier.background(PicoTheme.colorScheme.fillTertiary, RoundedCornerShape(OfficeDesign.corner))
            .padding(OfficeDesign.inset),
        verticalArrangement = Arrangement.spacedBy(OfficeDesign.gap),
        content = content,
    )
}

@Composable
internal fun OfficeNumbers(values: List<Pair<String, String>>, colors: Map<String, Color> = emptyMap()) {
    if (values.isEmpty()) return
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(OfficeDesign.gap)) {
        for ((label, value) in values) OfficeCard(Modifier.weight(1f)) {
            Text(label, style = PicoTheme.typography.bodySmall)
            val ink = colors[label]?.let {
                if (PicoTheme.colorScheme.labelPrimary.luminance() >= 0.5f) it
                else if (it == OfficeDesign.mint) Color(0xFF0B6049) else Color(0xFF88323F)
            } ?: PicoTheme.colorScheme.labelPrimary
            Text(value, color = ink, style = PicoTheme.typography.titleMedium.copy(
                fontSize = 28.sp, fontFeatureSettings = "tnum",
            ))
        }
    }
}

internal data class OfficeSelectionColors(val fill: Color, val ink: Color)

private val onLight = OfficeSelectionColors(Color(0xFF164D52), Color.White)
private val onDark = OfficeSelectionColors(Color(0xFFB4E7D9), Color(0xFF112B32))

@Composable
internal fun officeSelectionColors(): OfficeSelectionColors =
    if (PicoTheme.colorScheme.labelPrimary.luminance() < 0.5f) onLight else onDark

// A current selection is still operable. Disabled controls are reserved for unavailable actions.
@Composable
internal fun OfficeChoice(label: String, current: Boolean, onChoose: () -> Unit) {
    val selectedColors = officeSelectionColors()
    val fill = if (current) selectedColors.fill else Color.Transparent
    val ink = if (current) selectedColors.ink else PicoTheme.colorScheme.labelPrimary
    Button(
        onClick = onChoose,
        modifier = Modifier.semantics { selected = current },
        size = ButtonDefaults.Small,
        colors = ButtonDefaults.buttonColors(containerColor = fill, contentColor = ink),
    ) {
        Text(label, color = ink, style = PicoTheme.typography.bodyMedium.copy(
            fontWeight = if (current) FontWeight.Bold else FontWeight.Medium,
        ), maxLines = 1)
    }
}

@Composable
internal fun ChoiceStrip(content: @Composable RowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(4.dp), content = content)
}
