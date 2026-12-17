package com.mosenro.one.lab.office

import android.content.Context
import android.os.Bundle
import androidx.compose.runtime.*
import com.mosenro.one.lab.design.WIDGETS_ID
import com.mosenro.one.lab.integration.*
import com.mosenro.one.lab.objects.*
import com.mosenro.one.lab.workspace.*
import com.pico.spatial.ui.platform.containers.SpatialNavigator
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

internal class WorkDesk(context: Context, private var workspace: String, private val notice: (String) -> Unit) {
    private val history = LayoutJournal.open(context, "mos_one_resume", notice)
    private val textPrefs = context.getSharedPreferences("mos_one_design", Context.MODE_PRIVATE)
    private val marks = context.getSharedPreferences("mos_one_reading", Context.MODE_PRIVATE)
    private val chartMarks = context.getSharedPreferences("mos_one_chart_views", Context.MODE_PRIVATE)
    private val readingChanges = mutableStateMapOf<String, Long>()
    private val chartChanges = mutableStateMapOf<CurveReader, Long>()
    fun readingRevision(key: String) = readingChanges[key] ?: 0L
    fun chartRevision(reader: CurveReader) = chartChanges[reader] ?: 0L
    private val key get() = "desk_$workspace"
    private fun previous() = history.read(key, DeskSnapshot::decode)
    var saved by mutableStateOf(previous())
        private set
    // Explicit bookmarks and the source of a partial restore must survive subsequent autosaves.
    private val bookmarkKey get() = "saved_$workspace"
    private val sourceKey get() = "source_$workspace"
    var retained by mutableStateOf(history.read(bookmarkKey, DeskSnapshot::decode))
        private set
    var source by mutableStateOf(history.read(sourceKey, DeskSnapshot::decode))
        private set
    var mode by mutableStateOf(DeskMode.DAY)
        private set
    val research = ResearchDeskState()
    val daily = DailyDeskState()
    var displays by mutableStateOf(DeskDisplays())
        private set
    var textSize by mutableStateOf(readTextSize())
        private set
    private fun readTextSize() = DeskText.read(textPrefs.getString("desk_type_$workspace", null))
    fun changeText(value: DeskText) {
        if (textSize == value) return
        textSize = value
        textPrefs.edit().putString("desk_type_$workspace", value.name).apply()
    }

    var itemsVisible by mutableStateOf(false)
    var look by mutableStateOf<DeskLook?>(null)
    // Owned by the current reading window, never by a saved layout or an object record.
    var readingFocus by mutableStateOf<Any?>(null)
    var sheltered by mutableStateOf(emptySet<String>())
    var historyOpen by mutableStateOf(false)
    var more by mutableStateOf(false)
    var feedback by mutableStateOf<String?>(null)
    private var retryExcerptSave by mutableStateOf(false)
    var restoring by mutableStateOf(false)
    var arrangement by mutableStateOf<Pair<Int, Boolean>?>(null)
        private set
    fun fit(compact: Boolean) {
        arrangement = ((arrangement?.first ?: 0) + 1) to compact
    }
    private var active = false
    private var last: DeskSnapshot? = null
    var arrival by mutableStateOf(DeskArrival())
        private set

    fun choose(value: DeskMode) {
        mode = value
        historyOpen = false
        more = false
        feedback = null
        retryExcerptSave = false
    }

    fun activate(id: String) {
        sideOffsets.clear()
        workspace = id
        displays = DeskDisplays()
        textSize = readTextSize()
        arrival = DeskArrival()
        reset()
        arrangement = null
        saved = previous()
        retained = history.read(bookmarkKey, DeskSnapshot::decode)
        source = history.read(sourceKey, DeskSnapshot::decode)
    }

    private fun reset() {
        choose(DeskMode.DAY)
        active = false
        last = null
        research.restore(null)
        daily.clear()
        itemsVisible = false
        look = null
        readingFocus = null
    }

