package com.mosenro.one.lab.objects

import java.time.Instant

/** Status strings may outlive a grant. Keep enterprise titles out of them even while online. */
internal fun SpatialObject.operationLabel(): String = when {
    reference.provenance == Provenance.AUTHORIZED -> "业务引用"
    reference.issuer != null -> "测试引用"
    else -> title
}

/** Resolve each selected version separately. A portable reference omits timestamps.
 * Never take the issuer from a candidate, or silently collapse distinct visible instances. */
internal fun ObjectLayout.comparisonMembers(
    expected: List<ResourceRef>,
    candidateIds: Set<String>,
): List<SpatialObject> {
    val keys = expected.map { it.copy(updatedAt = null) }
    if (keys.size != 2 || keys.distinct().size != 2 || keys[0].issuer.isNullOrBlank() ||
        keys.any { it.provenance != Provenance.AUTHORIZED || it.issuer != keys[0].issuer }) return emptyList()
    return keys.map { identity ->
        objects.values.singleOrNull { item ->
            item.configPart == null && item.id in candidateIds && visible(item.id) && item.kind == ObjectKind.BACKTEST &&
                item.reference.copy(updatedAt = null) == identity
        } ?: return emptyList()
    }
}

/** The research desk selects versions, not local instance IDs. Never choose between
 * copies or recreate an existing result simply because it is off the desktop. */
internal sealed interface BacktestPair {
    data class Ready(val missing: List<Int>) : BacktestPair
    data class Grouped(val id: String) : BacktestPair
    data class Blocked(val reason: String) : BacktestPair
}

internal fun ObjectLayout.backtestPair(expected: List<ResourceRef>): BacktestPair {
    val keys = expected.map { it.copy(updatedAt = null) }
    if (keys.size != 2 || keys[0] == keys[1] || keys[0].issuer.isNullOrBlank() ||
        keys.any { it.provenance != Provenance.AUTHORIZED || it.issuer != keys[0].issuer ||
            it.module != keys[0].module }) {
        return BacktestPair.Blocked("请选择同一授权来源的两个不同回测版本。")
    }
    val members = keys.mapIndexed { index, key ->
        val matches = objects.values.filter {
            it.kind == ObjectKind.BACKTEST && it.configPart == null && it.reference.copy(updatedAt = null) == key
        }
        if (matches.size > 1) return BacktestPair.Blocked("同一版本有多个实例，请在业务文件中核对要合并的对象。")
        val match = matches.singleOrNull()
        val stamp = match?.reference?.updatedAt
        val current = expected[index].updatedAt
        if (stamp != null && (current == null || !runCatching {
                Instant.parse(stamp) == Instant.parse(current)
            }.getOrDefault(false))) {
            return BacktestPair.Blocked("本地引用与当前版本时间不符，请先核对原始结果。")
        }
        match
    }
    val ids = members.filterNotNull().map { it.id }
    val parent = ids.firstOrNull()?.let { relationships[it]?.parent }
    if (ids.size == 2 && parent != null && objects[parent]?.kind == ObjectKind.GROUP &&
        objects[parent]?.reference?.module == "workspace.backtests" &&
        ids.all { relationships[it]?.action == DropAction.COMBINE } &&
        children(parent).toSet() == ids.toSet()) {
        return if (visible(parent)) BacktestPair.Grouped(parent)
        else BacktestPair.Blocked("已有比较组，请先在业务文件中取出或恢复。")
    }
    if (ids.any { !visible(it) }) return BacktestPair.Blocked("结果已收起、收纳、忽略或在其他组内，请先在业务文件中恢复。")
    if (ids.any { objects.getValue(it).sync != SyncMode.LOCKED }) {
        return BacktestPair.Blocked("请先在结果详情锁定两个版本。")
    }
    return BacktestPair.Ready(members.indices.filter { members[it] == null })
}
