package com.mosenro.one.lab.integration

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.mosenro.one.lab.office.PoolChanges
import com.mosenro.one.lab.office.compare
import com.mosenro.one.lab.office.experimentPool
import com.mosenro.one.lab.design.OfficeDesign
import com.mosenro.one.lab.design.OfficeChoice
import com.mosenro.one.lab.design.ChoiceStrip
import com.mosenro.one.lab.workspace.SmallButton
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

private val timeFormat = DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm", Locale.ROOT).withZone(ZoneOffset.UTC)
private fun stamp(time: Long) = timeFormat.format(Instant.ofEpochSecond(time))

/** Preserve familiar IDs, but disambiguate every action and legend in a same-asset comparison. */
internal fun BridgeResource.comparisonLabel(peers: List<BridgeResource>): String =
    if (peers.any { it.assetId == assetId && it.version != version }) "$assetId · v$version" else assetId

private fun List<BridgeRunCurve>.comparisonLabels(): List<String> {
    val resources = map { it.resource }
    return resources.map { it.comparisonLabel(resources) }
}

@Composable
internal fun OfficialCurveView(enterprise: EnterpriseSession, source: BridgeRunCurve, expanded: Boolean = false,
                                reader: CurveReader? = null) {
    OfficialCharts(enterprise, listOf(source), wide = expanded, reader = reader)
}

@Composable
internal fun OfficialCurveComparison(enterprise: EnterpriseSession, first: AssetRecord, second: AssetRecord, wide: Boolean = false,
                                     reader: CurveReader? = null) {
    val sources = listOfNotNull(first.curveSource, second.curveSource)
    if (sources.size != 2 || sources.any { !it.allowedBy(enterprise.catalog) }) {
        Text("当前目录未授权这两份原始曲线，请重新同步。")
        return
    }
    val pair = listOf(first, second)
    val labels = sources.comparisonLabels()
    val highlights = CRYPTO_BACKTEST_HIGHLIGHTS
    val differences = (first.parameters.keys + second.parameters.keys)
        .filter { it != "正式运行" && first.parameters[it] != second.parameters[it] }
    val numberStyle = PicoTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum")
    Column(Modifier.fillMaxWidth().background(PicoTheme.colorScheme.fillTertiary,
        RoundedCornerShape(OfficeDesign.corner)).padding(horizontal = OfficeDesign.gap, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth()) {
            Text("全期指标", Modifier.weight(1.4f), style = PicoTheme.typography.bodySmall)
            for (name in highlights) Text(name, Modifier.weight(1f), style = PicoTheme.typography.bodySmall)
        }
        for ((index, record) in pair.withIndex()) Row(Modifier.fillMaxWidth()) {
            Text(labels[index], Modifier.weight(1.4f), style = numberStyle)
            for (name in highlights) Text(record.cryptoMetricValue(name), Modifier.weight(1f), style = numberStyle)
        }
    }
    var expanded by remember(pair) { mutableStateOf(false) }
    var locate by remember(pair) { mutableStateOf(false) }
    val changes = remember(pair) {
        val right = second.experimentPool()
        if (right != null && "strategy_pool" in differences) first.experimentPool()?.compare(right) else null
    }
    val sameVersions = listOf("框架版本", "数据版本").all {
        !first.parameters[it].isNullOrBlank() && first.parameters[it] == second.parameters[it]
    }
    OfficialCharts(enterprise, sources, wide, reader, sameVersions = sameVersions, controls = {
        if (differences.isNotEmpty()) {
            SmallButton(if (expanded) "收起实验差异" else "展开实验差异 · ${differences.size} 项") { expanded = !expanded }
        }
    }, details = {
        if (expanded && changes != null) {
            SmallButton(if (locate) "返回原始配置" else "定位策略子项") { locate = !locate }
            if (locate) {
                Text("左列 ${labels[0]}   /   右列 ${labels[1]}")
                PoolChanges(changes, labels)
            }
        }
        if (expanded) for (key in differences) {
            if (locate && changes != null && key == "strategy_pool") continue
            Text(key, style = PicoTheme.typography.titleSmall)
            for ((index, record) in pair.withIndex()) Text("${labels[index]} · ${record.parameters[key] ?: "未提供"}")
        }
    })
    // Keep both sources visible together in the same order as the legend, even in single-line focus.
    if (wide) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(OfficeDesign.gap)) {
        for (record in pair) Text("来源  ${record.id} · v${record.version}  /  ${record.updatedAt}",
            modifier = Modifier.weight(1f), style = PicoTheme.typography.bodyMedium)
    }
}

