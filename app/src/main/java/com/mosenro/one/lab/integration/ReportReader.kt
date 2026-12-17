package com.mosenro.one.lab.integration

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import com.mosenro.one.lab.office.ReadingMark
import com.mosenro.one.lab.office.localDeskStamp
import com.mosenro.one.lab.office.WorkDesk
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mosenro.one.lab.design.OfficeDesign
import com.mosenro.one.lab.design.officeSelectionColors
import com.mosenro.one.lab.workspace.SmallButton
import com.pico.spatial.ui.design.HorizontalDivider
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.ScrollIndicator
import com.pico.spatial.ui.design.SegmentControl
import com.pico.spatial.ui.design.SegmentControlDefaults
import com.pico.spatial.ui.design.SegmentItem
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.design.containerCornerRadius
import com.pico.spatial.ui.design.itemContentPadding
import com.pico.spatial.ui.design.textStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import org.commonmark.ext.gfm.tables.TableBlock
import org.commonmark.node.Code
import org.commonmark.node.Emphasis
import org.commonmark.node.FencedCodeBlock
import org.commonmark.node.Heading
import org.commonmark.node.IndentedCodeBlock
import org.commonmark.node.Link
import org.commonmark.node.Node
import org.commonmark.node.StrongEmphasis
import org.commonmark.node.ThematicBreak

private enum class ReadingPage(val label: String) {
    BRIEF("创始人简报"), FULL("专业报告"), EXPERIMENTS("实验台账"), EVIDENCE("技术证据"), SOURCE("原文")
}