    fun viewport(pane: DeskPane): androidx.compose.ui.unit.IntSize? {
        val width = marks.getInt("width_${workspace}_$pane", 0)
        val height = marks.getInt("height_${workspace}_$pane", 0)
        return if (width > 0 && height > 0) androidx.compose.ui.unit.IntSize(width, height) else null
    }

    fun rememberSize(pane: DeskPane, size: androidx.compose.ui.unit.IntSize) {
        if (size.width > 0 && size.height > 0 && viewport(pane) != size) {
            marks.edit().putInt("width_${workspace}_$pane", size.width)
                .putInt("height_${workspace}_$pane", size.height).apply()
        }
    }

    fun reading(key: String) = marks.getString(key, null)?.let {
        runCatching { ReadingMark.decode(it) }.getOrNull()
    }
    fun bookmark(key: String, value: ReadingMark) {
        if (marks.getString(key, null) != value.encode()) marks.edit().putString(key, value.encode()).apply()
    }

    var linked by mutableStateOf(textPrefs.getBoolean("linked_sides", true))
        private set
    var aligning by mutableStateOf(false)
    val sideOffsets = mutableMapOf<DeskPane, Int>()
    fun toggleLink() {
        linked = !linked
        textPrefs.edit().putBoolean("linked_sides", linked).apply()
    }

    fun openSides(navigator: SpatialNavigator, store: WorkspaceStore, panes: Set<DeskPane> = sides) {
        for (side in panes.intersect(sides)) {
            if (!store.officeBreak.showing(side.window)) navigator.openWindowContainer(side.window, side.name)
        }
    }

    val chartPlacement = ChartPlacement()

    fun openChart(nav: SpatialNavigator, tag: String?, args: Bundle?): Boolean {
        val objectId = args?.getString("object") ?: return false
        if (args.getString("workspace") != workspace || tag == null || tag != "$workspace:$objectId") return false
        chartPlacement.open(tag, args.getBoolean("startsLeft")) {
            nav.openWindowContainer(OFFICIAL_CHART, tag, args)
        }
        return true
    }

    fun snapshot(store: WorkspaceStore): DeskSnapshot {
        val visible = store.officeBreak.windows()
        val windows = visible.mapNotNull { w ->
            val args = w.args
            if (args?.getString("workspace")?.let { it != workspace } == true) return@mapNotNull null
            when (w.id) {
                OFFICE_ID -> DeskHandle(DeskContent.OFFICE)
                OBJECT_LIBRARY -> DeskHandle(DeskContent.LIBRARY)
                WIDGETS_ID -> DeskHandle(DeskContent.WIDGETS)
                ENTERPRISE_WEB -> {
                    val issuer = args?.getString("issuer") ?: return@mapNotNull null
                    val module = args.getString("module") ?: return@mapNotNull null
                    DeskHandle(DeskContent.WEB, draftId(issuer, module))
                }
                RESEARCH_FOCUS -> {
                    val source = args?.getString("origin") ?: return@mapNotNull null
                    val pair = args.getStringArray("pair") ?: return@mapNotNull null
                    if (pair.size != 2) return@mapNotNull null
                    DeskHandle(DeskContent.COMPARISON, source, pair.joinToString(","))
                }
                OBJECT_DETAIL, REPORT_FOCUS, OFFICIAL_CHART -> {
                    val id = args?.getString("object") ?: return@mapNotNull null
                    val obj = store.objects.layout.objects[id] ?: return@mapNotNull null
                    val type = when (w.id) {
                        OBJECT_DETAIL -> DeskContent.DETAIL
                        REPORT_FOCUS -> DeskContent.READER
                        else -> DeskContent.CHART
                    }
                    DeskHandle(type, instanceKey(workspace, id, obj.reference),
                        left = w.id == OFFICIAL_CHART && args.getBoolean("startsLeft"))
                }
                else -> null
            }
        }.distinct()
        val layout = store.objects.layout
        val exposed = if (itemsVisible) emptySet() else layout.objects.values.asSequence()
            .filter { it.id !in sheltered && it.inOffice() && layout.visible(it.id) }
            .map { instanceKey(workspace, it.id, it.reference) }.toSet()
        return DeskSnapshot(mode, store.office.recent, sides.filter { side -> visible.any { it.id == side.window } }.toSet(),
            itemsVisible, daily.taskKey, daily.ownerKey, research.checkpoint, windows, exposed,
            researchPage = research.page)
    }

