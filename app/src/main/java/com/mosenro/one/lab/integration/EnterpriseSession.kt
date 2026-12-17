package com.mosenro.one.lab.integration

import android.content.Context
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal enum class ConnectionHealth { DISCONNECTED, CONNECTING, CONNECTED, ISSUE }

internal class EnterpriseSession(context: Context, private val cache: ReadonlyCache) {
    private val settings = context.getSharedPreferences("mos_one_enterprise", Context.MODE_PRIVATE)
    var endpoint by mutableStateOf(settings.getString("endpoint", "").orEmpty())
        private set
    var profile by mutableStateOf(settings.getString("profile", null)?.let { saved ->
        GatewayProfile.entries.firstOrNull { it.name == saved }
    } ?: GatewayProfile.BRIDGE)
        private set
    var independentDatasets by mutableStateOf<List<BridgeDataset>?>(null)
        private set
    var bridge by mutableStateOf<BridgeAcceptance?>(null)
        private set
    var catalog by mutableStateOf<BridgeCatalog?>(null)
        private set
    val market get() = catalog?.market?.takeIf { access?.isActive == true }
    var officialTask by mutableStateOf<BridgeTask?>(null)
        private set
    val renderedDetails = mutableStateMapOf<EventDetail, Any>()
    var executionFocus by mutableStateOf<ExecutionFocus?>(null)
    var officialEvents by mutableStateOf<List<BridgeEvent>?>(null)
        private set
    // Session-owned transfers survive a window switch and never lock the Office request queue.
    // Both the jobs and verified samples are dropped when access changes.
    private val curveScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val curveJobs = mutableMapOf<String, Job>()
    private var curves by mutableStateOf(emptyMap<String, GatewayResponse<RcCurve>>())
    private var curveTransfers by mutableStateOf(emptyMap<String, CurveTransfer>())
    var access by mutableStateOf<GatewayReader?>(null)
        private set
    var modules by mutableStateOf<List<GatewayModule>>(emptyList())
        private set
    var health by mutableStateOf(ConnectionHealth.DISCONNECTED)
        private set
    var status by mutableStateOf("未连接")
        private set
    var receipt by mutableStateOf<String?>(null)
        private set
    var syncedAt by mutableStateOf<Instant?>(null)
        private set
    var catalogReadAt by mutableStateOf<Instant?>(null)
        private set
    var taskReadAt by mutableStateOf<Instant?>(null)
        private set
    var eventsReadAt by mutableStateOf<Instant?>(null)
        private set
    var lastSuccess by mutableStateOf<Instant?>(null)
        private set
    var authDenied by mutableStateOf(false)
        private set
    var authEpoch by mutableStateOf(0)
        private set
    private var acceptanceIssue by mutableStateOf<String?>(null)
    private var catalogIssue by mutableStateOf<String?>(null)
    val acceptanceStale get() = acceptanceIssue != null
    val catalogStale get() = catalogIssue != null
    val directoryCurrent get() = catalogReady(health, catalogStale) && access?.isActive == true && !authDenied
    val acceptanceLabel get() = if (loadingAcceptance) "001 · 读取中" else sourceFreshness("001", syncedAt, acceptanceIssue)
    var eventsIssue by mutableStateOf<String?>(null)
        private set
    val eventsLabel get() = if (loadingEvents) "历史消息 · 读取中" else sourceFreshness("历史消息", eventsReadAt, eventsIssue)
    // Only a directory change, disconnect or revocation can retire another source's read.
    private val documents = mutableStateMapOf<BridgeResource, Any>()
    private val failures = mutableStateMapOf<BridgeResource, String>()
    fun loading(item: BridgeResource) = item in documents
    fun problem(item: BridgeResource) = failures[item]
    private val pending = mutableStateMapOf<OfficeExtra, Any>()
    val loadingEvents get() = OfficeExtra.EVENTS in pending
    val loadingAcceptance get() = OfficeExtra.ACCEPTANCE in pending
    val refreshing get() = busy || loadingOffice || pending.isNotEmpty()
    val workdayVerified get() = directoryCurrent && !refreshing && taskReadAt != null &&
        catalog?.let { (!it.eventsAvailable || eventsReadAt != null && eventsIssue == null) &&
            ((!it.acceptanceAvailable && !it.standaloneDatasets) || syncedAt != null && !acceptanceStale) } == true
    val catalogLabel get() = sourceFreshness("002", catalogReadAt, catalogIssue)
    val freshnessLabel get() = buildList {
        add(dataFreshness(health, authDenied, access?.isolated == true, lastSuccess))
        if (acceptanceIssue != null) add(acceptanceLabel)
        if (catalogIssue != null) add(catalogLabel)
        if (eventsIssue != null) add(eventsLabel)
        failures.forEach { (item, reason) -> add("${item.title} v${item.version} · $reason") }
    }.joinToString("  /  ")
    var busy by mutableStateOf(false)
        private set
    var loadingOffice by mutableStateOf(false)
        private set
    var tasks by mutableStateOf(emptyMap<String, List<EnterpriseTask>>())
        private set
    var events by mutableStateOf(emptyMap<String, List<EnterpriseEvent>>())
        private set
    private var localEvents by mutableStateOf(settings.getStringSet("events", emptySet()).orEmpty().toSet())