@Composable
internal fun ReportReader(
    record: AssetRecord,
    modifier: Modifier,
    versionLabel: String? = null,
    desk: WorkDesk? = null,
    instance: String? = null,
    onReadable: @Composable () -> Unit = {},
    related: @Composable () -> Unit = {},
) = key(record.module, record.id, record.version, record.content, instance, instance?.let { desk?.readingRevision(it) }) {
    val brief = record.founderBrief
    val hasExperiments = record.nativeExperiments.isNotEmpty()
    val mark = remember { instance?.let { desk?.reading(it) } }
    var showTechnical by remember {
        mutableStateOf(mark?.page in setOf("EVIDENCE", "SOURCE"))
    }
    val visiblePages = remember(hasExperiments, showTechnical) {
        ReadingPage.entries.filter { option ->
            when (option) {
                ReadingPage.EXPERIMENTS -> hasExperiments
                ReadingPage.EVIDENCE, ReadingPage.SOURCE -> showTechnical
                else -> true
            }
        }
    }
    var page by remember {
        val restored = mark?.let { runCatching { ReadingPage.valueOf(it.page) }.getOrNull() }
            ?.takeIf { it in visiblePages }
        mutableStateOf(restored ?: if (brief.isBlank()) ReadingPage.FULL else ReadingPage.BRIEF)
    }
    val size = SegmentControlDefaults.Regular
    val selection = officeSelectionColors()
    // Move space from the title/metadata gap to the lower window edge. Keep the
    // list height identical so a saved end-of-document offset is not clamped.
    val bottomInset = if (versionLabel != null) 8.dp else 0.dp
    Column(modifier.padding(bottom = bottomInset), verticalArrangement = Arrangement.spacedBy(OfficeDesign.gap)) {
        if (versionLabel != null) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(OfficeDesign.gap)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(OfficeDesign.gap - bottomInset)) {
                    Text(record.title, style = PicoTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text("$versionLabel  ·  ${localDeskStamp(record.updatedAt)}",
                        color = PicoTheme.colorScheme.labelSecondary, style = PicoTheme.typography.bodySmall)
                }
                SmallButton(if (showTechnical) "隐藏细节" else "技术细节") {
                    showTechnical = !showTechnical
                    if (!showTechnical && (page == ReadingPage.EVIDENCE || page == ReadingPage.SOURCE)) {
                        page = if (brief.isBlank()) ReadingPage.FULL else ReadingPage.BRIEF
                    }
                }
            }
        }
        SegmentControl(Modifier.fillMaxWidth().height(size.height), cornerRadius = size.containerCornerRadius()) {
            for (option in visiblePages) SegmentItem(
                selected = page == option, onClick = { page = option },
                title = { Text(option.label) }, textStyle = size.textStyle(), contentPadding = size.itemContentPadding(),
                colors = SegmentControlDefaults.colors(
                    itemContentColor = PicoTheme.colorScheme.labelPrimary,
                    selectedItemBackgroundColor = selection.fill,
                    selectedItemContentColor = selection.ink,
                ),
            )
        }
        // A separate scroll position per page keeps the reader's place when checking evidence.
        val positions = ReadingPage.entries.map { option ->
            val saved = mark?.takeIf { it.page == option.name }
            rememberLazyListState(saved?.line ?: 0, saved?.offset ?: 0)
        }
        val position = positions[page.ordinal]
        val scope = rememberCoroutineScope()
        val documents by produceState<Map<ReadingPage, List<ReportBlock>>?>(null, record) {
            value = withContext(Dispatchers.Default) {
                val evidence = record.reportLayers["技术证据"].orEmpty()
                mapOf(ReadingPage.FULL to parseReport(record.content),
                    ReadingPage.BRIEF to parseReport(brief), ReadingPage.EVIDENCE to parseReport(evidence))
            }
        }
        val blocks = documents?.get(page).orEmpty()
        val chapters = remember(blocks) { blocks.withIndex().filter { it.value.node is Heading } }
        var indexOpen by remember(page) { mutableStateOf(false) }
        // A one-line loading placeholder or the chapters list must never reset a saved position.
        val ready = !indexOpen && (page == ReadingPage.SOURCE || page == ReadingPage.EXPERIMENTS || documents != null)
        val state = if (ready) position else rememberLazyListState()
        var restoreMark by remember { mutableStateOf(mark) }
        if (ready && desk != null && instance != null) {
            LaunchedEffect(instance, page, position) {
                val resume = restoreMark
                restoreMark = null
                if (resume != null && resume.page == page.name) {
                    // Content and chapter/header heights are known only once the live list is attached.
                    snapshotFlow { position.layoutInfo.totalItemsCount }.first { it > 0 }
                    if (!position.isScrollInProgress && resume.line < position.layoutInfo.totalItemsCount) {
                        position.scrollToItem(resume.line, resume.offset)
                    }
                }
                snapshotFlow {
                    if (position.layoutInfo.totalItemsCount == 0 || position.isScrollInProgress) null
                    else ReadingMark(page.name, position.firstVisibleItemIndex, position.firstVisibleItemScrollOffset)
                }.collect { it?.let { mark -> desk.bookmark(instance, mark) } }
            }
        }
        // Neither a mounted loading placeholder nor the chapter picker is report content.
        val visible by remember(position) {
            androidx.compose.runtime.derivedStateOf { position.layoutInfo.visibleItemsInfo.isNotEmpty() }
        }
        if (ready && visible && restoreMark == null &&
            (page == ReadingPage.SOURCE || page == ReadingPage.EVIDENCE || page == ReadingPage.EXPERIMENTS || blocks.isNotEmpty())) {
            onReadable()
        }
        val fadeColor = PicoTheme.colorScheme.fillTertiary.copy(alpha = 1f)
        ReadingViewport(Modifier.fillMaxWidth().weight(1f),
            chapterCount = if (page == ReadingPage.FULL) chapters.size else 0,
            indexOpen = indexOpen, toggleIndex = { indexOpen = !indexOpen },
            pager = {
                if (ready || indexOpen) {
                    Row(Modifier.widthIn(max = 440.dp).fillMaxWidth().background(selection.fill, RoundedCornerShape(50)),
                        verticalAlignment = Alignment.CenterVertically) {
                        SmallButton("回到顶部", state.canScrollBackward) { scope.launch { state.scrollToItem(0) } }
                        Text(if (state.canScrollForward) "向下滚动继续阅读 ↓" else "已到末尾",
                            modifier = Modifier.weight(1f), textAlign = TextAlign.Center,
                            style = PicoTheme.typography.bodyMedium, color = selection.ink,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        SmallButton("翻到末尾", state.canScrollForward) {
                            scope.launch { state.scrollToItem((state.layoutInfo.totalItemsCount - 1).coerceAtLeast(0),
                                state.layoutInfo.viewportSize.height.coerceAtLeast(0)) }
                        }
                    }
                }
            },
        ) {
            LazyColumn(Modifier.fillMaxSize().padding(end = OfficeDesign.inset), state = state,
                verticalArrangement = Arrangement.spacedBy(if (page == ReadingPage.SOURCE) 0.dp else OfficeDesign.gap)) {
                when {
                    indexOpen -> itemsIndexed(chapters) { number, (index, block) ->
                        val title = block.node as Heading
                        Row(Modifier.padding(start = (title.level - 1).coerceAtLeast(0).times(12).dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            SmallButton("前往 ${number + 1}") {
                                indexOpen = false
                                scope.launch { position.scrollToItem(index) }
                            }
                            Text(title.readingText(), style = PicoTheme.typography.bodyMediumMultiline)
                        }
                    }
                    page == ReadingPage.SOURCE -> {
                        item { Text("原始报告 · ${record.id}", style = PicoTheme.typography.bodySmall) }
                        items(record.content.lines()) { line ->
                            Text(line, fontFamily = FontFamily.Monospace, style = PicoTheme.typography.bodyMediumMultiline)
                        }
                    }
                    page == ReadingPage.EXPERIMENTS -> {
                        val groups = groupExperimentsByInterval(record.nativeExperiments)
                        item {
                            Text(
                                "原生实验台账 · ${record.nativeExperiments.size} 条 · ${groups.size} 组区间（摘要对照，非完整资金曲线；缺失夏普显式标「—」）",
                                color = PicoTheme.colorScheme.labelSecondary,
                                style = PicoTheme.typography.bodySmall,
                            )
                        }
                        for ((interval, rows) in groups) {
                            item(key = "perf-$interval") {
                                ExperimentPerformanceGroup(interval, rows)
                            }
                            item(key = "cost-$interval") {
                                ExperimentCostGroup(interval, rows)
                            }
                        }
                    }
                    documents == null -> item { Text("正在排版…") }
                    else -> {
                        if (page == ReadingPage.EVIDENCE) item {
                            Text("证据引用 · ${record.module} / ${record.id}", style = PicoTheme.typography.bodySmall)
                        }
                        items(blocks) { ReportParagraph(it) }
                        if (page == ReadingPage.EVIDENCE) {
                            items(record.evidence) { reference ->
                                Text(reference, style = PicoTheme.typography.bodyMediumMultiline)
                            }
                            item { related() }
                            // Preserve any separate source layers, including those not recognised by the client.
                            for ((label, body) in record.reportLayers) {
                                if (label == "技术证据" || body == brief || body == record.content) continue
                                item {
                                    var show by remember(label) { mutableStateOf(false) }
                                    SmallButton(if (show) "收起 $label" else label) { show = !show }
                                    if (show) Column(verticalArrangement = Arrangement.spacedBy(OfficeDesign.gap)) {
                                        remember(body) { parseReport(body) }.forEach { ReportParagraph(it) }
                                    }
                                }
                            }
                        } else if (blocks.isEmpty()) item {
                            Text(if (page == ReadingPage.BRIEF) "来源未提供单独简报。" else "来源未提供正文。")
                        }
                    }
                }
            }
            // Keep the scroll viewport and bookmark offsets stable. Leave the last line
            // fully visible at the end, including when a chapter or bookmark is restored.
            if (state.canScrollForward) {
                val fade = remember(fadeColor) {
                    Brush.verticalGradient(0f to fadeColor.copy(alpha = 0f), 0.85f to fadeColor, 1f to fadeColor)
                }
                Spacer(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(20.dp).background(fade))
            }
            ScrollIndicator(state = state)
        }
    }
}

