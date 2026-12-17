package com.mosenro.one.lab.integration

import java.time.Instant
import org.json.JSONObject

internal const val BRIDGE_003 = "MOS-ONE-BRIDGE-003-r1"
internal const val MAX_JSON_BYTES = 1_048_576
internal const val MAX_WEB_BYTES = 8_388_608
internal data class JsonSeal(val sha256: String, val bytes: Int) {
    fun verify(actualSha256: String, actualBytes: Int) {
        require(actualBytes == bytes && sha256 == actualSha256) { "资源长度或指纹与当前目录不符" }
    }
}
internal data class CurveSeal(val rows: Int, val bytes: Int)

// No user-entered endpoint, production client or non-loopback host can opt into test grants.
internal fun isIsolatedBridge(labBuild: Boolean, address: GatewayAddress): Boolean =
    labBuild && address.issuer == "https://127.0.0.1:19342"

/** The production Bridge is a specific grant, not any endpoint serving a matching JSON shape.
 * Both profiles keep ordinary TLS checks. A QA package cannot use production Bridge grants. */
internal fun bridgeIssuerAllowed(labBuild: Boolean, address: GatewayAddress): Boolean =
    if (labBuild) isIsolatedBridge(true, address)
    else projectionDigest(address.issuer) == ORIGINAL_BRIDGE_ISSUER

internal fun List<BridgeCatalogModule>.permit(scope: String): Boolean {
    val module = singleOrNull {
        when (scope) {
            "kotler" -> it.id == "grok-kotler"
            "baw" -> it.id == "antigravity"
            "office" -> it.id == "office"
            "rc" -> it.id != null && it.source == "rc"
            else -> false
        }
    } ?: return false
    val read = if (scope == "baw" || scope == "kotler") "fixed_report_read" else "fixed_resource_read"
    return module.permission == read && module.state in setOf("registered_active", "serving")
}

internal fun JSONObject.strictPositive(name: String): Int {
    val n = get(name)
    require(n is Int || n is Long || n is String)
    val result = n.toString().toInt()
    require(result > 0 && n.toString() == result.toString())
    return result
}

private val sha = Regex("[0-9a-f]{64}")
private fun JSONObject.digest(name: String) = getString(name).also { require(sha.matches(it)) }

/** A client-side candidate contract negotiated with ENG-002. No discovery of other routes.
 * Require all four grants (type, module, scope, exact same-origin relative path). A manifest
 * can restrict the approved set; it cannot grant additional production resources. */
internal fun JSONObject.validatedDescriptors(
    modules: List<BridgeCatalogModule>, scopes: Set<String>, paths: Set<String>, isolated: Boolean,
): List<BridgeResource> {
    val array = getJSONArray("resources")
    val resources = buildList {
        for (i in 0 until array.length()) {
            val obj = array.getJSONObject(i)
            val scope = obj.getString("scope")
            if (scope !in scopes || !modules.permit(scope)) continue
            val actions = obj.getJSONArray("actions")
            if (actions.length() != 1 || actions.getString(0) != "read") continue
            val type = when (scope) {
                "rc" -> "backtest"
                "kotler", "baw" -> "report"
                "office" -> "task"
                else -> continue
            }
            require(obj.getString("type") == type)
            val id = identifier(obj.getString("id"))
            val assetId = identifier(obj.getString("asset_id"))
            val version = obj.strictPositive("version").toString()
            val path = obj.getString("path")
            if (path !in paths) continue
            require(GatewayAddress.validPath(path))
            require(scope == "rc" || assetId == id)
            val known = BridgeResource.entries.singleOrNull { it.id == id }
            if (known == null && !isolated) continue
            val title = obj.getString("title").also { require(it.isNotBlank() && it.none(Char::isISOControl)) }
            val updated = obj.getString("updated_at").also(Instant::parse)
            val seal = JsonSeal(obj.digest("sha256"), obj.strictPositive("bytes"))
            require(seal.bytes <= MAX_JSON_BYTES)
            val csv = if (type == "backtest") obj.getJSONObject("curve") else null
            val curve = csv?.let {
                require(it.getString("path") == "$path/curve.csv")
                val rows = it.strictPositive("rows")
                val size = it.strictPositive("bytes")
                // Preserve the current decoder and transport safety budgets. Never truncate a series.
                require(rows in 2..MAX_CURVE_ROWS && size <= MAX_WEB_BYTES)
                CurveSeal(rows, size)
            }
            val digest = when (type) {
                "report" -> obj.digest("body_sha256")
                "backtest" -> requireNotNull(csv).digest("sha256")
                else -> ""
            }
            val resource = BridgeResource(scope, id, title, assetId, digest, version, updated, seal, curve, isolated)
            require(resource.path == path)
            if (known != null) {
                require(scope == known.scope && assetId == known.assetId && version == known.version && digest == known.digest)
                if (curve != null) require(curve.rows == 52_079 && curve.bytes == BridgeRunCurve(known, curve.rows).expectedBytes)
            }
            add(resource)
        }
    }
    require(resources.distinctBy { it.id }.size == resources.size)
    require(resources.distinctBy { Triple(it.module, it.assetId, it.version) }.size == resources.size)
    return resources
}
