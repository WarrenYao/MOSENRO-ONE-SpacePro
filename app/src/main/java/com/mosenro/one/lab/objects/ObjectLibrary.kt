package com.mosenro.one.lab.objects

import com.mosenro.one.lab.design.OfficeNumbers
import com.mosenro.one.lab.design.ChoiceStrip
import com.mosenro.one.lab.office.ASSISTANT_MENU_ID
import com.mosenro.one.lab.office.dayBrief
import com.mosenro.one.lab.office.ConfigurationExcerpt
import com.mosenro.one.lab.office.dailyDisplayDirectory
import com.mosenro.one.lab.office.excerptReady
import com.mosenro.one.lab.office.verifiedExcerpt
import com.mosenro.one.lab.office.OfficeAction
import com.mosenro.one.lab.office.instanceKey
import com.mosenro.one.lab.office.readingKey
import com.mosenro.one.lab.office.OfficePage
import com.mosenro.one.lab.office.officeAction
import com.mosenro.one.lab.office.startResearchDraft
import com.mosenro.one.lab.integration.AssetType
import com.mosenro.one.lab.office.OfficeTaskDetails
import com.mosenro.one.lab.office.dailyTask
import com.mosenro.one.lab.integration.AssetRecord
import com.mosenro.one.lab.integration.ReportReader
import com.mosenro.one.lab.integration.cryptoHighlightPairs
import com.mosenro.one.lab.design.OfficeDesign
import com.mosenro.one.lab.design.OfficeMaterial
import com.mosenro.one.lab.design.OfficeSurface
import android.os.Bundle
import android.util.Log
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import com.mosenro.one.lab.office.matchesRun
import com.mosenro.one.lab.office.ComparisonColumns
import com.mosenro.one.lab.integration.EventDetail
import com.mosenro.one.lab.integration.reference
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalWithComputedDefaultOf
import androidx.compose.runtime.DisposableEffect
import com.mosenro.one.lab.workspace.isOffice
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.mosenro.one.lab.integration.ReadonlyScreen
import com.mosenro.one.lab.integration.CurveReader
import com.mosenro.one.lab.integration.OfficialCurveView
import com.mosenro.one.lab.integration.ReadonlyPreview
import com.mosenro.one.lab.integration.ResourcePointer
import com.mosenro.one.lab.integration.openEnterpriseObject
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import com.mosenro.one.lab.workspace.ChartPanel
import com.mosenro.one.lab.workspace.Panel
import com.mosenro.one.lab.workspace.Period
import com.mosenro.one.lab.workspace.Research
import com.mosenro.one.lab.workspace.SmallButton
import com.mosenro.one.lab.workspace.Subject
import com.mosenro.one.lab.workspace.WorkspaceStore
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.design.TextField
import com.pico.spatial.ui.platform.containers.LocalSpatialNavigator
import com.pico.spatial.ui.platform.containers.LocalWindowContainerParamsUpdater
import com.pico.spatial.ui.platform.containers.WindowContainerParamsUpdater
import java.time.LocalDate

internal const val OBJECT_LIBRARY = "BusinessObjectLibrary"
internal const val REPORT_FOCUS = "PortraitReport"
internal const val OBJECT_DETAIL = "BusinessObjectDetail"

private enum class LibraryPage(val label: String) {
    LIST("对象目录"), DETAILS("对象操作"), CREATE("新建对象"), DROP("选择投递目标"), CONNECT("企业只读");
}

