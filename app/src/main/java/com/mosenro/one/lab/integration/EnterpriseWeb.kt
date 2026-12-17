package com.mosenro.one.lab.integration

import android.annotation.SuppressLint
import android.net.Uri
import android.os.Bundle
import android.webkit.CookieManager
import android.webkit.ServiceWorkerController
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Alignment
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.mosenro.one.lab.BuildConfig
import com.mosenro.one.lab.office.OfficeAction
import com.mosenro.one.lab.office.PoolViews
import com.mosenro.one.lab.office.dailyDirectory
import com.mosenro.one.lab.office.OfficePage
import com.mosenro.one.lab.office.officeAction
import com.mosenro.one.lab.objects.OBJECT_DETAIL
import com.mosenro.one.lab.workspace.SmallButton
import com.mosenro.one.lab.workspace.WorkspaceStore
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.platform.containers.LocalSpatialNavigator
import com.pico.spatial.ui.platform.containers.SpatialNavigator
import java.io.ByteArrayInputStream
import java.net.URI
import java.time.Instant
import javax.net.ssl.HttpsURLConnection
import kotlinx.coroutines.launch

internal const val ENTERPRISE_WEB = "EnterpriseReadOnlyWeb"
private const val NATIVE_PATH = "open-native-resource"
private const val WEB_POLICY = "default-src 'self'; script-src 'self' 'unsafe-inline'; " +
    "style-src 'self' 'unsafe-inline'; img-src 'self' data:; font-src 'self' data:; " +
    "connect-src 'self'; frame-src 'none'; worker-src 'none'; object-src 'none'; " +
    "base-uri 'none'; form-action 'none'"

internal fun enterpriseWindowArgs(issuer: String, module: String, workspace: String) = Bundle().apply {
    putString("issuer", issuer)
    putString("module", module)
    putString("workspace", workspace)
}

internal fun SpatialNavigator.openEnterpriseObject(store: WorkspaceStore, record: AssetRecord, issuer: String): String? {
    val session = store.objects
    val reference = record.reference(issuer)
    // A portable layout omits timestamps. Never merge across issuers, provenance or versions.
    val identity = reference.copy(updatedAt = null)
    val matches = session.layout.objects.values.filter {
        it.configPart == null && it.kind == record.kind() && it.reference.copy(updatedAt = null) == identity
    }
    // Reading a filed reference must not silently duplicate it or undo a local ignore.
    val existing = matches.firstOrNull { session.layout.visible(it.id) } ?: matches.firstOrNull()
    val id = existing?.id ?: session.importReference(record.kind(), record.title, reference) ?: return null
    session.select(id)
    openWindowContainer(OBJECT_DETAIL, "${store.workspaceId}:$id", Bundle().apply {
        putString("object", id)
        putString("workspace", store.workspaceId)
    })
    return id
}

/** Only an explicit new-instance action may duplicate an existing local reference. */
internal fun SpatialNavigator.openNewEnterpriseInstance(
    store: WorkspaceStore, record: AssetRecord, issuer: String, configPart: String? = null,
): String? {
    val session = store.enterprise
    if (!session.directoryCurrent || session.access?.issuer != issuer || session.authDenied) return null
    val allowed = session.catalog?.find(record.module, record.id, record.version) ?: return null
    if (store.readonly.official(issuer, allowed) !== record) return null
    val title = if (configPart != null) {
        if (session.dailyDirectory() == null || record.curveSource?.resource != allowed) return null
        val focus = PoolViews.of(issuer, record)?.find(configPart) ?: return null
        "${focus.title} · ${record.id}"
    } else record.title
    val id = store.objects.importReference(record.kind(), title, record.reference(issuer), configPart) ?: return null
    store.objects.select(id)
    openWindowContainer(OBJECT_DETAIL, "${store.workspaceId}:$id", Bundle().apply {
        putString("object", id)
        putString("workspace", store.workspaceId)
    })
    return id
}

