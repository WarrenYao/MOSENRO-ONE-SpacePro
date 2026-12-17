package com.mosenro.one.lab.integration

import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject

/**
 * Official crypto single-backtest 5-metric order (MOSENRO OS V1.0):
 * 1. 累积净值 (multiples), 2. 年化收益, 3. 最大回撤, 4. 夏普比率 (— when missing/non-finite),
 * 5. 收益回撤比 (年化收益/回撤比 / calmar). Win rate belongs in strategy evaluation, never slot 4.
 */
internal val CRYPTO_BACKTEST_HIGHLIGHTS = listOf("累积净值", "年化收益", "最大回撤", "夏普比率", "收益回撤比")

internal data class NativeExperiment(
    val runId: String,
    val asset: String?,
    val registered: Boolean,
    val bars: Int?,
    val rangeStart: String,
    val rangeEnd: String,
    val net: Double?,
    val annual: Double?,
    val maxDd: Double?,
    val sharpe: Double?,
    val calmar: Double?,
    val turnover: Double?,
    val fees: Double?,
    val funding: Double?,
) {
    val intervalLabel: String get() = "$rangeStart 至 $rangeEnd"
    val displayName: String get() = asset?.takeIf(String::isNotBlank) ?: runId

    fun netDisplay(): String = net?.let { String.format(Locale.US, "%.2f 倍", it) } ?: "—"
    fun annualDisplay(): String = formatPercentMetric(annual)
    fun maxDdDisplay(): String = formatPercentMetric(maxDd)
    fun sharpeDisplay(): String = sharpe?.let { String.format(Locale.US, "%.2f", it) } ?: "—"
    fun calmarDisplay(): String = calmar?.let { String.format(Locale.US, "%.2f", it) } ?: "—"
    fun turnoverDisplay(): String = formatAmountMetric(turnover)
    fun feesDisplay(): String = formatAmountMetric(fees)
    fun fundingDisplay(): String = formatAmountMetric(funding)
}

internal fun formatOptionalScalar(raw: Any?): String {
    if (raw == null || raw === JSONObject.NULL) return "—"
    if (raw is Number) {
        val value = raw.toDouble()
        if (!value.isFinite()) return "—"
        return raw.toString()
    }
    val text = raw.toString().trim()
    if (text.isEmpty() || text == "未提供" || text.equals("null", ignoreCase = true) ||
        text.equals("nan", ignoreCase = true) || text.equals("infinity", ignoreCase = true) ||
        text.equals("-infinity", ignoreCase = true)
    ) return "—"
    return text
}

/**
 * Normalize official crypto backtest native metrics without altering source values or
 * inventing missing Sharpe/Calmar figures. Never substitutes win rate or zero for missing Sharpe.
 */
internal fun formatNativeMetricsForCrypto(
    rawMetrics: Map<String, String>,
    rawSharpe: Any?,
): Map<String, String> {
    val calmarSource = rawMetrics["收益回撤比"] ?: rawMetrics["年化收益/回撤比"] ?: rawMetrics["calmar"]
    return rawMetrics + mapOf(
        "夏普比率" to formatOptionalScalar(rawSharpe),
        "收益回撤比" to formatOptionalScalar(calmarSource),
    )
}

internal fun AssetRecord.cryptoMetricValue(name: String): String {
    val raw = when (name) {
        "收益回撤比" -> nativeMetrics["收益回撤比"] ?: nativeMetrics["年化收益/回撤比"] ?: metrics["calmar"]?.toString()
        else -> nativeMetrics[name] ?: metrics[name]?.toString()
    }
    return formatOptionalScalar(raw)
}

internal fun AssetRecord.cryptoHighlightPairs(): List<Pair<String, String>> =
    CRYPTO_BACKTEST_HIGHLIGHTS.map { it to cryptoMetricValue(it) }

internal fun parseNativeExperiments(array: JSONArray?): List<NativeExperiment> {
    if (array == null) return emptyList()
    return buildList {
        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: continue
            val runId = item.optString("run_id").trim()
            if (runId.isEmpty()) continue
            val range = item.optJSONArray("range")
            val rangeStart = range?.optString(0)?.trim().orEmpty().ifEmpty { "—" }
            val rangeEnd = range?.optString(1)?.trim().orEmpty().ifEmpty { "—" }
            val metrics = item.optJSONObject("metrics") ?: JSONObject()
            add(
                NativeExperiment(
                    runId = runId,
                    asset = item.opt("asset")?.takeUnless { it === JSONObject.NULL }?.toString()?.trim()?.ifEmpty { null },
                    registered = item.optBoolean("registered", false),
                    bars = item.opt("bars")?.let { (it as? Number)?.toInt() },
                    rangeStart = rangeStart,
                    rangeEnd = rangeEnd,
                    net = metrics.finiteDoubleOrNull("net"),
                    annual = metrics.finiteDoubleOrNull("annual"),
                    maxDd = metrics.finiteDoubleOrNull("maxDD"),
                    sharpe = metrics.finiteDoubleOrNull("sharpe"),
                    calmar = metrics.finiteDoubleOrNull("calmar"),
                    turnover = metrics.finiteDoubleOrNull("turnover"),
                    fees = metrics.finiteDoubleOrNull("fees"),
                    funding = metrics.finiteDoubleOrNull("funding"),
                )
            )
        }
    }
}

internal fun groupExperimentsByInterval(
    experiments: List<NativeExperiment>,
): List<Pair<String, List<NativeExperiment>>> {
    val grouped = LinkedHashMap<String, MutableList<NativeExperiment>>()
    for (experiment in experiments) {
        grouped.getOrPut(experiment.intervalLabel) { mutableListOf() }.add(experiment)
    }
    return grouped.entries.map { it.key to it.value.toList() }
}

private fun JSONObject.finiteDoubleOrNull(key: String): Double? {
    if (!has(key) || isNull(key)) return null
    val raw = opt(key)
    val value = when (raw) {
        is Number -> raw.toDouble()
        is String -> raw.trim().toDoubleOrNull()
        else -> null
    } ?: return null
    return value.takeIf { it.isFinite() }
}

private fun formatPercentMetric(value: Double?): String =
    value?.let { String.format(Locale.US, "%.2f%%", it * 100.0) } ?: "—"

private fun formatAmountMetric(value: Double?): String {
    if (value == null || !value.isFinite()) return "—"
    return when {
        kotlin.math.abs(value) >= 1_000_000.0 -> String.format(Locale.US, "%,.0f", value)
        kotlin.math.abs(value) >= 1_000.0 -> String.format(Locale.US, "%,.2f", value)
        else -> String.format(Locale.US, "%.2f", value)
    }
}