    fun configure(address: String, credential: String?, profile: GatewayProfile): Boolean {
        val next = try {
            val known = settings.getBoolean("catalog." + projectionDigest(GatewayAddress(address).issuer), false)
            GatewayReader(address, credential.takeIf { profile == GatewayProfile.DIRECTORY }, profile, ::networkFailure, known)
        } catch (_: IllegalArgumentException) {
            health = ConnectionHealth.ISSUE
            status = if (profile == GatewayProfile.BRIDGE) "请使用当前构建已授权的 Bridge HTTPS 入口。"
                else "请输入有效的 HTTPS 入口。"
            return false
        }
        if (endpoint == next.issuer && this.profile == profile && credential == null && access?.isActive == true) return true
        disconnect()
        endpoint = next.issuer
        this.profile = profile
        settings.edit().remove("disconnected").putString("endpoint", endpoint).putString("profile", profile.name).apply()
        access = next
        return true
    }

    val autoConnect get() = !settings.getBoolean("disconnected", false)

    fun disconnect() {
        settings.edit().putBoolean("disconnected", true).apply()
        access?.revoke()
        access = null
        invalidate()
        authDenied = false
        busy = false
        loadingOffice = false
        health = ConnectionHealth.DISCONNECTED
        status = "未连接"
    }

    private fun invalidateAcceptance() {
        independentDatasets = null
        bridge = null
        syncedAt = null
        acceptanceIssue = null
        cache.dropAcceptance()
    }

    private fun invalidate(keepAcceptance: Boolean = false) {
        authEpoch++
        val retainSummary = keepAcceptance && !loadingAcceptance
        documents.clear()
        failures.clear()
        pending.clear()
        eventsIssue = null
        loadingOffice = false
        catalogReadAt = null
        taskReadAt = null
        eventsReadAt = null
        if (retainSummary) cache.keepAcceptance() else {
            invalidateAcceptance()
            cache.clear()
        }
        lastSuccess = syncedAt
        catalogIssue = null
        catalog = null
        officialTask = null
        renderedDetails.clear()
        executionFocus = null
        officialEvents = null
        clearCurves()
        modules = emptyList()
        tasks = emptyMap()
        events = emptyMap()
        receipt = null
    }

    fun eventState(module: String, id: String): String? =
        listOf("read", "later").firstOrNull { "$endpoint|$module|$id|$it" in localEvents }

    fun mark(module: String, id: String, state: String) {
        localEvents = updateEventState(localEvents, endpoint, module, id, state)
        settings.edit().putStringSet("events", localEvents).apply()
    }

    /** A 001 source outage is independent of 002. Identity loss always ends both reads. */
    suspend fun syncBridgeSources(workday: Boolean = false) {
        val owner = access?.takeIf { it.profile == GatewayProfile.BRIDGE && it.isActive && !refreshing } ?: return
        syncBridge002()
        if (access !== owner || !owner.isActive || busy) return
        val active = catalog
        // A failed directory refresh must not reuse the previous grant, even if 001 is online.
        if (!owner.legacyOnly && (!directoryCurrent || active == null)) return
        if (workday && !owner.legacyOnly && active != null) {
            readWorkday(owner, active)
            return
        } else if (active?.standaloneDatasets == true) {
            retryAcceptance()
        } else if (owner.legacyOnly || active?.acceptanceAvailable == true) readAcceptance(active)
        if (access !== owner || !owner.isActive || catalog !== active) return
        if (owner.legacyOnly && health == ConnectionHealth.CONNECTED) {
            catalogIssue = null
            status = "仅有 001 · 已核对原授权样本"
        } else if (active?.acceptanceAvailable == true && acceptanceIssue != null && catalogIssue == null) {
            health = ConnectionHealth.CONNECTED
            status = "002 已连接 · 001 当前不可用"
        }
    }

