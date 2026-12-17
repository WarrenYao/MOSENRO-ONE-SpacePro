package com.mosenro.one.lab.objects

import java.time.LocalDate
import kotlin.math.abs

internal enum class ObjectKind(val title: String, val initial: ObjectPose? = null) {
    REPORT("模拟研究报告", ObjectPose(0f, 1.72f, -1.55f)),
    FOLDER("文件夹", ObjectPose(-0.52f, 1.68f, -1.55f)),
    BIN("垃圾桶", ObjectPose(0.52f, 1.68f, -1.55f)),
    STOCK("股票"),
    BACKTEST("回测结果"),
    RC_RESULT("RC 结果"),
    GROUP("分析组合"),
    WIDGET("工作组件"),
    TASK("Office 任务");

    companion object {
        val originals = entries.filter { it.initial != null }
    }
}

/** Widget instances are local views of the active office, never copies of enterprise data. */
internal enum class WidgetKind(val label: String) {
    CLOCK("时钟日历"), TASKS("我的待办"), MESSAGES("企业消息"), STATUS("公司状态"),
    MARKET("同行业观察"), DATASETS("数据中心"), PROGRESS("科研任务"), REPORTS("研究成果"),
    TEAM("员工状态"), NET("策略净值"), DRAWDOWN("回撤");

    fun create(layout: ObjectLayout, id: String) = SpatialObject(
        id, ObjectKind.WIDGET, ObjectRules.uniqueTitle(layout, label),
        ResourceRef("workspace.widgets", name, "1", Provenance.LOCAL), sync = SyncMode.LIVE,
    )
}

internal data class ObjectPose(
    val x: Float, val y: Float, val z: Float, val scale: Float = 1f,
    val qx: Float = 0f, val qy: Float = 0f, val qz: Float = 0f, val qw: Float = 1f,
) {
    // No seated layout preset may clip a valid manual Stage transform.
    // Keep a positive scale and the existing near clearance for projected targets.
    fun inBounds() = copy(z = z.coerceAtMost(-0.65f), scale = scale.takeIf { it.isFinite() && it > 0f } ?: 1f)

    fun values() = listOf(x, y, z, scale, qx, qy, qz, qw)

    fun translated(dx: Float, dy: Float, dz: Float) = copy(x = x + dx, y = y + dy, z = z + dz).inBounds()

    fun distanceSquared(other: ObjectPose): Float {
        val dx = x - other.x
        val dy = y - other.y
        val dz = z - other.z
        return dx * dx + dy * dy + dz * dz
    }

    fun contains(source: ObjectPose): Boolean =
        abs(x - source.x) <= 0.16f * scale && abs(y - source.y) <= 0.15f * scale &&
            abs(z - source.z) <= 0.18f * scale
}

internal enum class Provenance(val label: String) { LOCAL("本地"), SIMULATED("模拟数据"), AUTHORIZED("授权来源") }
internal enum class SyncMode(val label: String) { LIVE("跟随来源"), LOCKED("版本锁定") }
internal enum class ObjectPermission { LOCAL_WORKSPACE, READ_APPROVED_ASSET }
internal enum class ObjectAction { OPEN, CLOSE, MOVE, EXTRACT, CONTAIN, COMBINE, IGNORE, RESTORE, LINK }
internal enum class LinkMode(val label: String) {
    PERIOD("周期同步"), DATES("日期同步"), MULTI_PERIOD("同标的多周期"), INDEPENDENT("独立");
}

internal enum class DropAction(val label: String) {
    CONTAIN("收纳"), IGNORE("忽略"), COMBINE("组合"), APPEND("追加");
}

internal data class TargetPolicy(
    val accepted: Set<ObjectKind>,
    val action: DropAction,
    val confirmationRequired: Boolean = false,
    val reversible: Boolean = true,
    val permission: ObjectPermission = ObjectPermission.LOCAL_WORKSPACE,
)

internal data class ResourceRef(
    val module: String, val id: String, val version: String, val provenance: Provenance,
    val updatedAt: String? = null,
    val issuer: String? = null,
)

internal data class AnalysisRange(val start: LocalDate, val end: LocalDate) {
    init { require(!end.isBefore(start)) }
    override fun toString() = "$start – $end"
}

internal data class StockAnalysis(
    val ticker: String, val days: Int = 30,
    val range: AnalysisRange = AnalysisRange(LocalDate.of(2026, 10, 1), LocalDate.of(2026, 10, 31)),
) {
    init { require(days in setOf(30, 90, 365)) }
    val intervalLabel get() = if (days == 365) "1Y" else "${days}D"
}

