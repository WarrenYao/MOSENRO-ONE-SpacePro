package com.mosenro.one.lab.office

import com.mosenro.one.lab.integration.AssetRecord
import com.mosenro.one.lab.integration.AssetType
import com.mosenro.one.lab.integration.projectionDigest

/** A span in a historical configuration. Never execute, decode escapes or coerce numeric strings.
 * Lists and tuples use one-based positions. Map keys are literal field names. */
internal class SourceTerm(
    private val source: String, private val from: Int, private val until: Int,
    val shape: Char, val children: Map<String, SourceTerm>,
) {
    val raw: String get() = source.substring(from, until)
    operator fun get(field: String) = children[field]
    fun sequence() = shape == '[' || shape == '('
    val size get() = children.size
}

/** RC currently supplies strategy_pool as a string containing dictionaries, tuples and lists.
 * Only recognise the data syntax we can show losslessly. Unknown forms stay in the raw viewer. */
private class PoolText(private val input: String) {
    private var at = 0
    private fun peek(): Char? {
        while (at < input.length && input[at].isWhitespace()) at++
        return input.getOrNull(at)
    }
    private fun take(c: Char): Boolean {
        if (peek() != c) return false
        at++
        return true
    }
    private fun quote() {
        val end = input[at++]
        require(end == '\'' || end == '"')
        while (at < input.length) {
            when (input[at++]) {
                end -> return
                '\\' -> { require(at < input.length); at++ }
                '\n', '\r' -> errorInValue()
            }
        }
        errorInValue()
    }
    private fun errorInValue(): Nothing = throw IllegalArgumentException("无法按配置结构定位")
    private val parse = DeepRecursiveFunction<Unit, SourceTerm> {
        val head = peek() ?: errorInValue()
        val start = at
        val parts = linkedMapOf<String, SourceTerm>()
        val close = when (head) { '{' -> '}'; '[' -> ']'; '(' -> ')'; else -> null }
        if (close != null) {
            at++
            while (!take(close)) {
                val key = if (head == '{') {
                    require(peek() != null)
                    val pos = at
                    quote()
                    val name = input.substring(pos + 1, at - 1)
                    require(field.matches(name) && name !in parts && take(':'))
                    name
                } else (parts.size + 1).toString()
                parts[key] = callRecursive(Unit)
                if (take(close)) break
                require(take(','))
            }
        } else if (head == '\'' || head == '"') {
            quote()
        } else {
            while (at < input.length && input[at] !in ",]})" && !input[at].isWhitespace()) at++
            require(scalar.matches(input.substring(start, at)))
        }
        SourceTerm(input, start, at, if (close != null) head else '=', parts)
    }
    fun read(): SourceTerm = parse(Unit).also { require(peek() == null) }

    companion object {
        private val field = Regex("[A-Za-z_][A-Za-z_0-9]*")
        private val scalar = Regex("""True|False|None|true|false|null|[+-]?(?:\d++(?:\.\d*+)?|\.\d++)(?:[eE][+-]?\d++)?""")
    }
}

internal class PoolConfiguration private constructor(val root: SourceTerm) {
    val groups get() = root.children.values.toList()
    val canBrowse get() = root.size > 0
    fun strategyGroup(number: Int) = if (number > 0) groups.getOrNull(number - 1) else null
    val strategyCount = groups.sumOf { it["strategy_list"]!!.size }

    companion object {
        fun read(value: String?): PoolConfiguration? {
            if (value == null) return null
            val root = try { PoolText(value).read() } catch (_: IllegalArgumentException) { return null }
            if (root.shape != '[' || root.children.values.any { group ->
                val strategies = group["strategy_list"]
                strategies?.shape != '[' || strategies.children.values.any { it.shape != '{' }
            }) return null
            return PoolConfiguration(root)
        }
    }
}

internal data class PoolDifference(val path: List<String>, val left: String?, val right: String?) {
    val group get() = path.firstOrNull()?.toIntOrNull()
    val strategy get() = if (path.getOrNull(1) == "strategy_list") path.getOrNull(2)?.toIntOrNull() else null
    val location get() = buildString {
        group?.let { append("第 " + it + " 组") }
        strategy?.let { append(" · 策略 " + it) }
    }
    val field get() = buildString {
        for (name in path.drop(if (strategy != null) 3 else 1)) {
            if (name.toIntOrNull() != null) append("[$name]")
            else { if (isNotEmpty()) append('.'); append(name) }
        }
        if (isEmpty()) append(if (strategy != null) "策略原值" else "组原值")
    }
}

/** Compare positions, never infer common business identities from similarly named strategies.
 * Absence on one side is distinct from zero, false, None, empty strings or an empty list. */
internal fun PoolConfiguration.compare(other: PoolConfiguration): List<PoolDifference> {
    val rows = mutableListOf<PoolDifference>()
    val path = mutableListOf<String>()
    val visit = DeepRecursiveFunction<Pair<SourceTerm?, SourceTerm?>, Unit> { (a,b) ->
        if (a != null && b != null && a.shape == b.shape && a.shape != '=') {
            for (key in a.children.keys + b.children.keys) {
                path.add(key)
                callRecursive(a[key] to b[key])
                path.removeAt(path.lastIndex)
            }
        } else {
            val left = a?.raw
            val right = b?.raw
            if (left != right) rows.add(PoolDifference(path.toList(), left, right))
        }
    }
    visit(root to other.root)
    return rows
}

internal fun AssetRecord.experimentPool(): PoolConfiguration? =
    if (type == AssetType.BACKTEST && curveSource != null) PoolConfiguration.read(parameters["strategy_pool"]) else null

internal class PoolSelection(
    val group: Int, val index: Int, val factor: Int?, val groupName: String?,
    val term: SourceTerm,
) {
    val label get() = "第 $group 组 · 策略 $index" + (factor?.let { " · 因子 $it" } ?: "")
    val title get() = if (factor == null) "策略配置 $group.$index" else "因子配置 $group.$index.$factor"
}

/** Derive all positions from the exact pinned record. Store only a view fingerprint next
 * to the existing reference. A different source, run, version or pool cannot satisfy it. */
internal class PoolViews private constructor(val pool: PoolConfiguration, private val binding: String) {
    fun selections(): Sequence<PoolSelection> = sequence {
        pool.groups.forEachIndexed { group, entry ->
            entry["strategy_list"]!!.children.values.forEachIndexed { index, strategy ->
                val name = entry["name"]?.raw
                yield(PoolSelection(group + 1, index + 1, null, name, strategy))
                val factors = strategy["factor_list"]
                if (factors?.sequence() == true) factors.children.values.forEachIndexed { pos, term ->
                    yield(PoolSelection(group + 1, index + 1, pos + 1, name, term))
                }
            }
        }
    }

    fun key(part: PoolSelection) = projectionDigest(binding, part.group.toString(), part.index.toString(), part.factor?.toString())
    fun find(seal: String) = selections().firstOrNull { key(it) == seal }

    companion object {
        fun of(issuer: String, record: AssetRecord): PoolViews? {
            val resource = record.curveSource?.resource ?: return null
            if (!resource.matchesRun(record)) return null
            val pool = record.experimentPool() ?: return null
            val binding = projectionDigest("pool-part-v1", issuer, resource.module, resource.id,
                resource.assetId, resource.version, resource.digest, resource.json?.sha256,
                record.updatedAt, record.parameters["strategy_pool"])
            return PoolViews(pool, binding)
        }
    }
}
