package com.mosenro.one.lab.integration

import android.util.Log
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.net.URI
import java.security.MessageDigest
import java.util.concurrent.TimeUnit.SECONDS
import javax.net.ssl.SSLException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request

private const val ATTEMPTS = 3
private const val PROGRESS_STEP = 256 * 1024

internal data class CurveTransfer(val attempt: Int, val bytes: Int = 0, val error: String? = null)

// A previous HTTP/2 transfer closed mid-CSV. The handover supports full GETs only.
// Keep Android trust and hostname verification. A retry always restarts at byte zero.
private val curveClient by lazy {
    OkHttpClient.Builder()
        .protocols(listOf(Protocol.HTTP_1_1))
        .followRedirects(false)
        .followSslRedirects(false)
        .retryOnConnectionFailure(false)
        .connectTimeout(25, SECONDS)
        .readTimeout(50, SECONDS)
        .callTimeout(120, SECONDS)
        .build()
}

internal fun canRetryCurve(failure: IOException, attempt: Int): Boolean =
    attempt < ATTEMPTS && when (failure) {
        is SSLException -> false
        is GatewayStatus -> failure.code in setOf(408, 502, 503, 504)
        else -> true
    }

internal fun readCurveBytes(input: InputStream, expectedBytes: Int, progress: (Int) -> Unit): ByteArray {
    val data = ByteArray(expectedBytes)
    var offset = 0
    var nextProgress = PROGRESS_STEP
    while (offset < data.size) {
        val count = input.read(data, offset, data.size - offset)
        if (count <= 0) throw EOFException("曲线传输中断")
        offset += count
        if (offset >= nextProgress || offset == data.size) {
            progress(offset)
            nextProgress = offset + PROGRESS_STEP
        }
    }
    require(input.read() == -1) { "附件超过交接长度" }
    return data
}

private suspend fun Call.fetchCsv(size: Int, observeStatus: (Int) -> Unit, progress: (Int) -> Unit): ByteArray =
    suspendCancellableCoroutine { continuation ->
        continuation.invokeOnCancellation { cancel() }
        try {
            val bytes = execute().use { response ->
                if (response.code != 200) {
                    observeStatus(response.code)
                    throw GatewayStatus(response.code)
                }
                val body = requireNotNull(response.body)
                val type = body.contentType()
                require(type?.type == "text" && type.subtype == "csv")
                readCurveBytes(body.byteStream(), size, progress)
            }
            continuation.resume(bytes)
        } catch (failure: Exception) {
            continuation.resumeWithException(failure)
        }
    }

internal fun verifiedRcCurve(bytes: ByteArray, source: BridgeRunCurve): RcCurve {
    require(bytes.size == source.expectedBytes)
    val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        .joinToString("") { "%02x".format(it.toInt() and 0xff) }
    require(digest == source.expectedSha256)
    return parseRcCurve(bytes, source.rows)
}

internal suspend fun downloadRcCurve(
    uri: URI, source: BridgeRunCurve, progress: (CurveTransfer) -> Unit,
    observeStatus: (Int) -> Unit, checkSession: () -> Unit,
): GatewayResponse<RcCurve> = withContext(Dispatchers.IO) {
    val request = Request.Builder().url(uri.toURL()).get().header("Accept", "text/csv").build()
    require(request.isHttps)
    val started = System.nanoTime()
    val asset = source.resource.assetId
    for (attempt in 1..ATTEMPTS) {
        ensureActive()
        checkSession()
        progress(CurveTransfer(attempt))
        val bytes = try {
            curveClient.newCall(request).fetchCsv(source.expectedBytes, observeStatus) { count ->
                progress(CurveTransfer(attempt, count))
            }
        } catch (failure: IOException) {
            ensureActive()
            Log.w("BridgeCurve", "asset=$asset attempt=$attempt error=${failure.javaClass.simpleName}")
            if (!canRetryCurve(failure, attempt)) throw failure
            delay(1_000L * attempt)
            continue
        }
        ensureActive()
        checkSession()
        val received = System.nanoTime()
        val curve = verifiedRcCurve(bytes, source)
        val parsed = System.nanoTime()
        Log.i("BridgeCurve", "verified asset=$asset http=200 attempt=$attempt rows=${curve.originalRows} " +
            "samples=${curve.samples.size} bytes=${bytes.size} sha256=${source.expectedSha256} " +
            "transferMs=${(received - started) / 1_000_000} verifyParseMs=${(parsed - received) / 1_000_000}")
        return@withContext GatewayResponse(curve, 200, source.expectedSha256)
    }
    error("下载未完成")
}
