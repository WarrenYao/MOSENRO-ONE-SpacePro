package com.mosenro.one.lab.office

import com.mosenro.one.lab.integration.AssetRecord
import com.mosenro.one.lab.integration.AssetType
import com.mosenro.one.lab.integration.BridgeCatalog
import com.mosenro.one.lab.integration.BridgeResource
import com.mosenro.one.lab.integration.BridgeTask
import com.mosenro.one.lab.integration.EventVisit
import com.mosenro.one.lab.integration.projectionDigest
import com.mosenro.one.lab.workspace.WorkspaceStore
import com.pico.spatial.ui.platform.containers.SpatialNavigator
import java.time.Instant

/** Labels are projections of the active grant. Only the key belongs in a saved plan. */
internal data class AgendaSource(val key: String, val label: String)

private fun BridgeResource.agendaKey(workspace: String, issuer: String) =
    projectionDigest("agenda-source", workspace, issuer, scope, module, id, assetId, version, digest,
        json?.sha256, json?.bytes?.toString(), curve?.rows?.toString(), curve?.bytes?.toString(),
        updatedAt, isolated.toString())

private fun BridgeCatalog.eligible(source: BridgeResource) = source.isolated == isolated &&
    (source.scope == "office" || source.scope == "rc" || source.dailyReport) &&
    find(source.module, source.assetId, source.version) == source

internal fun BridgeCatalog.agendaResource(workspace: String, issuer: String, key: String): BridgeResource? {
    if (!Regex("[0-9a-f]{64}").matches(key)) return null
    return resources.singleOrNull { eligible(it) && it.agendaKey(workspace, issuer) == key }
}

private fun BridgeResource.agendaLabel(task: BridgeTask?): String = when (scope) {
    "office" -> "Office · ${task?.takeIf { it.id == id && it.revision.toString() == version }?.title ?: title} · 修订 $version"
    "rc" -> "RC · $assetId v$version"
    else -> "$title · 版本 $version"
}

internal fun AssistantSelection.agendaSources(
    taskKey: String?, task: BridgeTask?, details: Map<BridgeResource, AssetRecord> = emptyMap(),
    excerptRuns: Set<BridgeResource> = emptySet(),
): List<AgendaSource> {
    val selected = catalog.dailyTask(task)?.takeIf { it.dailyKey(workspace, issuer) == taskKey }
    return buildList<BridgeResource> {
        if (selected != null) addAll(catalog.resources.filter {
            it.scope == "office" && it.id == selected.id && it.version == selected.revision.toString()
        })
        addAll(DeskRuns(workspace, issuer, catalog).resolve(checkpoint))
        addAll(reports.values.filterNotNull().filter { it.dailyReport })
        addAll(details.keys)
        addAll(excerptRuns.filter { it.scope == "rc" })
    }.distinct().filter { catalog.eligible(it) }.map {
        val label = it.agendaLabel(details[it]?.task ?: selected)
        AgendaSource(it.agendaKey(workspace, issuer),
            if (it.scope == "rc" && it in excerptRuns) "关联所属回测 · $label（整份结果）" else label)
    }
}

internal fun WorkspaceStore.followUpSources(): List<AgendaSource> {
    val selection = assistantSelection() ?: return emptyList()
    val opened = openDetailRecords(selection.issuer, selection.catalog)
    return selection.agendaSources(desk.daily.taskKey, enterprise.officialTask, opened.whole, opened.excerpts.keys)
}

internal fun WorkspaceStore.followUpLabel(key: String): String? {
    val catalog = enterprise.dailyDisplayDirectory() ?: return null
    val issuer = enterprise.access?.issuer ?: return null
    val source = catalog.agendaResource(workspaceId, issuer, key) ?: return null
    if (source.scope != "office") return source.agendaLabel(null)
    val loaded = readonly.official(issuer, source)?.takeIf(source::matchesAgenda)?.task
    return source.agendaLabel(loaded ?: catalog.dailyTask(enterprise.officialTask))
}

internal fun BridgeResource.matchesAgenda(record: AssetRecord): Boolean {
    if (scope == "rc") return matchesRun(record)
    if (record.id != assetId || record.module != module || record.version != version || record.simulated != isolated) return false
    if (updatedAt != null && !runCatching { Instant.parse(updatedAt) == Instant.parse(record.updatedAt) }.getOrDefault(false)) return false
    if (dailyReport) return record.type == AssetType.REPORT
    return scope == "office" && record.type == AssetType.TASK && record.task?.id == id &&
        record.task.revision.toString() == version
}

internal suspend fun WorkspaceStore.openFollowUp(
    navigator: SpatialNavigator, key: String, stillCurrent: () -> Boolean,
): String? {
    val sync = enterprise
    if (sync.busy) return "企业正在同步，请稍后再试。"
    val catalog = sync.dailyDirectory() ?: return "请先连接企业并同步授权目录。"
    val issuer = sync.access?.issuer ?: return "请重新连接企业。"
    val source = catalog.agendaResource(workspaceId, issuer, key) ?: return "原对象或版本已不在当前授权目录。"
    // No event ids: visiting a plan must never acknowledge enterprise messages.
    val visit = EventVisit(this, "bridge002", emptyList()) {
        sync.dailyDisplayDirectory() === catalog && sync.access?.issuer == issuer && stillCurrent()
    }
    if (!visit.current()) return "当前跟进已变更，请重新确认。"
    var result: AssetRecord? = null
    sync.readOfficial(source, visit::current) { record, from ->
        if (from == issuer && source.matchesAgenda(record)) result = record
    }
    if (!visit.current() || sync.dailyDirectory() !== catalog || catalog.agendaResource(workspaceId, issuer, key) != source) {
        return "工作区、授权或跟进已变更，请重新确认。"
    }
    val record = result ?: return "原对象读取或版本核验失败，请重新同步。"
    return if (visit.open(navigator, record)) null else "未能确认原对象窗口已打开，请重新核对。"
}
