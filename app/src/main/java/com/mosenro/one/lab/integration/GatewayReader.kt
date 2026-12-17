package com.mosenro.one.lab.integration

import android.util.Log
import com.mosenro.one.lab.BuildConfig
import java.io.IOException
import java.security.MessageDigest
import java.time.Instant
import javax.net.ssl.HttpsURLConnection
import org.json.JSONObject

internal enum class AssetType { REPORT, BACKTEST, RC_RESULT, TASK }

internal data class GatewayModule(
    val id: String,
    val title: String,
    val web: WebRoute?,
    val tasksPath: String?,
    val eventsPath: String?,
    val resources: List<ResourcePointer>,
)
internal data class WebRoute(val prefix: String, val path: String)
internal data class ResourcePointer(val id: String, val version: String?, val title: String)
internal data class EnterpriseTask(
    val id: String, val title: String, val owner: String?, val state: String,
    val dueAt: String?, val resources: List<ResourcePointer>,
)
internal data class EnterpriseEvent(
    val id: String, val title: String, val occurredAt: String, val report: ResourcePointer,
)
internal data class AssetRecord(
    val id: String,
    val type: AssetType,
    val module: String,
    val title: String,
    val version: String,
    val updatedAt: String,
    val summary: String,
    val metrics: Map<String, Double>,
    val points: List<Pair<String, Double>>,
    val simulated: Boolean,
    val content: String,
    val strategyVersion: String?,
    val parameters: Map<String, String>,
    val rangeStart: String?,
    val rangeEnd: String?,
    val evidence: List<String>,
    val related: List<ResourcePointer>,
    val nativeMetrics: Map<String, String> = emptyMap(),
    val curveSource: BridgeRunCurve? = null,
    val reportLayers: Map<String, String> = emptyMap(),
    val reportTaskId: String? = null,
    val task: BridgeTask? = null,
    val nativeExperiments: List<NativeExperiment> = emptyList(),
)
internal data class GatewayResponse<T>(val value: T, val status: Int, val digest: String)
internal class GatewayStatus(val code: Int) : IOException("HTTP $code")

