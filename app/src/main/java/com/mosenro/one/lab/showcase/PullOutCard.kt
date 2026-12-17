package com.mosenro.one.lab.showcase

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.mosenro.one.lab.design.OfficeCard
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.sign

internal const val PULL_RELEASE_DP = 62f
internal const val PULL_INSTANT_DP = 118f
internal const val PULL_MAX_DP = 148f

internal fun pullOutProgress(offsetPx: Float, thresholdPx: Float): Float {
    if (thresholdPx <= 0f) return 0f
    return (abs(offsetPx) / thresholdPx).coerceIn(0f, 1f)
}

internal fun pullOutDirection(offsetPx: Float): String = if (offsetPx >= 0f) "right" else "left"

internal fun shouldExtractOnRelease(offsetPx: Float, thresholdPx: Float): Boolean =
    thresholdPx > 0f && abs(offsetPx) >= thresholdPx

internal fun shouldExtractOnDrag(offsetPx: Float, instantThresholdPx: Float): Boolean =
    instantThresholdPx > 0f && abs(offsetPx) >= instantThresholdPx

internal fun dampedPullOffset(rawPx: Float, softLimitPx: Float, maxPx: Float): Float {
    val mag = abs(rawPx)
    if (mag <= softLimitPx) return rawPx
    val extra = (mag - softLimitPx) * 0.38f
    return sign(rawPx) * (softLimitPx + extra).coerceAtMost(maxPx)
}

/**
 * Dual-mode Spatial Card:
 * - Tap -> switches/opens inline right inside the current panel (no abrupt popup).
 * - Horizontal drag -> physically pulls the card out into an independent 6DoF 3D floating window.
 * - Vertical swipe -> scrolls the list cleanly with zero conflict.
 */
@Composable
internal fun PullOutCard(
    title: String,
    accent: Color,
    preferredSide: String = "right",
    onClick: () -> Unit,
    onExtract: (pullDir: String) -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val density = LocalDensity.current
    val releasePx = with(density) { PULL_RELEASE_DP.dp.toPx() }
    val instantPx = with(density) { PULL_INSTANT_DP.dp.toPx() }
    val softPx = with(density) { 92.dp.toPx() }
    val maxPx = with(density) { PULL_MAX_DP.dp.toPx() }

    var dragging by remember { mutableStateOf(false) }
    var rawDragPx by remember { mutableFloatStateOf(0f) }
    var extractedPulse by remember { mutableStateOf(false) }

    LaunchedEffect(extractedPulse) {
        if (extractedPulse) {
            delay(800)
            extractedPulse = false
        }
    }

    val targetOffset = if (dragging) dampedPullOffset(rawDragPx, softPx, maxPx) else 0f
    val animatedOffset by animateFloatAsState(
        targetValue = targetOffset,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = if (dragging) Spring.StiffnessHigh else Spring.StiffnessMedium,
        ),
        label = "pullOutOffset",
    )
    val visualOffset = if (dragging) targetOffset else animatedOffset
    val progress = pullOutProgress(visualOffset, releasePx)
    val armed = progress >= 1f
    val pullingRight = visualOffset >= 0f
    val shape = RoundedCornerShape(16.dp)

    Box(modifier = modifier.fillMaxWidth()) {
        // Underlying spatial pull-out track revealed as the card slides out
        if (abs(visualOffset) > 3f || extractedPulse) {
            val trackBg = when {
                extractedPulse -> accent.copy(alpha = 0.28f)
                armed -> accent.copy(alpha = 0.24f)
                else -> accent.copy(alpha = 0.10f + progress * 0.12f)
            }
            Box(
                Modifier
                    .matchParentSize()
                    .clip(shape)
                    .background(trackBg)
                    .border(
                        width = if (armed || extractedPulse) 1.5.dp else 1.dp,
                        color = accent.copy(alpha = if (armed || extractedPulse) 0.85f else 0.35f),
                        shape = shape,
                    )
                    .padding(horizontal = 16.dp),
                contentAlignment = if (pullingRight) Alignment.CenterStart else Alignment.CenterEnd,
            ) {
                Column(
                    horizontalAlignment = if (pullingRight) Alignment.Start else Alignment.End,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    val cue = when {
                        extractedPulse -> "✦ 已拉出独立 4K 空间窗"
                        armed -> "✦ 松手即拉出：$title"
                        pullingRight -> "⇢ 向右拉出独立 4K 窗"
                        else -> "⇠ 向左拉出独立 4K 窗"
                    }
                    Text(
                        cue,
                        style = PicoTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                        color = accent,
                        maxLines = 1,
                    )
                    Box(
                        Modifier
                            .width(96.dp)
                            .height(4.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(accent.copy(alpha = 0.22f)),
                    ) {
                        Box(
                            Modifier
                                .fillMaxWidth(if (extractedPulse) 1f else progress)
                                .height(4.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .background(accent),
                        )
                    }
                }
            }
        }

        // Foreground sliding 3D card
        OfficeCard(
            Modifier
                .fillMaxWidth()
                .graphicsLayer {
                    translationX = visualOffset
                    val lift = if (dragging) progress * 0.025f else 0f
                    scaleX = 1f + lift
                    scaleY = 1f + lift
                    rotationY = (visualOffset / 36f).coerceIn(-6.5f, 6.5f)
                    cameraDistance = 14f * density.density
                }
                .then(
                    if (armed) Modifier.border(1.5.dp, accent.copy(alpha = 0.85f), shape)
                    else Modifier
                )
                .pointerInput(title, preferredSide) {
                    var triggered = false
                    detectHorizontalDragGestures(
                        onDragStart = {
                            dragging = true
                            triggered = false
                            rawDragPx = 0f
                        },
                        onHorizontalDrag = { change, dragAmount ->
                            change.consume()
                            rawDragPx += dragAmount
                            if (!triggered && shouldExtractOnDrag(rawDragPx, instantPx)) {
                                triggered = true
                                val dir = pullOutDirection(rawDragPx)
                                dragging = false
                                rawDragPx = 0f
                                extractedPulse = true
                                onExtract(dir)
                            }
                        },
                        onDragEnd = {
                            if (!triggered && shouldExtractOnRelease(rawDragPx, releasePx)) {
                                triggered = true
                                val dir = pullOutDirection(rawDragPx)
                                extractedPulse = true
                                onExtract(dir)
                            }
                            dragging = false
                            rawDragPx = 0f
                        },
                        onDragCancel = {
                            dragging = false
                            rawDragPx = 0f
                        },
                    )
                }
                .clickable { onClick() },
        ) {
            content()
        }
    }
}
