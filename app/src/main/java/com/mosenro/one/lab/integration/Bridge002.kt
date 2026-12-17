package com.mosenro.one.lab.integration

import java.security.MessageDigest
import java.time.Instant
import org.json.JSONObject

internal data class BridgeCatalog(
    val revision: String, val modules: List<BridgeCatalogModule>, val scopes: Set<String>, val paths: Set<String>,
    val legacyPaths: Set<String> = emptySet(), private val candidates: List<BridgeResource> = BridgeResource.entries,
    val contract: String? = null, val isolated: Boolean = false,
    private val marketFeed: MarketUniverse? = null, val eventGrants: Set<EventGrant> = emptySet(),
) {
    // Recompute on copy, including a changed grant with unchanged records.
    val market = marketFeed?.takeIf { isolated && it.isolated && contract == BRIDGE_003 && "lab.market" in scopes }
    val resources = candidates.filter { it.scope in scopes && it.path in paths }
    fun allows(resource: BridgeResource) = resource in resources
    fun find(module: String, id: String, version: String) = resources.singleOrNull {
        it.module == module && it.assetId == id && it.version == version
    }
    val eventsAvailable get() = "events" in scopes && "/v2/events" in paths &&
        (contract == null || eventGrants.any { it.current(this) })
    val webAvailable get() = "/v2/web/" in paths

    fun nativeResource(path: String) = resources.singleOrNull {
        path == it.path || (it.scope == "rc" && path in paths && path == "${it.path}/curve.csv")
    }

    fun nativeLink(path: String) = nativeResource(path) != null ||
        (path == "/v2/events" && eventsAvailable) || (path == "/v2/catalog" && path in paths) ||
        (standaloneDatasets && path == "/v1/data-center/datasets") ||
        (acceptanceAvailable && path in legacyPaths && path in setOf("/v1/acceptance", "/v1/data-center/datasets"))
}

internal data class BridgeCatalogModule(
    val id: String?, val label: String, val state: String,
    val permission: String? = null, val version: String? = null, val source: String? = null,
)

/** The fixed v1 attachments have a signed-off byte count as well as a SHA-256.
 * A short transfer may be retried, but a complete file with a different hash must be rejected. */
internal data class BridgeRunCurve(val resource: BridgeResource, val rows: Int, val drawdown: LongRange? = null) {
    val expectedBytes = resource.curve?.bytes ?: when (resource.copy(isolated = false)) {
        BridgeResource.RC125 -> 3_122_026
        BridgeResource.RC124 -> 3_121_827
        else -> error("未校验的曲线版本")
    }
    val path get() = "${resource.path}/curve.csv"
    val expectedSha256 get() = resource.digest

    fun allowedBy(catalog: BridgeCatalog?) =
        rows == (resource.curve?.rows ?: 52_079) && catalog != null && catalog.allows(resource) && path in catalog.paths
}

internal data class BridgeEvent(val id: String, val type: String, val at: String, val subject: String,
                                val state: String, val source: String, val priority: String?)
internal data class BridgeTask(val id: String, val title: String, val owner: String?, val brief: String,
                               val revision: Int, val updatedAt: String, val roundStates: List<String>,
                               val executions: List<String>, val assets: List<String>,
                               val state: String?, val deadline: String?, val ownerId: String? = null,
                               val executionIds: List<String> = emptyList()) {
    /** Keep the same order as executions. Text labels are never parsed for identity. */
    fun executionFor(subject: String): String? {
        if (subject.isBlank() || executionIds.size != executions.size) return null
        val index = executionIds.indices.singleOrNull { executionIds[it] == subject } ?: return null
        return executions[index].takeIf(String::isNotBlank)
    }
    fun includesSubject(subject: String) = subject.isNotBlank() && (subject == id || executionFor(subject) != null)
}

/** Fixed resource IDs, local aliases and original digests from the accepted Bridge handoff. */
private enum class ApprovedSample(val scope: String, val id: String, val title: String,
                                   val assetId: String, val digest: String = "") {
    RC125("rc", "RUN-4F22BF58DD824568", "RC 回测 · POS-000125", "POS-000125",
        "182f82511f83d8a07a4ad3899e8a4226f8462250d0c50a5f554b1ff87f550861"),
    RC124("rc", "RUN-C3FF892489B64D8F", "RC 回测 · POS-000124", "POS-000124",
        "49b0384dc932c8682dfea5f8133785c7721e973eea38d137a12061ae9f54f013"),
    KOTLER("kotler", "4057e1349c944e4781fd70fd82cd8128", "科特勒正式研究报告",
        "4057e1349c944e4781fd70fd82cd8128", "b6fdd3d957f735cac715e9a8e6086b1a519e862d68d15f29f350d5d5331d716f"),
    BAW("baw", "c391c55f79554102bc19e3bc4ab145f7", "Antigravity · BAW-007",
        "c391c55f79554102bc19e3bc4ab145f7", "ee24dccaee9ef4cec776e9cffbb261690512411f8a7b3138f50854e8b1d9acef"),
    OFFICE("office", "MOS-B-DRAFT-7b1c3a1f811394ea1fe5ccbbbda1cf93", "Office 指定任务",
        "MOS-B-DRAFT-7b1c3a1f811394ea1fe5ccbbbda1cf93");

    fun asResource() = BridgeResource(scope, id, title, assetId, digest, when (this) {
        KOTLER -> "3"
        BAW, OFFICE -> "2"
        RC125, RC124 -> "1"
    })
}