@Composable
internal fun ObjectLibrary(store: WorkspaceStore) {
    val navigator = LocalSpatialNavigator.current
    val session = store.objects
    var page by remember(session) { mutableStateOf(LibraryPage.LIST) }
    val item = session.layout.objects.getValue(session.selected)
    val scroll = key(page) { rememberScrollState() }

    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("空间业务对象", style = PicoTheme.typography.titleMedium)
            SmallButton("关闭对象目录") { navigator.closeWindowContainer() }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (entry in LibraryPage.entries) SmallButton(entry.label, entry != page) { page = entry }
        }
        Text(session.status, style = PicoTheme.typography.bodySmall)
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(scroll),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            when (page) {
                LibraryPage.LIST -> ObjectSelection(store) { page = LibraryPage.DETAILS }
                LibraryPage.DETAILS -> ObjectActions(store, item) { page = LibraryPage.DROP }
                LibraryPage.CREATE -> CreateObjects(session) { page = LibraryPage.DETAILS }
                LibraryPage.DROP -> {
                    Text("投递对象 · ${item.displayName(store)}", style = PicoTheme.typography.titleSmall)
                    val relation = session.layout.relationships[item.id]
                    if (relation != null) Text("先取出该对象，再选择投递目标。")
                    else for (target in session.layout.objects.values) {
                        if (target.id == item.id || target.targetPolicy == null || !session.layout.visible(target.id)) continue
                        val match = ObjectRules.evaluate(session.layout, item.id, target.id)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            SmallButton("投递到 ${target.displayName(store)}", session.grabbed == null) { session.transfer(item.id, target.id) }
                            Text(match.rejection ?: match.policy?.action?.label.orEmpty())
                        }
                    }
                }
                LibraryPage.CONNECT -> ReadonlyScreen(store)
            }
        }
    }
}

@Composable
private fun ObjectSelection(store: WorkspaceStore, open: () -> Unit) {
    val session = store.objects
    for (item in session.layout.objects.values) {
        val relation = session.layout.relationships[item.id]
        val label = when {
            relation?.action == DropAction.IGNORE -> "已忽略"
            relation != null -> "在 ${session.layout.objects.getValue(relation.parent).displayName(store)} 内"
            item.closed -> "已关闭"
            item.kind == ObjectKind.REPORT && item.reference.issuer != null -> "报告引用"
            else -> item.kind.title
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            SmallButton("选择 ${item.displayName(store)}") { session.select(item.id); open() }
            Text(item.stock?.let { "${it.intervalLabel} · $label" } ?: label, style = PicoTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun CreateObjects(session: ObjectSession, done: () -> Unit) {
    var name by remember { mutableStateOf("") }
    var ticker by remember { mutableStateOf("600519.SH") }
    var days by remember { mutableStateOf(30) }
    Text("创建模拟股票", style = PicoTheme.typography.titleSmall)
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for (code in listOf("600519.SH", "000858.SZ", "300750.SZ")) {
            SmallButton("选标的 $code", ticker != code) { ticker = code }
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for (period in Period.entries) SmallButton("选周期 ${period.label}", days != period.days) { days = period.days }
    }
    SmallButton("创建模拟股票 ${ticker}") { if (session.createStock(ticker, days) != null) done() }
    Text("文件夹与自定义联动组", style = PicoTheme.typography.titleSmall)
    TextField(
        value = name, onValueChange = { name = it },
        modifier = Modifier.fillMaxWidth().semantics { contentDescription = "新对象名称" },
        singleLine = true, placeholder = { Text("输入名称") },
    )
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        SmallButton("创建文件夹") { if (session.createLocal(ObjectKind.FOLDER, name) != null) done() }
        SmallButton("创建联动组") { if (session.createLocal(ObjectKind.GROUP, name) != null) done() }
    }
    SmallButton("创建模拟回测") {
        if (session.importReference(ObjectKind.BACKTEST, "模拟回测结果",
                ResourceRef("research.fixture", "P02-SIM-BACKTEST", "1", Provenance.SIMULATED)) != null) done()
    }
}

@Composable
private fun ObjectActions(store: WorkspaceStore, item: SpatialObject, chooseTarget: () -> Unit) {
    val session = store.objects
    val layout = session.layout
    val navigator = LocalSpatialNavigator.current
    val parent = layout.relationships[item.id]
    val children = layout.children(item.id)
    val label = item.referenceLabel(store)
    Text("当前 · ${label.name}", style = PicoTheme.typography.titleMedium)
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        SmallButton("独立打开") {
            if (item.closed) session.close(item.id, false)
            val workspaceId = store.workspaceId
            navigator.openWindowContainer(OBJECT_DETAIL, "$workspaceId:${item.id}", Bundle().apply {
                putString("object", item.id)
                putString("workspace", workspaceId)
            })
        }
        if (item.id != ObjectKind.BIN.name) SmallButton(if (item.closed) "恢复到工作区" else "关闭对象引用") {
            session.close(item.id, !item.closed)
        }
        SmallButton(if (item.favorite) "取消收藏" else "收藏引用") { session.favorite(item.id) }
        SmallButton("投递此对象", layout.visible(item.id), chooseTarget)
    }
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        SmallButton("撤销对象变更", session.canUndo) { session.undoDrop() }
        SmallButton("重做对象变更", session.canRedo) { session.redoDrop() }
        SmallButton(if (item.showRelations) "隐藏关系" else "展开关系") { session.toggleRelations(item.id) }
    }
    if (item.showRelations) {
        if (label.verified) {
            Text("来源 · ${item.reference.module} / ${item.reference.id} · v${item.reference.version}")
            Text("权限 · ${item.permission} · ${item.sync.label}")
        }
        parent?.let { Text("归属 · ${layout.objects.getValue(it.parent).displayName(store)}") }
    }
    if (parent != null) {
        val ignored = parent.action == DropAction.IGNORE
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            SmallButton(if (ignored) "恢复此忽略对象" else "取出此对象") { session.extract(item.id, true) }
            SmallButton("取出并取消收藏") { session.extract(item.id, false) }
        }
    }
    if (item.kind == ObjectKind.FOLDER) {
        var name by remember(item.id, item.title) { mutableStateOf(item.title) }
        TextField(name, { name = it }, modifier = Modifier.fillMaxWidth().semantics { contentDescription = "文件夹名称" },
            singleLine = true)
        SmallButton("保存文件夹名称") { session.rename(item.id, name) }
    }
    if (item.kind == ObjectKind.BIN || item.kind == ObjectKind.FOLDER || item.kind == ObjectKind.GROUP) {
        Text("内容 · ${children.size} 项", style = PicoTheme.typography.titleSmall)
        for (id in children) {
            val child = layout.objects.getValue(id)
            val conditions = child.stock?.let { " · ${it.intervalLabel} · ${it.range}" }.orEmpty()
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                SmallButton("查看成员 ${child.displayName(store)}") { session.select(id) }
                Text(conditions, style = PicoTheme.typography.bodySmall)
            }
        }
    }
    if (item.isAssetGroup && layout.visible(item.id)) {
        SmallButton("拆分组合", children.isNotEmpty()) { session.split(item.id) }
    }
    if (item.mode != null) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (mode in LinkMode.entries) SmallButton(mode.label, item.mode != mode) { session.mode(item.id, mode) }
            SmallButton("拆分组合", children.isNotEmpty()) { session.split(item.id) }
        }
    }
    if (item.stock != null) StockConditions(session, item)
    if (item.reference.provenance != Provenance.LOCAL && item.configPart == null) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            SmallButton(if (item.sync == SyncMode.LOCKED) "解除版本锁定" else "锁定显示版本") { session.toggleSync(item.id) }
            if (item.reference.module == "research.fixture" && item.stock != null) {
                SmallButton("更新模拟来源") { session.refreshSimulatedSource(item.id) }
            }
        }
        if (label.verified) Text("${item.reference.provenance.label} · ${item.sync.label} · v${item.reference.version}")
        else Text(label.detail)
    }
}

