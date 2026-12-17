package com.mosenro.one.lab.objects

import com.mosenro.one.lab.workspace.LayoutJournal
import com.mosenro.one.lab.workspace.PortableWorkspace
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.mosenro.one.lab.workspace.WorkspacePreferences
import java.time.Instant
import java.util.UUID

internal enum class DragInput { SPATIAL_GESTURE, ALTERNATIVE }

internal class ObjectSession(
    private val preferences: LayoutJournal, workspaceId: String,
    private val onRestored: (ObjectSession, String) -> Unit = { _, _ -> },
) {
    private val key = "poses_$workspaceId"
    private val saved = preferences.read(key, ObjectStorage::archive, ObjectStorage.Archive::complete,
        { a, b -> a.layout == b.layout })
    var layout by mutableStateOf(saved?.layout ?: ObjectLayout.initial())
        private set
    var selected by mutableStateOf(ObjectKind.REPORT.name)
        private set
    var status by mutableStateOf("选择对象，或抓住绿色把手。")
        private set
    private data class Grab(val id: String, val input: DragInput, val before: ObjectLayout,
                            val owner: Mounts<*>, val preview: Boolean = false)
    private var grab by mutableStateOf<Grab?>(null)
    val previewing get() = grab?.preview == true
    val grabbed get() = grab?.id
    val input get() = grab?.input
    val target get() = grab?.let(::targetFor)
    val evaluation get() = target?.let { target -> grabbed?.let { ObjectRules.evaluate(layout, it, target) } }
    private var undoSnapshot by mutableStateOf(saved?.undo ?: migratedUndo())
    private var redoSnapshot by mutableStateOf(saved?.redo)
    val canUndo get() = undoSnapshot != null
    val canRedo get() = redoSnapshot != null

    fun select(id: String) {
        if (grab == null && id in layout.objects) selected = id
    }

    // Reopening a card starts a new placement decision, including when the same card is selected.
    fun startPlacement(id: String) {
        if (grab != null || id !in layout.objects) return
        selected = id
        status = "先预览空位，确认后再保存。"
    }

    /** One instance per stage. Only physical gestures and their alternative input use these
     * bindings. File-list actions continue to address explicit references in the layout. */
    inner class Mounts<T : Any>(
        private val log: (String) -> Unit = { Log.i(TAG, it) },
        private val onStage: (SpatialObject) -> Boolean,
    ) {
        private val nodes = mutableStateMapOf<String, T>()
        private var disposed = false
        val keys: Set<String> get() = nodes.keys
        operator fun get(id: String) = nodes[id]
        fun present(id: String) = id in nodes && layout.visible(id) && onStage(layout.objects.getValue(id))

        fun bind(id: String, node: T) {
            if (disposed) return
            nodes[id]?.takeIf { it !== node }?.let { unbind(id, it) }
            nodes[id] = node
        }

        fun unbind(id: String, node: T) {
            if (nodes[id] !== node) return
            nodes.remove(id)
            grab?.takeIf { it.owner === this && it.id == id }?.let { cancel(it.input) }
        }

        fun dispose() {
            disposed = true
            nodes.clear()
            grab?.takeIf { it.owner === this }?.let { cancel(it.input) }
        }

        fun begin(id: String, input: DragInput): Boolean {
            if (grab != null || !present(id)) return false
            if (layout.objects.getValue(id).pinned) {
                status = "先解锁此组件再移动"
                return false
            }
            selected = id
            grab = Grab(id, input, layout, this)
            status = "抓取 · ${layout.objects.getValue(id).operationLabel()}"
            log("begin $id $input")
            return true
        }

        fun previewReadingSpot(id: String, assistant: ObjectPose?): Boolean {
            if (grab != null || !present(id)) return false
            val next = layout.readingSpot(id, keys.filterTo(mutableSetOf(), ::present), assistant)
            if (next == null) {
                status = "下方没有合适的空位，已保留原位置。"
                return false
            }
            if (!begin(id, DragInput.ALTERNATIVE)) return false
            grab = requireNotNull(grab).copy(preview = true)
            layout = layout.moving(id, next)
            status = "请确认标题和把手可见。保存前可取消。"
            return true
        }

        private fun active(input: DragInput): Grab? {
            val current = grab?.takeIf { it.owner === this && it.input == input } ?: return null
            if (present(current.id)) return current
            cancel(input)
            return null
        }

        fun update(input: DragInput, pose: ObjectPose) {
            val active = active(input) ?: return
            if (active.preview) return
            if (pose.values().all(Float::isFinite)) layout = layout.moving(active.id, pose.inBounds())
        }

        fun release(input: DragInput, readback: ObjectPose) {
            val active = active(input) ?: return
            if (!readback.values().all(Float::isFinite)) return cancel(input)
            if (active.preview) {
                // A target could appear after the preview. This command only places
                // a card and must never cause a drop, including on a stale readback.
                val proposed = layout.poses.getValue(active.id)
                if (proposed.distanceSquared(readback) > .000001f ||
                    keys.any { it != active.id && present(it) && layout.poses.getValue(it).contains(proposed) }) {
                    cancel(input)
                    status = "位置已变化，未保存。请重新预览。"
                    return
                }
            } else {
                layout = layout.moving(active.id, readback.inBounds())
            }
            val destination = targetFor(active)
            val dropped = layout
            grab = null
            layout = active.before
            if (destination == null) {
                change(dropped, "位姿已保存 · ${dropped.objects.getValue(active.id).operationLabel()}")
            } else {
                transfer(active.id, destination, dropped)
            }
            val outcome = when {
                status.startsWith("未能保存") -> "save_failed"
                status.startsWith("已拒绝") -> "rejected"
                destination == null -> "moved"
                else -> layout.relationships[active.id]?.action?.name ?: "unchanged"
            }
            log("release ${active.id} $input target=$destination outcome=$outcome")
        }

        fun cancel(input: DragInput) {
            val active = grab?.takeIf { it.owner === this && it.input == input } ?: return
            layout = active.before
            grab = null
            status = if (active.preview) "已取消预览，保留原位置。" else "抓取已取消"
            log("cancel ${active.id} $input")
        }
    }

    fun batch(ids: List<String>, target: String?): Boolean {
        if (grab != null) return false
        val next = ObjectRules.batch(layout, ids, target, ::id)
        if (next == null) {
            status = "所选对象与目标不兼容，未移动任何对象。"
            return false
        }
        val message = if (target == null) "已创建联合阅读组" else "已投递 ${ids.size} 项本地引用"
        if (!change(next, message)) return false
        selected = next.relationships.getValue(ids.first()).parent
        return true
    }

    fun transfer(source: String, target: String) = transfer(source, target, layout)

    /** One explicit local operation. A failed commit cannot leave a new reference behind,
     * and undo restores the exact layout from before either result was brought in. */
    fun combineBacktests(before: ObjectLayout, results: List<Pair<ResourceRef, String>>): Boolean {
        if (grab != null || layout !== before) return false
        val refs = results.map { it.first }
        val plan = before.backtestPair(refs) as? BacktestPair.Ready ?: return false
        var staged = before
        for (index in plan.missing) {
            val (ref, title) = results[index]
            val item = SpatialObject(id(), ObjectKind.BACKTEST, ObjectRules.uniqueTitle(staged, title), ref)
            staged = staged.copy(objects = staged.objects + (item.id to item),
                poses = staged.poses + (item.id to ObjectRules.freePose(staged)))
        }
        val pair = staged.comparisonMembers(refs, staged.objects.keys)
        if (pair.size != 2) return false
        val (target, source) = pair
        val grouped = ObjectRules.drop(staged, source.id, target.id, staged.poses.getValue(source.id), ::id)
            ?: return false
        if (!change(grouped, "已创建正式回测比较组")) return false
        selected = grouped.relationships.getValue(target.id).parent
        return true
    }

    private fun transfer(source: String, target: String, dropped: ObjectLayout) {
        if (grab != null) return
        val evaluation = ObjectRules.evaluate(dropped, source, target)
        val policy = evaluation.policy
        val previous = layout.poses[source] ?: return
        val next = ObjectRules.drop(dropped, source, target, previous, ::id)
        if (next == null || policy == null) {
            status = "已拒绝 · ${evaluation.rejection ?: "需要授权确认"}"
            return
        }
        val targetTitle = layout.objects.getValue(target).operationLabel()
        val message = when (policy.action) {
            DropAction.CONTAIN -> "$targetTitle 已接收对象"
            DropAction.IGNORE -> "垃圾桶已忽略对象，可恢复"
            DropAction.COMBINE -> "已创建分析组合"
            DropAction.APPEND -> "$targetTitle 已追加对象"
        }
        if (change(next, message, reversible = policy.reversible)) {
            selected = if (policy.action == DropAction.COMBINE) (next.objects.keys - dropped.objects.keys).single()
                else if (policy.action == DropAction.APPEND) target else source
        }
    }

    fun createStock(ticker: String, days: Int) = create { id ->
        val stock = stockObject(id, ticker, days)
        stock.copy(title = ObjectRules.uniqueTitle(layout, ticker))
    }

    fun createLocal(kind: ObjectKind, name: String, mode: LinkMode = LinkMode.INDEPENDENT): String? {
        require(kind == ObjectKind.FOLDER || kind == ObjectKind.GROUP)
        val title = WorkspacePreferences.validName(name) ?: return reject("请输入单行名称。")
        if (layout.objects.values.any { it.title == title }) return reject("名称已使用。")
        return create { id ->
            SpatialObject(id, kind, title, ResourceRef("workspace", id, "1", Provenance.LOCAL),
                mode = mode.takeIf { kind == ObjectKind.GROUP })
        }
    }

    fun importReference(kind: ObjectKind, title: String, ref: ResourceRef, configPart: String? = null): String? {
        require(kind in setOf(ObjectKind.REPORT, ObjectKind.BACKTEST, ObjectKind.RC_RESULT, ObjectKind.TASK))
        return create { id -> SpatialObject(id, kind, ObjectRules.uniqueTitle(layout, title), ref, configPart = configPart) }
    }

    fun refreshFromGateway(ref: ResourceRef, kind: ObjectKind) {
        if (ref.issuer == null || grab != null) return
        val next = layout.copy(objects = layout.objects.mapValues { (_, item) ->
            val old = item.reference
            if (item.kind == kind && item.sync == SyncMode.LIVE && old.issuer == ref.issuer && old.module == ref.module &&
                old.id == ref.id && old.provenance == ref.provenance && old != ref
            ) item.copy(reference = ref) else item
        })
        if (next != layout) change(next, "已更新本机引用")
    }

    fun createWidget(type: WidgetKind): String? {
        val preferred = ObjectRules.widgetLanding(layout)
        return create(preferred) { id -> type.create(layout, id) }
    }

    fun pinWidget(id: String, pinned: Boolean) {
        if (!layout.visible(id) || layout.objects[id]?.widget == null) return
        edit(id, if (pinned) "组件位置已固定" else "组件已解锁") { it.copy(pinned = pinned) }
    }

    private fun create(preferred: ObjectPose? = null, build: (String) -> SpatialObject): String? {
        if (grab != null) return null
        val obj = build(id())
        val next = layout.copy(objects = layout.objects + (obj.id to obj),
            poses = layout.poses + (obj.id to ObjectRules.freePose(layout, preferred)))
        if (!change(next, "已创建 · ${obj.operationLabel()}")) return null
        selected = obj.id
        return obj.id
    }

    fun rename(id: String, name: String) {
        val title = WorkspacePreferences.validName(name)
        if (title == null || layout.objects.values.any { it.id != id && it.title == title }) {
            status = "请输入尚未使用的单行名称。"
            return
        }
        edit(id, "名称已保存") { it.copy(title = title) }
    }

    fun close(id: String, closed: Boolean) {
        if (closed && id == ObjectKind.BIN.name) return
        if (!closed && layout.objects[id]?.isAssetGroup == true && layout.children(id).isEmpty()) {
            status = "组合已拆分，成员可独立使用。"
            return
        }
        edit(id, if (closed) "已关闭对象引用" else "已打开对象引用") { it.copy(closed = closed) }
    }

    fun arrangeOffice(assistant: ObjectPose?) {
        if (grab != null) return
        val next = layout.arrangeOffice(assistant)
        if (next == null) status = "当前视野没有足够空位，已保留原布局。可先收纳部分物品。"
        else change(next, "业务卡片与组件已整理，固定组件和桌面物品保持原位。")
    }

    fun placeDeskContainers(heightCm: Int): Boolean {
        if (grab != null || heightCm <= 0) return false
        val folder = ObjectKind.FOLDER.name
        val bin = ObjectKind.BIN.name
        if (!layout.visible(folder) || !layout.visible(bin)) {
            reject("请先从布局恢复默认文件夹和垃圾桶。")
            return false
        }
        return change(layout.calibratedDesk(heightCm), "桌面与桌下位置已保存")
    }

    fun favorite(id: String) = edit(id, "收藏关系已保存") { it.copy(favorite = !it.favorite) }

    fun toggleRelations(id: String) = edit(id, "关系显示已保存") { it.copy(showRelations = !it.showRelations) }

    fun toggleSync(id: String) = edit(id, "版本策略已保存") {
        if (it.configPart != null) it else it.copy(sync = if (it.sync == SyncMode.LOCKED) SyncMode.LIVE else SyncMode.LOCKED)
    }

    fun refreshSimulatedSource(id: String) {
        if (grab != null) return
        val source = layout.objects[id]?.reference ?: return
        if (source.provenance != Provenance.SIMULATED || source.module != "research.fixture") return
        val group = layout.objects.values.filter { it.reference.id == source.id && it.reference.module == source.module }
        val version = (group.maxOfOrNull { it.reference.version.toIntOrNull() ?: 0 } ?: 0) + 1
        val timestamp = Instant.now().toString()
        val next = layout.copy(objects = layout.objects.mapValues { (_, it) ->
            if (it in group && it.sync == SyncMode.LIVE) it.copy(reference = it.reference.copy(
                version = version.toString(), updatedAt = timestamp)) else it
        })
        change(next, if (next == layout) "对象已锁定版本" else "模拟来源已同步 · v$version")
    }

    fun extract(id: String, keepFavorite: Boolean) {
        val next = ObjectRules.extract(layout, id, keepFavorite) ?: return
        if (change(next, "已取出 · ${next.objects.getValue(id).operationLabel()}")) selected = id
    }

    fun split(id: String) {
        val next = ObjectRules.split(layout, id) ?: return
        change(next, "已拆分分析组合")
    }

    fun mode(id: String, mode: LinkMode) {
        val next = ObjectRules.changeMode(layout, id, mode)
        if (next == null) status = "当前成员与该联动规则不兼容"
        else change(next, "联动规则 · ${mode.label}")
    }

    fun analysis(id: String, value: StockAnalysis) {
        val next = ObjectRules.changeStock(layout, id, value)
        if (next == null) status = "修改会破坏所在组合的兼容规则"
        else change(next, "分析条件已保存")
    }

    fun undoDrop() {
        val previous = undoSnapshot ?: return
        if (grab == null) persist(previous, null, layout, "已撤销操作")
    }

    fun redoDrop() {
        val next = redoSnapshot ?: return
        if (grab == null) persist(next, layout, null, "已重做操作")
    }

    private fun edit(id: String, message: String, transform: (SpatialObject) -> SpatialObject) {
        val old = layout.objects[id] ?: return
        change(layout.copy(objects = layout.objects + (id to transform(old))), message)
    }

    private fun change(next: ObjectLayout, message: String, reversible: Boolean = true): Boolean {
        if (grab != null) return false
        if (next == layout) {
            status = message
            return true
        }
        return persist(next, if (reversible) layout else undoSnapshot, null, message)
    }

    private fun encode(next: ObjectLayout, undo: ObjectLayout?, redo: ObjectLayout?) =
        ObjectStorage.encode(next).put("undo", undo?.let(ObjectStorage::encode))
            .put("redo", redo?.let(ObjectStorage::encode)).toString()

    fun savedSnapshot(): String = encode(grab?.before ?: layout, undoSnapshot, redoSnapshot)

    /** Restores source identity only. This never adds catalog entries, access or cached content. */
    fun restoreSource(issuer: String) {
        if (grab != null) return
        if (listOfNotNull(layout, undoSnapshot, redoSnapshot).none { snapshot ->
                snapshot.objects.values.any { it.reference.issuer?.startsWith("source:") == true }
            }) return
        val source = PortableWorkspace.sourceId(issuer)
        fun bind(input: ObjectLayout): ObjectLayout {
            if (input.objects.values.none { it.reference.issuer == source }) return input
            return input.copy(objects = input.objects.mapValues { (_, item) ->
                if (item.reference.issuer != source) item
                else item.copy(reference = item.reference.copy(issuer = issuer))
            })
        }
        val rebound = bind(layout)
        val undo = undoSnapshot?.let(::bind)
        val redo = redoSnapshot?.let(::bind)
        if (layout !== rebound || undo !== undoSnapshot || redo !== redoSnapshot) {
            persist(rebound, undo, redo, "来源已匹配，访问时重新核验权限。")
        }
    }

    private fun persist(next: ObjectLayout, undo: ObjectLayout?, redo: ObjectLayout?, message: String): Boolean {
        if (!preferences.save(key to encode(next, undo, redo))) {
            status = "未能保存对象，请重试。"
            return false
        }
        val before = layout
        layout = next
        undoSnapshot = undo
        redoSnapshot = redo
        if (selected !in next.objects) selected = ObjectKind.REPORT.name
        status = message
        // A clean start may shelter the entire saved layout. Reveal only existing objects
        // explicitly returned to the desktop by this committed edit, including undo/redo.
        for (id in before.objects.keys) {
            if (!before.visible(id) && next.visible(id)) onRestored(this, id)
        }
        return true
    }

    // Preview and commit resolve from the same live set. A stored pose alone is never a hit.
    private fun targetFor(active: Grab): String? {
        val mounts = active.owner
        if (active.preview || !mounts.present(active.id)) return null
        val dragged = layout.poses.getValue(active.id)
        return mounts.keys.asSequence().filter { id ->
            id != active.id && mounts.present(id) && layout.objects.getValue(id).targetPolicy != null &&
                layout.poses.getValue(id).contains(dragged)
        }.minByOrNull { layout.poses.getValue(it).distanceSquared(dragged) }
    }

    private fun migratedUndo(): ObjectLayout? {
        if (saved?.legacy != true) return null
        val report = ObjectKind.REPORT.name
        val relation = layout.relationships[report] ?: return null
        return layout.copy(poses = layout.poses + (report to relation.returnPose), relationships = emptyMap())
    }

    private fun reject(message: String): Nothing? {
        status = message
        return null
    }

    private fun id() = UUID.randomUUID().toString()

    private companion object { const val TAG = "ObjectLab" }
}