    // Resolve only handles from this desk. A bookmark from another issuer, version or
    // document body cannot select an endpoint, create a window or trigger any I/O.
    private fun currentView(store: WorkspaceStore, handle: DeskHandle): DeskViewKey? {
        return when (handle.content) {
            DeskContent.READER, DeskContent.DETAIL -> {
                val obj = item(store, handle) ?: return null
                if (obj.configPart != null && (handle.content != DeskContent.DETAIL || !store.excerptReady(obj))) return null
                if (obj.kind != ObjectKind.REPORT || obj.reference.issuer == null) return DeskViewKey.Plain
                val issuer = store.enterprise.access?.issuer ?: return null
                val catalog = store.enterprise.dailyDirectory() ?: return null
                val source = catalog.reportFor(issuer, obj.reference) ?: return null
                val body = store.readonly.official(issuer, source) ?: return null
                DeskViewKey.Report(readingKey(instanceKey(workspace, obj.id, obj.reference),
                    handle.content == DeskContent.READER, body))
            }
            DeskContent.COMPARISON, DeskContent.CHART -> {
                val issuer = store.enterprise.access?.issuer ?: return null
                val curves = curvesFor(store, handle) ?: return null
                val instance = if (handle.content == DeskContent.CHART) item(store, handle)?.id ?: return null else null
                val reader = CurveReader(workspace, instance)
                DeskViewKey.Chart(reader, reader.key(issuer, curves))
            }
            else -> DeskViewKey.Plain
        }
    }

    fun excerptFeedback(store: WorkspaceStore): String? =
        if (retryExcerptSave && feedback == null) currentFeedback(store) else null

    fun currentFeedback(store: WorkspaceStore): String? =
        excerptSaveNotice(feedback, retryExcerptSave, store.enterprise.busy) {
            // The mounted windows already have local IDs. Avoid fingerprinting the entire
            // layout for a status line, especially while another card is being dragged.
            store.officeBreak.windows().count { window ->
                if (window.id != OBJECT_DETAIL && window.id != REPORT_FOCUS && window.id != OFFICIAL_CHART)
                    return@count false
                val args = window.args ?: return@count false
                if (args.getString("workspace")?.let { it != workspace } == true) return@count false
                val id = args.getString("object") ?: return@count false
                val obj = store.objects.layout.objects[id] ?: return@count false
                obj.configPart != null && (window.id == REPORT_FOCUS ||
                    !store.excerptReady(obj, requireCurve = window.id == OFFICIAL_CHART))
            }
        }

    fun saveDesk(store: WorkspaceStore): Boolean {
        retryExcerptSave = false
        val snapshot = snapshot(store)
        val ready = snapshot.windows.map { handle ->
            val view = currentView(store, handle)
            if (view == null && item(store, handle)?.configPart != null) {
                feedback = null
                retryExcerptSave = true
                return false
            }
            view
        }
        val views = pinDeskViews(ready, ::reading) {
            chartMarks.getString(it, null)
        }
        if (views == null) {
            feedback = "部分资料或阅读进度未就绪，未改写手动现场。请检查连接并在资料加载后重试。"
            return false
        }
        val ok = capture(snapshot.copy(views = views), explicit = true)
        if (!ok) feedback = "未能保存现场，请检查本机存储状态后重试。"
        return ok
    }