@Composable
private fun StockConditions(session: ObjectSession, item: SpatialObject) {
    val stock = requireNotNull(item.stock)
    var start by remember(item.id, stock.range) { mutableStateOf(stock.range.start.toString()) }
    var end by remember(item.id, stock.range) { mutableStateOf(stock.range.end.toString()) }
    var invalid by remember(item.id, stock.range) { mutableStateOf(false) }
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for (period in Period.entries) SmallButton("周期 ${period.label}", stock.days != period.days) {
            session.analysis(item.id, stock.copy(days = period.days))
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        TextField(start, { start = it }, modifier = Modifier.weight(1f).semantics { contentDescription = "起始日期" },
            singleLine = true)
        TextField(end, { end = it }, modifier = Modifier.weight(1f).semantics { contentDescription = "结束日期" },
            singleLine = true)
    }
    SmallButton("应用日期区间") {
        val range = runCatching { AnalysisRange(LocalDate.parse(start), LocalDate.parse(end)) }.getOrNull()
        invalid = range == null
        if (range != null) session.analysis(item.id, stock.copy(range = range))
    }
    if (invalid) Text("请使用 YYYY-MM-DD，并确认结束日期不早于起始日期。")
}

// PICO throws on lookup when a host does not supply this window-local capability.
private val LocalReportUpdater = compositionLocalWithComputedDefaultOf<WindowContainerParamsUpdater?> {
    try {
        LocalWindowContainerParamsUpdater.currentValue
    } catch (_: IllegalStateException) {
        null
    } catch (_: LinkageError) {
        null
    }
}