/** Keep the original footer lane clear of text when the pager fits in the chapter row.
 * Measure both rows before laying out the list so an end bookmark is never clamped
 * by a taller first layout. Narrow windows and pages without chapters keep the footer. */
@Composable
private fun ReadingViewport(
    modifier: Modifier,
    chapterCount: Int,
    indexOpen: Boolean,
    toggleIndex: () -> Unit,
    pager: @Composable () -> Unit,
    content: @Composable BoxScope.() -> Unit,
) {
    Layout(modifier = modifier, content = {
        Box {
            if (chapterCount > 0) Text("阅读版 · $chapterCount 个章节",
                style = PicoTheme.typography.bodySmall, color = PicoTheme.colorScheme.labelSecondary)
        }
        Box {
            if (chapterCount > 0) SmallButton(if (indexOpen) "返回阅读" else "章节目录", onClick = toggleIndex)
        }
        Box { pager() }
        Box(content = content)
    }) { children, bounds ->
        val width = bounds.maxWidth
        val height = bounds.maxHeight
        val gap = OfficeDesign.gap.roundToPx()
        val loose = bounds.copy(minWidth = 0, minHeight = 0)
        val button = children[1].measure(loose)
        val label = children[0].measure(loose.copy(maxWidth = (width - button.width).coerceAtLeast(0)))
        val headerHeight = maxOf(button.height, label.height)
        val bodyTop = if (headerHeight > 0) headerHeight + gap else 0
        val bar = children[2].measure(loose.copy(maxHeight = (height - bodyTop).coerceAtLeast(0)))
        val footerHeight = if (bar.height > 0) bar.height + gap else 0
        val bodyHeight = (height - bodyTop - footerHeight).coerceAtLeast(0)
        val body = children[3].measure(bounds.copy(minHeight = bodyHeight, maxHeight = bodyHeight))
        val available = width - label.width - button.width
        val fitsInHeader = chapterCount > 0 && bar.height <= headerHeight && available >= bar.width + 2 * gap
        layout(width, height) {
            label.placeRelative(0, (headerHeight - label.height) / 2)
            button.placeRelative(width - button.width, (headerHeight - button.height) / 2)
            body.placeRelative(0, bodyTop)
            if (fitsInHeader) bar.placeRelative(label.width + (available - bar.width) / 2, (headerHeight - bar.height) / 2)
            else bar.placeRelative((width - bar.width) / 2, height - bar.height)
        }
    }
}

