package com.mosenro.one.lab.showcase

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mosenro.one.lab.workspace.SmallButton
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

internal object ShowcasePalette {
    val teal = Color(0xFF42C4A1)
    val tealDark = Color(0xFF177E6A)
    val blue = Color(0xFF4BA3E3)
    val amber = Color(0xFFE0984B)
    val coral = Color(0xFFE06F6F)
    val lilac = Color(0xFF9C84E8)
    val binColors = listOf(Color(0xFF64D2B4), Color(0xFF7EC8F2), Color(0xFFB5C7D4), Color(0xFFF2BA74), Color(0xFFEE8E8C))
    val inkColors = listOf(Color(0xFF132630), Color(0xFF1B63C8), Color(0xFFD43B3B))
    val seriesColors = listOf(Color(0xFF42C4A1), Color(0xFF4BA3E3), Color(0xFFE0984B))
}

@Composable
internal fun SparklineCanvas(
    values: List<Double>,
    lineColor: Color,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        if (values.size < 2) return@Canvas
        val lo = values.min()
        val hi = values.max()
        val span = if (hi == lo) 1.0 else hi - lo
        val w = size.width
        val h = size.height
        val pad = 4f
        val path = Path()
        val fill = Path()
        values.forEachIndexed { idx, v ->
            val x = pad + idx * (w - pad * 2) / (values.size - 1)
            val y = pad + (h - pad * 2) * (1f - ((v - lo) / span).toFloat())
            if (idx == 0) {
                path.moveTo(x, y)
                fill.moveTo(x, h)
                fill.lineTo(x, y)
            } else {
                path.lineTo(x, y)
                fill.lineTo(x, y)
            }
        }
        fill.lineTo(w - pad, h)
        fill.close()
        drawPath(fill, Brush.verticalGradient(listOf(lineColor.copy(alpha = 0.28f), lineColor.copy(alpha = 0.02f))))
        drawPath(path, lineColor, style = Stroke(width = 2.6f, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

/**
 * Vertical Net-Value (top) + Drawdown (bottom) plot supporting 1 to 3 overlaid strategies
 * with top-left pill labels so axis numbers are never obscured.
 */
@Composable
internal fun VerticalEquityDrawdownView(
    runs: List<ShowcaseRun>,
    light: Boolean,
    modifier: Modifier = Modifier,
) {
    val surface = if (light) Color(0xFFEAF2F0) else Color(0xFF17252F)
    val gridColor = if (light) Color(0x22172830) else Color(0x26A8C5D8)
    val pillBg = if (light) Color(0xE8FFFFFF) else Color(0xD8203442)
    val accent = if (light) ShowcasePalette.tealDark else ShowcasePalette.teal
    var probeFrac by remember(runs.map { it.id }) { mutableStateOf<Float?>(null) }

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        // Legend strip
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
            runs.take(3).forEachIndexed { idx, run ->
                val c = ShowcasePalette.seriesColors[idx % 3]
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(Modifier.size(10.dp).clip(CircleShape).background(c))
                    Text("${run.label} · ${run.metrics["年化收益"] ?: "—"}", style = PicoTheme.typography.bodySmall, color = c)
                }
            }
        }

        // Top Plot: Net Value (supports drag/tap crosshair probe!)
        Box(
            Modifier.fillMaxWidth().height(190.dp).clip(RoundedCornerShape(14.dp)).background(surface)
                .pointerInput(runs.map { it.id }) {
                    detectHorizontalDragGestures(
                        onDragStart = { pos -> if (size.width > 0) probeFrac = (pos.x / size.width).coerceIn(0f, 1f) },
                        onHorizontalDrag = { change, _ ->
                            change.consume()
                            if (size.width > 0) probeFrac = (change.position.x / size.width).coerceIn(0f, 1f)
                        },
                    )
                }
                .pointerInput(runs.map { it.id }) {
                    detectTapGestures { pos ->
                        if (size.width > 0) probeFrac = (pos.x / size.width).coerceIn(0f, 1f)
                    }
                }
                .padding(10.dp),
        ) {
            Canvas(Modifier.fillMaxSize().padding(top = 24.dp, bottom = 14.dp, start = 4.dp, end = 4.dp)) {
                val allNav = runs.take(3).flatMap { r -> r.series.map { it.nav } }
                if (allNav.size < 2) return@Canvas
                val lo = allNav.min()
                val hi = allNav.max()
                val span = if (hi == lo) 1.0 else hi - lo
                for (i in 0..4) {
                    val y = size.height * i / 4f
                    drawLine(gridColor, Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
                }
                runs.take(3).forEachIndexed { rIdx, run ->
                    val pts = run.series
                    if (pts.size < 2) return@forEachIndexed
                    val color = ShowcasePalette.seriesColors[rIdx % 3]
                    val path = Path()
                    val step = max(1, pts.size / 180)
                    var first = true
                    for (i in pts.indices step step) {
                        val x = i.toFloat() / (pts.size - 1) * size.width
                        val y = size.height * (1f - ((pts[i].nav - lo) / span).toFloat())
                        if (first) { path.moveTo(x, y); first = false } else path.lineTo(x, y)
                    }
                    val last = pts.last()
                    path.lineTo(size.width, size.height * (1f - ((last.nav - lo) / span).toFloat()))
                    drawPath(path, color, style = Stroke(width = if (rIdx == 0) 3.4f else 2.6f, cap = StrokeCap.Round, join = StrokeJoin.Round))
                }
                probeFrac?.let { frac ->
                    val px = frac * size.width
                    drawLine(accent.copy(alpha = 0.75f), Offset(px, 0f), Offset(px, size.height), strokeWidth = 2f)
                    runs.take(3).forEachIndexed { rIdx, run ->
                        val pts = run.series
                        if (pts.size >= 2) {
                            val idx = (frac * (pts.size - 1)).toInt().coerceIn(0, pts.lastIndex)
                            val py = size.height * (1f - ((pts[idx].nav - lo) / span).toFloat())
                            drawCircle(ShowcasePalette.seriesColors[rIdx % 3], radius = 6f, center = Offset(px, py))
                        }
                    }
                }
            }
            val probeLabel = probeFrac?.let { frac ->
                val lead = runs.firstOrNull()?.series.orEmpty()
                if (lead.size >= 2) {
                    val idx = (frac * (lead.size - 1)).toInt().coerceIn(0, lead.lastIndex)
                    val pt = lead[idx]
                    "${pt.date} · 净值 ${"%.3f".format(pt.nav)} · 回撤 ${"%.1f".format(pt.dd * 100)}%"
                } else null
            }
            Box(Modifier.align(Alignment.TopStart).clip(RoundedCornerShape(8.dp)).background(pillBg).padding(horizontal = 10.dp, vertical = 3.dp)) {
                Text(probeLabel ?: "净值", style = PicoTheme.typography.bodySmall, color = accent)
            }
            val firstSeries = runs.firstOrNull()?.series.orEmpty()
            if (firstSeries.size >= 2) {
                Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(firstSeries.first().date, style = PicoTheme.typography.bodySmall, color = PicoTheme.colorScheme.labelSecondary)
                    Text(firstSeries.last().date, style = PicoTheme.typography.bodySmall, color = PicoTheme.colorScheme.labelSecondary)
                }
            }
        }

        // Bottom Plot: Drawdown
        Box(Modifier.fillMaxWidth().height(130.dp).clip(RoundedCornerShape(14.dp)).background(surface).padding(10.dp)) {
            Canvas(Modifier.fillMaxSize().padding(top = 24.dp, bottom = 14.dp, start = 4.dp, end = 4.dp)) {
                val allDd = runs.take(3).flatMap { r -> r.series.map { it.dd } }
                if (allDd.size < 2) return@Canvas
                val lo = min(-0.02, allDd.min())
                val hi = 0.0
                val span = hi - lo
                for (i in 0..3) {
                    val y = size.height * i / 3f
                    drawLine(gridColor, Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
                }
                runs.take(3).forEachIndexed { rIdx, run ->
                    val pts = run.series
                    if (pts.size < 2) return@forEachIndexed
                    val color = if (runs.size == 1) ShowcasePalette.amber else ShowcasePalette.seriesColors[rIdx % 3]
                    val path = Path()
                    val step = max(1, pts.size / 180)
                    var first = true
                    for (i in pts.indices step step) {
                        val x = i.toFloat() / (pts.size - 1) * size.width
                        val y = size.height * (1f - ((pts[i].dd - lo) / span).toFloat())
                        if (first) { path.moveTo(x, y); first = false } else path.lineTo(x, y)
                    }
                    drawPath(path, color, style = Stroke(width = 2.8f, cap = StrokeCap.Round, join = StrokeJoin.Round))
                }
            }
            Box(Modifier.align(Alignment.TopStart).clip(RoundedCornerShape(8.dp)).background(pillBg).padding(horizontal = 10.dp, vertical = 3.dp)) {
                Text("回撤走势", style = PicoTheme.typography.bodySmall, color = ShowcasePalette.amber)
            }
        }
    }
}

/**
 * Quote Trend / Multi-Quote Normalized % Overlay (1 to 3 quotes).
 */
@Composable
internal fun QuoteTrendCanvas(
    quotes: List<ShowcaseQuote>,
    light: Boolean,
    modifier: Modifier = Modifier,
) {
    val surface = if (light) Color(0xFFEAF2F0) else Color(0xFF17252F)
    val gridColor = if (light) Color(0x22172830) else Color(0x26A8C5D8)
    val normalized = quotes.size > 1
    var probeFrac by remember(quotes.map { it.id }) { mutableStateOf<Float?>(null) }
    val accent = if (light) ShowcasePalette.tealDark else ShowcasePalette.teal
    Box(
        modifier.clip(RoundedCornerShape(14.dp)).background(surface)
            .pointerInput(quotes.map { it.id }) {
                detectHorizontalDragGestures(
                    onDragStart = { pos -> if (size.width > 0) probeFrac = (pos.x / size.width).coerceIn(0f, 1f) },
                    onHorizontalDrag = { change, _ ->
                        change.consume()
                        if (size.width > 0) probeFrac = (change.position.x / size.width).coerceIn(0f, 1f)
                    },
                )
            }
            .pointerInput(quotes.map { it.id }) {
                detectTapGestures { pos ->
                    if (size.width > 0) probeFrac = (pos.x / size.width).coerceIn(0f, 1f)
                }
            }
            .padding(12.dp),
    ) {
        Canvas(Modifier.fillMaxSize().padding(top = 22.dp)) {
            val seriesList = quotes.take(3).map { q ->
                val raw = q.series
                if (!normalized || raw.isEmpty() || raw.first() == 0.0) raw
                else raw.map { (it / raw.first() - 1.0) * 100.0 }
            }
            val flat = seriesList.flatten()
            if (flat.size < 2) return@Canvas
            val lo = flat.min()
            val hi = flat.max()
            val span = if (hi == lo) 1.0 else hi - lo
            for (i in 0..4) {
                val y = size.height * i / 4f
                drawLine(gridColor, Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
            }
            seriesList.forEachIndexed { idx, pts ->
                if (pts.size < 2) return@forEachIndexed
                val color = if (quotes.size == 1) {
                    if (quotes[0].up) ShowcasePalette.teal else ShowcasePalette.amber
                } else ShowcasePalette.seriesColors[idx % 3]
                val path = Path()
                pts.forEachIndexed { k, v ->
                    val x = k.toFloat() / (pts.size - 1) * size.width
                    val y = size.height * (1f - ((v - lo) / span).toFloat())
                    if (k == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                drawPath(path, color, style = Stroke(width = 3.6f, cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
            probeFrac?.let { frac ->
                val px = frac * size.width
                drawLine(accent.copy(alpha = 0.75f), Offset(px, 0f), Offset(px, size.height), strokeWidth = 2f)
                seriesList.forEachIndexed { idx, pts ->
                    if (pts.size >= 2) {
                        val k = (frac * (pts.size - 1)).toInt().coerceIn(0, pts.lastIndex)
                        val py = size.height * (1f - ((pts[k] - lo) / span).toFloat())
                        val c = if (quotes.size == 1) accent else ShowcasePalette.seriesColors[idx % 3]
                        drawCircle(c, radius = 6f, center = Offset(px, py))
                    }
                }
            }
        }
        val probeText = probeFrac?.let { frac ->
            quotes.take(3).joinToString(" · ") { q ->
                val raw = q.series
                if (raw.size >= 2) {
                    val k = (frac * (raw.size - 1)).toInt().coerceIn(0, raw.lastIndex)
                    val pct = if (raw.first() != 0.0) (raw[k] / raw.first() - 1.0) * 100.0 else 0.0
                    val signStr = if (pct >= 0) "+" else ""
                    "${q.symbol} $signStr${"%.2f".format(pct)}%"
                } else q.symbol
            }
        }
        Text(
            probeText ?: if (normalized) "多标的对比（${quotes.size}/3）" else quotes.first().symbol,
            style = PicoTheme.typography.bodySmall,
            color = if (probeText != null) accent else PicoTheme.colorScheme.labelSecondary,
        )
    }
}

/**
 * 5-Quantile Factor Binning Curves + Terminal Annual Return Bars.
 */
@Composable
internal fun FactorQuantileChart(
    analysis: FactorAnalysis,
    light: Boolean,
    modifier: Modifier = Modifier,
) {
    val surface = if (light) Color(0xFFEAF2F0) else Color(0xFF17252F)
    val cardBg = if (light) Color(0xFFE0EBE8) else Color(0xFF1E303C)
    val gridColor = if (light) Color(0x22172830) else Color(0x26A8C5D8)
    val accent = if (light) ShowcasePalette.tealDark else ShowcasePalette.teal
    val groups = analysis.groups
    var probeFrac by remember(analysis.formula) { mutableStateOf<Float?>(null) }

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        // RC Factor Top KPI Strip
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(
                Triple("多空年化收益", analysis.longShort, accent),
                Triple("分组单调性", analysis.monotonicity, ShowcasePalette.blue),
                Triple("采样与换仓", analysis.frequency, ShowcasePalette.amber),
            ).forEach { (k, v, c) ->
                Column(Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).background(cardBg).padding(10.dp)) {
                    Text(k, style = PicoTheme.typography.bodySmall, color = PicoTheme.colorScheme.labelSecondary)
                    Text(v, style = PicoTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = c, maxLines = 1)
                }
            }
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(
                Modifier.weight(1.45f).height(230.dp).clip(RoundedCornerShape(14.dp)).background(surface)
                    .pointerInput(analysis.formula) {
                        detectHorizontalDragGestures(
                            onDragStart = { pos -> if (size.width > 0) probeFrac = (pos.x / size.width).coerceIn(0f, 1f) },
                            onHorizontalDrag = { change, _ ->
                                change.consume()
                                if (size.width > 0) probeFrac = (change.position.x / size.width).coerceIn(0f, 1f)
                            },
                        )
                    }
                    .pointerInput(analysis.formula) {
                        detectTapGestures { pos -> if (size.width > 0) probeFrac = (pos.x / size.width).coerceIn(0f, 1f) }
                    }
                    .padding(12.dp),
            ) {
                Column(Modifier.fillMaxSize()) {
                    val probeInfo = probeFrac?.let { frac ->
                        val qLow = groups.firstOrNull()?.curve.orEmpty()
                        val qHigh = groups.lastOrNull()?.curve.orEmpty()
                        if (qLow.size >= 2 && qHigh.size >= 2) {
                            val idx = (frac * (qHigh.size - 1)).toInt().coerceIn(0, qHigh.lastIndex)
                            "Q1 ${"%.2f".format(qLow[idx])} → Q${groups.size} ${"%.2f".format(qHigh[idx])}"
                        } else null
                    }
                    Text(probeInfo ?: "分组净值路径（Q1 → Q${groups.size}）", style = PicoTheme.typography.titleSmall, color = if (probeInfo != null) accent else PicoTheme.colorScheme.labelPrimary)
                    Canvas(Modifier.fillMaxWidth().weight(1f).padding(top = 8.dp, bottom = 6.dp)) {
                        val flat = groups.flatMap { it.curve }
                        if (flat.size < 2) return@Canvas
                        val lo = min(1.0, flat.min())
                        val hi = max(1.05, flat.max())
                        val span = hi - lo
                        for (i in 0..4) {
                            val y = size.height * i / 4f
                            drawLine(gridColor, Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
                        }
                        groups.forEachIndexed { idx, gr ->
                            if (gr.curve.size < 2) return@forEachIndexed
                            val color = ShowcasePalette.binColors[idx % ShowcasePalette.binColors.size]
                            val path = Path()
                            gr.curve.forEachIndexed { k, v ->
                                val x = k.toFloat() / (gr.curve.size - 1) * size.width
                                val y = size.height * (1f - ((v - lo) / span).toFloat())
                                if (k == 0) path.moveTo(x, y) else path.lineTo(x, y)
                            }
                            drawPath(path, color, style = Stroke(width = if (idx == 0 || idx == groups.lastIndex) 3.8f else 2.4f, cap = StrokeCap.Round))
                        }
                        probeFrac?.let { frac ->
                            val px = frac * size.width
                            drawLine(accent.copy(alpha = 0.7f), Offset(px, 0f), Offset(px, size.height), strokeWidth = 2f)
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        groups.forEachIndexed { idx, gr ->
                            val c = ShowcasePalette.binColors[idx % ShowcasePalette.binColors.size]
                            Text(gr.label, style = PicoTheme.typography.bodySmall, color = c)
                        }
                    }
                }
            }
            Column(
                Modifier.weight(1f).height(230.dp).clip(RoundedCornerShape(14.dp)).background(surface).padding(12.dp),
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                Text("期末分组年化收益", style = PicoTheme.typography.titleSmall)
                val maxAnn = max(0.05, groups.maxOfOrNull { abs(it.annual) } ?: 0.1)
                groups.forEachIndexed { idx, gr ->
                    val c = ShowcasePalette.binColors[idx % ShowcasePalette.binColors.size]
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(gr.label, Modifier.weight(0.9f), style = PicoTheme.typography.bodySmall)
                        Box(Modifier.weight(1.4f).height(12.dp).clip(RoundedCornerShape(6.dp)).background(gridColor)) {
                            val frac = (abs(gr.annual) / maxAnn).toFloat().coerceIn(0.06f, 1f)
                            Box(Modifier.fillMaxWidth(frac).height(12.dp).clip(RoundedCornerShape(6.dp)).background(c))
                        }
                        Text("%+.1f%%".format(gr.annual * 100), style = PicoTheme.typography.bodySmall, color = c)
                    }
                }
                Text("方向：${analysis.direction}", style = PicoTheme.typography.bodySmall, color = accent, maxLines = 1)
            }
        }

        // RC Multi-Period & Filter Bar
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(cardBg).padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("周期表现：${analysis.periodSummary}", style = PicoTheme.typography.bodySmall)
            Text("前置过滤：${analysis.filterNote}", style = PicoTheme.typography.bodySmall, color = PicoTheme.colorScheme.labelSecondary)
        }
    }
}

/**
 * A-share Rank IC KPI Strip + Monthly Bars + Cumulative IC Curve + Monthly IC Heatmap (RC parity).
 */
@Composable
internal fun RankIcChart(
    analysis: FactorAnalysis,
    light: Boolean,
    modifier: Modifier = Modifier,
) {
    val surface = if (light) Color(0xFFEAF2F0) else Color(0xFF17252F)
    val cardBg = if (light) Color(0xFFE0EBE8) else Color(0xFF1E303C)
    val axis = if (light) Color(0x55172830) else Color(0x55B1C7DE)
    val accent = if (light) ShowcasePalette.tealDark else ShowcasePalette.teal
    val ic = analysis.icSeries
    if (ic.isEmpty()) return

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(
                Triple("月均 Rank IC", analysis.icMean ?: "—", accent),
                Triple("信息比 ICIR", analysis.icir ?: "—", ShowcasePalette.blue),
                Triple("正 IC 占比", analysis.icPositive ?: "—", ShowcasePalette.amber),
            ).forEach { (k, v, c) ->
                Column(Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).background(cardBg).padding(10.dp)) {
                    Text(k, style = PicoTheme.typography.bodySmall, color = PicoTheme.colorScheme.labelSecondary)
                    Text(v, style = PicoTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = c)
                }
            }
        }
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(surface).padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("月度 Rank IC 柱图与累计 IC 曲线", style = PicoTheme.typography.titleSmall)
            Canvas(Modifier.fillMaxWidth().height(155.dp)) {
                val zeroY = size.height / 2f
                drawLine(axis, Offset(0f, zeroY), Offset(size.width, zeroY), strokeWidth = 1.5f)
                val maxAbs = max(0.02, ic.maxOf { abs(it.ic) })
                val cLo = ic.minOf { it.cum }
                val cHi = ic.maxOf { it.cum }
                val cSpan = if (cHi == cLo) 1.0 else cHi - cLo
                val slotW = size.width / ic.size
                val barW = max(8f, slotW * 0.56f)
                val cumPath = Path()
                ic.forEachIndexed { idx, pt ->
                    val cx = (idx + 0.5f) * slotW
                    val bh = ((pt.ic / maxAbs) * (size.height / 2f - 10f)).toFloat()
                    val top = if (bh >= 0f) zeroY - bh else zeroY
                    drawRoundRect(
                        color = if (bh >= 0f) Color(0xFF4CC29E) else Color(0xFFD97270),
                        topLeft = Offset(cx - barW / 2f, top),
                        size = Size(barW, abs(bh)),
                        cornerRadius = CornerRadius(4f, 4f),
                    )
                    val cy = size.height - 10f - ((pt.cum - cLo) / cSpan * (size.height - 20f)).toFloat()
                    if (idx == 0) cumPath.moveTo(cx, cy) else cumPath.lineTo(cx, cy)
                }
                drawPath(cumPath, Color(0xFFF5C369), style = Stroke(width = 3.2f, cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
        }
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(surface).padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("各月 Rank IC 分布（%）", style = PicoTheme.typography.bodySmall, color = PicoTheme.colorScheme.labelSecondary)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                ic.take(12).forEach { pt ->
                    Box(
                        Modifier.weight(1f).height(34.dp).clip(RoundedCornerShape(6.dp)).background(heatCellColor(pt.ic, 0.12)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("%+.1f".format(pt.ic * 100), style = PicoTheme.typography.bodySmall.copy(fontSize = 10.sp), maxLines = 1)
                    }
                }
            }
        }
    }
}

private fun heatCellColor(v: Double, maxAbs: Double): Color {
    val t = (v / max(0.01, maxAbs)).coerceIn(-1.0, 1.0).toFloat()
    return if (t >= 0f) Color(0xFF4CC29E).copy(alpha = 0.20f + t * 0.65f)
    else Color(0xFFD97270).copy(alpha = 0.20f + (-t) * 0.65f)
}

@Composable
internal fun MonthlyHeatmapView(rows: List<MonthlyRow>, market: String, light: Boolean) {
    val surface = if (light) Color(0xFFEAF2F0) else Color(0xFF17252F)
    val cardBg = if (light) Color(0xFFE0EBE8) else Color(0xFF1E303C)
    val accent = if (light) ShowcasePalette.tealDark else ShowcasePalette.teal
    val allMonths = rows.flatMap { it.months }
    val maxAbs = max(0.08, allMonths.maxOfOrNull { abs(it) } ?: 0.08)
    val winRate = if (allMonths.isNotEmpty()) allMonths.count { it > 0 }.toDouble() / allMonths.size * 100.0 else 0.0
    val bestM = allMonths.maxOrNull() ?: 0.0
    val worstM = allMonths.minOrNull() ?: 0.0
    val avgM = if (allMonths.isNotEmpty()) allMonths.average() else 0.0

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(
                Triple("盈利月份占比", "${"%.1f".format(winRate)}%", accent),
                Triple("最佳单月", "%+.1f%%".format(bestM * 100), ShowcasePalette.teal),
                Triple("最差单月", "%+.1f%%".format(worstM * 100), ShowcasePalette.amber),
                Triple("月均收益", "%+.2f%%".format(avgM * 100), ShowcasePalette.blue),
            ).forEach { (k, v, c) ->
                Column(Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).background(cardBg).padding(10.dp)) {
                    Text(k, style = PicoTheme.typography.bodySmall, color = PicoTheme.colorScheme.labelSecondary)
                    Text(v, style = PicoTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = c)
                }
            }
        }
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(surface).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("月度收益热力网格（%）· 含年度复利", style = PicoTheme.typography.titleSmall)
                Text(if (market == "ashare") "A 股交易日（CNY）" else "数字货币 UTC（USDT）", style = PicoTheme.typography.bodySmall, color = PicoTheme.colorScheme.labelSecondary)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("年份", Modifier.weight(0.9f), style = PicoTheme.typography.bodySmall, color = PicoTheme.colorScheme.labelSecondary)
                for (m in 1..12) Text("${m}月", Modifier.weight(1f), textAlign = TextAlign.Center, style = PicoTheme.typography.bodySmall, color = PicoTheme.colorScheme.labelSecondary)
                Text("年度", Modifier.weight(1.1f), textAlign = TextAlign.Center, style = PicoTheme.typography.bodySmall, color = ShowcasePalette.teal)
            }
            rows.forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(row.year.toString(), Modifier.weight(0.9f), style = PicoTheme.typography.bodySmall)
                    row.months.forEach { v ->
                        Box(Modifier.weight(1f).height(32.dp).clip(RoundedCornerShape(6.dp)).background(heatCellColor(v, maxAbs)), contentAlignment = Alignment.Center) {
                            Text("%+.1f".format(v * 100), style = PicoTheme.typography.bodySmall.copy(fontSize = 11.sp))
                        }
                    }
                    Box(Modifier.weight(1.1f).height(32.dp).clip(RoundedCornerShape(6.dp)).background(heatCellColor(row.annual, max(0.25, maxAbs * 2))), contentAlignment = Alignment.Center) {
                        Text("%+.1f%%".format(row.annual * 100), style = PicoTheme.typography.bodySmall.copy(fontSize = 11.sp, fontWeight = FontWeight.Bold))
                    }
                }
            }
        }
    }
}