    /** Office gets first use of the established connection. Once verified, the two
     * remaining reads have separate lifetimes and never own the foreground request gate. */
    private suspend fun readWorkday(owner: GatewayReader, active: BridgeCatalog) = coroutineScope {
        val epoch = authEpoch
        val chosen = active.officeResource(officialTask?.id)
        loadingOffice = true
        try {
            if (chosen != null) {
                request({ it.bridgeTask(active, chosen) }, validateGrant = true) {
                    acceptTask(chosen, it)
                }
            }
            if (!matchesRequest(access === owner, owner.isActive, authEpoch, epoch) ||
                catalog !== active || !directoryCurrent) return@coroutineScope
            // Register both slots on the UI thread before yielding. A later user-initiated
            // 002 document read can set busy without changing this directory or its grants.
            if (active.acceptanceAvailable || active.standaloneDatasets) launch(start = CoroutineStart.UNDISPATCHED) {
                readPublication(owner, active)
            }
            if (active.eventsAvailable) launch(start = CoroutineStart.UNDISPATCHED) {
                supplement(OfficeExtra.EVENTS, owner, active, { owner.bridgeEvents(active) }, ::acceptEvents)
            }
            Unit
        } finally {
            if (access === owner && authEpoch == epoch) {
                loadingOffice = false
            }
        }
    }

    private suspend fun <T> supplement(
        part: OfficeExtra, owner: GatewayReader, active: BridgeCatalog,
        fetch: () -> GatewayResponse<T>, receive: (T) -> Unit,
    ) {
        if (part in pending || !owner.isActive || access !== owner || catalog !== active ||
            catalogStale || authDenied) return
        val epoch = authEpoch
        val token = Any()
        val previous = if (part == OfficeExtra.EVENTS) eventsReadAt else syncedAt
        pending[part] = token
        if (part == OfficeExtra.ACCEPTANCE) {
            // Once the source is being revalidated its previous object cannot be restored.
            invalidateAcceptance()
        } else {
            eventsReadAt = null
            officialEvents = null
            eventsIssue = null
        }
        fun current() = pending[part] === token && matchesRequest(access === owner,
            owner.isActive, authEpoch, epoch) && catalog === active && !catalogStale && !authDenied
        try {
            val response = coroutineScope { readAhead(fetch).await() }.getOrThrow()
            if (!current()) return
            receive(response.value)
            if (part == OfficeExtra.ACCEPTANCE) acceptanceIssue = null else eventsIssue = null
            recordVerified(response)
        } catch (cancelled: CancellationException) {
            if (current()) extraFailure(part, "已取消，点按重试")
            throw cancelled
        } catch (failure: Exception) {
            // GatewayReader also revokes at the socket, even if this UI has been disposed.
            if (failure is GatewayStatus && failure.code.deniesSession()) {
                accessFailure(owner, failure.code)
            } else if (current()) {
                val message = readFailure(failure)
                if (part == OfficeExtra.EVENTS && failure.requiresRevalidation()) {
                    // A removed or malformed 002 projection invalidates the entire grant.
                    invalidate()
                    catalogIssue = message
                    issue(message)
                } else extraFailure(part, message + if (previous != null)
                    " · 上次成功 $previous（旧内容已隐藏）" else "")
            }
        } finally {
            if (pending[part] === token) pending.remove(part)
        }
    }

    private fun extraFailure(part: OfficeExtra, message: String) {
        // Never present an older count or 001 result as current after a failed refresh.
        if (part == OfficeExtra.EVENTS) {
            officialEvents = null
            eventsReadAt = null
            eventsIssue = message
        } else {
            invalidateAcceptance()
            acceptanceIssue = message
        }
    }

    suspend fun retryAcceptance() {
        val owner = access ?: return
        val active = catalog?.takeIf { directoryCurrent && !busy } ?: return
        readPublication(owner, active)
    }

    private suspend fun readPublication(owner: GatewayReader, active: BridgeCatalog) {
        if (active.acceptanceAvailable) {
            supplement(OfficeExtra.ACCEPTANCE, owner, active, { owner.bridge(active) }, ::acceptSummary)
        } else if (active.standaloneDatasets) {
            supplement(OfficeExtra.ACCEPTANCE, owner, active, { owner.datasets(active) }) {
                independentDatasets = it
                syncedAt = Instant.now()
            }
        }
    }