/** A reference to an immutable version. Authority comes from the current catalog, not from this value. */
internal data class BridgeResource(
    val scope: String, val id: String, val title: String, val assetId: String, val digest: String,
    val version: String, val updatedAt: String? = null, val json: JsonSeal? = null,
    val curve: CurveSeal? = null, val isolated: Boolean = false,
) {
    companion object {
        val RC125 = ApprovedSample.RC125.asResource()
        val RC124 = ApprovedSample.RC124.asResource()
        val KOTLER = ApprovedSample.KOTLER.asResource()
        val BAW = ApprovedSample.BAW.asResource()
        val OFFICE = ApprovedSample.OFFICE.asResource()
        val entries = listOf(RC125, RC124, KOTLER, BAW, OFFICE)
    }

    val path get() = when (scope) {
        "rc" -> "/v2/rc/runs/$id"
        "office" -> "/v2/office/tasks/$id"
        else -> "/v2/reports/$id"
    }
    val module get() = "bridge002.$scope"
    fun task(data: JSONObject): BridgeTask {
        require(scope == "office")
        val task = data.toBridgeTask(id)
        require(task.revision.toString() == version)
        require(updatedAt == null || Instant.parse(updatedAt) == Instant.parse(task.updatedAt))
        return task
    }

    /** Only produced by the approved task reader. The public label of a stored spatial
     * reference must never contain the assignee, task title, brief or delivery names. */
    fun taskRecord(task: BridgeTask): AssetRecord {
        require(scope == "office" && id == task.id && assetId == id && version == task.revision.toString())
        require(updatedAt == null || Instant.parse(updatedAt) == Instant.parse(task.updatedAt))
        return AssetRecord(id, AssetType.TASK, module, "Office 任务", version, task.updatedAt,
            summary = "", metrics = emptyMap(), points = emptyList(), simulated = isolated,
            content = "", strategyVersion = null, parameters = emptyMap(), rangeStart = null, rangeEnd = null,
            evidence = emptyList(), related = emptyList(), task = task)
    }

    fun record(data: JSONObject): AssetRecord {
        require(data.getString("id") == id && scope != "office")
        val updated = data.getString(if (scope == "rc") "updated" else "updatedAt").also(Instant::parse)
        require(updatedAt == null || Instant.parse(updatedAt) == Instant.parse(updated))
        if (scope == "rc") {
            val asset = data.getJSONObject("asset")
            val actualVersion = asset.strictPositive("version").toString()
            require(asset.getString("id") == assetId && actualVersion == version)
            val range = data.getJSONArray("range")
            require(range.length() == 2 && data.getString("clock") == "UTC")
            val values = data.getJSONObject("configuration_parameters").strings()
            val curve = data.getJSONObject("curve")
            val curvePath = curve.getString("url")
            val rows = curve.strictPositive("rows")
            require(curvePath == "$path/curve.csv" && rows == (this.curve?.rows ?: 52_079))
            return AssetRecord(assetId, AssetType.BACKTEST, module, title, version, updated,
                data.getString("name"), emptyMap(), emptyList(), isolated, "",
                strategyVersion = null, parameters = values + mapOf("框架版本" to data.getString("framework"),
                    "数据版本" to data.getString("dataset"), "正式运行" to id),
                rangeStart = range.getString(0), rangeEnd = range.getString(1),
                evidence = listOf("正式配置 SHA-256 · ${data.getString("source_config_sha256")}",
                    "原始回测报告引用 · $id / ${data.getJSONObject("source_report").getString("artifact")}"),
                related = emptyList(),
                nativeMetrics = formatNativeMetricsForCrypto(
                    data.getJSONObject("native_metrics").strings(),
                    data.opt("sharpe"),
                ),
                curveSource = BridgeRunCurve(this, rows, drawdownSpan(data.getJSONObject("native_metrics").strings())))
        }
        val body = data.getString("report_md")
        val fingerprint = MessageDigest.getInstance("SHA-256").digest(body.toByteArray()).joinToString("") {
            "%02x".format(it.toInt() and 0xff)
        }
        require(data.getString("sha256") == digest && fingerprint == digest) { "报告原文与正式交接指纹不符" }
        val layers = data.optJSONObject("reading_layers")?.strings().orEmpty()
        val experiments = parseNativeExperiments(data.optJSONArray("native_experiments"))
        require(data.strictPositive("number").toString() == version)
        return AssetRecord(id, AssetType.REPORT, module, title, version, updated,
            data.stringOrNull("founder_brief").orEmpty(), emptyMap(), emptyList(), isolated,
            body, null, emptyMap(), null, null,
            listOf("报告原文 SHA-256 · $digest", "Office 任务 · ${data.getString("taskId")}",
                "报告附件 · ${data.getString("report_artifact_id")}") +
                data.strings("evidence_urls") + data.strings("enterprise_assets") +
                listOfNotNull(data.stringOrNull("ledger_artifact_id")),
            emptyList(), reportLayers = layers, reportTaskId = data.stringOrNull("taskId")?.takeIf(String::isNotBlank),
            nativeExperiments = experiments)
    }
}