@Composable
private fun CurveLoader(enterprise: EnterpriseSession, sources: List<BridgeRunCurve>) {
    val peers = sources.map { it.resource }
    val missing = sources.filter { enterprise.verifiedCurve(it) == null }
    val ready = missing.filter { enterprise.curveTransfer(it)?.let { state -> state.error != null } ?: true }
    for (source in missing) {
        val state = enterprise.curveTransfer(source) ?: continue
        val asset = source.resource.comparisonLabel(peers)
        if (state.error != null) {
            Text("$asset · ${state.error}")
        } else {
            val percent = (100L * state.bytes / source.expectedBytes).toInt()
            val stage = when (percent) {
                0 -> if (state.attempt > 1) "传输中断，正在第 ${state.attempt} 次读取" else "正在连接"
                100 -> "核对指纹与原始行数"
                else -> "正在读取 $percent%"
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(OfficeDesign.gap)) {
                Text("$asset · $stage")
                SmallButton("取消 $asset") { enterprise.cancelOfficialCurve(source) }
            }
        }
    }
    if (ready.isEmpty()) return
    val label = when {
        ready.size == 2 -> "载入两份正式曲线"
        sources.size == 2 -> "载入 ${ready.single().resource.comparisonLabel(peers)} 曲线"
        else -> "载入原始净值与回撤 · ${ready.single().rows} 行"
    }
    SmallButton(label) { ready.forEach(enterprise::readOfficialCurve) }
}

