package com.mosenro.one.lab.integration

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CryptoMetricsTest {
    @Test fun officialFiveMetricOrderNeverSubstitutesMissingSharpeWithWinRateOrZero() {
        val raw = mapOf(
            "累积净值" to "3.45",
            "年化收益" to "22.50%",
            "最大回撤" to "-18.40%",
            "胜率" to "54.20%",
            "年化收益/回撤比" to "1.22",
        )
        val normalized = formatNativeMetricsForCrypto(raw, JSONObject.NULL)
        assertEquals("—", normalized["夏普比率"])
        assertEquals("1.22", normalized["收益回撤比"])
        assertEquals("54.20%", normalized["胜率"])

        val record = AssetRecord(
            id = "POS-TEST", type = AssetType.BACKTEST, module = "bridge002.rc", title = "Test",
            version = "1", updatedAt = "2026-12-16T00:00:00Z", summary = "", metrics = emptyMap(),
            points = emptyList(), simulated = false, content = "", strategyVersion = null,
            parameters = emptyMap(), rangeStart = null, rangeEnd = null, evidence = emptyList(),
            related = emptyList(), nativeMetrics = normalized,
        )
        assertEquals(
            listOf(
                "累积净值" to "3.45",
                "年化收益" to "22.50%",
                "最大回撤" to "-18.40%",
                "夏普比率" to "—",
                "收益回撤比" to "1.22",
            ),
            record.cryptoHighlightPairs(),
        )
    }

    @Test fun nonFiniteAndFiniteSharpeValuesFollowOfficialRules() {
        assertEquals("—", formatOptionalScalar(Double.NaN))
        assertEquals("—", formatOptionalScalar(Double.POSITIVE_INFINITY))
        assertEquals("—", formatOptionalScalar(Double.NEGATIVE_INFINITY))
        assertEquals("—", formatOptionalScalar("未提供"))
        assertEquals("—", formatOptionalScalar(""))
        assertEquals("1.85", formatOptionalScalar(1.85))
    }

    @Test fun parsesBawExperimentsAcrossIntervalsAndSeparatesCostColumns() {
        val payload = JSONArray(
            """
            [
              {
                "run_id": "RUN-1", "asset": "EXP-A", "registered": true, "bars": 52079,
                "range": ["2020-01-01", "2025-12-31"],
                "metrics": {"net": 4.12, "annual": 0.265, "maxDD": -0.214, "sharpe": null, "calmar": 1.24, "turnover": 1250000.0, "fees": 420.5, "funding": -18.25}
              },
              {
                "run_id": "RUN-2", "asset": "EXP-B", "registered": false, "bars": 26000,
                "range": ["2023-01-01", "2025-12-31"],
                "metrics": {"net": 1.85, "annual": 0.228, "maxDD": -0.145, "sharpe": null, "calmar": 1.57, "turnover": 480000.0, "fees": 195.0, "funding": 12.1}
              },
              {
                "run_id": "RUN-3", "asset": "EXP-C", "registered": true, "bars": 52079,
                "range": ["2020-01-01", "2025-12-31"],
                "metrics": {"net": 3.50, "annual": 0.231, "maxDD": -0.190, "sharpe": 1.42, "calmar": 1.21, "turnover": 980000.0, "fees": 310.0, "funding": 0.0}
              }
            ]
            """.trimIndent(),
        )
        val parsed = parseNativeExperiments(payload)
        assertEquals(3, parsed.size)
        assertNull(parsed[0].sharpe)
        assertEquals("—", parsed[0].sharpeDisplay())
        assertEquals("4.12 倍", parsed[0].netDisplay())
        assertEquals("26.50%", parsed[0].annualDisplay())
        assertEquals("-21.40%", parsed[0].maxDdDisplay())
        assertEquals("1.24", parsed[0].calmarDisplay())
        assertEquals("1,250,000", parsed[0].turnoverDisplay())
        assertEquals("420.50", parsed[0].feesDisplay())
        assertEquals("-18.25", parsed[0].fundingDisplay())
        assertEquals("1.42", parsed[2].sharpeDisplay())

        val groups = groupExperimentsByInterval(parsed)
        assertEquals(2, groups.size)
        assertEquals("2020-01-01 至 2025-12-31", groups[0].first)
        assertEquals(listOf("EXP-A", "EXP-C"), groups[0].second.map { it.displayName })
        assertEquals("2023-01-01 至 2025-12-31", groups[1].first)
        assertEquals(listOf("EXP-B"), groups[1].second.map { it.displayName })
    }
}