// A valid run in the cache does not, by itself, verify an excerpt or authorise its chart.
@Composable
private fun verifiedPreview(store: WorkspaceStore, item: SpatialObject, cached: AssetRecord?): AssetRecord? {
    if (cached == null || item.configPart == null) return cached
    val directory = store.enterprise.dailyDisplayDirectory() ?: return null
    val issuer = store.enterprise.access?.issuer ?: return null
    return remember(directory, issuer, item, cached) {
        cached.takeIf { directory.verifiedExcerpt(issuer, item, it) != null }
    }
}

private fun SpatialObject.chartTitle(label: ReferenceLabel) =
    if (configPart == null) label.reportHeading
    else if (label.verified) "所属回测 · ${reference.id} · v${reference.version}"
    else "所属回测 · 待核验"

@Composable
internal fun ObjectDetail(store: WorkspaceStore, id: String?, workspaceId: String?, portrait: Boolean = false) {
    val navigator = LocalSpatialNavigator.current
    if (workspaceId != store.workspaceId) {
        LaunchedEffect(workspaceId, store.workspaceId) { navigator.closeWindowContainer() }
        return
    }
    val session = store.objects
    val item = id?.let { session.layout.objects[it] }
    val scope = rememberCoroutineScope()
    val surface = when (item?.kind) {
        ObjectKind.RC_RESULT, ObjectKind.BACKTEST, ObjectKind.STOCK -> OfficeSurface.RESEARCH
        else -> OfficeSurface.REPORT
    }
    val directory = store.enterprise.catalog?.takeIf { store.enterprise.directoryCurrent }
    if (item?.reference?.withdrawnRun(store.enterprise.access?.issuer, directory, false) == true) {
        LaunchedEffect(workspaceId, id, directory) {
            store.enterprise.detailComparisons.close(workspaceId to id)
            navigator.closeWindowContainer()
        }
        return
    }
    val label = item?.referenceLabel(store)
    val cached = item?.reference?.let { if (label?.verified == true) store.readonly.preview(it) else null }
    val preview = item?.let { verifiedPreview(store, it, cached) }
    val task = preview?.task?.takeIf { item?.kind == ObjectKind.TASK && preview.type == AssetType.TASK }
        ?.let { store.enterprise.dailyDisplayDirectory()?.dailyTask(it) }
    val detailScroll = rememberScrollState()
    val chart = preview?.curveSource?.takeIf {
        item?.configPart == null || it.allowedBy(store.enterprise.dailyDisplayDirectory())
    }
    val report = preview?.takeIf { it.type == AssetType.REPORT }
    // OBJECT_DETAIL also hosts tasks and experiments. Change only this report's
    // own backing and restore the default when its verified content goes away.
    if (!portrait && item?.kind == ObjectKind.REPORT) {
        val updater = LocalReportUpdater.current
        val isReport = report != null
        LaunchedEffect(updater, isReport) {
            val outcome = try {
                when (updater?.toggleMaterialBackground(show = !isReport)) {
                    null -> "unavailable"
                    is WindowContainerParamsUpdater.UpdateResult.Success -> "applied"
                    else -> "rejected"
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                "failed"
            } catch (_: LinkageError) {
                "unsupported"
            }
            Log.i("ReportMaterial", "detail backing=${!isReport} result=$outcome")
        }
    }
    var actions by remember(item?.id) { mutableStateOf(false) }
    var chartFocus by remember(item?.id, chart) { mutableStateOf(false) }
    val sync = store.enterprise
    val book = sync.dailyDisplayDirectory()
    val issuer = sync.access?.issuer
    val detailKey = workspaceId to id
    val peer = sync.detailComparisons.peer(detailKey, chart?.resource)
    val peers = if (issuer != null && chart != null && book != null && chart.allowedBy(book) &&
        preview != null && chart.resource.matchesRun(preview)) book.resources.filter { run ->
        run != chart.resource && run.scope == "rc" && store.readonly.official(issuer, run)?.let {
            run.matchesRun(it) && it.curveSource?.allowedBy(book) == true
        } == true
    } else emptyList()
    val second = peer?.takeIf { it in peers }?.let { store.readonly.official(requireNotNull(issuer), it) }
    // Register the original only while its content is on screen. A chart, comparison,
    // chapter picker or asynchronous report placeholder cannot acknowledge a visit.
    val original: @Composable () -> Unit = {
        if (!portrait && item != null && preview != null && issuer != null) {
            val target = EventDetail(store.workspaceId, item.id, preview.reference(issuer))
            LaunchedEffect(target, sync.authEpoch, preview) {
                val token = Any()
                androidx.compose.runtime.withFrameNanos { }
                sync.renderedDetails[target] = token
                try {
                    kotlinx.coroutines.awaitCancellation()
                } finally {
                    if (sync.renderedDetails[target] === token) sync.renderedDetails.remove(target)
                }
            }
        }
    }
    val chartTag = "$workspaceId:$id"
    val sideOpen = store.officeBreak.chartVisible(chartTag)
    OfficeMaterial(store.design, surface) {
        Column(Modifier.fillMaxSize().padding(OfficeDesign.inset), verticalArrangement = Arrangement.spacedBy(OfficeDesign.gap)) {
            ChoiceStrip {
                SmallButton(if (portrait) "关闭竖屏阅读" else "关闭详情窗口") {
                    if (!portrait) sync.detailComparisons.close(detailKey)
                    navigator.closeWindowContainer()
                }
                if (item != null) SmallButton(if (actions) "收起对象工具" else "对象工具") { actions = !actions }
                if (sideOpen) SmallButton("收起侧图") {
                    navigator.closeWindowContainer(OFFICIAL_CHART, chartTag)
                }
                if (peer != null) SmallButton("返回回测详情") { sync.detailComparisons.close(detailKey) }
                else if (chart != null) {
                    for (other in peers) SmallButton("比较 · ${other.assetId} v${other.version}") {
                        sync.detailComparisons.select(detailKey, chart.resource, other)
                    }
                    SmallButton(if (chartFocus) "返回详情" else "正面看图") { chartFocus = !chartFocus }
                    val unread = dayBrief(store).unread
                    SmallButton(if (unread == null || unread == 0) "智能光球菜单" else "光球 · 消息未读 $unread 条") {
                        navigator.openWindowContainer(ASSISTANT_MENU_ID, "assistant")
                    }
                }
                if (item?.kind == ObjectKind.REPORT && item.reference.issuer != null) {
                    if (report != null && !portrait) SmallButton("竖屏阅读") {
                        navigator.openWindowContainer(REPORT_FOCUS, "$workspaceId:${item.id}", Bundle().apply {
                            putString("object", item.id)
                            putString("workspace", workspaceId)
                        })
                    }
                    if (report != null && store.activeEnvironment.isOffice) {
                        val owner = remember(session, item.id) { Any() }
                        val desk = store.desk
                        DisposableEffect(owner) {
                            onDispose { if (desk.readingFocus === owner) desk.readingFocus = null }
                        }
                        val quiet = desk.readingFocus != null
                        SmallButton(if (quiet) "还原桌面物品" else "暂隐桌面物品",
                            quiet || session.grabbed == null && !desk.restoring && !store.arranging) {
                            if (desk.readingFocus != null) desk.readingFocus = null
                            else if (session.grabbed == null && !desk.restoring && !store.arranging) desk.readingFocus = owner
                        }
                    }
                    val ref = item.reference
                    val source = store.enterprise.catalog?.find(ref.module, ref.id, ref.version)
                    if (actions && report != null && source?.scope == "kotler" && store.enterprise.access?.issuer == ref.issuer) {
                        SmallButton("研究委托草稿") {
                            startResearchDraft(store, source)
                            navigator.officeAction(store, OfficeAction.Open(OfficePage.TASKS))
                            navigator.closeWindowContainer()
                        }
                    }
                }
                if (item != null && item.kind in setOf(ObjectKind.REPORT, ObjectKind.TASK, ObjectKind.BACKTEST) && item.reference.issuer != null) {
                    ReferenceQuickAction(session, item)
                }
            }
            if (item?.reference?.issuer != null) {
                if (item.configPart != null) {
                    // The active detail may be directly in front of the desk's own notice.
                    store.desk.excerptFeedback(store)?.let {
                        Text(it, style = PicoTheme.typography.bodyMediumMultiline)
                    }
                }
                if (item.configPart != null && preview != null) {
                    val relation = session.layout.relationships[item.id]
                    val location = when (relation?.action) {
                        DropAction.IGNORE -> "本地已忽略"
                        DropAction.CONTAIN -> "已收纳 · " + session.layout.objects[relation.parent]?.displayName(store).orEmpty()
                        else -> "本地桌面"
                    }
                    Text("$location    ·    ${store.enterprise.freshnessLabel}", style = PicoTheme.typography.bodySmall)
                } else if ((report == null && task == null) || actions || !store.enterprise.directoryCurrent) Text(store.enterprise.freshnessLabel)
                else {
                    val parent = session.layout.relationships[item.id]?.parent
                    val place = parent?.let { session.layout.objects[it] }?.displayName(store)
                    Text(if (place != null) "已收纳 · $place" else if (task != null) "Office · 只读修订" else "工作区 · 只读报告",
                        style = PicoTheme.typography.bodySmall)
                }
            }
            if (peer != null && preview != null) {
                if (second == null) Text("比较版本或权限已变化，请返回并重新核对。")
                else Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                    ComparisonColumns(store, listOf(preview, second))
                }
            } else if (chartFocus && chart != null && label != null && item != null) {
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(item.chartTitle(label), style = PicoTheme.typography.titleMedium)
                    OfficialCurveView(store.enterprise, chart, expanded = true)
                }
            } else if (report != null && item != null) {
                val readingKey = remember(workspaceId, item.id, item.reference, portrait, report) {
                    readingKey(instanceKey(store.workspaceId, item.id, item.reference), portrait, report)
                }
                ReportReader(report, Modifier.fillMaxWidth().weight(1f),
                    "v${item.reference.version} · ${item.sync.label} · ${item.reference.provenance.label}",
                    desk = store.desk, instance = readingKey, onReadable = original) {
                    RelatedAssets(store, item, report)
                }
            } else Column(Modifier.weight(1f).verticalScroll(detailScroll),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (item == null || label == null) {
                    Text("当前工作区中已无此对象引用。")
                    return@Column
                }
                val ref = item.reference
                if (item.configPart != null && preview == null && cached != null) {
                    Text(if (item.closed) "请先恢复到工作区，再核对配置摘录。"
                        else "配置摘录未通过原版本和策略池核验，请重新连接并核对来源。")
                    return@Column
                }
                val heading = if (ref.issuer != null && preview == null) "已保存引用 · 等待核验" else label.name
                Text(heading, style = PicoTheme.typography.titleMedium)
                if (label.verified) {
                    Text("${ref.provenance.label} · ${ref.module} / ${ref.id} · v${ref.version} · ${item.sync.label}",
                        style = PicoTheme.typography.bodySmall)
                    ref.updatedAt?.let { Text("来源更新时间 · $it", style = PicoTheme.typography.bodySmall) }
                }
                if (item.reference.issuer != null) {
                    val enterprise = store.enterprise
                    val reader = enterprise.access?.takeIf { it.isActive && !enterprise.authDenied && it.issuer == ref.issuer }
                    val record = preview
                    if (item.kind == ObjectKind.TASK && task != null) {
                        original()
                        val focus = enterprise.executionFocus
                        val delivery = focus?.delivery(store.workspaceId, item.id, requireNotNull(record))
                        if (focus != null && delivery != null) {
                            Text("本条消息关联的执行 · ${task.owner ?: "负责人未提供"}", style = PicoTheme.typography.titleSmall)
                            Text(delivery, style = PicoTheme.typography.bodyMediumMultiline)
                            LaunchedEffect(focus) {
                                detailScroll.scrollTo(0)
                                androidx.compose.runtime.withFrameNanos { }
                                focus.displayed = true
                            }
                            DisposableEffect(focus) {
                                onDispose {
                                    focus.displayed = false
                                    if (enterprise.executionFocus === focus) enterprise.executionFocus = null
                                }
                            }
                        }
                        OfficeTaskDetails(store, task, ref.issuer, embedded = false)
                    } else if (record != null && record.type != AssetType.TASK && item.kind != ObjectKind.TASK) {
                        if (item.configPart != null) {
                            ConfigurationExcerpt(record, ref.issuer, item.configPart)
                            var full by remember(item.id, record) { mutableStateOf(false) }
                            SmallButton(if (full) "收起所属回测" else "查看所属回测") { full = !full }
                            if (!full) return@Column
                            Text("所属回测 · ${record.id} · v${record.version}", style = PicoTheme.typography.titleSmall)
                        }
                        if (record.type != AssetType.REPORT) {
                            if (record.type == AssetType.BACKTEST) {
                                original()
                                Text("RUN · ${record.parameters["正式运行"] ?: "未提供"}")
                                Text("UTC · ${record.rangeStart ?: "未提供"} — ${record.rangeEnd ?: "未提供"}")
                            }
                            val metrics = record.cryptoHighlightPairs()
                            val colors = metrics.filter { (name, _) -> name == "年化收益" || name == "最大回撤" }
                                .mapNotNull { (name, value) ->
                                    val number = value.removeSuffix("%").toDoubleOrNull()
                                    if (number == null || !number.isFinite() || number == 0.0) null
                                    else name to if ((number > 0) == store.design.redForGains) OfficeDesign.coral else OfficeDesign.mint
                                }.toMap()
                            OfficeNumbers(metrics, colors)
                            chart?.let { OfficialCurveView(enterprise, it) }
                            if (item.configPart != null && chart == null) Text("当前授权不包含所属回测曲线。")
                        }
                        ReadonlyPreview(record, condensed = true)
                        RelatedAssets(store, item, record)
                    } else {
                        Text("已保存来源引用。请连接同一来源以读取已保存版本。")
                        SmallButton("读取已保存的版本", !enterprise.busy && reader != null) {
                            scope.launch {
                                if (ref.module.startsWith("bridge002.")) {
                                    if (reader == null || reader !== enterprise.access || store.objects !== session) return@launch
                                    if (!enterprise.directoryCurrent || enterprise.catalog == null) enterprise.syncBridge002()
                                    if (!enterprise.directoryCurrent || reader !== enterprise.access || store.objects !== session) return@launch
                                    val official = enterprise.catalog?.find(ref.module, ref.id, ref.version) ?: return@launch
                                    if ((item.kind == ObjectKind.TASK) != (official.scope == "office")) return@launch
                                    enterprise.readOfficial(official, { store.objects === session && reader === enterprise.access })
                                } else {
                                    enterprise.read(ResourcePointer(ref.id, ref.version, item.title), ref.module, reader,
                                        { store.objects === session }) { _, _ -> }
                                }
                            }
                        }
                        if (label.verified) Text(enterprise.status)
                        if (ref.module.startsWith("bridge002.") && enterprise.directoryCurrent &&
                            enterprise.catalog?.find(ref.module, ref.id, ref.version) == null)
                            Text("原版本已变化或不在授权内，未替换保存的引用。")
                    }
                } else if (item.reference.provenance == Provenance.SIMULATED) {
                    val stock = item.stock
                    val research = if (stock == null) store.state.research(Panel.B) else {
                        val subject = Subject.entries[Math.floorMod(stock.ticker.hashCode(), Subject.entries.size)]
                        Research(subject, Period.entries.first { it.days == stock.days })
                    }
                    ChartPanel(research)
                }
                for (child in session.layout.children(item.id)) Text(session.layout.objects.getValue(child).displayName(store))
            }
            // In-flow actions reserve height. A floating toolbar hid curve captions in the shorter viewport.
            if (actions && item != null) ChoiceStrip {
                if (item.kind in setOf(ObjectKind.REPORT, ObjectKind.TASK, ObjectKind.BACKTEST) && item.reference.issuer != null) {
                    if (item.configPart == null) SmallButton(if (item.sync == SyncMode.LOCKED) "解除版本锁定" else "锁定显示版本",
                        session.grabbed == null) { session.toggleSync(item.id) }
                    if (item.configPart != null) Text("配置摘录 · 版本锁定")
                    if (session.layout.visible(item.id)) SmallButton("本地忽略", session.grabbed == null) {
                        session.transfer(item.id, ObjectKind.BIN.name)
                    }
                }
                if (chart != null && !sideOpen) SmallButton("提取独立图表") {
                    if (item.configPart != null && (store.objects !== session ||
                            !store.excerptReady(item, requireCurve = true))) return@SmallButton
                    store.desk.openChart(navigator, "${store.workspaceId}:${item.id}",
                        android.os.Bundle().apply {
                            putString("object", item.id)
                            putString("workspace", store.workspaceId)
                            putBoolean("startsLeft", com.mosenro.one.lab.office.chartStartsLeft(
                                store.office.pose, store.office.follow, store.office.hidden))
                        })
                }
                SmallButton("在对象目录中定位") {
                    session.select(item.id)
                    navigator.openWindowContainer(OBJECT_LIBRARY, "library")
                }
            }
        }
    }
}

