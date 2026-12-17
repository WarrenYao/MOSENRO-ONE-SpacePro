package com.mosenro.one.lab.office

import com.mosenro.one.lab.integration.AssetRecord
import com.mosenro.one.lab.integration.CurveBookmark
import com.mosenro.one.lab.objects.ResourceRef
import org.json.JSONArray
import org.json.JSONObject

/** Snapshot of local handles. No reusable URL, permission, employee name, task text or asset body. */
internal enum class DeskMode(val caption: String, val left: String, val right: String) {
    DAY("今日办公", "全球市场", "投资与科研报告"),
    STAFF("员工", "AI 员工团队", "员工交付"),
    FACTOR("因子", "因子目录", "分析与图表"),
    STRATEGY("策略", "策略目录", "策略回测"),
    BACKTEST("回测", "策略与历史", "运行与结果"),
    COMPANY("经营", "项目与部门", "经营资料");
    val scientific get() = this == FACTOR || this == STRATEGY || this == BACKTEST
}

internal enum class DeskPane(val window: String) {
    LEFT("DeskLeft"), CENTER("WorkspaceHome"), RIGHT("DeskRight")
}

// Requested content viewports in dp. PICO determines actual pixels and spatial placement.
internal fun deskViewport(pane: DeskPane, compact: Boolean): Pair<Int, Int> {
    val width = if (pane == DeskPane.CENTER) (if (compact) 740 else 900) else (if (compact) 360 else 500)
    return width to 640
}

internal enum class DeskContent(val caption: String) {
    READER("竖屏阅读"), DETAIL("资产详情"), CHART("资金图表"), COMPARISON("大屏比较"),
    OFFICE("办公窗口"), WEB("只读网页"), LIBRARY("物品库"), WIDGETS("组件库")
}

private val seal = Regex("[a-f0-9]{64}")
private val pair = Regex("[a-f0-9]{64},[a-f0-9]{64}")
private fun JSONObject.optionalKey(name: String) = if (has(name)) getString(name).also {
    require(seal.matches(it))
} else null

internal data class DeskHandle(
    val content: DeskContent, val key: String? = null, val pairKey: String? = null, val left: Boolean = false,
) {
    init {
        when (content) {
            DeskContent.COMPARISON -> require(key?.matches(seal) == true && pairKey?.matches(pair) == true)
            DeskContent.WEB, DeskContent.CHART, DeskContent.DETAIL, DeskContent.READER ->
                require(key?.matches(seal) == true && pairKey == null)
            else -> require(key == null && pairKey == null)
        }
        require(!left || content == DeskContent.CHART)
    }
}

internal fun List<DeskHandle>.inPresentationOrder(): List<DeskHandle> = sortedBy {
    when (it.content) {
        DeskContent.OFFICE, DeskContent.LIBRARY, DeskContent.WIDGETS, DeskContent.WEB -> 0
        DeskContent.DETAIL -> 1
        DeskContent.READER, DeskContent.COMPARISON, DeskContent.CHART -> 2
    }
}

internal fun instanceKey(workspace: String, id: String, ref: ResourceRef) = draftId(
    workspace, id, ref.provenance.name, ref.issuer.orEmpty(), ref.module, ref.id, ref.version,
)

internal fun readingKey(handle: String, portrait: Boolean, report: AssetRecord) = draftId(
    handle, portrait.toString(), report.updatedAt, report.content, report.summary,
    report.reportLayers["技术证据"].orEmpty(),
)

/** Explicit desk bookmarks pin the view at save time. Plain automatic history still follows
 * the most recent per-reader progress. Neither kind stores text, tables or access rights. */
internal data class SavedViews(
    val reports: Map<String, ReadingMark> = emptyMap(),
    val charts: Map<String, CurveBookmark> = emptyMap(),
) {
    init { require(reports.keys.all { it.matches(seal) } && charts.keys.all { it.matches(seal) }) }

    fun encode() = JSONObject()
        .put("reports", JSONObject(reports.mapValues { it.value.encode() }))
        .put("charts", JSONObject(charts.mapValues { it.value.encode() }))

    companion object {
        fun decode(obj: JSONObject): SavedViews {
            val reports = obj.getJSONObject("reports")
            val charts = obj.getJSONObject("charts")
            return SavedViews(
                reports.keys().asSequence().associateWith { ReadingMark.decode(reports.getString(it)) },
                charts.keys().asSequence().associateWith {
                    val text = charts.getString(it)
                    CurveBookmark.decode(text, 2, aligned = true).also { mark -> require(mark.encode() == text) }
                },
            )
        }
    }
}

