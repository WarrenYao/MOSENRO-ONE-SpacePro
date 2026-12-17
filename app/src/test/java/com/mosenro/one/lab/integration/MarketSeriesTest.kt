package com.mosenro.one.lab.integration

import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class MarketSeriesTest {
    private val first = LocalDate.of(2026, 1, 1)
    private val middle = first.plusDays(1)
    private val last = first.plusDays(2)
    private val base = MarketSeries(MarketKey("LAB-A", "1"), "测试甲", "单位", Instant.EPOCH, listOf(
        MarketPoint(first, BigDecimal("1.0100")), MarketPoint(middle, BigDecimal("2.10")),
        MarketPoint(last, BigDecimal("3.00"))))
    private val peer = base.copy(key = MarketKey("LAB-B", "2"), points = listOf(base.points.first(), base.points.last()))
    private val unrelated = base.copy(key = MarketKey("LAB-C", "1"), industry = "测试乙")

    @Test fun filtersExactSecurityVersionAndIndustryWithNoCrossGrantLeakage() {
        val feed = MarketUniverse.authorized("lab", true, setOf(base.key, unrelated.key, peer.key.copy(version = "1")),
            listOf(base, peer, unrelated))
        assertEquals(setOf(base.key, unrelated.key), feed.keys)
        val view = feed.compare("测试甲", setOf(base.key, unrelated.key, peer.key), first, last)
        assertEquals(listOf(base), view.series)
        assertNull(view.value(peer.key, first))
        assertNull(view.value(unrelated.key, first))
        assertEquals(listOf(unrelated), feed.compare("测试乙", feed.keys, first, last).series)
    }

    @Test fun sharedObservationCursorPreservesPrecisionAndMissingDatesWithoutInterpolation() {
        val feed = MarketUniverse.authorized("lab", true, setOf(base.key, peer.key), listOf(base, peer))
        val view = feed.compare("测试甲", feed.keys, first, middle)
        assertEquals(listOf(first, middle), view.dates)
        assertTrue(view.gaps)
        assertEquals(BigDecimal("1.0100"), view.value(base.key, first))
        assertEquals(BigDecimal("2.10"), view.value(base.key, middle))
        assertNull(view.value(peer.key, middle))
        assertNull(view.value(base.key, last))
        assertFalse(feed.compare("测试甲", setOf(base.key), first, last).gaps)
        assertEquals(3, feed.series.first().points.size)
        assertThrows(IllegalArgumentException::class.java) { feed.compare("测试甲", feed.keys, last, first) }
    }

    @Test fun rejectsAmbiguousVersionsAndNonMonotonicPricesByDate() {
        assertThrows(IllegalArgumentException::class.java) {
            MarketUniverse.authorized("lab", true, setOf(base.key), listOf(base, base))
        }
        assertThrows(IllegalArgumentException::class.java) { base.copy(points = base.points.reversed()) }
        assertThrows(IllegalArgumentException::class.java) { base.copy(points = base.points + base.points.last()) }
    }

    @Test fun associatedResearchRequiresExactLiveGrant() {
        val approved = BridgeResource.BAW
        val ref = MarketLink(approved.module, approved.assetId, approved.version)
        val row = base.copy(links = listOf(ref, ref, ref.copy(version = "999"), ref.copy(module = "unknown")))
        val catalog = BridgeCatalog("test", emptyList(), setOf(approved.scope), setOf(approved.path))
        assertEquals(listOf(approved), row.authorizedResearch(catalog))
        assertTrue(row.authorizedResearch(catalog.copy(scopes = emptySet())).isEmpty())
        assertTrue(row.authorizedResearch(catalog.copy(paths = emptySet())).isEmpty())
    }

    @Test fun isolatedSeriesRequiresExplicitFixtureScopeAndCanBeRevoked() {
        val manifest = JSONObject("""{
          "bridge_revision":"MOS-ONE-BRIDGE-002-r1","resource_contract":"$BRIDGE_003","resources":[],
          "approved_scopes":["lab.market"],"lab_market":{
            "source":"astra-lab","actions":["read"],"approved":[{"symbol":"LAB-A","version":"1"}],
            "series":[{"symbol":"LAB-A","version":"1","industry":"测试甲","unit":"测试单位",
               "updated_at":"2026-01-02T12:00:00Z","points":[["2026-01-01","2.300"]],"links":[]},
               {"symbol":"LAB-B","version":"2"}]
          }
        }""")
        assertNull(manifest.toBridgeCatalog(false).market)
        val active = manifest.toBridgeCatalog(true)
        val feed = requireNotNull(active.market)
        assertTrue(feed.isolated)
        assertEquals(setOf(base.key), feed.keys)
        assertEquals(BigDecimal("2.300"), feed.series.single().points.single().close)
        val revoked = active.copy(scopes = emptySet())
        assertTrue(revoked.narrows(active))
        assertNull(revoked.market)
        manifest.getJSONObject("lab_market").getJSONArray("actions").put("write")
        assertThrows(IllegalArgumentException::class.java) { manifest.toBridgeCatalog(true) }
    }
}
