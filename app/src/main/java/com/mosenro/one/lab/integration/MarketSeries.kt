package com.mosenro.one.lab.integration

import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import org.json.JSONObject

/** Symbols and observation dates are taken verbatim from the supplier, including exchange dates.
 * Never derive an industry, price, relationship or trading calendar from a display name. */
internal data class MarketKey(val symbol: String, val version: String)
internal data class MarketPoint(val day: LocalDate, val close: BigDecimal)
internal data class MarketLink(val module: String, val assetId: String, val version: String)
internal data class MarketSeries(
    val key: MarketKey, val industry: String, val unit: String, val updatedAt: Instant,
    val points: List<MarketPoint>, val links: List<MarketLink> = emptyList(),
) {
    init {
        require(key.symbol.isNotBlank() && key.version.isNotBlank() && industry.isNotBlank() && unit.isNotBlank())
        require(points.zipWithNext().all { (a, b) -> a.day < b.day })
        require(points.all { it.close.toDouble().isFinite() })
    }

    fun authorizedResearch(catalog: BridgeCatalog): List<BridgeResource> =
        links.mapNotNull { catalog.find(it.module, it.assetId, it.version) }
            .filter { it.scope in setOf("rc", "kotler", "baw") }.distinct()
}

internal data class MarketComparison(val series: List<MarketSeries>) {
    // The shared cursor spans the union. Never fill missing observations with zeros or previous prices.
    val dates = series.flatMap { row -> row.points.map { it.day } }.distinct().sorted()
    val gaps = series.any { it.points.size != dates.size }
    fun value(key: MarketKey, day: LocalDate): BigDecimal? {
        val points = series.singleOrNull { it.key == key }?.points ?: return null
        return points.getOrNull(points.binarySearchBy(day) { it.day })?.close
    }
}

@ConsistentCopyVisibility
internal data class MarketUniverse private constructor(
    val source: String, val isolated: Boolean, val series: List<MarketSeries>,
) {
    val industries = series.map { it.industry }.distinct()
    val keys = series.map { it.key }.toSet()

    fun compare(industry: String, selection: Set<MarketKey>, start: LocalDate, end: LocalDate): MarketComparison {
        require(start <= end)
        val visible = series.filter { it.industry == industry && it.key in selection }
        return MarketComparison(visible.map { row ->
            row.copy(points = row.points.filter { it.day in start..end })
        })
    }

    companion object {
        /** Input to a trusted adapter. Both the grant and the snapshot must refer to this issuer.
         * This function has no transport. No exchange endpoint is assumed to exist. */
        fun authorized(source: String, isolated: Boolean, approved: Set<MarketKey>, snapshot: List<MarketSeries>): MarketUniverse {
            require(source.isNotBlank())
            val visible = snapshot.filter { it.key in approved }
            require(visible.distinctBy { it.key }.size == visible.size)
            return MarketUniverse(source, isolated, visible)
        }
    }
}

/** Embedded only by the opt-in HTTPS fixture. This is not a schema assumption about a production endpoint. */
internal fun JSONObject.isolatedMarket(): MarketUniverse {
    require(getString("source") == "astra-lab")
    val actions = getJSONArray("actions")
    require(actions.length() == 1 && actions.getString(0) == "read")
    fun JSONObject.key() = MarketKey(identifier(getString("symbol")), identifier(getString("version")))
    val grants = getJSONArray("approved")
    val approved = List(grants.length()) { grants.getJSONObject(it).key() }.toSet()
    val items = getJSONArray("series")
    val rows = buildList {
        for (index in 0 until items.length()) {
            val item = items.getJSONObject(index)
            val key = item.key()
            if (key !in approved) continue
            val points = item.getJSONArray("points")
            val links = item.getJSONArray("links")
            add(MarketSeries(key, item.getString("industry"), item.getString("unit"),
                Instant.parse(item.getString("updated_at")), List(points.length()) {
                    val pair = points.getJSONArray(it)
                    val value = pair.getString(1)
                    require(pair.length() == 2 && value.matches(Regex("-?[0-9]+(?:\\.[0-9]+)?")))
                    MarketPoint(LocalDate.parse(pair.getString(0)), BigDecimal(value))
                }, List(links.length()) {
                    val link = links.getJSONObject(it)
                    MarketLink("bridge002." + identifier(link.getString("scope")), identifier(link.getString("asset_id")),
                        identifier(link.getString("version")))
                }))
        }
    }
    return MarketUniverse.authorized("astra-lab", true, approved, rows)
}