    private fun restoreViews(store: WorkspaceStore, attached: List<DeskHandle>, views: SavedViews) {
        if (views == SavedViews()) return
        for (handle in attached) when (val view = currentView(store, handle)) {
            null, DeskViewKey.Plain -> Unit
            is DeskViewKey.Report -> views.reports[view.key]?.let { mark ->
                bookmark(view.key, mark)
                readingChanges[view.key] = readingRevision(view.key) + 1
            }
            is DeskViewKey.Chart -> views.charts[view.key]?.let { mark ->
                if (view.reader.instance == null || mark.focus == null) {
                    chartMarks.edit().putString(view.key, mark.encode()).apply()
                    chartChanges[view.reader] = chartRevision(view.reader) + 1
                }
            }
        }
    }

    // A clean boot must not replace yesterday's work. A later close of the last document
    // in an active session must, however, retire that particular handle.
    fun capture(snapshot: DeskSnapshot, explicit: Boolean = false): Boolean {
        if (restoring || snapshot == last && !explicit) return !restoring
        if (!active && !explicit && snapshot.emptyArrival(arrival.missing)) return true
        val latest = if (explicit) snapshot.copy(views = SavedViews()) else snapshot
        val raw = latest.encode()
        if (explicit) {
            if (!history.save(key to raw, bookmarkKey to snapshot.encode())) return false
            retained = snapshot
            saved = latest
        } else if (!history.save(key to raw)) return false
        active = true
        last = latest
        return true
    }

    fun reveal(id: String) {
        if (id in sheltered) sheltered = sheltered - id
    }

    suspend fun finish(store: WorkspaceStore, nav: SpatialNavigator) {
        if (restoring || store.arranging || store.objects.grabbed != null) return
        // Ending a blank day keeps the last complete workspace and the manual bookmark.
        val current = snapshot(store)
        if (!capture(current)) return
        if (active) saved = current
        restoring = true
        try {
            val previous = store.officeBreak.windows().filterNot { it.id in sides.map { side -> side.window } }
            previous.forEach { nav.closeWindowContainer(it.id, it.tag) }
            val closed = withTimeoutOrNull(4000) {
                snapshotFlow { store.officeBreak.windows().none { it in previous } }.first { it }
            } == true
            if (!closed) { feedback = "有窗口未能收起，现场已保存。"; return }
            if (store.mounted.isNotEmpty() || store.mountedComparisons.isNotEmpty()) focusOffice(nav, store, true)
            reset()
            sheltered = store.objects.layout.objects.keys.toSet()
            openSides(nav, store)
            feedback = "已保存现场，可在「恢复」中逐窗打开。"
        } finally { restoring = false }
    }

    fun item(store: WorkspaceStore, handle: DeskHandle): SpatialObject? {
        val key = handle.key ?: return null
        return store.objects.layout.objects.values.singleOrNull { instanceKey(workspace, it.id, it.reference) == key }
    }