/** The proposed gateway contract. The production service's own payload remains authoritative. */
internal class GatewayReader(
    url: String,
    authorization: String? = null,
    val profile: GatewayProfile = GatewayProfile.DIRECTORY,
    private val onDenied: (GatewayReader, Int) -> Unit = { _, _ -> },
    catalogWasKnown: Boolean = false,
) {
    init { require(profile != GatewayProfile.BRIDGE || authorization == null) }
    @Volatile private var catalogSeen = catalogWasKnown
    @Volatile var legacyOnly = false
        private set
    @Volatile private var credential = authorization
    @Volatile private var active = true
    val address = GatewayAddress(url)
    val issuer get() = address.issuer
    val isolated = isIsolatedBridge(BuildConfig.ASTRA_LAB, address)
    init {
        if (profile == GatewayProfile.BRIDGE) require(bridgeIssuerAllowed(BuildConfig.ASTRA_LAB, address))
    }
    val isActive get() = active
    fun authenticate(connection: HttpsURLConnection) {
        val token = credential
        check(active) { "会话已断开" }
        connection.setGatewayCredential(token)
    }

    fun revoke() {
        active = false
        credential = null
    }

    private fun observeStatus(status: Int) {
        if (status.deniesSession()) {
            revoke()
            onDenied(this, status)
        }
    }

    private fun <T> timed(kind: BridgeCall, request: (BridgeTiming?) -> T): T {
        if (!BuildConfig.DEBUG || isolated || profile != GatewayProfile.BRIDGE) return request(null)
        val timing = BridgeTiming(kind)
        var success = false
        try {
            return request(timing).also { success = true }
        } finally {
            Log.i("BridgeTiming", timing.summary(success))
        }
    }

    fun bridge(catalog: BridgeCatalog?): GatewayResponse<BridgeAcceptance> = timed(BridgeCall.ACCEPTANCE) { timing ->
        require(profile == GatewayProfile.BRIDGE)
        require(if (catalog == null) legacyOnly && !catalogSeen && !isolated
            else isolated == catalog.isolated && catalog.acceptanceAvailable)
        val response = read("/v1/acceptance", 40_000, timing = timing)
        val snapshot = response.value.toBridgeAcceptance().also { it.requireApprovedProjection(isolated) }
        GatewayResponse(if (isolated) snapshot.copy(asset = snapshot.asset.copy(
            simulated = true, summary = "隔离模拟 · RC 登记资产元数据，仅供联调。")) else snapshot,
            response.status, response.digest)
    }

    fun datasets(catalog: BridgeCatalog): GatewayResponse<List<BridgeDataset>> {
        require(profile == GatewayProfile.BRIDGE && !isolated && catalog.standaloneDatasets)
        require(projectionDigest(issuer) == ORIGINAL_BRIDGE_ISSUER)
        val response = read("/v1/data-center/datasets", 40_000)
        val rows = response.value.toDatasets()
        requireDatasetIdentities(rows, false)
        return GatewayResponse(rows, response.status, response.digest)
    }

    fun modules(): GatewayResponse<List<GatewayModule>> {
        val response = read("/v1/modules")
        val records = response.value.getJSONArray("items")
        val modules = List(records.length()) {
            val obj = records.getJSONObject(it)
            val web = obj.optJSONObject("web")?.takeIf { it.optBoolean("readOnly") }?.let {
                val prefix = it.safePath("prefix") ?: error("网页范围缺失")
                val path = it.safePath("path") ?: error("网页入口缺失")
                require(address.allows(address.endpoint(path), prefix))
                WebRoute(prefix, path)
            }
            GatewayModule(identifier(obj.getString("id")), obj.getString("title").checked(),
                web, obj.safePath("tasksPath"), obj.safePath("eventsPath"), obj.pointers("resources"))
        }
        require(modules.map { it.id }.toSet().size == modules.size)
        return GatewayResponse(modules, response.status, response.digest)
    }

    fun resource(id: String, version: String? = null, catalog: BridgeCatalog? = null): GatewayResponse<AssetRecord> {
        val safe = identifier(id)
        if (profile == GatewayProfile.BRIDGE) {
            val response = bridge(catalog)
            val record = response.value.asset
            if (record.id != safe || version != null && record.version != identifier(version)) throw GatewayStatus(404)
            return GatewayResponse(record, response.status, response.digest)
        }
        val suffix = version?.let { "/versions/${identifier(it)}" }.orEmpty()
        val response = read("/v1/resources/$safe$suffix")
        val record = response.value.toRecord().let { if (isolated) it.copy(simulated = true) else it }
        require(record.id == safe && (version == null || version == record.version)) { "来源编号或版本不匹配" }
        return GatewayResponse(record, response.status, response.digest)
    }

    fun tasks(module: GatewayModule) = readList(requireNotNull(module.tasksPath)) {
        EnterpriseTask(identifier(getString("id")), getString("title").checked(), optional("owner"),
            getString("status").checked(), optional("dueAt"), pointers("resources"))
    }

    fun events(module: GatewayModule) = readList(requireNotNull(module.eventsPath)) {
        val occurredAt = getString("occurredAt").also(Instant::parse)
        EnterpriseEvent(identifier(getString("id")), getString("title").checked(), occurredAt,
            getJSONObject("report").toPointer())
    }.let { response -> response.copy(value = response.value.distinctBy { it.id }) }

    private fun <T> readList(path: String, parse: JSONObject.() -> T): GatewayResponse<List<T>> {
        val response = read(path)
        val items = response.value.getJSONArray("items")
        return GatewayResponse(List(items.length()) { items.getJSONObject(it).parse() }, response.status, response.digest)
    }

    private fun read(path: String, timeout: Int = 5_000, seal: JsonSeal? = null,
                     timing: BridgeTiming? = null): GatewayResponse<JSONObject> {
        val response = readBytes(path, "application/json", seal?.bytes ?: MAX_JSON_BYTES, timeout, timing)
        seal?.verify(response.digest, response.value.size)
        timing?.decoding()
        return GatewayResponse(JSONObject(response.value.toString(Charsets.UTF_8)), response.status, response.digest)
    }

    fun bridgeCatalog(): GatewayResponse<BridgeCatalog> = timed(BridgeCall.CATALOG) { timing ->
        require(profile == GatewayProfile.BRIDGE)
        legacyOnly = false
        val response = try {
            read("/v2/catalog", 40_000, timing = timing)
        } catch (failure: GatewayStatus) {
            legacyOnly = isActive && !isolated && allowLegacyOnly(failure.code, catalogSeen, projectionDigest(issuer))
            throw failure
        }
        catalogSeen = true
        GatewayResponse(response.value.toBridgeCatalog(isolated), response.status, response.digest)
    }

    fun bridgeRecord(catalog: BridgeCatalog, endpoint: BridgeResource): GatewayResponse<AssetRecord> {
        require(profile == GatewayProfile.BRIDGE && isolated == catalog.isolated && catalog.allows(endpoint))
        val response = read(endpoint.path, 45_000, endpoint.json)
        return GatewayResponse(endpoint.record(response.value), response.status, response.digest)
    }

    fun bridgeTask(catalog: BridgeCatalog, endpoint: BridgeResource): GatewayResponse<BridgeTask> = timed(BridgeCall.TASK) { timing ->
        require(profile == GatewayProfile.BRIDGE && isolated == catalog.isolated && endpoint.scope == "office" && catalog.allows(endpoint))
        val response = read(endpoint.path, 45_000, endpoint.json, timing)
        val task = endpoint.task(response.value)
        GatewayResponse(task, response.status, response.digest)
    }

    fun bridgeEvents(catalog: BridgeCatalog): GatewayResponse<List<BridgeEvent>> = timed(BridgeCall.EVENTS) { timing ->
        require(profile == GatewayProfile.BRIDGE && isolated == catalog.isolated && catalog.eventsAvailable)
        val response = read("/v2/events", 45_000, timing = timing)
        GatewayResponse(response.value.toBridgeEvents(catalog), response.status, response.digest)
    }

    suspend fun bridgeCurve(catalog: BridgeCatalog, source: BridgeRunCurve, progress: (CurveTransfer) -> Unit): GatewayResponse<RcCurve> {
        // The official Bridge uses the device identity over TLS. Never pass a directory bearer token.
        require(profile == GatewayProfile.BRIDGE && credential == null && isolated == catalog.isolated && source.allowedBy(catalog))
        return downloadRcCurve(address.endpoint(source.path), source, progress, ::observeStatus) { check(active) }
    }

    private fun readBytes(path: String, mime: String, limit: Int, timeout: Int,
                          timing: BridgeTiming?): GatewayResponse<ByteArray> {
        val target = address.endpoint(path)
        val connection = target.toURL().openConnection() as HttpsURLConnection
        try {
            connection.requestMethod = "GET"
            connection.instanceFollowRedirects = false
            connection.connectTimeout = if (profile == GatewayProfile.BRIDGE) 25_000 else 4_000
            connection.readTimeout = timeout
            connection.useCaches = false
            connection.setRequestProperty("Accept", mime)
            authenticate(connection)
            timing?.waitingForHeaders()
            val status = connection.responseCode
            timing?.receivedHeaders(status)
            if (status != 200) {
                observeStatus(status)
                throw GatewayStatus(status)
            }
            require(connection.contentType?.substringBefore(';')?.trim()?.equals(mime, true) == true)
            val bytes = connection.inputStream.use { it.readNBytes(limit + 1) }
            require(bytes.size <= limit) { "只读响应超出容量上限" }
            check(active) { "会话已断开" }
            val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
                .joinToString("") { "%02x".format(it.toInt() and 0xff) }
            return GatewayResponse(bytes, status, digest)
        } finally {
            connection.disconnect()
        }
    }

}

