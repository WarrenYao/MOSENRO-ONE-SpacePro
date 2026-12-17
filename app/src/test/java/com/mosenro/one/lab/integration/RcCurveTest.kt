package com.mosenro.one.lab.integration

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.time.format.ResolverStyle

class RcCurveTest {
    @Test fun comparisonIsWindowAndVersionScopedAndClearsOnRevoke() {
        val state = DetailComparisons()
        val a = BridgeResource.RC125
        val b = BridgeResource.RC124
        val key = "desk" to "object"
        state.select(key, a, b)
        assertEquals(b, state.peer(key, a))
        assertEquals(null, state.peer("other" to "object", a))
        assertEquals(null, state.peer(key, a.copy(version = "2")))
        state.close(key)
        assertEquals(null, state.peer(key, a))
        state.select(key, a, b)
        state.clear()
        assertEquals(null, state.peer(key, a))
    }

    @Test fun equalEndpointsAloneCannotAuthorizeOverlay() {
        val t = (0..3).map { "2024-01-01 0$it:00:00" }
        val a = curveWith(listOf(t[0], t[1], t[3]))
        assertTrue(a.sameAxis(a))
        assertTrue(!a.sameAxis(curveWith(listOf(t[0], t[2], t[3]))))
        val csv = t.filterIndexed { i, _ -> i != 2 }.joinToString("\n", prefix = "candle_begin_time,net_value,drawdown\n") { "$it,100,0" }
        assertTrue(!a.sameAxis(parseRcCurve(csv.toByteArray(), 3)))
    }

    @Test fun compareLabelsPreserveUniqueIdsAndDisambiguateAssetRevisions() {
        val a = BridgeResource.RC125
        val b = BridgeResource.RC124
        val newer = a.copy(id = "LAB-RUN-TWO", version = "2", isolated = true)
        assertEquals("POS-000125", a.comparisonLabel(listOf(a)))
        assertEquals("POS-000125", a.comparisonLabel(listOf(b, a)))
        val selection = listOf(newer, b, a)
        assertEquals(listOf("POS-000125 · v2", "POS-000124", "POS-000125 · v1"),
            selection.map { it.comparisonLabel(selection) })
    }

    private val strict = DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm:ss").withResolverStyle(ResolverStyle.STRICT)

    private fun curveWith(timestamps: List<String>): RcCurve {
        val csv = timestamps.joinToString("\n", prefix = "candle_begin_time,net_value,drawdown\n") { "$it,1,0" }
        return parseRcCurve(csv.toByteArray(), timestamps.size)
    }

    @Test fun closedWindowUsesOriginalRowsAndRequiresBothEndpoints() {
        val t = (0..4).map { "2024-01-01 0$it:00:00" }
        val curve = curveWith(t)
        fun span(a: String, b: String) = drawdownSpan(mapOf(
            "最大回撤开始时间" to a, "最大回撤结束时间" to b))
        val range = requireNotNull(span(t[1], t[3]))
        assertEquals(3, curve.closed(range)?.rows)
        assertEquals(5, curve.originalRows)
        assertEquals(null, curve.closed(range.first + 1..range.last))
        assertEquals(null, span(t[3], t[1]))
        assertEquals(null, span("bad", t[3]))
    }

    @Test fun utcSecondsMatchStrictParsingForLeapDaysBoundariesAndExtendedYears() {
        val timestamps = listOf(
            "-0001-12-31 23:59:59", "0000-02-29 00:00:00", "0001-01-01 00:00:00",
            "1900-02-28 23:59:59", "1900-03-01 00:00:00", "1969-12-31 23:59:59",
            "1970-01-01 00:00:00", "2000-02-29 12:34:56", "2024-02-29 23:59:59",
            "2024-03-01 00:00:00", "9999-12-31 23:59:59", "+10000-01-01 00:00:00",
        )
        val expected = timestamps.map { LocalDateTime.parse(it, strict).toEpochSecond(ZoneOffset.UTC) }
        assertEquals(expected, curveWith(timestamps).samples.map { it.timestamp })
    }

    @Test fun invalidCalendarFieldsAndNonstandardFormatsRetainStrictFailures() {
        val invalid = listOf(
            "1900-02-29 00:00:00", "2023-02-29 00:00:00", "2024-04-31 00:00:00",
            "2024-00-01 00:00:00", "2024-13-01 00:00:00", "2024-01-00 00:00:00",
            "2024-01-01 24:00:00", "2024-01-01 23:60:00", "2024-01-01 23:59:60",
            "2024-1-01 00:00:00", "2024-01-01 00:00:00Z", "+2024-01-01 00:00:00",
        ) + "2024-02-29 12:34:56".let { stamp ->
            stamp.indices.map { i -> stamp.replaceRange(i, i + 1, if (stamp[i].isDigit()) "０" else "/") }
        }
        for (stamp in invalid) {
            val original = assertThrows(stamp, DateTimeParseException::class.java) { LocalDateTime.parse(stamp, strict) }
            val actual = assertThrows(stamp, DateTimeParseException::class.java) {
                curveWith(listOf(stamp, "9999-12-31 23:59:59"))
            }
            assertEquals(stamp, original.errorIndex, actual.errorIndex)
        }
    }

    @Test fun sampledPointsPreserveBothExtremaWithoutEstimatingValues() {
        val values = listOf("1,0", "4,-0.1", "2,-0.7", "3,-0.3", "1.5,-0.2", "2.5,-0.4", "1.7,-0.5")
        val bytes = ("candle_begin_time,net_value,drawdown\n" + values.mapIndexed { index, value ->
            "2026-01-01 00:00:0$index,$value"
        }.joinToString("\n")).toByteArray()
        val curve = parseRcCurve(bytes, values.size, buckets = 1)
        assertEquals(7, curve.originalRows)
        assertTrue(curve.samples.size < values.size)
        assertEquals(4.0, curve.samples.maxOf(CurveSample::net), 0.0)
        assertEquals(-0.7, curve.samples.minOf(CurveSample::drawdown), 0.0)
        assertTrue(curve.samples.zipWithNext().all { (a, b) -> a.timestamp < b.timestamp })
    }
}