@Composable
private fun OfficialCharts(
    enterprise: EnterpriseSession,
    sources: List<BridgeRunCurve>,
    wide: Boolean = false,
    reader: CurveReader? = null,
    sameVersions: Boolean = true,
    controls: @Composable () -> Unit = {},
    details: @Composable () -> Unit = {},
) {
    if (sources.any { !it.allowedBy(enterprise.catalog) }) {
        Text("请重新连接并同步已授权的 RC 目录。")
        return
    }
    val results = sources.mapNotNull { enterprise.verifiedCurve(it) }
    if (results.size != sources.size) {
        CurveLoader(enterprise, sources)
        controls()
        details()
        return
    }
    if (results.size == 2 && (!sameVersions || !remember(results) { results[0].value.sameAxis(results[1].value) })) {
        Text("版本、起始净值或时间轴未匹配，分图显示。")
        for (source in sources) OfficialCurveView(enterprise, source, wide)
        controls()
        details()
        return
    }
    val ranges = results.map { it.value.section(CurveWindow.FULL) }
    val aligned = ranges.all { it.start == ranges.first().start && it.end == ranges.first().end }
    // Only reapply a bookmark after the current session has verified all source files.
    val context = LocalContext.current
    val issuer = enterprise.access?.issuer
    val bookmark = remember(reader, issuer, sources) {
        if (reader != null && issuer != null) reader.key(issuer, sources) else null
    }
    val prefs = remember(context, bookmark) {
        bookmark?.let { context.getSharedPreferences("mos_one_chart_views", android.content.Context.MODE_PRIVATE) }
    }
    var view by remember(bookmark, sources, aligned) {
        mutableStateOf(CurveBookmark.decode(prefs?.getString(bookmark, null), sources.size, aligned))
    }
    fun change(next: CurveBookmark) {
        if (next == view) return
        view = next
        if (bookmark != null) prefs?.edit()?.putString(bookmark, next.encode())?.apply()
    }
    val (window, evidence, highlighted) = view
    val selectedSpan = if (aligned) enterprise.intervalFor(sources) else null
    val slices = remember(results, selectedSpan) {
        selectedSpan?.let { span -> results.map { it.value.closed(span) } }
    }
    val sections = slices?.filterNotNull() ?: results.map { it.value.section(window) }
    if (aligned) ChoiceStrip {
        sources.forEachIndexed { i, source ->
            source.drawdown?.let { span ->
                OfficeChoice(if (sources.size == 1) "最大回撤" else "${source.resource.assetId} 回撤", selectedSpan == span) {
                    enterprise.selectInterval(sources, if (selectedSpan == span) null else span)
                }
            }
        }
        selectedSpan?.let { Text("${stamp(it.first)} 至 ${stamp(it.last)} UTC · 再选恢复") }
    }
    if (sections.size != results.size) {
        Text("区间端点缺失，无法对齐。")
        SmallButton("恢复原图") { enterprise.selectInterval(sources, null) }
        controls()
        details()
        return
    }
    val from = sections.minOf { it.start }
    val to = sections.maxOf { it.end }
    val labels = sources.comparisonLabels()
    val compare = sources.size > 1
    if (aligned) {
        ChoiceStrip {
            for (choice in CurveWindow.entries) OfficeChoice(choice.title, selectedSpan == null && window == choice) { if (selectedSpan != null) enterprise.selectInterval(sources, null)
                change(view.copy(window = choice)) }
            Text("仅调整图表范围", color = PicoTheme.colorScheme.labelSecondary, style = PicoTheme.typography.bodySmall)
            SmallButton(if (evidence) "收起核验" else "曲线核验") { change(view.copy(evidence = !evidence)) }
            if (evidence) Text("核验明细在图表下方", style = PicoTheme.typography.bodySmall)
            controls()
        }
    } else {
        Text("原始区间不同，按 UTC 时间对齐。各条曲线保留原始起点和终点。")
        controls()
    }
    details()
    if (wide && compare) ChoiceStrip {
        OfficeChoice("两条曲线", highlighted == null) { change(view.copy(focus = null)) }
        for (index in sources.indices) {
            OfficeChoice("聚焦 ${labels[index]}", highlighted == index) { change(view.copy(focus = index)) }
        }
        Text("保持同一坐标范围", style = PicoTheme.typography.bodySmall)
    }
    val sharedRows = results.map { it.value.originalRows }.distinct().singleOrNull()
    Column(Modifier.fillMaxWidth().background(OfficeDesign.chart, RoundedCornerShape(OfficeDesign.corner))
        .padding(horizontal = OfficeDesign.gap, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(OfficeDesign.gap)) {
            for (index in sources.indices) {
                val label = when {
                    !compare -> labels[index]
                    index == 0 -> "实线  ${labels[index]}"
                    else -> "虚线  ${labels[index]}"
                }
                val color = if (!compare) Color.White else if (index == 0) OfficeDesign.mint else OfficeDesign.coral
                val range = sections[index]
                val total = if (sharedRows == null) " · 原始 ${results[index].value.originalRows} 行" else ""
                val sample = "$label   ·   显示 ${range.samples.size} 点 / 区间 ${range.rows} 行$total"
                Text(sample, color = if (highlighted == null || highlighted == index) color else Color(0xFF91A6B1),
                    style = PicoTheme.typography.labelMedium)
            }
            Text(sharedRows?.let { "UTC   ·   原始 $it 行" } ?: "UTC", color = Color.White,
                style = PicoTheme.typography.bodySmall)
        }
        CurveLine("净值", sections, from, to, if (wide) 226.dp else 114.dp, OfficeDesign.mint, highlighted, CurveSample::net)
        CurveLine("回撤", sections, from, to, if (wide) 146.dp else 84.dp, if (compare) OfficeDesign.mint else OfficeDesign.coral, highlighted,
            CurveSample::drawdown)
        Row(Modifier.fillMaxWidth().padding(end = 96.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(stamp(from), color = Color.White, style = PicoTheme.typography.bodySmall)
            Text(stamp(to), color = Color.White, style = PicoTheme.typography.bodySmall)
        }
    }
    // The audit trail follows the plot, so expanding it never obscures drawdown.
    if (evidence) for ((index, result) in results.withIndex()) {
        Text("${labels[index]} · HTTP ${result.status} · ${result.value.originalRows} 行 · 原始文件 SHA-256",
            style = PicoTheme.typography.bodySmall)
        Text(result.digest, style = PicoTheme.typography.bodySmall)
    }
    if (!aligned || evidence) for ((index, section) in sections.withIndex()) {
        val result = results[index]
        val prefix = if (compare) "${labels[index]} · " else ""
        Text("${prefix}原始 ${result.value.originalRows} 行 · 区间 ${section.rows} 行 · 展示 ${section.samples.size} 个原始样本",
            style = PicoTheme.typography.bodyMedium)
        if (!aligned) Text("${stamp(section.start)} — ${stamp(section.end)} UTC · HTTP ${result.status}")
    }

}

@Composable
internal fun CurveLine(
    name: String, sections: List<CurveSection>, start: Long, end: Long, height: Dp,
    firstColor: Color, highlighted: Int?, value: (CurveSample) -> Double,
) {
    val min = remember(sections, name) { sections.minOf { it.samples.minOf(value) } }
    val max = remember(sections, name) { sections.maxOf { it.samples.maxOf(value) } }
    val bounds = (max - min).coerceAtLeast(1e-12)
    val span = (end - start).coerceAtLeast(1)
    fun axisLabel(v: Double) = if (name == "回撤") String.format(Locale.ROOT, "%.2f%%", v * 100)
        else String.format(Locale.ROOT, "%.5f", v)
    val maximum = axisLabel(max)
    val minimum = axisLabel(min)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.weight(1f).height(height).semantics {
            contentDescription = "${sections.size} 条原始$name · $minimum 至 $maximum"
        }.drawWithCache {
            val paths = sections.map { section ->
                val path = Path()
                section.samples.forEachIndexed { index, point ->
                    val x = size.width * ((point.timestamp - start).toDouble() / span).toFloat()
                    val y = size.height * (0.94f - 0.88f * ((value(point) - min) / bounds).toFloat())
                    if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                path
            }
            val stroke = Stroke(1.75.dp.toPx())
            val secondStroke = if (paths.size == 2) Stroke(
                1.75.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(8.dp.toPx(), 4.dp.toPx())),
            ) else stroke
            val gridColor = Color.White.copy(alpha = 0.13f)
            onDrawBehind {
                for (line in 1..3) {
                    val y = size.height * line / 4
                    drawLine(gridColor, Offset(0f, y), Offset(size.width, y))
                }
                if (highlighted != 1) drawPath(paths.first(), firstColor, style = stroke)
                if (paths.size == 2 && highlighted != 0) drawPath(paths.last(), OfficeDesign.coral, style = secondStroke)
            }
        })
        val label = PicoTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum")
        Column(Modifier.width(88.dp).height(height), verticalArrangement = Arrangement.SpaceBetween) {
            Text(maximum, color = Color.White, style = label)
            Text(name, color = if (sections.size == 1) firstColor else Color.White, style = label)
            Text(minimum, color = Color.White, style = label)
        }
    }
}