private val resourceIdentifier = Regex("[A-Za-z0-9][A-Za-z0-9._-]{0,127}")

internal fun identifier(raw: String): String {
    require(resourceIdentifier.matches(raw)) { "资源编号或版本格式无效" }
    return raw
}

private fun String.checked(): String {
    require(isNotBlank())
    return this
}

private fun JSONObject.toRecord(): AssetRecord {
    val metrics = optJSONObject("metrics") ?: JSONObject()
    val points = optJSONArray("points")
    val updated = getString("updatedAt")
    Instant.parse(updated)
    return AssetRecord(
        identifier(getString("id")), AssetType.valueOf(getString("type")).also { require(it != AssetType.TASK) },
        identifier(getString("module")), getString("title").checked(),
        identifier(getString("version")), updated, optString("summary"),
        metrics.keys().asSequence().associateWith {
            require(it.isNotBlank())
            metrics.getDouble(it).also { value -> require(value.isFinite()) }
        },
        List(points?.length() ?: 0) {
            val point = requireNotNull(points).getJSONObject(it)
            point.getString("x").checked() to point.getDouble("y").also { value -> require(value.isFinite()) }
        },
        getBoolean("simulated"), optString("content"), optional("strategyVersion"),
        optJSONObject("parameters")?.let { parameters ->
            parameters.keys().asSequence().associateWith { parameters.get(it).toString().checked() }
        }.orEmpty(),
        optional("rangeStart"), optional("rangeEnd"),
        optJSONArray("evidence")?.let { evidence ->
            List(evidence.length()) { evidence.getString(it).checked() }
        }.orEmpty(), pointers("related"),
    )
}


internal fun HttpsURLConnection.setGatewayCredential(authorization: String?) {
    authorization?.takeIf(String::isNotBlank)?.let { token ->
        require(token.length <= 4096 && token.all { it in '!'..'~' })
        setRequestProperty("Authorization", "Bearer $token")
    }
}

private fun JSONObject.optional(key: String): String? =
    if (isNull(key)) null else getString(key).checked()

private fun JSONObject.safePath(key: String): String? = optional(key)?.also {
    require(GatewayAddress.validPath(it))
}

private fun JSONObject.toPointer(): ResourcePointer {
    val id = identifier(getString("id"))
    return ResourcePointer(id, optional("version")?.let(::identifier), optional("title") ?: id)
}

private fun JSONObject.pointers(key: String): List<ResourcePointer> = optJSONArray(key)?.let {
    List(it.length()) { index -> it.getJSONObject(index).toPointer() }
}.orEmpty()