    private fun recordVerified(response: GatewayResponse<*>) {
        lastSuccess = Instant.now()
        if (profile == GatewayProfile.BRIDGE && com.mosenro.one.lab.BuildConfig.DEBUG) {
            Log.i("BridgeRead", "verified http=${response.status} sha256=${response.digest}")
        }
    }

    private fun acceptSummary(summary: BridgeAcceptance) {
        independentDatasets = null
        bridge = summary
        syncedAt = Instant.now()
    }

    private suspend fun readAcceptance(active: BridgeCatalog?) {
        request({ it.bridge(active) }, validateGrant = true, part = BridgePart.ACCEPTANCE, received = ::acceptSummary)
    }

    suspend fun sync() {
        if (access?.profile == GatewayProfile.BRIDGE) return syncBridgeSources()
        request({ it.modules() }, validateGrant = true) {
            if (modules != it) {
                cache.clear()
                authEpoch++
            }
            modules = it
            tasks = emptyMap()
            events = emptyMap()
            syncedAt = Instant.now()
        }
    }

    suspend fun syncBridge002() {
        if (access?.profile != GatewayProfile.BRIDGE || refreshing) return
        request({ it.bridgeCatalog() }, validateGrant = true, part = BridgePart.CATALOG) { active ->
            settings.edit().putBoolean("catalog." + projectionDigest(endpoint), true).apply()
            val previous = catalog
            if (previous != null && active.narrows(previous)) {
                invalidate(keepAcceptance = active.acceptanceAvailable)
            }
            failures.clear()
            catalog = active
            catalogReadAt = Instant.now()
            if (!active.acceptanceAvailable) {
                invalidateAcceptance()
                acceptanceIssue = if (active.standaloneDatasets) null else "当前目录未授权联合入口"
            }
            if (!active.eventsAvailable) {
                eventsIssue = null
                officialEvents = null
                eventsReadAt = null
            }
            val task = officialTask
            if (task != null && active.resources.none {
                    it.scope == "office" && it.id == task.id && it.version == task.revision.toString()
                }) {
                officialTask = null
                taskReadAt = null
            }
            if ("rc" !in active.scopes) clearCurves()
        }
    }

    suspend fun readOfficial(resource: BridgeResource, isCurrent: () -> Boolean,
                             received: (AssetRecord, String) -> Unit = { _, _ -> }) {
        val reader = access?.takeIf { it.isActive } ?: return
        val active = catalog?.takeIf { it.allows(resource) && resource.isolated == it.isolated } ?: return
        val verified = cache.official(reader.issuer, resource)
        if (verified != null) {
            if (isCurrent()) received(verified, reader.issuer)
            return
        }
        // Restoring a task reference must never switch the daily Office selection.
        if (resource.scope == "office") {
            request({ it.bridgeTask(active, resource) }, validateGrant = true) { task ->
                if (isCurrent() && catalog === active) {
                    val record = resource.taskRecord(task)
                    cache.put(reader.issuer, record)
                    received(record, reader.issuer)
                }
            }
            return
        }
        if (!directoryCurrent || loading(resource)) return
        val epoch = authEpoch
        val token = Any()
        documents[resource] = token
        failures.remove(resource)
        try {
            readDocument(
                fetch = { reader.bridgeRecord(active, resource) },
                current = { documents[resource] === token && catalog === active && !catalogStale &&
                    matchesRequest(access === reader, reader.isActive, authEpoch, epoch) },
                reject = { failure ->
                    if (failure is GatewayStatus) accessFailure(reader, failure.code)
                    else {
                        invalidate()
                        issue("资源版本或内容校验失败，请重新同步目录")
                    }
                },
                unavailable = { failures[resource] = it },
            ) { response ->
                if (isCurrent()) {
                    cache.put(reader.issuer, response.value)
                    recordVerified(response)
                    received(response.value, reader.issuer)
                }
            }
        } finally {
            if (documents[resource] === token) documents.remove(resource)
        }
    }

    private fun acceptTask(chosen: BridgeResource, task: BridgeTask) {
        cache.put(requireNotNull(access).issuer, chosen.taskRecord(task))
        officialTask = task
        taskReadAt = Instant.now()
    }

