package com.mosenro.one.lab.integration

import androidx.compose.foundation.Canvas
import com.mosenro.one.lab.design.OfficeChoice
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import com.mosenro.one.lab.office.refreshOffice
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.mosenro.one.lab.objects.ObjectKind
import com.mosenro.one.lab.objects.Provenance
import com.mosenro.one.lab.objects.ResourceRef
import com.mosenro.one.lab.workspace.SmallButton
import com.mosenro.one.lab.workspace.WorkspaceStore
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.design.TextField
import com.pico.spatial.ui.platform.containers.LocalSpatialNavigator
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.Instant

internal class ReadonlyCache {
    private data class Key(val issuer: String, val module: String, val id: String, val version: String,
                           val provenance: Provenance)
    private val records = mutableStateMapOf<Key, AssetRecord>()
    fun preview(ref: ResourceRef): AssetRecord? {
        val issuer = ref.issuer ?: return null
        return records[Key(issuer, ref.module, ref.id, ref.version, ref.provenance)]
    }
    fun official(issuer: String, resource: BridgeResource): AssetRecord? =
        records[Key(issuer, resource.module, resource.assetId, resource.version,
            if (resource.isolated) Provenance.SIMULATED else Provenance.AUTHORIZED)]

    fun put(issuer: String, record: AssetRecord) {
        val ref = record.reference(issuer)
        records[Key(issuer, record.module, record.id, record.version, ref.provenance)] = record
    }
    fun dropAcceptance() {
        records.filterValues { it.type == AssetType.RC_RESULT }.keys.forEach { records.remove(it) }
    }
    fun keepAcceptance() {
        records.filterValues { it.type != AssetType.RC_RESULT }.keys.forEach { records.remove(it) }
    }
    fun clear() = records.clear()
}

