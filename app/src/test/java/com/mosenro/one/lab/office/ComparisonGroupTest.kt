package com.mosenro.one.lab.office

import com.mosenro.one.lab.integration.AssetRecord
import com.mosenro.one.lab.integration.AssetType
import com.mosenro.one.lab.integration.BridgeCatalog
import com.mosenro.one.lab.integration.BridgeResource
import com.mosenro.one.lab.integration.BridgeRunCurve
import com.mosenro.one.lab.integration.ReadonlyCache
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ComparisonGroupTest {
    private val issuer = "https://primary.example"
    private val sources = listOf(BridgeResource.RC125, BridgeResource.RC124)
    private val catalog = BridgeCatalog("revision", emptyList(), setOf("rc"), sources.map { it.path }.toSet(),
        candidates = sources)
    private val pair = sources.map { source ->
        AssetRecord(source.assetId, AssetType.BACKTEST, source.module, source.title, source.version,
            "2026-01-19T10:00:00Z", "", emptyMap(), emptyList(), false, "", null, emptyMap(), null, null,
            emptyList(), emptyList(), curveSource = BridgeRunCurve(source, 52_079))
    }

    @Test fun currentRunRecordsAreRequiredButNoCurveDownloadIsNeeded() {
        val cache = ReadonlyCache()
        cache.put(issuer, pair.first())
        assertFalse(catalog.canGroupRuns(issuer, pair, cache))
        cache.put(issuer, pair.last())
        assertTrue(catalog.canGroupRuns(issuer, pair, cache))
        assertTrue(catalog.canGroupRuns(issuer, pair.reversed(), cache))
        assertFalse(catalog.canGroupRuns("https://another.example", pair, cache))
        assertFalse(catalog.canGroupRuns(issuer, listOf(pair.first(), pair.first()), cache))
        assertFalse(catalog.copy(isolated = true).canGroupRuns(issuer, pair, cache))
        assertFalse(catalog.copy(paths = setOf(sources.first().path)).canGroupRuns(issuer, pair, cache))
        val next = pair.last().copy(summary = "重新核验")
        cache.put(issuer, next)
        assertFalse(catalog.canGroupRuns(issuer, pair, cache))
        assertTrue(catalog.canGroupRuns(issuer, listOf(pair.first(), next), cache))
    }

    @Test fun mismatchedCachedProvenanceOrRunCannotAuthoriseAnObjectGroup() {
        val cache = ReadonlyCache()
        cache.put(issuer, pair.first())
        val b = pair.last()
        for (invalid in listOf(b.copy(simulated = true), b.copy(type = AssetType.RC_RESULT),
            b.copy(curveSource = pair.first().curveSource), b.copy(version = "2"))) {
            cache.put(issuer, invalid)
            assertFalse(catalog.canGroupRuns(issuer, listOf(pair.first(), invalid), cache))
        }
    }
}