    suspend fun resume(store: WorkspaceStore, nav: SpatialNavigator, old: DeskSnapshot,
                       one: DeskHandle? = null, taskOnly: Boolean = false) {
        if (restoring || store.arranging || store.enterprise.busy || store.officeBreak.requested) return
        val id = workspace
        val session = store.objects
        val sync = store.enterprise
        val origin = sync.access
        val epoch = sync.authEpoch
        val directory = sync.catalog
        fun sameWorkspace() = workspace == id && store.objects === session
        fun sameGrant() = sync.access === origin && sync.authEpoch == epoch && sync.catalog === directory &&
            (origin == null || origin.isActive && !sync.authDenied)
        if (old != retained && old != source) {
            if (!history.save(sourceKey to old.encode())) return
            source = old
        }
        restoring = true
        try {
            if (taskOnly) {
                val expected = old.task
                if (expected == null || expected != store.currentDailyTaskKey()) {
                    feedback = "请同步原任务及修订后重试。"; return
                }
                choose(DeskMode.DAY)
                daily.selectTask(expected)
                openSides(nav, store)
                val refs = store.readTaskLinks(expected) ?: run {
                    feedback = "未能核对任务资料，请同步原来源后重试。"; return
                }
                val requested = mutableSetOf<DeskHandle>()
                val reader = origin ?: return
                fun current() = sameWorkspace() && sameGrant() && daily.taskKey == expected &&
                    store.currentDailyTaskKey() == expected
                for (source in refs) {
                    if (!current()) break
                    sync.readOfficial(source, { sameWorkspace() && sameGrant() && reader.isActive &&
                        !sync.catalogStale && !sync.authDenied })
                    if (!current()) break
                    if (source !in store.dailyTaskLinks()) continue
                    val record = store.readonly.official(reader.issuer, source) ?: continue
                    val item = nav.openEnterpriseObject(store, record, reader.issuer) ?: continue
                    requested += DeskHandle(DeskContent.DETAIL, instanceKey(id, item, record.reference(reader.issuer)))
                }
                val mounted = awaitMounted(store, requested, sides)
                if (!sameWorkspace()) return
                val opened = requested.count { it in mounted.windows }
                feedback = when {
                    !current() -> "任务或授权已变化，请同步后重新核对。"
                    !mounted.hasMounted(requested, sides) || opened < refs.size ->
                        "任务资料已挂载 $opened / ${refs.size} 项。请检查侧窗、资料及授权，原现场已保留。"
                    refs.isEmpty() -> "已恢复任务，当前没有已核验的关联资料。"
                    else -> "已打开 $opened / ${refs.size} 项任务资料。"
                }
                return
            }
            if (one == null) {
                choose(old.mode)
                daily.restore(old.task, old.owner)
                research.restore(old.experiment, old.researchPage)
                readingFocus = null
                itemsVisible = old.showItems
                for (obj in store.objects.layout.objects.values) {
                    if (instanceKey(workspace, obj.id, obj.reference) in old.exposed) reveal(obj.id)
                }
                openSides(nav, store, old.sides)
                for (absent in sides - old.sides) if (store.officeBreak.showing(absent.window))
                    nav.closeWindowContainer(absent.window, absent.name)
            }
            val experimentReady = one != null || old.experiment == null || store.loadDeskExperiment(old.experiment)
            // Restore directories first. Present a reader or chart in front, regardless of
            // iteration order of the native window map.
            val targets = one?.let { listOf(it) } ?: old.windows.inPresentationOrder()
            val excerpts = targets.filter { item(store, it)?.configPart != null }
            val requested = mutableSetOf<DeskHandle>()
            for (handle in targets) {
                if (!sameWorkspace()) return
                if (!sameGrant()) break
                if (open(store, nav, old, handle)) {
                    requested += handle
                    if (handle != targets.last()) {
                        withTimeoutOrNull(2500) { snapshotFlow { handle in snapshot(store).windows }.first { it } }
                    }
                }
            }
            val expectedSides = if (one == null) old.sides else null
            val mounted = awaitMounted(store, requested, expectedSides)
            if (!sameWorkspace()) return
            // A second window may have failed authentication while the first was mounting.
            // Never count an empty excerpt shell as a recovered business view.
            val attached = requested.filter { it in mounted.windows &&
                (it !in excerpts || sameGrant() && currentView(store, it) != null) }
            if (sameGrant()) restoreViews(store, attached, old.views)
            val curves = attached.map { curvesFor(store, it) }
            val pending = curves.filterNotNull().flatten().distinct().count { sync.verifiedCurve(it) == null }
            val unavailable = old.owner != null && sync.dailyDirectory()?.dailyMembers(sync.officialTask)
                ?.none { it.key(workspace, sync.access?.issuer.orEmpty()) == old.owner } != false ||
                old.task != null && store.currentDailyTaskKey() != old.task ||
                !experimentReady || !mounted.exposed.containsAll(old.exposed)
            val count = "${attached.size} / ${targets.size}"
            feedback = when {
                excerpts.any { it !in attached } ->
                    "已恢复 $count 个资料窗口。请核对配置摘录的来源、原版本和窗口状态，原现场已保留。"
                !sameGrant() || curves.any { it == null } -> "来源或曲线授权已变化。请同步后重试，原现场已保留。"
                !mounted.hasMounted(requested, expectedSides) ->
                    "资料窗口已挂载 $count。请检查侧窗和未打开的窗口，原现场已保留。"
                requested.size != targets.size -> "资料窗口已挂载 $count。其余请核对来源、授权和版本，原现场已保留。"
                unavailable && one == null -> "已恢复布局，需同步原来源后核对资料。"
                else -> {
                    if (one != null) historyOpen = false
                    if (pending > 0) "${attached.size} 个资料窗口已挂载，$pending 份曲线需在图表中载入。"
                    else "已恢复选择，${attached.size} 个资料窗口已就绪。"
                }
            }
        } finally { restoring = false }
    }