@Composable
internal fun ReadonlyScreen(store: WorkspaceStore) {
    val enterprise = store.enterprise
    val navigator = LocalSpatialNavigator.current
    val scope = rememberCoroutineScope()
    var profile by remember { mutableStateOf(enterprise.profile) }
    var endpoint by remember { mutableStateOf(enterprise.endpoint) }
    var resource by remember { mutableStateOf("") }
    var version by remember { mutableStateOf("") }
    var credential by remember { mutableStateOf("") }
    var asset by remember(enterprise.access, store.objects, enterprise.modules, enterprise.authEpoch) { mutableStateOf<AssetRecord?>(null) }

    fun connect(): Boolean {
        val token = credential.ifBlank { null }
        credential = ""
        return enterprise.configure(endpoint, token, profile)
    }

    fun read(pointer: ResourcePointer, module: String? = null, open: Boolean = false) {
        val session = store.objects
        scope.launch {
            enterprise.read(pointer, module, isCurrent = { store.objects === session }) { record, issuer ->
                asset = record
                if (pointer.version == null) session.refreshFromGateway(record.reference(issuer), record.kind())
                if (open) navigator.openEnterpriseObject(store, record, issuer)
            }
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("企业只读连接", style = PicoTheme.typography.titleSmall)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (choice in GatewayProfile.entries) OfficeChoice(choice.label, profile == choice) {
                profile = choice
                credential = ""
            }
        }
        ReadField("获准 HTTPS 入口", endpoint) { endpoint = it }
        if (profile == GatewayProfile.DIRECTORY) TextField(
            value = credential, onValueChange = { credential = it },
            modifier = Modifier.fillMaxWidth().semantics { contentDescription = "会话凭证" },
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), singleLine = true,
            placeholder = { Text("会话凭证") },
        )
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            SmallButton("读取模块目录", !enterprise.refreshing) { if (connect()) scope.launch { enterprise.sync() } }
            SmallButton("重新连接", !enterprise.refreshing) {
                if (connect()) scope.launch {
                    if (enterprise.profile == GatewayProfile.BRIDGE) enterprise.refreshOffice(workday = true)
                    else enterprise.sync()
                }
            }
            SmallButton("断开会话", enterprise.access != null) { enterprise.disconnect() }
        }
        Text(enterprise.status, style = PicoTheme.typography.bodySmall)
        Text(enterprise.freshnessLabel, style = PicoTheme.typography.bodySmall)
        enterprise.receipt?.let { Text(it, style = PicoTheme.typography.bodySmall) }
        if (enterprise.profile == GatewayProfile.BRIDGE) {
            Text(enterprise.acceptanceLabel, style = PicoTheme.typography.bodySmall)
            if (enterprise.catalog?.eventsAvailable == true) Text(enterprise.eventsLabel, style = PicoTheme.typography.bodySmall)
            Text(enterprise.catalogLabel, style = PicoTheme.typography.bodySmall)
        } else enterprise.syncedAt?.let { Text("目录同步时间 · $it") }

        if (profile == GatewayProfile.BRIDGE) {
            if (enterprise.profile == profile && !enterprise.loadingAcceptance) enterprise.bridge?.let { payload ->
                BridgePreview(payload) {
                    if (enterprise.bridge !== payload || enterprise.loadingAcceptance || enterprise.acceptanceStale) return@BridgePreview
                    val issuer = enterprise.access?.issuer ?: return@BridgePreview
                    val record = payload.asset
                    store.readonly.put(issuer, record)
                    navigator.openEnterpriseObject(store, record, issuer)
                }
            }
            return@Column
        }
        if (enterprise.profile != profile) return@Column
        ReadField("资源编号", resource) { resource = it }
        ReadField("精确版本（可空）", version) { version = it }
        SmallButton("读取只读资源", !enterprise.busy && resource.isNotBlank()) {
            if (connect()) read(ResourcePointer(resource.trim(), version.trim().ifEmpty { null }, resource.trim()))
        }
        asset?.let { loaded ->
            ReadonlyPreview(loaded)
            SmallButton("建立本地引用", !enterprise.busy) {
                val issuer = enterprise.access?.issuer ?: return@SmallButton
                store.objects.importReference(loaded.kind(), loaded.title, loaded.reference(issuer))
            }
            SmallButton("打开完整对象", !enterprise.busy) {
                enterprise.access?.issuer?.let { navigator.openEnterpriseObject(store, loaded, it) }
            }
        }

        for (module in enterprise.modules) {
            Text("${module.title} · ${module.id}", style = PicoTheme.typography.titleSmall)
            if (module.web != null) SmallButton("打开网页 · ${module.title}") {
                val issuer = enterprise.access?.issuer ?: return@SmallButton
                navigator.openWindowContainer(ENTERPRISE_WEB, "${store.workspaceId}:$issuer:${module.id}",
                    enterpriseWindowArgs(issuer, module.id, store.workspaceId))
            }
            for (pointer in module.resources) SmallButton("打开 · ${pointer.title}", !enterprise.busy) {
                read(pointer, module.id, open = true)
            }
            if (module.tasksPath != null) {
                SmallButton("读取任务 · ${module.title}", !enterprise.busy) {
                    scope.launch { enterprise.loadTasks(module) }
                }
                enterprise.tasks[module.id]?.let { tasks ->
                    if (tasks.isEmpty()) Text("授权任务列表为空")
                    for (task in tasks) {
                        Text("${task.title} · ${task.id}")
                        Text("${task.state} · ${task.owner ?: "未提供负责人"} · ${task.dueAt ?: "未提供截止时间"}")
                        for (pointer in task.resources) SmallButton("任务成果 · ${pointer.title}", !enterprise.busy) {
                            read(pointer, open = true)
                        }
                    }
                }
            }
            if (module.eventsPath != null) {
                val events = enterprise.events[module.id]
                val unread = events?.count { enterprise.eventState(module.id, it.id) == null }
                SmallButton("同步消息 · ${module.title}" + (unread?.let { " · 未读 $it" } ?: ""), !enterprise.busy) {
                    scope.launch { enterprise.loadEvents(module) }
                }
                for (event in events.orEmpty()) {
                    val state = enterprise.eventState(module.id, event.id)
                    Text("${event.title} · ${event.occurredAt} · " + when (state) {
                        "read" -> "已读"
                        "later" -> "稍后处理"
                        else -> "未读"
                    })
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        SmallButton("确认并打开报告", !enterprise.busy) {
                            val visit = EventVisit(store, module.id, listOf(event.id)) {
                                module in enterprise.modules && event in enterprise.events[module.id].orEmpty()
                            }
                            scope.launch {
                                if (!visit.current()) return@launch
                                var report: AssetRecord? = null
                                enterprise.read(event.report, module.id, isCurrent = visit::current) { record, _ ->
                                    if (record.type == AssetType.REPORT) report = record
                                }
                                report?.let { visit.open(navigator, it) }
                            }
                        }
                        SmallButton("稍后处理", state != "later") { enterprise.mark(module.id, event.id, "later") }
                    }
                }
            }
        }
    }
}