@Composable
private fun RelatedAssets(store: WorkspaceStore, item: SpatialObject, record: AssetRecord) {
    val enterprise = store.enterprise
    val session = store.objects
    val reader = enterprise.access?.takeIf { it.issuer == item.reference.issuer }
    val scope = rememberCoroutineScope()
    val navigator = LocalSpatialNavigator.current
    for (pointer in record.related) SmallButton("关联资源 · ${pointer.title}", !enterprise.busy && reader != null) {
        scope.launch {
            enterprise.read(pointer, exactSource = reader, isCurrent = { store.objects === session }) { asset, issuer ->
                navigator.openEnterpriseObject(store, asset, issuer)
            }
        }
    }
}

@Composable
private fun ReferenceQuickAction(session: ObjectSession, item: SpatialObject) {
    val layout = session.layout
    val parent = layout.relationships[item.id]
    val idle = session.grabbed == null
    val folder = layout.objects.values.firstOrNull { it.kind == ObjectKind.FOLDER && layout.visible(it.id) }
    when {
        parent != null -> SmallButton(if (parent.action == DropAction.IGNORE) "恢复此忽略对象" else "取出引用", idle) {
            session.extract(item.id, keepFavorite = true)
        }
        item.closed -> SmallButton("恢复到工作区", idle) { session.close(item.id, false) }
        folder != null -> {
            val name = folder.title.take(10) + if (folder.title.length > 10) "…" else ""
            SmallButton("收纳到$name", idle) { session.transfer(item.id, folder.id) }
        }
    }
}