@Composable
internal fun ParameterPlateauView(study: ParameterStudy, light: Boolean) {
    val surface = if (light) Color(0xFFEAF2F0) else Color(0xFF17252F)
    var selected by remember(study) { mutableStateOf(study.current) }
    val flat = study.grid.flatten()
    val lo = flat.minOrNull() ?: 0.0
    val hi = flat.maxOrNull() ?: 1.0

    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(surface).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("双参数平原热力图 · ${study.metricLabel}（${study.yLabel} × ${study.xLabel}）", style = PicoTheme.typography.titleSmall)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(study.yLabel, Modifier.weight(0.8f), style = PicoTheme.typography.bodySmall, color = PicoTheme.colorScheme.labelSecondary)
            study.xValues.forEach { xv ->
                Text("$xv", Modifier.weight(1f), textAlign = TextAlign.Center, style = PicoTheme.typography.bodySmall, color = PicoTheme.colorScheme.labelSecondary)
            }
        }
        study.yValues.forEachIndexed { yi, yv ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(yv, Modifier.weight(0.8f), style = PicoTheme.typography.bodySmall, color = PicoTheme.colorScheme.labelSecondary)
                study.xValues.forEachIndexed { xi, _ ->
                    val v = study.grid[yi][xi]
                    val t = if (hi == lo) 0.5f else ((v - lo) / (hi - lo)).toFloat().coerceIn(0f, 1f)
                    val bg = Color(
                        red = (35 + (1 - t) * 155) / 255f,
                        green = (88 + t * 112) / 255f,
                        blue = (112 + t * 62) / 255f,
                    )
                    val isSel = selected == yi to xi
                    val isBest = study.best == yi to xi
                    Box(
                        Modifier.weight(1f).height(44.dp).clip(RoundedCornerShape(8.dp)).background(bg)
                            .then(if (isSel) Modifier.border(2.5.dp, Color.White, RoundedCornerShape(8.dp)) else Modifier)
                            .clickable { selected = yi to xi },
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("%.2f".format(v), color = Color(0xFF0D1C22), style = PicoTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold))
                            if (isBest) Text("高原峰", color = Color(0xFF0D1C22), style = PicoTheme.typography.bodySmall.copy(fontSize = 10.sp))
                        }
                    }
                }
            }
        }
        val sv = study.grid[selected.first][selected.second]
        Text("选中组合：${study.yLabel} ${study.yValues[selected.first]} × ${study.xLabel} ${study.xValues[selected.second]} → ${study.metricLabel} ${"%.2f".format(sv)} · ${study.plateauNote}",
            style = PicoTheme.typography.bodySmall, color = ShowcasePalette.teal)
    }
}