internal fun AssetRecord.kind() = when (type) {
    AssetType.REPORT -> ObjectKind.REPORT
    AssetType.BACKTEST -> ObjectKind.BACKTEST
    AssetType.RC_RESULT -> ObjectKind.RC_RESULT
    AssetType.TASK -> ObjectKind.TASK
}

internal fun AssetRecord.reference(issuer: String) = ResourceRef(module, id, version,
    if (simulated) Provenance.SIMULATED else Provenance.AUTHORIZED, updatedAt, issuer)

@Composable
private fun ReadField(label: String, value: String, change: (String) -> Unit) {
    TextField(value, change, modifier = Modifier.fillMaxWidth().semantics { contentDescription = label },
        singleLine = true, placeholder = { Text(label) })
}

@Composable
internal fun ReadonlyPreview(record: AssetRecord, condensed: Boolean = false) {
    if (!condensed) {
        Text(record.title, style = PicoTheme.typography.titleSmall)
        Text("${if (record.simulated) "模拟来源" else "接口返回"} · ${record.module} / ${record.id}")
        Text("v${record.version} · ${record.updatedAt}")
    }
    record.strategyVersion?.let { Text("策略版本 · $it") }
    if (record.rangeStart != null || record.rangeEnd != null) {
        Text("数据区间 · ${record.rangeStart ?: "未提供"} – ${record.rangeEnd ?: "未提供"}")
    }
    if (record.type == AssetType.BACKTEST || record.type == AssetType.RC_RESULT) {
        if (record.metrics.isEmpty() && record.nativeMetrics.isEmpty()) Text("来源未提供绩效指标。")
        if (record.strategyVersion == null) Text("来源未提供策略版本。")
        if (record.rangeStart == null && record.rangeEnd == null) Text("来源未提供回测数据区间。")
    }
    val highlights = CRYPTO_BACKTEST_HIGHLIGHTS
    val metrics = record.metrics.mapValues { it.value.toString() } + record.nativeMetrics
    val hiddenInCondensed = highlights.toSet() + "年化收益/回撤比"
    for ((name, value) in metrics.entries.sortedBy { highlights.indexOf(it.key).takeIf { order -> order >= 0 } ?: highlights.size }) {
        if (condensed && name in hiddenInCondensed) continue
        Text("$name · $value", color = Color.White, modifier = Modifier.background(Color(0xFF203B39),
            androidx.compose.foundation.shape.RoundedCornerShape(8.dp)).padding(horizontal = 10.dp, vertical = 5.dp))
    }
    var expandedConfig by remember(record.id, record.version) { mutableStateOf(false) }
    if (record.curveSource != null) {
        SmallButton(if (expandedConfig) "收起原始策略配置" else "展开原始策略配置") { expandedConfig = !expandedConfig }
    }
    for ((name, value) in record.parameters) {
        if (record.curveSource == null || expandedConfig || name in setOf("框架版本", "数据版本", "正式运行")) {
            Text(if (record.type == AssetType.RC_RESULT) "$name · $value" else "参数 · $name · $value")
        }
    }
    if (record.points.size > 1) {
        val values = record.points.map { it.second }
        val low = values.min()
        val span = (values.max() - low).coerceAtLeast(1e-12)
        val dates = record.points.map { (label, _) ->
            runCatching { Instant.parse(label).epochSecond }.getOrNull()
                ?: runCatching { LocalDate.parse(label).toEpochDay() * 86400 }.getOrNull()
        }.filterNotNull()
        val dateMin = dates.minOrNull() ?: 0
        val dateSpan = (dates.maxOrNull() ?: 0) - dateMin
        fun horizontal(index: Int) = if (dates.size == values.size && dateSpan > 0) {
            (dates[index] - dateMin).toFloat() / dateSpan
        } else index.toFloat() / values.lastIndex
        Canvas(Modifier.fillMaxWidth().height(100.dp).background(Color(0xFF14211D))
            .semantics { contentDescription = "原始曲线 · ${values.size} 个样本" }) {
            for (i in 1 until values.size) {
                val previous = Offset(size.width * horizontal(i - 1),
                    size.height * (1 - (values[i - 1] - low) / span).toFloat())
                val current = Offset(size.width * horizontal(i),
                    size.height * (1 - (values[i] - low) / span).toFloat())
                drawLine(Color(0xFF96DEB1), previous, current, 2.dp.toPx())
            }
        }
        Text("${record.points.first().first} – ${record.points.last().first}")
    } else if (record.curveSource == null && (record.type == AssetType.BACKTEST || record.type == AssetType.RC_RESULT)) {
        Text("接口未提供可绘制的原始曲线。")
    }
    if (record.curveSource == null && (record.type == AssetType.BACKTEST || record.type == AssetType.RC_RESULT)) {
        Text("当前接入契约未提供原始回撤序列。")
    }
    if (record.type == AssetType.REPORT) {
        ReportReader(record, Modifier.fillMaxWidth().height(420.dp))
        return
    }
    if (record.summary.isNotBlank()) Text(record.summary)
    if (record.content.isNotBlank()) {
        var expanded by remember(record.id, record.version) { mutableStateOf(false) }
        SmallButton(if (expanded) "收起完整内容" else "展开完整内容") { expanded = !expanded }
        if (expanded) Text(record.content)
    }
    for ((label, body) in record.reportLayers) {
        var open by remember(record.id, label) { mutableStateOf(false) }
        SmallButton(label) { open = !open }
        if (open) Text(body)
    }
    for (reference in record.evidence) Text("证据引用 · $reference")
}