    private suspend fun awaitMounted(store: WorkspaceStore, requested: Set<DeskHandle>,
                                     expectedSides: Set<DeskPane>?): DeskSnapshot {
        withTimeoutOrNull(4500) {
            snapshotFlow { snapshot(store).hasMounted(requested, expectedSides) }.first { it }
        }
        return snapshot(store)
    }

    // Empty for non-chart windows. A null result means the chart can no longer be restored.
    private fun curvesFor(store: WorkspaceStore, h: DeskHandle): List<BridgeRunCurve>? {
        if (h.content != DeskContent.CHART && h.content != DeskContent.COMPARISON) return emptyList()
        val issuer = store.enterprise.access?.issuer ?: return null
        val catalog = store.enterprise.dailyDirectory() ?: return null
        if (h.content == DeskContent.CHART) {
            val obj = item(store, h)?.takeUnless { it.closed } ?: return null
            if (obj.configPart != null && !store.excerptReady(obj, requireCurve = true)) return null
            val ref = obj.reference
            if (ref.issuer != issuer) return null
            val resource = catalog.find(ref.module, ref.id, ref.version) ?: return null
            return listOf(resource.restorableCurve(catalog, store.readonly.preview(ref)) ?: return null)
        }
        return h.comparisonRuns(issuer, catalog)?.map { run ->
            run.restorableCurve(catalog, store.readonly.official(issuer, run)) ?: return null
        }
    }

    private suspend fun open(store: WorkspaceStore, nav: SpatialNavigator, old: DeskSnapshot, h: DeskHandle): Boolean {
        val sync = store.enterprise
        val id = workspace
        val session = store.objects
        val access = sync.access
        val epoch = sync.authEpoch
        val issuer = access?.issuer
        val catalog = sync.dailyDirectory()
        suspend fun load(resource: BridgeResource): Boolean {
            if (access == null || catalog == null || resource.isolated != catalog.isolated) return false
            fun active() = id == workspace && session === store.objects && sync.access === access &&
                sync.authEpoch == epoch && access.isActive && !sync.authDenied &&
                !sync.catalogStale && sync.catalog === catalog
            sync.readOfficial(resource, ::active)
            return active() && sync.dailyDirectory() === catalog && store.readonly.official(access.issuer, resource) != null
        }
        when (h.content) {
            DeskContent.OFFICE -> nav.officeAction(store, OfficeAction.Open(old.page))
            DeskContent.WIDGETS -> nav.openWindowContainer(WIDGETS_ID, "widgets")
            DeskContent.LIBRARY -> nav.openWindowContainer(OBJECT_LIBRARY, "library")
            DeskContent.WEB -> {
                if (issuer == null || catalog?.webAvailable != true || draftId(issuer, "bridge002") != h.key) return false
                nav.openWindowContainer(ENTERPRISE_WEB, "$id:$issuer:bridge002", enterpriseWindowArgs(issuer, "bridge002", id))
            }
            DeskContent.COMPARISON -> {
                if (issuer == null || catalog == null) return false
                val pair = h.comparisonRuns(issuer, catalog) ?: return false
                for (resource in pair) if (!load(resource)) return false
                if (curvesFor(store, h) == null) return false
                val keys = h.pairKey!!.split(",")
                nav.openWindowContainer(RESEARCH_FOCUS, id, Bundle().apply {
                    putString("workspace", id); putString("origin", h.key); putStringArray("pair", keys.toTypedArray())
                })
            }
            else -> {
                val obj = item(store, h) ?: return false
                val ref = obj.reference
                if (ref.issuer != null) {
                    if (issuer != ref.issuer) return false
                    val sanctioned = sync.bridge?.asset?.takeIf {
                        sync.access?.isActive == true && !sync.authDenied && !sync.acceptanceStale &&
                            sync.health == ConnectionHealth.CONNECTED && it.kind() == obj.kind &&
                            it.reference(issuer).copy(updatedAt = null) == ref.copy(updatedAt = null)
                    }
                    if (obj.configPart == null && sanctioned != null) store.readonly.put(issuer, sanctioned)
                    else {
                        val resource = catalog?.find(ref.module, ref.id, ref.version) ?: return false
                        if (obj.kind == ObjectKind.TASK || resource.scope == "office") {
                            val expected = if (resource.isolated) Provenance.SIMULATED else Provenance.AUTHORIZED
                            if (h.content != DeskContent.DETAIL || obj.kind != ObjectKind.TASK ||
                                resource.scope != "office" || ref.provenance != expected) return false
                        }
                        if (!load(resource) || item(store, h) == null) return false
                    }
                    val preview = store.readonly.preview(ref) ?: return false
                    if (preview.kind() != obj.kind || preview.type == AssetType.REPORT && preview.content.isBlank()) return false
                    if (obj.configPart != null && !store.excerptReady(obj)) return false
                    if (h.content == DeskContent.READER && preview.type != AssetType.REPORT) return false
                } else if (ref.provenance == Provenance.AUTHORIZED || h.content != DeskContent.DETAIL) return false
                val tag = "$id:${obj.id}"
                val args = Bundle().apply {
                    putString("object", obj.id); putString("workspace", id); putBoolean("startsLeft", h.left)
                }
                if (h.content == DeskContent.CHART) {
                    return curvesFor(store, h) != null && openChart(nav, tag, args)
                }
                val window = if (h.content == DeskContent.READER) REPORT_FOCUS else OBJECT_DETAIL
                nav.openWindowContainer(window, tag, args)
            }
        }
        return true
    }

