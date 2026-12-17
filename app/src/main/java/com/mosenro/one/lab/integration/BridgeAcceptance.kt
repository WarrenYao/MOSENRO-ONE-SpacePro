package com.mosenro.one.lab.integration

import org.json.JSONObject

internal enum class GatewayProfile(val label: String) {
    BRIDGE("Bridge 001 · Tailscale"), DIRECTORY("通用目录适配");
}

internal data class BridgeDataset(
    val id: String, val name: String, val market: String, val frequency: String, val source: String,
    val offset: String, val verified: Boolean, val version: String, val published: String,
    val start: String, val end: String,
)
internal data class BridgeRun(
    val id: String, val kind: String, val status: String, val dataset: String, val framework: String,
    val created: String, val updated: String, val count: Int,
)
internal data class BridgeOfficeRound(val number: Int, val state: String, val created: String)
internal data class BridgeOfficeTask(
    val id: String, val project: String, val revision: Int, val updated: String, val rounds: List<BridgeOfficeRound>,
)

internal data class BridgeAcceptance(val datasets: List<BridgeDataset>, val run: BridgeRun, val asset: AssetRecord,
                                     val task: BridgeOfficeTask)

internal fun JSONObject.toDatasets(): List<BridgeDataset> {
    val directory = getJSONArray("datasets")
    require(directory.length() > 0)
    val datasets = List(directory.length()) { index ->
        val data = directory.getJSONObject(index)
        val version = data.getJSONObject("current_version")
        BridgeDataset(
            identifier(data.getString("id")), data.getString("name"), data.getString("market"),
            data.getString("frequency"), data.getString("source"), data.getString("offset"),
            data.getBoolean("coverage_verified"), identifier(version.getString("id")), version.getString("published"),
            version.getString("start"), version.getString("end"),
        )
    }
    return datasets
}

internal fun JSONObject.toBridgeAcceptance(): BridgeAcceptance {
    val datasets = getJSONObject("data_center").toDatasets()
    val runData = getJSONObject("rc_run")
    val run = BridgeRun(
        identifier(runData.getString("id")), runData.getString("kind"), runData.getString("status"),
        identifier(runData.getString("dataset")), identifier(runData.getString("framework")),
        runData.getString("created"), runData.getString("updated"), runData.getInt("result_items"),
    )
    val assetData = getJSONObject("rc_asset")
    val assetId = identifier(assetData.getString("id"))
    val version = assetData.strictPositive("version").toString()
    require(assetData.getString("job") == run.id && assetData.getString("dataset") == run.dataset &&
        assetData.getString("framework") == run.framework)
    val asset = AssetRecord(
        id = assetId, type = AssetType.RC_RESULT, module = "rc", title = "RC 结果 · $assetId",
        version = version, updatedAt = assetData.getString("updated"),
        summary = "正式 RC 登记资产元数据。完整策略、原生指标与曲线请从 RC 工作区读取获准版本。",
        metrics = emptyMap(), points = emptyList(), simulated = false, content = "",
        strategyVersion = null, rangeStart = null, rangeEnd = null, related = emptyList(),
        parameters = linkedMapOf(
            "资产类型" to assetData.getString("kind"), "来源运行" to run.id,
            "运行状态" to run.status, "数据版本" to run.dataset, "框架编号" to run.framework,
            "资产创建时间" to assetData.getString("created"),
        ),
        evidence = listOf("/v1/rc/assets/$assetId/$version", "/v1/rc/runs/${run.id}"),
    )
    val taskData = getJSONObject("office_task")
    val rounds = taskData.getJSONArray("rounds")
    val task = BridgeOfficeTask(
        identifier(taskData.getString("id")), identifier(taskData.getString("projectId")), taskData.strictPositive("revision"),
        taskData.getString("updatedAt"), List(rounds.length()) {
            val entry = rounds.getJSONObject(it)
            BridgeOfficeRound(entry.getInt("number"), entry.getString("state"), entry.getString("createdAt"))
        },
    )
    return BridgeAcceptance(datasets, run, asset, task)
}