internal data class DeskSnapshot(
    val mode: DeskMode, val page: OfficePage, val sides: Set<DeskPane>, val showItems: Boolean,
    val task: String?, val owner: String?, val experiment: String?, val windows: List<DeskHandle>,
    val exposed: Set<String> = emptySet(),
    val views: SavedViews = SavedViews(),
    val researchPage: ResearchPage? = null,
) {
    init {
        require(DeskPane.CENTER !in sides)
        require(task == null || task.matches(seal))
        require(owner == null || owner.matches(seal))
        require(experiment == null || experiment.matches(seal) || experiment.matches(pair))
        require(researchPage == null || experiment != null)
        require(exposed.all { it.matches(seal) })
        require(windows.distinct().size == windows.size)
    }

    val clean get() = mode == DeskMode.DAY && sides.size == 2 && !showItems &&
        task == null && owner == null && experiment == null && windows.isEmpty() && exposed.isEmpty()

    /** A missing launch acknowledgement is not a decision to save a smaller desk.
     * A pane the user dismissed has already been acknowledged and is not added back. */
    fun emptyArrival(unmounted: Set<DeskPane>) = clean ||
        (unmounted.isNotEmpty() && copy(sides = sides + unmounted).clean)

    fun encode(): String = JSONObject()
        .put("schema", 1).put("mode", mode.name).put("page", page.name)
        .put("left", DeskPane.LEFT in sides).put("right", DeskPane.RIGHT in sides)
        .put("objects", showItems).put("task", task).put("owner", owner).put("experiment", experiment)
        .put("exposed", JSONArray(exposed.toList()))
        .apply { researchPage?.let { put("researchPage", it.encode()) } }
        .apply { if (views != SavedViews()) put("views", views.encode()) }
        .put("windows", JSONArray().apply {
            windows.forEach { w -> put(JSONObject().put("type", w.content.name).put("id", w.key)
                .put("pair", w.pairKey).put("left", w.left)) }
        }).toString()

    companion object {
        fun decode(raw: String): DeskSnapshot {
            val doc = JSONObject(raw)
            require(doc.getInt("schema") == 1)
            val sides = buildSet {
                if (doc.getBoolean("left")) add(DeskPane.LEFT)
                if (doc.getBoolean("right")) add(DeskPane.RIGHT)
            }
            val entries = doc.getJSONArray("windows")
            return DeskSnapshot(DeskMode.valueOf(doc.getString("mode")), OfficePage.valueOf(doc.getString("page")),
                sides, doc.getBoolean("objects"), doc.optionalKey("task"), doc.optionalKey("owner"),
                if (doc.has("experiment")) doc.getString("experiment") else null,
                List(entries.length()) { index ->
                    val window = entries.getJSONObject(index)
                    DeskHandle(DeskContent.valueOf(window.getString("type")), window.optionalKey("id"),
                        if (window.has("pair")) window.getString("pair") else null, window.getBoolean("left"))
                }, if (doc.has("exposed")) doc.getJSONArray("exposed").let { ids ->
                    List(ids.length()) { ids.getString(it) }.toSet()
                } else emptySet(),
                if (doc.has("views")) SavedViews.decode(doc.getJSONObject("views")) else SavedViews(),
                doc.optJSONObject("researchPage")?.let { runCatching { ResearchPage.decode(it) }.getOrNull() }
                    ?.takeIf { doc.has("experiment") })
        }
    }
}

internal data class ReadingMark(val page: String, val line: Int, val offset: Int) {
    init {
        require(page in setOf("BRIEF", "FULL", "EXPERIMENTS", "SOURCE", "EVIDENCE") && line >= 0 && offset >= 0)
    }
    fun encode() = "$page/$line/$offset"
    companion object {
        fun decode(value: String): ReadingMark {
            val parts = value.split('/')
            require(parts.size == 3)
            return ReadingMark(parts[0], parts[1].toInt(), parts[2].toInt())
        }
    }
}