internal const val OFFICIAL_CHART = "OfficialResearchChart"

@Composable
internal fun OfficialResearchChart(store: WorkspaceStore, id: String?, workspaceId: String?, startsLeft: Boolean) {
    val navigator = LocalSpatialNavigator.current
    val item = id?.let { store.objects.layout.objects[it] }
    if (workspaceId != store.workspaceId || item == null || item.closed) {
        LaunchedEffect(workspaceId, item) { navigator.closeWindowContainer() }
        return
    }
    val directory = store.enterprise.catalog?.takeIf { store.enterprise.directoryCurrent }
    if (item.reference.withdrawnRun(store.enterprise.access?.issuer, directory, true) == true) {
        LaunchedEffect(workspaceId, id, directory) {
            store.enterprise.detailComparisons.close(workspaceId to id)
            navigator.closeWindowContainer()
        }
        return
    }
    val label = item.referenceLabel(store)
    val cached = if (label.verified) store.readonly.preview(item.reference) else null
    val source = verifiedPreview(store, item, cached)?.curveSource
    OfficeMaterial(store.design, OfficeSurface.RESEARCH) {
        Column(
            Modifier.fillMaxSize().padding(OfficeDesign.inset),
            verticalArrangement = Arrangement.spacedBy(OfficeDesign.gap),
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                // Keep the close action on the inner edge even if a side window extends past the viewport.
                if (!startsLeft) SmallButton("关闭独立图表") { navigator.closeWindowContainer() }
                Text(if (item.configPart != null && source == null) "所属回测 · 待核验" else item.chartTitle(label),
                    Modifier.weight(1f),
                    style = PicoTheme.typography.titleSmall, maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                if (startsLeft) SmallButton("关闭独立图表") { navigator.closeWindowContainer() }
            }
            Text(store.enterprise.freshnessLabel)
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                if (item.configPart != null && source == null) Text("请先在摘录详情核验原版本与策略池。")
                else if (item.configPart != null && source?.allowedBy(store.enterprise.dailyDisplayDirectory()) != true)
                    Text("当前授权不包含所属回测曲线。")
                else if (source == null) Text("请先通过正式连接读取该版本。")
                else {
                    val reader = CurveReader(store.workspaceId, item.id)
                    key(store.desk.chartRevision(reader)) {
                        OfficialCurveView(store.enterprise, source, reader = reader)
                    }
                }
            }
        }
    }
}