private fun Node.styledText(): AnnotatedString = buildAnnotatedString {
    fun appendNode(node: Node) {
        val style = when (node) {
            is StrongEmphasis -> SpanStyle(fontWeight = FontWeight.Bold)
            is Emphasis -> SpanStyle(fontStyle = FontStyle.Italic)
            is Code -> SpanStyle(fontFamily = FontFamily.Monospace, fontFeatureSettings = "tnum")
            is Link -> SpanStyle(textDecoration = TextDecoration.Underline)
            else -> null
        }
        if (style != null) pushStyle(style)
        if (node.firstChild == null) append(node.readingText())
        else generateSequence(node.firstChild) { it.next }.forEach(::appendNode)
        if (style != null) pop()
        node.referenceDestination()?.let { append(" ($it)") }
    }
    appendNode(this@styledText)
}

@Composable
private fun ReportParagraph(block: ReportBlock) {
    val node = block.node
    val colors = PicoTheme.colorScheme
    val typography = PicoTheme.typography
    val quote = if (block.quote) Modifier.background(colors.fillTertiary,
        RoundedCornerShape(OfficeDesign.corner)).padding(OfficeDesign.inset) else Modifier
    Row(Modifier.fillMaxWidth().padding(start = ((block.indent - 1).coerceAtLeast(0) * 16).dp).then(quote),
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (block.indent > 0) Text(block.marker.orEmpty(), modifier = Modifier.width(28.dp),
            color = colors.labelSecondary, style = typography.bodyLargeMultiline)
        when (node) {
            is ThematicBreak -> HorizontalDivider()
            is TableBlock -> ReportTable(node)
            is FencedCodeBlock, is IndentedCodeBlock -> Text(node.readingText(),
                modifier = Modifier.fillMaxWidth().background(colors.fillTertiary, RoundedCornerShape(OfficeDesign.corner))
                    .padding(OfficeDesign.inset), fontFamily = FontFamily.Monospace, style = typography.bodyMediumMultiline)
            is Heading -> Text(remember(node) { node.styledText() }, modifier = Modifier.semantics { heading() },
                style = when (node.level) {
                    1 -> typography.titleLarge
                    2 -> typography.titleMedium
                    else -> typography.titleSmall
                }, fontWeight = FontWeight.Bold)
            else -> Text(remember(node) { node.styledText() },
                style = typography.bodyLargeMultiline.copy(fontSize = 18.sp, lineHeight = 28.sp, fontFeatureSettings = "tnum"))
        }
    }
}

