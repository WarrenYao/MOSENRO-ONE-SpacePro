package com.mosenro.one.lab.integration

import java.io.ByteArrayInputStream
import java.time.DateTimeException
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.ResolverStyle

internal const val MAX_CURVE_ROWS = 100_000

internal data class CurveSample(val timestamp: Long, val net: Double, val drawdown: Double)

internal enum class CurveWindow(val title: String) {
    FULL("全期"), YEAR("近一年"), QUARTER("近 90 天");

    fun startsAt(end: Long): Long {
        val day = Instant.ofEpochSecond(end).atOffset(ZoneOffset.UTC).toLocalDate()
        val first = when (this) {
            FULL -> return Long.MIN_VALUE
            YEAR -> day.minusYears(1).plusDays(1)
            QUARTER -> day.minusDays(89)
        }
        return first.atStartOfDay().toEpochSecond(ZoneOffset.UTC)
    }
}

internal class CurveSection(val rows: Int, val samples: List<CurveSample>) {
    val start = samples.first().timestamp
    val end = samples.last().timestamp
}

internal class RcCurve(private val sections: Map<CurveWindow, CurveSection>, private val raw: List<CurveSample>) {
    fun sameAxis(other: RcCurve): Boolean =
        raw.size == other.raw.size && raw.first().net == other.raw.first().net &&
            raw.indices.all { raw[it].timestamp == other.raw[it].timestamp }

    fun closed(span: LongRange): CurveSection? {
        val a = raw.binarySearchBy(span.first) { it.timestamp }
        val b = raw.binarySearchBy(span.last) { it.timestamp }
        if (a < 0 || b <= a) return null
        return sampleCurve(raw.subList(a, b + 1), 180)
    }
    val samples get() = section(CurveWindow.FULL).samples
    val originalRows get() = section(CurveWindow.FULL).rows
    fun section(window: CurveWindow) = sections.getValue(window)
}

private val rcTimestamp = DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm:ss").withResolverStyle(ResolverStyle.STRICT)

private fun String.asciiPair(offset: Int): Int {
    val tens = this[offset] - '0'
    val ones = this[offset + 1] - '0'
    return if (tens in 0..9 && ones in 0..9) tens * 10 + ones else -1
}

/** Avoid formatter field maps on ordinary rows. Keep strict parsing for extended years and errors. */
private fun parseRcTimestamp(value: String): LocalDateTime {
    if (value.length == 19 && value[4] == '-' && value[7] == '-' && value[10] == ' ' &&
        value[13] == ':' && value[16] == ':') {
        val century = value.asciiPair(0)
        val year = value.asciiPair(2)
        val month = value.asciiPair(5)
        val day = value.asciiPair(8)
        val hour = value.asciiPair(11)
        val minute = value.asciiPair(14)
        val second = value.asciiPair(17)
        if (century >= 0 && year >= 0 && month >= 0 && day >= 0 && hour >= 0 && minute >= 0 && second >= 0) {
            try {
                return LocalDateTime.of(century * 100 + year, month, day, hour, minute, second)
            } catch (_: DateTimeException) {
                // Let the original formatter report invalid dates and times as DateTimeParseException.
            }
        }
    }
    return LocalDateTime.parse(value, rcTimestamp)
}

/** Sample each time window from its source rows on the worker thread, never from an overview.
 * Keep both extrema, first and last original values per bucket, with no invented or averaged rows. */
private fun sampleCurve(rows: List<CurveSample>, buckets: Int): CurveSection {
    val bucketSize = (rows.size + buckets - 1) / buckets
    val result = ArrayList<CurveSample>(buckets * 6)
    for (offset in rows.indices step bucketSize) {
        val bucket = rows.subList(offset, minOf(rows.size, offset + bucketSize))
        val retained = setOf(bucket.first(), bucket.last(), bucket.minBy { it.net }, bucket.maxBy { it.net },
            bucket.minBy { it.drawdown }, bucket.maxBy { it.drawdown })
        result.addAll(retained.sortedBy(CurveSample::timestamp))
    }
    return CurveSection(rows.size, result)
}

internal fun parseRcCurve(bytes: ByteArray, expectedRows: Int, buckets: Int = 180): RcCurve {
    require(expectedRows in 2..MAX_CURVE_ROWS && buckets in 1..1_000)
    val rows = ArrayList<CurveSample>(expectedRows)
    var previous = Long.MIN_VALUE
    ByteArrayInputStream(bytes).bufferedReader(Charsets.UTF_8).use { reader ->
        require(reader.readLine() == "candle_begin_time,net_value,drawdown")
        reader.lineSequence().forEach { line ->
            val columns = line.split(',', limit = 4)
            require(columns.size == 3 && rows.size < expectedRows)
            val stamp = parseRcTimestamp(columns[0]).toEpochSecond(ZoneOffset.UTC)
            val net = columns[1].toDouble()
            val drawdown = columns[2].toDouble()
            require(stamp > previous && net.isFinite() && drawdown.isFinite())
            previous = stamp
            rows += CurveSample(stamp, net, drawdown)
        }
    }
    require(rows.size == expectedRows)
    return RcCurve(CurveWindow.entries.associateWith { window ->
        val start = window.startsAt(previous)
        val index = rows.binarySearchBy(start) { it.timestamp }
        val first = if (index < 0) index.inv() else index
        sampleCurve(rows.subList(first, rows.size), buckets)
    }, rows)
}

internal fun drawdownSpan(metrics: Map<String, String>): LongRange? = runCatching {
    fun stamp(key: String) = parseRcTimestamp(metrics.getValue(key)).toEpochSecond(ZoneOffset.UTC)
    stamp("最大回撤开始时间")..stamp("最大回撤结束时间")
}.getOrNull()?.takeIf { it.first < it.last }
