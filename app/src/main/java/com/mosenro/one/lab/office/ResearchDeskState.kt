package com.mosenro.one.lab.office

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.mosenro.one.lab.integration.AssetRecord
import com.mosenro.one.lab.integration.AssetType
import com.mosenro.one.lab.integration.BridgeCatalog
import com.mosenro.one.lab.integration.BridgeResource
import com.mosenro.one.lab.integration.projectionDigest
import com.mosenro.one.lab.workspace.WorkspaceStore
import java.time.Instant
import org.json.JSONObject

/** An internal page is useful only inside the exact ordered experiment(s). No business
 * text, addresses or credentials enter the desk bookmark. Indices are one-based. */
internal data class ResearchPage(val binding: String, val view: ParameterView,
                                 val group: Int = 1, val strategy: Int = 1) {
    init {
        require(binding.matches(Regex("[a-f0-9]{64}")) && view != ParameterView.SUMMARY)
        require(group > 0 && strategy > 0)
        require(view == ParameterView.POOL || group == 1 && strategy == 1)
    }

    fun encode(): JSONObject = JSONObject().put("binding", binding).put("view", view.name)
        .put("group", group).put("strategy", strategy)

    companion object {
        fun decode(data: JSONObject) = ResearchPage(data.getString("binding"),
            ParameterView.valueOf(data.getString("view")), data.getInt("group"), data.getInt("strategy"))

        fun bind(token: String, mode: DeskMode, records: List<AssetRecord>): String =
            projectionDigest("research-page-v1", token, mode.name, *records.flatMap {
                listOf(it.updatedAt, it.parameters["strategy_pool"])
            }.toTypedArray())
    }
}

/** Persist only opaque selection keys. An old checkpoint never grants access to an asset. */
internal class ResearchDeskState {
    var checkpoint by mutableStateOf<String?>(null)
        private set
    var page by mutableStateOf<ResearchPage?>(null)
        private set

    fun restore(value: String?, savedPage: ResearchPage? = null) {
        checkpoint = value?.takeIf { selectionKey.matches(it) }
        page = savedPage.takeIf { checkpoint != null }
    }

    fun navigate(token: String, target: ResearchPage?) {
        if (token == checkpoint) page = target
    }

    // The existing RC chart compares an ordered pair. Other open windows are unaffected.
    private companion object {
        val selectionKey = Regex("[a-f0-9]{64}(?:,[a-f0-9]{64})?")
    }
}

/** Built per workspace and verified catalog. Do not fall back to another version after restart. */
internal class DeskRuns(workspace: String, issuer: String, catalog: BridgeCatalog) {
    val resources = catalog.resources.filter { it.scope == "rc" && it.isolated == catalog.isolated }
        .groupBy { it.assetId to it.version }.values.mapNotNull { it.singleOrNull() }
    private val keys = resources.associateWith { run ->
        projectionDigest("rc-desk", workspace, issuer, run.module, run.id, run.assetId, run.version,
            run.digest, run.json?.sha256, run.json?.bytes?.toString(), run.curve?.rows?.toString(),
            run.curve?.bytes?.toString(), run.updatedAt, run.isolated.toString())
    }
    private val byKey = keys.entries.associate { (run, key) -> key to run }

    fun keyFor(run: BridgeResource, peer: BridgeResource? = null): String? {
        val primary = keys[run] ?: return null
        if (peer == null) return primary
        if (peer.assetId == run.assetId && peer.version == run.version) return null
        return primary + "," + (keys[peer] ?: return null)
    }

    fun resolve(checkpoint: String?): List<BridgeResource> {
        if (checkpoint == null) return emptyList()
        val result = checkpoint.split(',').map { byKey[it] ?: return emptyList() }
        if (result.size !in 1..2 || keyFor(result.first(), result.getOrNull(1)) != checkpoint) return emptyList()
        return result
    }
}

/** A cache hit for a matching asset number alone is insufficient to display an RC result. */
internal fun BridgeResource.matchesRun(record: AssetRecord): Boolean =
    scope == "rc" && record.type == AssetType.BACKTEST && record.module == module &&
        record.id == assetId && record.version == version && record.simulated == isolated &&
        record.curveSource?.resource == this && (updatedAt == null ||
            runCatching { Instant.parse(updatedAt) == Instant.parse(record.updatedAt) }.getOrDefault(false))

/** Only for an explicit selection or workspace restore. Never default to the first available run. */
internal suspend fun WorkspaceStore.loadDeskExperiment(token: String): Boolean {
    val workspace = workspaceId
    val session = objects
    val sync = enterprise
    val reader = sync.access ?: return false
    val catalog = sync.dailyDirectory() ?: return false
    val epoch = sync.authEpoch
    val selected = DeskRuns(workspace, reader.issuer, catalog).resolve(token)
    fun active() = sync.access === reader && reader.isActive && sync.authEpoch == epoch &&
        sync.catalog === catalog && !sync.authDenied && !sync.catalogStale &&
        workspaceId == workspace && objects === session && desk.research.checkpoint == token
    fun ready() = active() && sync.directoryCurrent && !sync.busy
    if (selected.isEmpty()) return false
    for (run in selected) {
        if (!ready()) return false
        // A network cache miss runs the callback while CONNECTING. Recheck the exact grant
        // during transfer and require a current directory both before and after the request.
        sync.readOfficial(run, ::active)
        if (!ready() || readonly.official(reader.issuer, run)?.let(run::matchesRun) != true) return false
    }
    return true
}