internal fun JSONObject.toBridgeCatalog(isolated: Boolean = false): BridgeCatalog {
    val revision = getString("bridge_revision")
    require(revision == "MOS-ONE-BRIDGE-002-r1" || revision == "MOS-ONE-BRIDGE-002-r2")
    val modules = objects("modules").map {
        BridgeCatalogModule(it.stringOrNull("id"), it.getString("label"), it.getString("state"),
            it.stringOrNull("permissions"), it.stringOrNull("version") ?: it.opt("member_revision")?.toString(), it.stringOrNull("id_source"))
    }
    val scopes = strings("approved_scopes").toSet()
    val paths = strings("v2_paths").toSet()
    val contract = stringOrNull("resource_contract")
    val entries = if (!has("resource_contract") && !has("resources")) {
        BridgeResource.entries.filter { modules.permit(it.scope) }.map { it.copy(isolated = isolated) }
    } else {
        require(contract == BRIDGE_003)
        validatedDescriptors(modules, scopes, paths, isolated)
    }
    val market = if (isolated && contract == BRIDGE_003 && "lab.market" in scopes) {
        getJSONObject("lab_market").isolatedMarket()
    } else null
    return BridgeCatalog(revision, modules, scopes, paths, strings("v1_paths").toSet(), entries, contract, isolated,
        market, eventGrants(isolated, contract))
}
internal fun JSONObject.toBridgeTask(expectedId: String): BridgeTask {
    require(getString("id") == expectedId)
    val assignee = optJSONObject("assignee")
    return BridgeTask(expectedId, getString("title"), assignee?.stringOrNull("name") ?: assignee?.stringOrNull("id"),
        getString("brief"), strictPositive("revision"), getString("updatedAt").also(Instant::parse),
        objects("rounds").map { "第 ${it.getInt("number")} 轮 · ${it.getString("state")} · ${it.getString("createdAt")}" },
        objects("executions").map { out ->
            val attachments = out.objects("files").mapNotNull { it.stringOrNull("name") ?: it.stringOrNull("id") }
            "${out.getString("id")} · ${out.getString("state")} · ${out.getString("updatedAt")}" +
                attachments.joinToString(prefix = if (attachments.isEmpty()) "" else "\n", separator = "\n")
        }, strings("assetRefs"), stringOrNull("state"), stringOrNull("deadline"),
        assignee?.stringOrNull("id")?.takeIf(String::isNotBlank),
        objects("executions").map { it.getString("id") })
}
internal fun JSONObject.toBridgeEvents(catalog: BridgeCatalog): List<BridgeEvent> {
    require(has("events") && optJSONArray("events") != null)
    return catalog.authorizedEvents(objects("events").map {
        BridgeEvent(identifier(it.getString("id")), it.getString("type"), it.getString("at").also(Instant::parse),
            identifier(it.getString("subject_id")), it.getString("status"), it.getString("source"), it.stringOrNull("priority"))
    })
}

private fun JSONObject.stringOrNull(key: String) = if (isNull(key)) null else getString(key)
private fun JSONObject.objects(key: String) = optJSONArray(key)?.let { array ->
    List(array.length(), array::getJSONObject)
}.orEmpty()
private fun JSONObject.strings(key: String) = optJSONArray(key)?.let { array ->
    List(array.length(), array::getString)
}.orEmpty()
private fun JSONObject.displayValue(key: String) =
    if (isNull(key)) "未提供" else get(key).toString().ifBlank { "未提供" }
private fun JSONObject.strings() = keys().asSequence().associateWith { displayValue(it) }