    suspend fun readOfficialTask(resource: BridgeResource? = null) {
        val active = catalog ?: return
        val chosen = active.officeResource(officialTask?.id, resource) ?: return
        request({ it.bridgeTask(active, chosen) }, validateGrant = true) { acceptTask(chosen, it) }
    }

    private fun acceptEvents(items: List<BridgeEvent>) {
        officialEvents = items
        eventsReadAt = Instant.now()
    }

    suspend fun readOfficialEvents() {
        val owner = access ?: return
        val active = catalog?.takeIf { directoryCurrent && it.eventsAvailable && !busy } ?: return
        supplement(OfficeExtra.EVENTS, owner, active, { owner.bridgeEvents(active) }, ::acceptEvents)
    }

    // Store only a UTC interval and its verified source group, never copied rows.
    val detailComparisons = DetailComparisons()
    private var selection by mutableStateOf<Pair<Set<BridgeRunCurve>, LongRange>?>(null)

    fun intervalFor(sources: List<BridgeRunCurve>): LongRange? =
        selection?.takeIf { (group, _) -> sources.any { it in group } }?.second

    fun selectInterval(sources: List<BridgeRunCurve>, span: LongRange?) {
        selection = span?.let { sources.toSet() to it }
    }

    private fun clearCurves() {
        selection = null
        detailComparisons.clear()
        val pending = curveJobs.values.toList()
        curveJobs.clear()
        pending.forEach { it.cancel() }
        curveTransfers = emptyMap()
        curves = emptyMap()
    }

    fun verifiedCurve(source: BridgeRunCurve) = curves[source.path]?.takeIf {
        source.allowedBy(catalog) && it.digest == source.expectedSha256 && it.value.originalRows == source.rows
    }

    fun curveTransfer(source: BridgeRunCurve) = curveTransfers[source.path]

    fun cancelOfficialCurve(source: BridgeRunCurve) {
        curveJobs.remove(source.path)?.cancel()
        curveTransfers = curveTransfers - source.path
    }

