package com.mosenro.one.lab.integration

import java.time.Instant

internal fun Int.deniesSession() = this == 401 || this == 403

internal enum class AccessDisposition { REAUTHENTICATE, REVALIDATE, KEEP_SNAPSHOT }

internal fun accessDisposition(status: Int) = when {
    status.deniesSession() -> AccessDisposition.REAUTHENTICATE
    status == 404 || status == 410 -> AccessDisposition.REVALIDATE
    else -> AccessDisposition.KEEP_SNAPSHOT
}

// A newly added resource is harmless. A narrowed permission, changed resource seal or
// removed attachment invalidates any dependent cached objects and in-flight responses.
internal fun BridgeCatalog.narrows(previous: BridgeCatalog): Boolean =
    !scopes.containsAll(previous.scopes) || !paths.containsAll(previous.paths) ||
        !legacyPaths.containsAll(previous.legacyPaths) || !resources.containsAll(previous.resources) ||
        !eventGrants.containsAll(previous.eventGrants) || (previous.acceptanceAvailable && !acceptanceAvailable) ||
        !market?.keys.orEmpty().containsAll(previous.market?.keys.orEmpty()) ||
        isolated != previous.isolated || contract != previous.contract

internal fun updateEventState(
    existing: Set<String>, issuer: String, module: String, id: String, state: String,
): Set<String> {
    require(state in setOf("read", "later"))
    val prefix = "$issuer|${identifier(module)}|${identifier(id)}|"
    return existing.filterNotTo(linkedSetOf()) { it.startsWith(prefix) }.apply { add(prefix + state) }
}

internal fun dataFreshness(
    health: ConnectionHealth, authDenied: Boolean, isolated: Boolean, lastSuccess: Instant?,
): String {
    if (authDenied) return "授权已失效 · 重新连接并同步目录后可重新读取"
    val origin = if (isolated) "隔离模拟 · " else ""
    return origin + when {
        health == ConnectionHealth.DISCONNECTED -> "未连接 · 仅保留本地引用"
        health == ConnectionHealth.ISSUE && lastSuccess == null -> "当前不可读取 · 请重新连接"
        health == ConnectionHealth.ISSUE -> "连接异常 · 仅显示上次成功读取的快照 · $lastSuccess"
        health == ConnectionHealth.CONNECTING -> "同步中 · 已显示内容来自上次读取"
        else -> "只读快照 · 最近成功读取 $lastSuccess"
    }
}

/** A successful request to 001 cannot refresh a failed 002 directory. */
internal fun catalogReady(health: ConnectionHealth, stale: Boolean): Boolean =
    health == ConnectionHealth.CONNECTED && !stale

internal enum class BridgePart { ACCEPTANCE, CATALOG }

internal fun sourceFreshness(label: String, lastRead: Instant?, issue: String?): String {
    val data = when {
        issue == null -> lastRead?.let { "最近读取 $it" } ?: "尚未读取"
        lastRead == null -> "当前不可用 · $issue"
        else -> "仅上次快照 $lastRead · $issue"
    }
    return "$label · $data"
}
