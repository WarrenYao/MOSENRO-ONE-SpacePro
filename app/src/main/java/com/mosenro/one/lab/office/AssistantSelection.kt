package com.mosenro.one.lab.office

import com.mosenro.one.lab.integration.AssetRecord
import com.mosenro.one.lab.integration.BridgeCatalog
import com.mosenro.one.lab.integration.BridgeResource
import com.mosenro.one.lab.integration.BridgeTask
import com.mosenro.one.lab.integration.kind
import com.mosenro.one.lab.integration.reference
import com.mosenro.one.lab.objects.ObjectKind
import com.mosenro.one.lab.objects.Provenance
import com.mosenro.one.lab.objects.ResourceRef
import com.mosenro.one.lab.objects.SpatialObject

/** Ephemeral bindings only. No transcript, reader, report body or credential is saved. */
internal data class AssistantTarget(
    val workspace: String, val issuer: String, val epoch: Int, val mode: DeskMode,
    val sources: List<BridgeResource>,
    val windows: Set<Pair<String, String?>> = emptySet(),
    val checkpoint: String? = null,
    val page: ResearchPage? = null,
    val ownerKey: String? = null,
)

/** A mounted report without a current grant still makes a pointing phrase ambiguous. */
internal fun BridgeCatalog.reportFor(issuer: String, ref: ResourceRef): BridgeResource? {
    val origin = if (isolated) Provenance.SIMULATED else Provenance.AUTHORIZED
    if (ref.issuer != issuer || ref.provenance != origin) return null
    return find(ref.module, ref.id, ref.version)?.takeIf { it.dailyReport && it.isolated == isolated }
}

/** A portable reference may omit its timestamp. It never provides the task or run itself. */
internal fun BridgeCatalog.detailFor(issuer: String, item: SpatialObject, record: AssetRecord?): BridgeResource? {
    if (item.closed || item.configPart != null || record == null || item.kind != record.kind()) return null
    if (item.kind != ObjectKind.TASK && item.kind != ObjectKind.BACKTEST) return null
    val ref = item.reference
    if (ref.copy(updatedAt = ref.updatedAt ?: record.updatedAt) != record.reference(issuer)) return null
    val source = find(ref.module, ref.id, ref.version) ?: return null
    if (source.isolated != isolated || !source.matchesAgenda(record)) return null
    if (item.kind == ObjectKind.TASK && (dailyTask(record.task) == null || record.task?.updatedAt != record.updatedAt)) return null
    if (item.kind == ObjectKind.BACKTEST && record.task != null) return null
    return source
}

/** A pinned excerpt is a view into an experiment, not a second grant or a full result window. */
internal class AssistantDetails(
    val whole: Map<BridgeResource, AssetRecord>,
    val excerpts: Map<BridgeResource, List<String>>,
    val pending: Int,
) {
    fun lines(): List<String> = buildList {
        for ((source, titles) in excerpts) for (title in titles) {
            add("已开$title · 所属回测 ${source.assetId} v${source.version}")
        }
        if (pending > 0) add("配置摘录待核验 · $pending 个窗口，请先读取已保存的版本。")
    }
}

internal fun BridgeCatalog.detailsFor(
    issuer: String, mounted: List<Pair<SpatialObject, AssetRecord?>>,
): AssistantDetails {
    val whole = linkedMapOf<BridgeResource, AssetRecord>()
    val excerpts = linkedMapOf<BridgeResource, MutableList<String>>()
    var pending = 0
    for ((item, record) in mounted) {
        if (item.closed) continue
        if (item.configPart == null) {
            if (record != null) detailFor(issuer, item, record)?.let { whole[it] = record }
            continue
        }
        val part = verifiedExcerpt(issuer, item, record)
        val source = record?.curveSource?.resource
        if (part == null || source == null) pending++
        else excerpts.getOrPut(source) { mutableListOf() }.add(part.title)
    }
    return AssistantDetails(whole, excerpts, pending)
}