    companion object { val sides = setOf(DeskPane.LEFT, DeskPane.RIGHT) }
}

@Composable
internal fun DeskMonitor(store: WorkspaceStore, nav: SpatialNavigator) {
    val desk = store.desk
    LaunchedEffect(store.workspaceId) {
        if (store.showcase.isActive(store)) return@LaunchedEffect
        desk.sheltered = store.objects.layout.objects.keys.toSet()
        val arrival = desk.arrival
        // The SDK accepting openWindowContainer does not imply that a Planar was mounted.
        // Wait for the first composition of each side before sending the next request.
        fun eligible() = desk.arrival === arrival && !desk.restoring &&
            !store.officeBreak.requested && !store.officeBreak.active
        withTimeoutOrNull(6000) {
            arrival.open(::eligible, { store.officeBreak.showing(it.window) }) { side, retry ->
                nav.openWindowContainer(side.window, side.name)
                if (com.mosenro.one.lab.BuildConfig.DEBUG)
                    android.util.Log.i("DeskMount", "pane=$side retry=$retry stage=requested")
            }
        }
        if (eligible() && arrival.missing.isNotEmpty()) {
            desk.feedback = "侧窗未全部打开，可在工作台补齐。"
        }
        snapshotFlow {
            if (desk.aligning || store.arranging || desk.restoring || store.objects.grabbed != null ||
                store.officeBreak.requested || store.officeBreak.active) null
            else desk.snapshot(store)
        }.collectLatest { snapshot ->
            if (snapshot != null) {
                delay(350)
                if (desk.snapshot(store) == snapshot) desk.capture(snapshot)
            }
        }
    }
    LaunchedEffect(store.enterprise) {
        val sync = store.enterprise
        if (sync.autoConnect && !sync.directoryCurrent && sync.profile == GatewayProfile.BRIDGE &&
            sync.endpoint.isNotBlank() && !sync.authDenied) sync.refreshOffice(true)
    }
}
