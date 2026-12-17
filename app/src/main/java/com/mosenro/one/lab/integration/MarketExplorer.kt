package com.mosenro.one.lab.integration

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.mosenro.one.lab.design.ChoiceStrip
import com.mosenro.one.lab.design.OfficeCard
import com.mosenro.one.lab.design.OfficeChoice
import com.mosenro.one.lab.workspace.SmallButton
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.design.TextField
import java.time.LocalDate

private fun EnterpriseSession.marketStatus(): String = when {
    authDenied -> "行情授权已失效"
    catalog == null -> "请先同步授权目录"
    market == null -> "当前目录未开放个股行情"
    else -> "没有可读的行情序列"
}

@Composable
internal fun MarketSummary(enterprise: EnterpriseSession) {
    val feed = enterprise.market
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (feed == null || feed.series.isEmpty()) {
            Text(enterprise.marketStatus(), style = PicoTheme.typography.titleSmall)
            Text("可在数据中心查看已发布数据版本。", style = PicoTheme.typography.bodySmall)
        } else {
            Text(if (feed.isolated) "隔离 · 合成序列" else "授权行情快照", style = PicoTheme.typography.titleSmall)
            Text("${feed.industries.size} 个行业 · ${feed.series.size} 组序列")
            Text(enterprise.freshnessLabel, style = PicoTheme.typography.bodySmall)
        }
    }
}

@Composable
internal fun MarketExplorer(enterprise: EnterpriseSession, onOpen: (BridgeResource) -> Unit) {
    val feed = enterprise.market
    if (feed == null || feed.series.isEmpty()) {
        Text(enterprise.marketStatus(), color = PicoTheme.colorScheme.labelSecondary)
        return
    }
    val catalog = enterprise.catalog ?: return
    var industry by remember(feed, enterprise.authEpoch) { mutableStateOf(feed.industries.first()) }
    val members = remember(feed, industry) { feed.series.filter { it.industry == industry } }
    var selected by remember(members) { mutableStateOf(members.map { it.key }.toSet()) }
    Text(if (feed.isolated) "隔离 · 合成序列" else "同业观察", style = PicoTheme.typography.titleMedium)
    Text("${feed.source} · ${enterprise.freshnessLabel}", style = PicoTheme.typography.bodySmall)
    ChoiceStrip {
        feed.industries.forEach { name -> OfficeChoice(name, industry == name) { industry = name } }
    }
    ChoiceStrip {
        members.forEach { row ->
            val key = row.key
            OfficeChoice("${key.symbol} · v${key.version}", key in selected) {
                selected = if (key in selected) selected - key else selected + key
            }
        }
    }
    val firstDay = members.mapNotNull { it.points.firstOrNull()?.day }.minOrNull()
    val lastDay = members.mapNotNull { it.points.lastOrNull()?.day }.maxOrNull()
    if (selected.isEmpty() || firstDay == null || lastDay == null) {
        Text(if (selected.isEmpty()) "请选择至少一项。" else "当前来源没有数据点。")
        return
    }
    var period by remember(members) { mutableStateOf("全期") }
    var fromText by remember(members) { mutableStateOf(firstDay.toString()) }
    var toText by remember(members) { mutableStateOf(lastDay.toString()) }
    ChoiceStrip {
        for (item in listOf("全期", "近 7 天", "近 30 天", "自定日期")) {
            OfficeChoice(item, period == item) { period = item }
        }
    }
    val start = when (period) {
        "近 7 天" -> lastDay.minusDays(6)
        "近 30 天" -> lastDay.minusDays(29)
        "自定日期" -> runCatching { LocalDate.parse(fromText.trim()) }.getOrNull()
        else -> firstDay
    }
    val end = if (period == "自定日期") runCatching { LocalDate.parse(toText.trim()) }.getOrNull() else lastDay
    if (period == "自定日期") {
        ChoiceStrip {
            TextField(fromText, { fromText = it }, singleLine = true, placeholder = { Text("起始日期") },
                modifier = Modifier.width(220.dp).semantics { contentDescription = "观察起始日期" })
            TextField(toText, { toText = it }, singleLine = true, placeholder = { Text("结束日期") },
                modifier = Modifier.width(220.dp).semantics { contentDescription = "观察结束日期" })
        }
    }
    if (start == null || end == null || start > end) {
        Text("请按 YYYY-MM-DD 填写有效的起止日期。")
        return
    }
    val view = remember(feed, industry, selected, start, end) { feed.compare(industry, selected, start, end) }
    if (view.dates.isEmpty()) {
        Text("区间内没有授权数据。")
        return
    }
    var cursor by remember(view) { mutableStateOf(view.dates.lastIndex) }
    val day = view.dates[cursor]
    Text("$start — $end · 以来源末日为准 · 各图独立纵轴", style = PicoTheme.typography.bodySmall)
    if (view.gaps) Text("日期不齐 · 保留空缺，不补值。", style = PicoTheme.typography.bodySmall)
    ChoiceStrip {
        SmallButton("上一日", cursor > 0) { cursor = (cursor - 1).coerceAtLeast(0) }
        Text(day.toString())
        SmallButton("下一日", cursor < view.dates.lastIndex) { cursor = (cursor + 1).coerceAtMost(view.dates.lastIndex) }
        SmallButton("末日", cursor != view.dates.lastIndex) { cursor = view.dates.lastIndex }
    }
    for (row in view.series) {
        OfficeCard(Modifier.fillMaxWidth()) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("${row.key.symbol}   v${row.key.version}", style = PicoTheme.typography.titleSmall)
                Text(view.value(row.key, day)?.let { "${it.toPlainString()} ${row.unit}" } ?: "当日缺失",
                    style = PicoTheme.typography.titleSmall)
            }
            if (row.points.isNotEmpty()) MarketGraph(row, view.dates, day)
            Text("来源更新 · ${row.updatedAt}", style = PicoTheme.typography.bodySmall)
            val associated = row.authorizedResearch(catalog)
            if (associated.isNotEmpty()) ChoiceStrip {
                for (item in associated) {
                    SmallButton("关联 · ${item.title} v${item.version}", !enterprise.busy) {
                        if (enterprise.market === feed && enterprise.catalog?.allows(item) == true) onOpen(item)
                    }
                }
            }
        }
    }
}