internal data class AssistantSelection(
    val workspace: String, val issuer: String, val epoch: Int, val mode: DeskMode,
    val catalog: BridgeCatalog, val checkpoint: String?,
    val reports: Map<Pair<String, String?>, BridgeResource?>,
    val page: ResearchPage? = null,
    val ownerKey: String? = null,
) {
    fun strategyTarget(): AssistantTarget? {
        if (page?.view != ParameterView.POOL || (mode != DeskMode.BACKTEST && mode != DeskMode.STRATEGY)) return null
        val sources = DeskRuns(workspace, issuer, catalog).resolve(checkpoint)
        if (sources.isEmpty()) return null
        return AssistantTarget(workspace, issuer, epoch, mode, sources, checkpoint = checkpoint, page = page)
    }

    fun bind(turn: AssistantTurn, visibleTask: BridgeTask? = null): AssistantTurn {
        fun clarify(text: String) = AssistantTurn(OfficeIntent.UNKNOWN, model = turn.model, hint = text)
        if (turn.reference == AssistantReference.SELECTED_EMPLOYEE_TASK) {
            if (turn.model || mode != DeskMode.COMPANY || ownerKey == null) {
                return clarify("请先在企业管理中选中一位员工。")
            }
            val task = catalog.dailyTask(visibleTask)
                ?: return clarify("尚未核验当前 Office 任务，请先同步企业目录和任务。")
            val owner = catalog.dailyMembers(task).singleOrNull { it.key(workspace, issuer) == ownerKey }
            if (owner == null || owner.id.isBlank() || catalog.modules.count { it.id == owner.id } > 1) {
                return clarify("成员登记已变化或无法唯一核对，请重新选择员工。")
            }
            if (task.ownerId.isNullOrBlank()) return clarify("当前任务未提供负责人编号，无法确定员工归属。")
            if (task.ownerId != owner.id) return clarify("当前获准任务的负责人编号与这位员工不匹配。")
            val source = catalog.find("bridge002.office", task.id, task.revision.toString())
                ?.takeIf { it.id == task.id && it.isolated == catalog.isolated }
                ?: return clarify("任务来源或修订无法唯一核对，请重新同步。")
            if (source.updatedAt != null && !runCatching {
                    java.time.Instant.parse(source.updatedAt) == java.time.Instant.parse(task.updatedAt)
                }.getOrDefault(false)) return clarify("任务更新时间已变化，请重新同步。")
            return turn.copy(target = AssistantTarget(workspace, issuer, epoch, mode, listOf(source),
                checkpoint = com.mosenro.one.lab.integration.projectionDigest("employee-task",
                    task.dailyKey(workspace, issuer), task.updatedAt, task.ownerId), ownerKey = ownerKey))
        }
        if (turn.strategyQuestion != null) {
            val current = strategyTarget()?.takeUnless { turn.model }
                ?: return clarify("请在策略或回测中窗点「浏览主实验策略」，选中具体策略后再问。")
            return turn.copy(target = current)
        }
        if (turn.reference == AssistantReference.OPEN_REPORT) {
            val source = if (turn.intent == OfficeIntent.DRAFT && reports.isEmpty()) {
                // Preserve the prior Kotler draft shortcut only for one unambiguous grant.
                catalog.resources.singleOrNull { it.scope == "kotler" && it.isolated == catalog.isolated }
            } else reports.values.distinct().singleOrNull()
            if (source == null || !catalog.allows(source) || !source.dailyReport || source.isolated != catalog.isolated) {
                return clarify(when {
                    reports.isEmpty() -> "没有已打开的报告。请打开报告，或说出报告来源。"
                    null in reports.values -> "有报告窗口的授权或版本无法核实，请重新核对。"
                    else -> "打开了不同的报告，请指定科特勒或科研团队。"
                })
            }
            val intent = if (source.scope == "baw") OfficeIntent.ANTIGRAVITY else OfficeIntent.KOTLER
            if (turn.intent == OfficeIntent.DRAFT && intent != OfficeIntent.KOTLER) {
                return clarify("当前报告不是科特勒情报。请先核对委托来源。")
            }
            return turn.copy(intent = if (turn.intent == OfficeIntent.DRAFT) turn.intent else intent,
                target = AssistantTarget(workspace, issuer, epoch, mode, listOf(source), reports.keys.toSet()))
        }
        if (turn.intent != OfficeIntent.COMPARE) return turn
        val runs = DeskRuns(workspace, issuer, catalog)
        val key = checkpoint.takeIf { mode == DeskMode.STRATEGY || mode == DeskMode.BACKTEST }
        val pair = when {
            key != null -> runs.resolve(key)
            turn.reference == AssistantReference.SELECTED_RUNS -> emptyList()
            else -> runs.resources.takeIf { catalog.resources.count { it.scope == "rc" } == 2 }.orEmpty()
        }
        if (pair.size != 2) return clarify("请在策略或回测工作台选定主实验，再加入一份获准实验比较。")
        return turn.copy(target = AssistantTarget(workspace, issuer, epoch, mode, pair, checkpoint = key,
            page = page?.takeIf { key != null && it.view == ParameterView.POOL }))
    }
}

/** Never reassign an earlier question, even if the new target would also be authorized. */
internal fun AssistantTurn.matches(selection: AssistantSelection?, visibleTask: BridgeTask? = null) =
    target != null && selection?.bind(copy(target = null), visibleTask)?.target == target
