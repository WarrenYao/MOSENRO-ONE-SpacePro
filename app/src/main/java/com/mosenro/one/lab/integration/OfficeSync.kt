package com.mosenro.one.lab.integration

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async

/** Only the already authorised projections of one directory. A child may finish ahead of
 * the event list, but it never mutates the session or cancels another read on an HTTP error.
 * The owning scope cancels all work together. A 401/403 still revokes the reader at the socket. */
internal fun <T> CoroutineScope.readAhead(fetch: () -> T) = async(Dispatchers.IO) {
    try {
        Result.success(fetch())
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (failure: Exception) {
        Result.failure(failure)
    }
}

internal fun matchesRequest(sameReader: Boolean, active: Boolean, currentEpoch: Int, startedEpoch: Int) =
    sameReader && active && currentEpoch == startedEpoch

internal fun BridgeCatalog.officeResource(selectedId: String?, requested: BridgeResource? = null): BridgeResource? {
    val tasks = resources.filter { it.scope == "office" }
    if (requested != null) return requested.takeIf { it in tasks }
    return tasks.singleOrNull { it.id == selectedId } ?: tasks.singleOrNull()
}

internal enum class OfficeExtra { EVENTS, ACCEPTANCE }

internal fun Exception.requiresRevalidation(): Boolean = when (this) {
    is GatewayStatus -> accessDisposition(code) == AccessDisposition.REVALIDATE
    is IllegalArgumentException, is IllegalStateException, is org.json.JSONException, is java.time.DateTimeException -> true
    else -> false
}

internal fun readFailure(failure: Exception) = when {
    failure is GatewayStatus -> "HTTP ${failure.code} · " +
        if (failure.requiresRevalidation()) "请重新同步目录" else "读取失败"
    failure.requiresRevalidation() -> "授权目录或资源校验失败，请重新同步"
    failure is java.net.UnknownHostException -> "入口域名无法解析 · 请检查授权网络"
    failure is java.net.SocketTimeoutException -> "HTTPS 请求超时 · 可重新连接"
    failure is javax.net.ssl.SSLException -> "TLS 校验失败 · 可重新连接"
    else -> "网络或 TLS 异常 · 可重新连接"
}

/** Per-version reads never acquire the Office foreground gate. Only the current
 * directory may publish results. A rejected identity always reaches the owner. */
internal suspend fun <T> readDocument(
    fetch: () -> T, current: () -> Boolean, reject: (Exception) -> Unit,
    unavailable: (String) -> Unit, accept: (T) -> Unit,
) {
    val result = kotlinx.coroutines.coroutineScope { readAhead(fetch).await() }
    val failure = result.exceptionOrNull() as Exception?
    when {
        failure is GatewayStatus && failure.code.deniesSession() -> reject(failure)
        !current() -> return
        failure == null -> accept(result.getOrThrow())
        failure.requiresRevalidation() -> reject(failure)
        else -> unavailable(readFailure(failure))
    }
}