@Composable
internal fun EnterpriseWeb(store: WorkspaceStore, issuer: String?, moduleId: String?, workspace: String?) {
    val navigator = LocalSpatialNavigator.current
    val enterprise = store.enterprise
    val reader = enterprise.access?.takeIf { it.issuer == issuer && store.workspaceId == workspace }
    val module = enterprise.modules.firstOrNull { it.id == moduleId }
    val catalog = enterprise.catalog?.takeIf { moduleId == "bridge002" && it.webAvailable }
    val route = module?.web ?: catalog?.let { WebRoute("/v2/web", "/v2/web") }
    val scope = rememberCoroutineScope()
    var reload by remember { mutableStateOf(0) }
    var loadedAt by remember(reader, route, catalog, reload, enterprise.authEpoch) { mutableStateOf<Instant?>(null) }
    var pending by remember(reader, route, enterprise.authEpoch) { mutableStateOf<ResourcePointer?>(null) }
    var officialPath by remember(reader, catalog, enterprise.authEpoch) { mutableStateOf<String?>(null) }

    Column(Modifier.fillMaxSize().padding(vertical = 12.dp, horizontal = 20.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text(module?.title ?: when {
                reader?.isolated == true -> "隔离模拟 · 只读网页"
                catalog != null -> "Bridge 002 正式只读网页"
                else -> "企业网页"
            })
            SmallButton("重新加载网页", reader != null && route != null) { reload++ }
            SmallButton("关闭网页窗口") { navigator.closeWindowContainer() }
            loadedAt?.let { Text("读取 · $it", Modifier.weight(1f), maxLines = 1) }
        }
        if (reader == null || route == null) {
            Text(if (enterprise.authDenied) enterprise.status else "请连接获准入口并同步具有只读网页权限的模块。")
            return@Column
        }
        if (enterprise.health == ConnectionHealth.ISSUE) Text(enterprise.status)
        pending?.let { pointer ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SmallButton("在空间打开 ${pointer.id}", !enterprise.busy) {
                    val session = store.objects
                    scope.launch {
                        enterprise.read(pointer, module?.id, reader, { store.objects === session }) { record, source ->
                            navigator.openEnterpriseObject(store, record, source)
                        }
                    }
                }
                SmallButton("取消打开") { pending = null }
            }
            Text(enterprise.status)
        }
        officialPath?.let { path ->
            val title = catalog?.nativeResource(path)?.title ?: when (path) {
                "/v2/events" -> "企业历史事件"
                "/v1/data-center/datasets" -> "数据中心"
                else -> "连接设置"
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(title, Modifier.weight(1f), maxLines = 1)
                SmallButton("取消跳转") { officialPath = null }
                SmallButton("确认在空间打开链接", !enterprise.busy) {
                    val current = catalog ?: return@SmallButton
                    if (enterprise.access !== reader || enterprise.catalog != current || !current.nativeLink(path)) return@SmallButton
                    val item = current.nativeResource(path)
                    when {
                        item?.scope == "office" -> scope.launch {
                            enterprise.readOfficialTask(item)
                            if (enterprise.access === reader && enterprise.officialTask?.id == item.id) {
                                navigator.officeAction(store, OfficeAction.Open(OfficePage.TASKS))
                            }
                        }
                        item != null -> {
                            val session = store.objects
                            scope.launch {
                                enterprise.readOfficial(item, { store.objects === session }) { asset, source ->
                                    navigator.openEnterpriseObject(store, asset, source)
                                }
                            }
                        }
                        path == "/v2/events" -> navigator.officeAction(store, OfficeAction.Open(OfficePage.MESSAGES))
                        path == "/v1/data-center/datasets" -> navigator.officeAction(store, OfficeAction.Open(OfficePage.DATA))
                        else -> navigator.officeAction(store, OfficeAction.Open(OfficePage.CONNECTION))
                    }
                    officialPath = null
                }
            }
        }
        key(reader, route, catalog, reload, enterprise.authEpoch) {
            AndroidView(
                modifier = Modifier.fillMaxWidth().weight(1f),
                factory = { context ->
                    WebView.setWebContentsDebuggingEnabled(BuildConfig.WEB_FIXTURE_INSPECTION)
                    WebView(context).apply {
                        configureReadOnly(scripts = catalog == null)
                        webViewClient = GatewayWebClient(reader, route, catalog, enterprise::networkFailure,
                            { at -> scope.launch { if (enterprise.access === reader && reader.isActive) loadedAt = at } },
                            { officialPath = it }) { pending = it }
                        loadUrl(reader.address.endpoint(route.path).toASCIIString() + if (catalog == null) "" else "/")
                    }
                },
                onRelease = { view -> view.stopLoading(); view.destroy() },
            )
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
private fun WebView.configureReadOnly(scripts: Boolean) {
    settings.apply {
        javaScriptEnabled = scripts
        allowFileAccess = false
        allowContentAccess = false
        javaScriptCanOpenWindowsAutomatically = false
        setSupportMultipleWindows(false)
        mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW
        blockNetworkLoads = true
        cacheMode = android.webkit.WebSettings.LOAD_NO_CACHE
    }
    ServiceWorkerController.getInstance().serviceWorkerWebSettings.blockNetworkLoads = true
    CookieManager.getInstance().setAcceptThirdPartyCookies(this, false)
    setDownloadListener { _, _, _, _, _ -> }
}

private class GatewayWebClient(
    private val reader: GatewayReader,
    private val route: WebRoute,
    private val catalog: BridgeCatalog?,
    private val onFailure: (GatewayReader, Int) -> Unit,
    private val onMainRead: (Instant) -> Unit,
    private val onOfficialPath: (String) -> Unit,
    private val onResource: (ResourcePointer) -> Unit,
) : WebViewClient() {
    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
        val target = target(request.url) ?: return true
        if (catalog != null) {
            if (request.isForMainFrame && request.method == "GET" && request.hasGesture() &&
                target.rawQuery == null && reader.address.allows(target, "/v2") &&
                catalog.nativeLink(target.rawPath)) onOfficialPath(target.rawPath)
            if (request.isForMainFrame && request.method == "GET" && portalRoot(target)) return false
            if (request.isForMainFrame && request.method == "GET" && request.hasGesture() &&
                target.rawQuery == null && reader.address.allows(target, "/v1") &&
                catalog.nativeLink(target.rawPath)) onOfficialPath(target.rawPath)
            return true
        }
        if (!reader.address.allows(target, route.prefix) || !request.isForMainFrame || request.method != "GET") {
            return true
        }
        if (target.path != nativePath) return false
        if (request.hasGesture()) {
            val pointer = runCatching {
                val id = identifier(requireNotNull(request.url.getQueryParameter("id")))
                val version = request.url.getQueryParameter("version")?.let(::identifier)
                ResourcePointer(id, version, id)
            }.getOrNull()
            if (pointer != null) onResource(pointer)
        }
        return true
    }

    override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse {
        val target = target(request.url) ?: return denied(403)
        if (request.method != "GET") return denied(405)
        if (catalog != null) {
            if (!request.isForMainFrame || !portalRoot(target)) return denied(403)
        } else if (!reader.address.allows(target, route.prefix) || target.path == nativePath) return denied(403)
        return try {
            val connection = target.toURL().openConnection() as HttpsURLConnection
            try {
                connection.requestMethod = "GET"
                connection.instanceFollowRedirects = false
                connection.connectTimeout = if (catalog == null) 4_000 else 25_000
                connection.readTimeout = if (catalog == null) 5_000 else 35_000
                connection.useCaches = false
                reader.authenticate(connection)
                val status = connection.responseCode
                if (status != 200) {
                    // Local policy rejections above never count as server-side permission loss.
                    if (status.deniesSession() || request.isForMainFrame) onFailure(reader, status)
                    return denied(if (status in 400..599) status else 502)
                }
                val type = connection.contentType.orEmpty()
                val mime = type.substringBefore(';').trim().lowercase()
                if (mime !in allowedTypes || request.isForMainFrame && mime != "text/html") return denied(415)
                val encoding = if (mime.startsWith("text/") || mime == "application/json") {
                    type.substringAfter("charset=", "UTF-8").substringBefore(';').trim('"', ' ')
                } else null
                val bytes = connection.inputStream.use { it.readNBytes(MAX_WEB_BYTES + 1) }
                if (bytes.size > MAX_WEB_BYTES) return denied(413)
                if (!reader.isActive) return denied(403)
                if (request.isForMainFrame) onMainRead(Instant.now())
                WebResourceResponse(mime, encoding, 200, "OK", mapOf(
                    "Content-Security-Policy" to WEB_POLICY,
                    "Cache-Control" to "no-store",
                    "X-Content-Type-Options" to "nosniff",
                    "Referrer-Policy" to "no-referrer",
                ), ByteArrayInputStream(bytes))
            } finally {
                connection.disconnect()
            }
        } catch (_: Exception) {
            if (reader.isActive && request.isForMainFrame) onFailure(reader, 502)
            denied(502)
        }
    }

    private fun portalRoot(target: URI): Boolean =
        catalog?.webAvailable == true &&
            target == URI.create(reader.address.endpoint("/v2/web").toASCIIString() + "/")

    private val nativePath get() = reader.address.endpoint(route.prefix).path + "/" + NATIVE_PATH

    private fun target(raw: Uri): URI? = runCatching { URI.create(raw.toString()) }.getOrNull()

    private fun denied(code: Int) = WebResourceResponse(
        "text/plain", "UTF-8", code, "Unavailable", mapOf("Cache-Control" to "no-store"),
        ByteArrayInputStream("网页请求不可用（HTTP $code）".toByteArray()),
    )

    private companion object {
        val allowedTypes = setOf("text/html", "text/css", "text/javascript", "application/javascript",
            "application/json", "image/svg+xml", "image/png", "image/jpeg", "image/webp", "image/gif",
            "image/x-icon", "image/vnd.microsoft.icon", "font/woff", "font/woff2")
    }
}