    fun readOfficialCurve(source: BridgeRunCurve) {
        val reader = access?.takeIf { it.isActive && it.profile == GatewayProfile.BRIDGE } ?: return
        val active = catalog?.takeIf(source::allowedBy) ?: return
        val path = source.path
        if (verifiedCurve(source) != null || path in curveJobs) return
        val transfer = curveScope.launch(start = CoroutineStart.LAZY) {
            val self = coroutineContext.job
            fun current() = curveJobs[path] === self && access === reader && source.allowedBy(catalog)
            try {
                curveTransfers = curveTransfers + (path to CurveTransfer(1))
                val response = reader.bridgeCurve(active, source) { state ->
                    launch(Dispatchers.Main.immediate) {
                        if (current()) curveTransfers = curveTransfers + (path to state)
                    }
                }
                if (current()) {
                    curves = curves + (path to response)
                    curveTransfers = curveTransfers - path
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                if (!current()) return@launch
                if (failure is GatewayStatus && accessDisposition(failure.code) != AccessDisposition.KEEP_SNAPSHOT) {
                    accessFailure(reader, failure.code)
                    return@launch
                }
                val message = when (failure) {
                    is GatewayStatus -> "HTTP ${failure.code} · 请重新同步目录"
                    is javax.net.ssl.SSLException -> "TLS 校验失败，请检查网络与设备时间"
                    is java.io.IOException -> "曲线传输中断，请检查授权网络后重试"
                    else -> "原文件格式、指纹或行数不符，已停止绘图"
                }
                issue(message)
                val previous = curveTransfers[path] ?: CurveTransfer(1)
                curveTransfers = curveTransfers + (path to previous.copy(error = message))
            } finally {
                if (curveJobs[path] === self) curveJobs.remove(path)
            }
        }
        curveJobs[path] = transfer
        transfer.start()
    }

    suspend fun read(pointer: ResourcePointer, module: String? = null, exactSource: GatewayReader? = access,
                     isCurrent: () -> Boolean, onLoaded: (AssetRecord, String) -> Unit) {
        if (exactSource == null || access !== exactSource) return
        val activeCatalog = catalog
        val isLegacy = exactSource.profile == GatewayProfile.BRIDGE
        if (isLegacy && (loadingAcceptance || !exactSource.legacyOnly && activeCatalog?.acceptanceAvailable != true)) return
        request({ reader ->
            reader.resource(pointer.id, pointer.version, activeCatalog).also { response ->
                require(module == null || response.value.module == module) { "模块归属不匹配" }
            }
        }, validateGrant = isLegacy, part = if (isLegacy) BridgePart.ACCEPTANCE else null) {
            if (isCurrent()) {
                cache.put(exactSource.issuer, it)
                onLoaded(it, exactSource.issuer)
            }
        }
    }

    suspend fun loadTasks(module: GatewayModule) {
        if (module in modules) request({ it.tasks(module) }) { tasks = tasks + (module.id to it) }
    }

    suspend fun loadEvents(module: GatewayModule) {
        if (module in modules) request({ it.events(module) }) { events = events + (module.id to it) }
    }

    /** WebView invokes interception on a worker thread. Invalidate the old reader immediately
     * on denial. Mutate Compose state only on the main dispatcher, and never clear a new login. */
    fun networkFailure(owner: GatewayReader, code: Int) {
        if (code.deniesSession()) owner.revoke()
        curveScope.launch { accessFailure(owner, code) }
    }

    private fun invalidatePart(part: BridgePart?) {
        if (part == BridgePart.ACCEPTANCE) {
            authEpoch++
            invalidateAcceptance()
            lastSuccess = catalogReadAt
        } else invalidate(keepAcceptance = profile == GatewayProfile.BRIDGE && part != BridgePart.CATALOG)
    }

    private fun accessFailure(owner: GatewayReader, code: Int, part: BridgePart? = null) {
        if (access !== owner) return
        when (accessDisposition(code)) {
            AccessDisposition.REAUTHENTICATE -> {
                disconnect()
                authDenied = true
                issue("HTTP $code · 入口拒绝当前身份，请重新连接")
            }
            AccessDisposition.REVALIDATE -> {
                invalidatePart(part)
                issue("HTTP $code · 资源当前不可读取，请重新同步目录")
            }
            AccessDisposition.KEEP_SNAPSHOT -> issue("HTTP $code · 读取失败，可重新同步")
        }
    }

    private fun issue(message: String) {
        health = ConnectionHealth.ISSUE
        status = message
    }

    private suspend fun <T> request(
        load: suspend (GatewayReader) -> GatewayResponse<T>, validateGrant: Boolean = false,
        part: BridgePart? = null, received: (T) -> Unit,
    ) {
        val reader = access?.takeIf { it.isActive } ?: return
        if (busy) return
        val epoch = authEpoch
        busy = true
        health = ConnectionHealth.CONNECTING
        status = "读取中"
        receipt = null
        try {
            val response = withContext(Dispatchers.IO) { load(reader) }
            if (!matchesRequest(access === reader, reader.isActive, authEpoch, epoch)) return
            received(response.value)
            recordVerified(response)
            health = ConnectionHealth.CONNECTED
            status = if (reader.isolated) "隔离模拟 · 只读连接" else "已连接 · 入口接受当前身份"
            receipt = "HTTP ${response.status} · SHA-256 ${response.digest} · ${Instant.now()}"
        } catch (canceled: CancellationException) {
            if (access === reader) issue("读取已取消")
            throw canceled
        } catch (failure: GatewayStatus) {
            if (failure.code.deniesSession() || authEpoch == epoch) accessFailure(reader, failure.code, part)
        } catch (failure: Exception) {
            if (access === reader && authEpoch == epoch) {
                if (failure.requiresRevalidation()) {
                    if (validateGrant) invalidatePart(part)
                    issue(if (validateGrant) "授权目录或资源校验失败，请重新同步" else "入口、编号或接口契约无效。")
                    return
                }
                Log.w("EnterpriseSession", "GET failed: ${failure.javaClass.simpleName}")
                issue(readFailure(failure))
            }
        } finally {
            if (access === reader) {
                val failure = status.takeIf { health == ConnectionHealth.ISSUE }
                if (part == BridgePart.ACCEPTANCE) acceptanceIssue = failure
                if (part == BridgePart.CATALOG) catalogIssue = failure
                busy = false
            }
        }
    }

    internal fun restoreSource(issuer: String) {
        if (health != ConnectionHealth.CONNECTED || authDenied || access?.issuer != issuer) return
        val rebound = com.mosenro.one.lab.workspace.PortableWorkspace.bind(localEvents, issuer)
        if (localEvents == rebound) return
        localEvents = rebound
        settings.edit().putStringSet("events", localEvents).apply()
    }
}