internal data class SpatialObject(
    val id: String,
    val kind: ObjectKind,
    val title: String,
    val reference: ResourceRef,
    val sync: SyncMode = SyncMode.LOCKED,
    val stock: StockAnalysis? = null,
    val closed: Boolean = false,
    val favorite: Boolean = false,
    val mode: LinkMode? = null,
    val showRelations: Boolean = false,
    val pinned: Boolean = false,
    // An optional view of a historical run, never a separate grant or copy of the source.
    val configPart: String? = null,
) {
    init {
        require(configPart == null || (kind == ObjectKind.BACKTEST && sync == SyncMode.LOCKED &&
            reference.issuer != null && configPart.matches(Regex("[0-9a-f]{64}"))))
    }

    val widget: WidgetKind? get() = if (kind == ObjectKind.WIDGET && reference.module == "workspace.widgets" &&
        reference.provenance == Provenance.LOCAL) WidgetKind.entries.firstOrNull { it.name == reference.id } else null

    val isReportSet get() = kind == ObjectKind.GROUP && reference.module == "workspace.reports"
    val isAssetGroup get() = isReportSet || kind == ObjectKind.GROUP && reference.module == "workspace.backtests"

    val permission get() = if (reference.provenance == Provenance.AUTHORIZED) {
        ObjectPermission.READ_APPROVED_ASSET
    } else ObjectPermission.LOCAL_WORKSPACE

    val targetPolicy: TargetPolicy? get() = when (kind) {
        ObjectKind.FOLDER -> TargetPolicy(ObjectKind.entries.toSet() - ObjectKind.BIN, DropAction.CONTAIN)
        ObjectKind.BIN -> TargetPolicy(setOf(ObjectKind.REPORT, ObjectKind.STOCK, ObjectKind.BACKTEST, ObjectKind.RC_RESULT, ObjectKind.GROUP, ObjectKind.WIDGET, ObjectKind.TASK), DropAction.IGNORE)
        ObjectKind.STOCK -> TargetPolicy(setOf(ObjectKind.STOCK), DropAction.COMBINE)
        ObjectKind.BACKTEST -> TargetPolicy(setOf(ObjectKind.BACKTEST), DropAction.COMBINE)
        ObjectKind.REPORT -> if (reference.provenance == Provenance.AUTHORIZED)
            TargetPolicy(setOf(ObjectKind.REPORT), DropAction.COMBINE) else null
        ObjectKind.GROUP -> if (isReportSet) TargetPolicy(setOf(ObjectKind.REPORT), DropAction.APPEND)
            else mode?.let { TargetPolicy(setOf(ObjectKind.STOCK), DropAction.APPEND) }
        else -> null
    }

    val supportedActions: Set<ObjectAction> get() = buildSet {
        addAll(setOf(ObjectAction.OPEN, ObjectAction.CLOSE, ObjectAction.EXTRACT, ObjectAction.RESTORE))
        if (!pinned) add(ObjectAction.MOVE)
        targetPolicy?.action?.let {
            add(when (it) {
                DropAction.CONTAIN -> ObjectAction.CONTAIN
                DropAction.IGNORE -> ObjectAction.IGNORE
                DropAction.COMBINE, DropAction.APPEND -> ObjectAction.COMBINE
            })
        }
        if (stock != null || mode != null) add(ObjectAction.LINK)
    }
}

internal data class ObjectRelationship(
    val parent: String,
    val returnPose: ObjectPose,
    val action: DropAction,
)

internal data class ObjectLayout(
    val objects: Map<String, SpatialObject>,
    val poses: Map<String, ObjectPose>,
    val relationships: Map<String, ObjectRelationship> = emptyMap(),
    // Absent on RC4. Keep an explicit calibration together with its undo/redo poses.
    val deskHeightCm: Int? = null,
) {
    fun calibratedDesk(cm: Int): ObjectLayout {
        require(cm > 0)
        val folder = ObjectKind.FOLDER.name
        val bin = ObjectKind.BIN.name
        require(visible(folder) && visible(bin))
        val height = cm / 100f
        return moving(folder, poses.getValue(folder).copy(y = height + .10f))
            .moving(bin, poses.getValue(bin).copy(y = (height - .23f).coerceAtLeast(0f)))
            .copy(deskHeightCm = cm)
    }

    fun visible(id: String) = objects[id]?.closed == false && id !in relationships

    fun children(id: String) = relationships.filterValues { it.parent == id }.keys.toList()

    fun ancestors(id: String): Set<String> = buildSet {
        var current = relationships[id]?.parent
        while (current != null && add(current)) current = relationships[current]?.parent
    }

    fun moving(id: String, next: ObjectPose): ObjectLayout {
        if (objects[id]?.pinned == true) return this
        val old = poses.getValue(id)
        val dx = next.x - old.x
        val dy = next.y - old.y
        val dz = next.z - old.z
        val moved = poses.mapValues { (key, pose) ->
            when {
                key == id -> next
                id in ancestors(key) -> pose.translated(dx, dy, dz)
                else -> pose
            }
        }
        val returns = relationships.mapValues { (key, relation) ->
            if (id in ancestors(key)) relation.copy(returnPose = relation.returnPose.translated(dx, dy, dz)) else relation
        }
        return copy(poses = moved, relationships = returns)
    }

    companion object {
        fun initial() = ObjectLayout(
            objects = ObjectKind.originals.associate { kind ->
                kind.name to SpatialObject(kind.name, kind, kind.title,
                    ResourceRef("workspace", kind.name, "1",
                        if (kind == ObjectKind.REPORT) Provenance.SIMULATED else Provenance.LOCAL))
            },
            poses = ObjectKind.originals.associate { it.name to requireNotNull(it.initial) },
        )
    }
}

internal fun stockObject(id: String, ticker: String, days: Int) = SpatialObject(
    id, ObjectKind.STOCK, "$ticker · 模拟股票",
    ResourceRef("research.fixture", ticker, "1", Provenance.SIMULATED),
    sync = SyncMode.LIVE, stock = StockAnalysis(ticker, days),
)