@Composable
private fun BridgePreview(payload: BridgeAcceptance, openResult: () -> Unit) {
    val sections = listOf("数据中心", "MOSENRO RC", "Office")
    var section by remember { mutableStateOf(1) }
    Text("Bridge 联合接口 · 可访问模块")
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for ((index, label) in sections.withIndex()) OfficeChoice(label, section == index) { section = index }
    }
    when (section) {
        0 -> BridgeDatasetList(payload.datasets)
        1 -> BridgeRcPreview(payload, openResult)
        2 -> BridgeTaskPreview(payload.task)
    }
}

@Composable
internal fun BridgeDatasetList(datasets: List<BridgeDataset>) {
    for (data in datasets) {
        Text(data.name, style = PicoTheme.typography.titleSmall)
        Text("${data.id} · ${data.market} · ${data.frequency} · ${data.offset}")
        Text("${data.version} · ${data.published}")
        Text("${data.start} – ${data.end} UTC")
        Text("${data.source} · 覆盖校验 ${if (data.verified) "通过" else "未确认"}")
    }
}

@Composable
internal fun BridgeRcPreview(payload: BridgeAcceptance, openResult: () -> Unit) {
    SmallButton("空间打开 ${payload.asset.id}", onClick = openResult)
    val run = payload.run
    Text("${run.id} · ${run.kind} · ${run.status} · ${run.count} 项结果")
    Text("${run.dataset} · ${run.framework}")
    Text("运行创建 · ${run.created}")
    Text("运行更新 · ${run.updated}")
    Text("${payload.asset.id} · v${payload.asset.version} · ${payload.asset.updatedAt}")
}

@Composable
internal fun BridgeTaskPreview(task: BridgeOfficeTask) {
    Text(task.id, style = PicoTheme.typography.titleSmall)
    Text("${task.project} · 修订 ${task.revision} · ${task.updated}")
    for (round in task.rounds) Text("第 ${round.number} 轮 · ${round.state} · ${round.created}")
    Text("当前授权仅包含标识、修订和轮次。")
}