@Composable
private fun ReportTable(table: TableBlock) {
    val rows = remember(table) { table.reportRows().map { row -> row.map { it.styledText() } } }
    val widths = remember(rows) {
        rows.first().indices.map { col ->
            val units = rows.maxOf { row -> row[col].text.sumOf { if (it.code < 128) 1L else 2L } }
            (units * 8 + 24).coerceIn(128, 256).toInt().dp
        }
    }
    val scroll = rememberScrollState()
    val colors = PicoTheme.colorScheme
    Column(Modifier.fillMaxWidth()) {
        if (scroll.maxValue in 1 until Int.MAX_VALUE) {
            Text("${widths.size} 列 · 横向滚动查看", style = PicoTheme.typography.bodySmall, color = colors.labelSecondary)
        }
        Box(Modifier.fillMaxWidth()) {
            Column(Modifier.horizontalScroll(scroll).padding(bottom = 12.dp)) {
                for ((i, row) in rows.withIndex()) {
                    Row(Modifier.background(if (i == 0) colors.fillTertiary else if (i % 2 == 0)
                        colors.labelPrimary.copy(alpha = 0.045f) else Color.Transparent)) {
                        for ((j, value) in row.withIndex()) Text(value,
                            modifier = Modifier.width(widths[j]).padding(8.dp),
                            style = PicoTheme.typography.bodyMediumMultiline.copy(fontFeatureSettings = "tnum"),
                            fontWeight = if (i == 0) FontWeight.Bold else FontWeight.Normal)
                    }
                }
            }
            ScrollIndicator(state = scroll, orientation = Orientation.Horizontal)
        }
    }
}

@Composable
private fun ExperimentPerformanceGroup(interval: String, rows: List<NativeExperiment>) {
    val numberStyle = PicoTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum")
    val colors = PicoTheme.colorScheme
    Column(
        Modifier.fillMaxWidth().background(colors.fillTertiary, RoundedCornerShape(OfficeDesign.corner))
            .padding(OfficeDesign.inset),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text("区间 · $interval（${rows.size} 项实验 · 五项绩效对照）", style = PicoTheme.typography.titleSmall)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("实验 / 资产", Modifier.weight(1.5f), style = PicoTheme.typography.bodySmall, color = colors.labelSecondary)
            for (name in CRYPTO_BACKTEST_HIGHLIGHTS) {
                Text(name, Modifier.weight(1f), style = PicoTheme.typography.bodySmall, color = colors.labelSecondary)
            }
        }
        HorizontalDivider()
        for (item in rows) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(item.displayName, Modifier.weight(1.5f), style = numberStyle, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(item.netDisplay(), Modifier.weight(1f), style = numberStyle)
                Text(item.annualDisplay(), Modifier.weight(1f), style = numberStyle)
                Text(item.maxDdDisplay(), Modifier.weight(1f), style = numberStyle)
                Text(item.sharpeDisplay(), Modifier.weight(1f), style = numberStyle)
                Text(item.calmarDisplay(), Modifier.weight(1f), style = numberStyle)
            }
        }
    }
}

@Composable
private fun ExperimentCostGroup(interval: String, rows: List<NativeExperiment>) {
    val numberStyle = PicoTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum")
    val colors = PicoTheme.colorScheme
    Column(
        Modifier.fillMaxWidth().background(colors.fillTertiary, RoundedCornerShape(OfficeDesign.corner))
            .padding(OfficeDesign.inset),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text("区间 · $interval（独立实验成本表 · 分列不混加）", style = PicoTheme.typography.titleSmall)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("实验 / 资产", Modifier.weight(1.6f), style = PicoTheme.typography.bodySmall, color = colors.labelSecondary)
            Text("成交额", Modifier.weight(1f), style = PicoTheme.typography.bodySmall, color = colors.labelSecondary)
            Text("手续费", Modifier.weight(1f), style = PicoTheme.typography.bodySmall, color = colors.labelSecondary)
            Text("资金费", Modifier.weight(1f), style = PicoTheme.typography.bodySmall, color = colors.labelSecondary)
        }
        HorizontalDivider()
        for (item in rows) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(item.displayName, Modifier.weight(1.6f), style = numberStyle, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(item.turnoverDisplay(), Modifier.weight(1f), style = numberStyle)
                Text(item.feesDisplay(), Modifier.weight(1f), style = numberStyle)
                Text(item.fundingDisplay(), Modifier.weight(1f), style = numberStyle)
            }
        }
    }
}
