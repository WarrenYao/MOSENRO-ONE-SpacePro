package com.mosenro.one.lab.integration

internal enum class BridgeCall { CATALOG, ACCEPTANCE, TASK, EVENTS }

/** One synchronous read on the IO worker. Never accept a URL, exception text or response content. */
internal class BridgeTiming(private val kind: BridgeCall, private val clock: () -> Long = System::nanoTime) {
    private val start = clock()
    private var headersAt: Long? = null
    private var bodyAt: Long? = null
    private var parseAt: Long? = null
    private var http = 0

    // responseCode may include connection establishment. It cannot isolate DNS, TLS or server time.
    fun waitingForHeaders() { headersAt = clock() }
    fun receivedHeaders(status: Int) {
        bodyAt = clock()
        http = status.coerceAtLeast(0) // HttpURLConnection may return -1 for an invalid status line.
    }
    fun decoding() { parseAt = clock() }

    fun summary(success: Boolean): String {
        val end = clock()
        val headers = headersAt ?: end
        val body = bodyAt ?: end
        val parse = parseAt ?: end
        val failed = when {
            success -> "none"
            headersAt == null -> "setup"
            bodyAt == null -> "headers"
            http != 200 -> "status"
            parseAt == null -> "body"
            else -> "parse"
        }
        fun ms(from: Long, to: Long) = (to - from) / 1_000_000
        return "kind=${kind.name.lowercase()} http=$http setupMs=${ms(start, headers)} " +
            "headersMs=${ms(headers, body)} bodyMs=${if (http == 200) ms(body, parse) else 0L} " +
            "parseMs=${ms(parse, end)} totalMs=${ms(start, end)} failed=$failed"
    }
}