@Composable
private fun MarketGraph(row: MarketSeries, dates: List<LocalDate>, cursor: LocalDate) {
    val ink = PicoTheme.colorScheme.labelPrimary
    val muted = PicoTheme.colorScheme.labelSecondary
    val values = remember(row) { row.points.associate { it.day to it.close } }
    val bottom = remember(values) { values.values.min() }
    val span = remember(values) { values.values.max() - bottom }
    val yPositions = remember(values, dates) {
        dates.map { date -> values[date]?.let {
            if (span.signum() == 0) .5f else ((it - bottom).divide(span, java.math.MathContext.DECIMAL64)).toFloat()
        } }
    }
    Canvas(Modifier.fillMaxWidth().height(68.dp).semantics {
        contentDescription = "${row.key.symbol} · ${row.points.size} 个来源点 · $cursor"
    }) {
        val pad = 5.dp.toPx()
        val total = (dates.last().toEpochDay() - dates.first().toEpochDay()).toFloat()
        fun x(date: LocalDate): Float = if (total == 0f) size.width / 2f else
            pad + (size.width - 2f * pad) * (date.toEpochDay() - dates.first().toEpochDay()) / total
        drawLine(muted, Offset(x(cursor), 0f), Offset(x(cursor), size.height), 1.dp.toPx())
        var previous: Offset? = null
        for ((index, value) in yPositions.withIndex()) {
            if (value == null) {
                previous = null
                continue
            }
            val point = Offset(x(dates[index]), pad + (1f - value) * (size.height - 2f * pad))
            previous?.let { drawLine(ink, it, point, 2.dp.toPx()) }
            drawCircle(ink, if (dates[index] == cursor) 4.dp.toPx() else 2.dp.toPx(), point)
            previous = point
        }
    }
}