/**
 * Native Jetpack Compose Spatial Ink Handwriting Whiteboard for PICO Space Pro!
 * Supports smooth hand/controller/mouse stroke capture, 3 ink colors, Undo, Clear, and Save.
 */
@Composable
internal fun SpatialInkPad(
    onSave: (List<InkStroke>) -> Unit,
    modifier: Modifier = Modifier,
    heightDp: Int = 180,
) {
    val strokes = remember { mutableStateListOf<InkStroke>() }
    var activePoints by remember { mutableStateOf<List<Pair<Float, Float>>>(emptyList()) }
    var colorIdx by remember { mutableStateOf(0) }

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(
            Modifier.fillMaxWidth().height(heightDp.dp).clip(RoundedCornerShape(14.dp))
                .background(Color(0xFFF7FAF9)).border(1.5.dp, ShowcasePalette.teal.copy(alpha = 0.55f), RoundedCornerShape(14.dp))
                .pointerInput(colorIdx) {
                    detectDragGestures(
                        onDragStart = { offset ->
                            val nx = (offset.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                            val ny = (offset.y / size.height.coerceAtLeast(1)).coerceIn(0f, 1f)
                            activePoints = listOf(nx to ny)
                        },
                        onDrag = { change, _ ->
                            val pos = change.position
                            val nx = (pos.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                            val ny = (pos.y / size.height.coerceAtLeast(1)).coerceIn(0f, 1f)
                            activePoints = activePoints + (nx to ny)
                        },
                        onDragEnd = {
                            if (activePoints.size >= 2) {
                                strokes.add(InkStroke(colorIdx, activePoints))
                            }
                            activePoints = emptyList()
                        },
                        onDragCancel = { activePoints = emptyList() },
                    )
                },
        ) {
            Canvas(Modifier.fillMaxSize()) {
                // Subtle dotted engineering grid
                val dotColor = Color(0xFFC9D7D4)
                var gx = 24f
                while (gx < size.width - 12f) {
                    var gy = 24f
                    while (gy < size.height - 12f) {
                        drawCircle(dotColor, radius = 1.6f, center = Offset(gx, gy))
                        gy += 28f
                    }
                    gx += 28f
                }
                fun drawOne(cIdx: Int, pts: List<Pair<Float, Float>>) {
                    if (pts.size < 2) return
                    val path = Path()
                    pts.forEachIndexed { i, (nx, ny) ->
                        val px = nx * size.width
                        val py = ny * size.height
                        if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
                    }
                    drawPath(path, ShowcasePalette.inkColors[cIdx % ShowcasePalette.inkColors.size],
                        style = Stroke(width = 4.2f, cap = StrokeCap.Round, join = StrokeJoin.Round))
                }
                strokes.forEach { drawOne(it.colorIndex, it.points) }
                if (activePoints.size >= 2) drawOne(colorIdx, activePoints)
            }
            if (strokes.isEmpty() && activePoints.isEmpty()) {
                Text("在此手写", Modifier.align(Alignment.Center),
                    color = Color(0xFF7B9490), style = PicoTheme.typography.bodySmall)
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ShowcasePalette.inkColors.forEachIndexed { idx, hex ->
                Box(
                    Modifier.size(if (colorIdx == idx) 28.dp else 22.dp).clip(CircleShape).background(hex)
                        .then(if (colorIdx == idx) Modifier.border(2.5.dp, ShowcasePalette.teal, CircleShape) else Modifier)
                        .clickable { colorIdx = idx },
                )
            }
            SmallButton("撤销", strokes.isNotEmpty()) { if (strokes.isNotEmpty()) strokes.removeAt(strokes.lastIndex) }
            SmallButton("清空", strokes.isNotEmpty()) { strokes.clear() }
            SmallButton("保存手写便签", strokes.isNotEmpty()) {
                onSave(strokes.toList())
                strokes.clear()
            }
        }
    }
}

@Composable
internal fun InkSketchPreview(sketch: InkSketch, modifier: Modifier = Modifier) {
    Box(modifier.clip(RoundedCornerShape(10.dp)).background(Color(0xFFF7FAF9)).padding(4.dp)) {
        Canvas(Modifier.fillMaxSize()) {
            sketch.strokes.forEach { st ->
                if (st.points.size < 2) return@forEach
                val path = Path()
                st.points.forEachIndexed { i, (nx, ny) ->
                    val px = nx * size.width
                    val py = ny * size.height
                    if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
                }
                drawPath(path, ShowcasePalette.inkColors[st.colorIndex % ShowcasePalette.inkColors.size],
                    style = Stroke(width = 2.6f, cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
        }
    }
}
