package com.mosenro.one.lab.design

import com.mosenro.one.lab.objects.referenceLabel
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mosenro.one.lab.integration.AssetRecord
import com.mosenro.one.lab.integration.CurveSample
import com.mosenro.one.lab.integration.parseReport
import com.mosenro.one.lab.integration.readingText
import com.mosenro.one.lab.office.dailyDisplayDirectory
import com.mosenro.one.lab.objects.ObjectKind
import com.mosenro.one.lab.objects.SpatialObject
import com.mosenro.one.lab.workspace.WorkspaceStore
import com.pico.spatial.ui.design.Button
import com.pico.spatial.ui.design.ButtonDefaults
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text

/** This attachment only observes the same authorized, versioned in-memory record as the detail window. */
@Composable
internal fun AssetTile(
    store: WorkspaceStore, item: SpatialObject, modifier: Modifier, selected: Boolean,
    dropLabel: String?, compatible: Boolean, open: () -> Unit,
) {
    val report = item.kind == ObjectKind.REPORT
    val task = item.kind == ObjectKind.TASK
    val surface = if (report || task) OfficeSurface.REPORT else OfficeSurface.RESEARCH
    val ref = item.reference
    val label = item.referenceLabel(store)
    val record = if (!label.verified) null else store.readonly.preview(ref)?.takeIf {
        !it.simulated && ref.issuer != null && store.enterprise.access?.issuer == ref.issuer &&
            (!task || store.enterprise.dailyDisplayDirectory() != null)
    }
    val shape = RoundedCornerShape(OfficeDesign.corner)
    val edge = when {
        dropLabel != null -> if (compatible) OfficeDesign.mint else OfficeDesign.coral
        selected -> Color(0xFF83B4CA)
        else -> Color.Transparent
    }
    Box(modifier.clip(shape).border(2.dp, edge, shape)) {
        OfficeMaterial(store.design, surface) {
            Column(Modifier.fillMaxSize().padding(OfficeDesign.gap), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(label.name, style = PicoTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(label.tileCaption(item.sync.label),
                    color = PicoTheme.colorScheme.labelSecondary, style = PicoTheme.typography.bodySmall, maxLines = 1)
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.CenterStart) {
                    when {
                        dropLabel != null -> Text(dropLabel,
                            color = Color.White, style = PicoTheme.typography.titleSmall,
                            modifier = Modifier.fillMaxWidth().background(
                                if (compatible) Color(0xFF23543C) else Color(0xFF762E35), RoundedCornerShape(10.dp),
                            ).padding(8.dp))
                        item.configPart != null -> Text("打开配置核对原始条件，整体绩效归所属实验。",
                            style = PicoTheme.typography.bodyMedium)
                        record == null -> Text("已保存版本引用，打开详情后可从原入口读取。", style = PicoTheme.typography.bodyMedium)
                        task -> Text(record.task?.title ?: "重新读取已保存的修订", maxLines = 3,
                            overflow = TextOverflow.Ellipsis, style = PicoTheme.typography.bodyMedium)
                        report -> ReportExcerpt(record)
                        else -> ReturnPreview(store, record)
                    }
                }
                Button(onClick = open, size = ButtonDefaults.Small,
                    modifier = Modifier.semantics { contentDescription = "查看${label.name}" }) {
                    Text(if (task) "查看任务" else if (report) "阅读报告" else "查看回测")
                }
            }
        }
    }
}

@Composable
private fun ReportExcerpt(record: AssetRecord) {
    val excerpt = remember(record) {
        val text = record.summary.ifBlank { record.reportLayers["创始人研究简报"].orEmpty() }
            .ifBlank { record.content }
        // Only parse the leading excerpt for the tile. Full source stays in the reader.
        parseReport(text.take(600)).asSequence().map { it.node.readingText().trim() }.firstOrNull { it.isNotBlank() }
    }
    Text(excerpt ?: "打开正式报告查看原始内容。", maxLines = 3, overflow = TextOverflow.Ellipsis,
        style = PicoTheme.typography.bodyMedium)
}

@Composable
private fun ReturnPreview(store: WorkspaceStore, record: AssetRecord) {
    if (record.nativeMetrics.isEmpty()) {
        Text(record.summary.ifBlank { "来源未提供原生绩效指标。" }, maxLines = 3, overflow = TextOverflow.Ellipsis)
        return
    }
    val samples = record.curveSource?.let { store.enterprise.verifiedCurve(it) }?.value?.samples
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (label in listOf("年化收益", "最大回撤")) Column(Modifier.weight(1f)) {
                Text(label, style = PicoTheme.typography.bodySmall, color = PicoTheme.colorScheme.labelSecondary)
                Text(record.nativeMetrics[label] ?: "未提供", style = PicoTheme.typography.titleSmall.copy(
                    fontSize = 19.sp, fontFeatureSettings = "tnum",
                ), maxLines = 1)
            }
        }
        if (samples != null) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Sparkline(Modifier.weight(1f), "净值", samples, OfficeDesign.mint, CurveSample::net)
            Sparkline(Modifier.weight(1f), "回撤", samples, OfficeDesign.coral, CurveSample::drawdown)
        } else Text("尚未读取曲线", style = PicoTheme.typography.bodySmall, color = PicoTheme.colorScheme.labelSecondary)
    }
}

@Composable
private fun Sparkline(modifier: Modifier, label: String, samples: List<CurveSample>, color: Color, value: (CurveSample) -> Double) {
    Row(modifier.height(30.dp).background(OfficeDesign.chart, RoundedCornerShape(6.dp)).padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, color = Color.White, style = PicoTheme.typography.bodySmall)
        Box(Modifier.weight(1f).height(25.dp).drawWithCache {
            val low = samples.minOf(value)
            val range = (samples.maxOf(value) - low).coerceAtLeast(1e-12)
            val start = samples.first().timestamp
            val duration = (samples.last().timestamp - start).coerceAtLeast(1)
            val path = Path()
            samples.forEachIndexed { index, point ->
                val x = size.width * ((point.timestamp - start).toDouble() / duration).toFloat()
                val y = size.height * (0.92f - 0.84f * ((value(point) - low) / range).toFloat())
                if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            val stroke = Stroke(1.dp.toPx())
            onDrawBehind { drawPath(path, color, style = stroke) }
        })
    }
}
