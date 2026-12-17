package com.mosenro.one.lab.office

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import kotlin.math.roundToInt
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.mosenro.one.lab.design.ChoiceStrip
import com.mosenro.one.lab.design.OfficeChoice
import com.mosenro.one.lab.design.OfficeDesign
import com.mosenro.one.lab.integration.AssetRecord
import com.mosenro.one.lab.integration.openNewEnterpriseInstance
import com.mosenro.one.lab.workspace.SmallButton
import com.mosenro.one.lab.workspace.WorkspaceStore
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.platform.containers.LocalSpatialNavigator

@Composable
internal fun PoolChanges(rows: List<PoolDifference>, ids: List<String>, table: ResearchTable? = null) {
    val number = PicoTheme.typography.bodyMediumMultiline.copy(fontFeatureSettings = "tnum")
    val groups = rows.mapNotNull { it.group }.distinct()
    if (rows.isEmpty()) {
        DailyNote("未找到值不同的子项。请在完整参数中核对字段顺序和原始格式。")
        return
    }
    DailyNote("策略池 · ${rows.size} 处原值不同。按原顺序从 1 开始对照，位置相同不代表同一策略或因子。")
    var group by remember(rows) { mutableStateOf<Int?>(null) }
    if (groups.size > 1) ChoiceStrip {
        OfficeChoice("所有变化", group == null) { group = null }
        for (i in groups) OfficeChoice("第 $i 组", group == i) { group = i }
    }
    var previous: String? = null
    for ((i, row) in rows.withIndex()) {
        if (group != null && row.group != group) continue
        if (previous != row.location) {
            val location = row.location
            val anchor = remember(table, location) { intArrayOf(-1) }
            DisposableEffect(table, location) {
                onDispose { table?.sections?.remove(anchor[0], location) }
            }
            Text(location, modifier = Modifier.onPlaced {
                if (table != null) {
                    val y = it.positionInParent().y.roundToInt()
                    if (anchor[0] != y) {
                        table.sections.remove(anchor[0], location)
                        anchor[0] = y
                        table.sections[y] = location
                    }
                }
            }, style = PicoTheme.typography.titleSmall)
            previous = row.location
        }
        val fill = if (i % 2 == 0) PicoTheme.colorScheme.fillTertiary else androidx.compose.ui.graphics.Color.Transparent
        Row(Modifier.fillMaxWidth().background(fill, RoundedCornerShape(8.dp)).padding(vertical = 5.dp),
            horizontalArrangement = Arrangement.spacedBy(OfficeDesign.gap)) {
            Text(row.field, Modifier.weight(0.7f).padding(start = 6.dp), style = number)
            listOf(row.left, row.right).forEachIndexed { column, value ->
                Text(value ?: "此处无项", Modifier.weight(1f), style = number,
                    color = if (value != null) PicoTheme.colorScheme.labelPrimary else PicoTheme.colorScheme.labelSecondary)
            }
        }
    }
    DailyNote("左列 ${ids.first()}，右列 ${ids.last()}。列表增减可能导致后续位置变化。")
}

@Composable
private fun ConfigurationLine(name: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(OfficeDesign.gap)) {
        Text(name, Modifier.weight(0.9f), color = PicoTheme.colorScheme.labelSecondary)
        Text(value, Modifier.weight(2f), style = PicoTheme.typography.bodyMediumMultiline.copy(fontFeatureSettings = "tnum"))
    }
}

@Composable
internal fun ConfigurationExcerpt(record: AssetRecord, issuer: String, key: String) {
    val selection = remember(record, issuer, key) { PoolViews.of(issuer, record)?.find(key) }
    if (selection == null) {
        Text("原配置位置或版本未匹配，无法还原摘录。")
        return
    }
    Text(selection.label, style = PicoTheme.typography.titleSmall)
    selection.groupName?.let { ConfigurationLine("组名", it) }
    if (selection.factor != null) {
        DailyNote("历史回测的因子配置原文。当前未提供因子库的计算逻辑和分析图。")
        ConfigurationLine("factor_list[${selection.factor}]", selection.term.raw)
    } else {
        DailyNote("历史回测中的单份策略配置。序号从 1 起，保留原字段。")
        for ((name, term) in selection.term.children) ConfigurationLine(name, term.raw)
    }
}

@Composable
internal fun PoolBrowser(store: WorkspaceStore, issuer: String, record: AssetRecord, views: PoolViews,
                         table: ResearchTable, current: () -> Boolean) {
    val navigator = LocalSpatialNavigator.current
    val pool = views.pool
    val all = remember(views) { views.selections().toList() }
    val page = table.page ?: return
    val chosen = page.group
    val index = page.strategy
    var failed by remember(views, chosen, index) { mutableStateOf(false) }
    val group = pool.strategyGroup(chosen)
        ?: return DailyNote("未找到保存的策略组，请返回摘要核对原配置。")
    val count = group["strategy_list"]?.size ?: return DailyNote("未提供策略列表。")
    val entries = all.filter { it.group == chosen && it.index == index }
    fun open(part: PoolSelection) {
        if (!current() || store.objects.grabbed != null) return
        failed = navigator.openNewEnterpriseInstance(store, record, issuer, views.key(part)) == null
    }
    DailyNote("${record.id} · v${record.version}   /   历史配置 · ${pool.root.size} 组 · ${pool.strategyCount} 份策略。按原顺序从 1 起。")
    ChoiceStrip {
        pool.groups.forEachIndexed { pos, entry ->
            OfficeChoice("第 ${pos + 1} 组 · ${entry["strategy_list"]!!.size} 份", pos + 1 == chosen) { table.browse(pos + 1, 1) }
        }
    }
    group["name"]?.let { Text(it.raw, style = PicoTheme.typography.titleSmall) }
    if (entries.isEmpty()) return DailyNote("此组没有可读取的策略配置。")
    val canOpen = current() && store.objects.grabbed == null
    ChoiceStrip {
        for (n in 1..count) OfficeChoice("策略 $n", index == n) { table.browse(chosen, n) }
        SmallButton("提取策略配置", canOpen) { open(entries.first()) }
    }
    if (failed) Text("未能提取，请核对当前连接和版本。")
    if (entries.size > 1) {
        Text("因子配置 · factor_list", style = PicoTheme.typography.titleSmall)
        for (part in entries.drop(1)) {
            Row(Modifier.fillMaxWidth().background(PicoTheme.colorScheme.fillTertiary, RoundedCornerShape(8.dp))
                .padding(8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text(part.term.raw, Modifier.weight(1f), style = PicoTheme.typography.bodyMediumMultiline)
                SmallButton("提取因子配置 ${part.factor}", canOpen) { open(part) }
            }
        }
    }
    DailyNote("只提取本次回测引用。原始因子库、逻辑与分析尚未开放。")
    for ((name, term) in entries.first().term.children) {
        if (name != "factor_list" || entries.size == 1) ConfigurationLine(name, term.raw)
    }
    for ((name, term) in group.children) {
        if (name != "strategy_list" && name != "name") ConfigurationLine("组 · $name", term.raw)
    }
}
