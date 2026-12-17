package com.mosenro.one.lab.showcase

import android.content.Context
import android.os.Bundle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import com.mosenro.one.lab.design.OfficeTheme
import com.mosenro.one.lab.office.DeskMode
import com.mosenro.one.lab.office.LocalSpeech
import com.mosenro.one.lab.office.dailyDisplayDirectory
import com.mosenro.one.lab.workspace.WorkspaceStore
import com.pico.spatial.ui.platform.containers.SpatialNavigator
import java.time.LocalTime
import java.time.format.DateTimeFormatter

internal const val SHOWCASE_DETAIL_ID = "ShowcaseDetail"
internal const val SHOWCASE_GUIDE_ID = "ShowcaseGuide"

internal data class InkStroke(val colorIndex: Int, val points: List<Pair<Float, Float>>)
internal data class InkSketch(val stamp: String, val strokes: List<InkStroke>)
internal data class StaffMessage(val fromUser: Boolean, val text: String, val stamp: String)

internal data class JarvisActionResult(
    val answer: String,
    val openedTag: String? = null,
    val switchedMode: DeskMode? = null,
    val switchedTheme: OfficeTheme? = null,
)

/**
 * Self-contained interactive state for PICO Space Pro Showcase Mode:
 * - Permanent Notes + Spatial Ink handwriting sketches per asset
 * - Multi-quote (up to 3) & multi-strategy/backtest (up to 3) comparison
 * - Interactive AI Employee direct chat threads & status updates
 * - Siri-like Orb bubble state + offline Chinese Vosk homophone voice routing
 * - First-30-second gentle onboarding guide (dismissible, re-openable)
 */
internal class ShowcaseState(context: Context) {
    private val prefs = context.getSharedPreferences("mos_one_showcase", Context.MODE_PRIVATE)
    private val timeFmt = DateTimeFormatter.ofPattern("HH:mm")

    var enabled by mutableStateOf(prefs.getBoolean("showcase_enabled", true))
        private set

    var guideDismissed by mutableStateOf(prefs.getBoolean("guide_dismissed", false))
        private set

    var reportFilter by mutableStateOf("unread") // unread, later, all
    val readReports = mutableStateMapOf<String, Boolean>()
    val deferredReports = mutableStateMapOf<String, Boolean>()
    val doneTasks = mutableStateMapOf<String, Boolean>()
    val followedIds = mutableStateListOf<String>()

    // Permanent notes + Spatial Ink sketches keyed by item ID
    val textNotes = mutableStateMapOf<String, SnapshotStateList<String>>()
    val inkSketches = mutableStateMapOf<String, SnapshotStateList<InkSketch>>()

    // Multi-window comparison overlays (up to 3 items total)
    val quoteComparePeers = mutableStateMapOf<String, SnapshotStateList<String>>()
    val runComparePeers = mutableStateMapOf<String, SnapshotStateList<String>>()

    // AI Employee interactive direct chat & live status
    val employeeThreads = mutableStateMapOf<String, SnapshotStateList<StaffMessage>>()
    val employeeStatuses = mutableStateMapOf<String, String>()

    // Active floating item for Jarvis context awareness
    var activeItemId by mutableStateOf<String?>(null)
    var lastPullDir by mutableStateOf("right")
    var lastPullNotice by mutableStateOf("")

    // Full-Space 3D Stage workspace controller (6DoF move, pinch zoom, 3D trash, 3D merge, 3D orb)
    val space = ShowcaseSpaceController()
    var fullSpaceActive by mutableStateOf(false)

    // Compact Siri-like Orb Speech Bubble state (no giant black popup!)
    var bubbleVisible by mutableStateOf(false)
    var bubbleListening by mutableStateOf(false)
    var bubbleUserText by mutableStateOf("")
    var bubbleReplyText by mutableStateOf("点击光球直接说话，例如「打开科特勒」「打开策略报告」「对比回测」。")

    val speech = LocalSpeech(context)

    fun isActive(store: WorkspaceStore): Boolean = enabled

    fun setShowcaseEnabled(value: Boolean) {
        enabled = value
        prefs.edit().putBoolean("showcase_enabled", value).apply()
    }

    fun dismissGuide() {
        guideDismissed = true
        prefs.edit().putBoolean("guide_dismissed", true).apply()
    }

    fun nowStamp(): String = LocalTime.now().format(timeFmt)

    fun addTextNote(itemId: String, text: String) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        val list = textNotes.getOrPut(itemId) { mutableStateListOf() }
        list.add("${nowStamp()}  $clean")
    }

    fun addInkSketch(itemId: String, strokes: List<InkStroke>) {
        if (strokes.isEmpty()) return
        val list = inkSketches.getOrPut(itemId) { mutableStateListOf() }
        list.add(InkSketch(nowStamp(), strokes.map { it.copy(points = it.points.toList()) }))
    }

    fun clearNotes(itemId: String) {
        textNotes[itemId]?.clear()
        inkSketches[itemId]?.clear()
    }

    fun noteCount(itemId: String): Int =
        (textNotes[itemId]?.size ?: 0) + (inkSketches[itemId]?.size ?: 0)

    fun toggleFollow(itemId: String) {
        if (itemId in followedIds) followedIds.remove(itemId) else followedIds.add(itemId)
    }

    fun toggleDone(itemId: String) {
        doneTasks[itemId] = !(doneTasks[itemId] ?: false)
    }

    fun addQuotePeer(baseId: String, peerId: String): Boolean {
        if (baseId == peerId) return false
        val peers = quoteComparePeers.getOrPut(baseId) { mutableStateListOf() }
        if (peerId in peers || peers.size >= 2) return false
        peers.add(peerId)
        return true
    }

    fun clearQuotePeers(baseId: String) {
        quoteComparePeers[baseId]?.clear()
    }

    fun addRunPeer(baseId: String, peerId: String): Boolean {
        if (baseId == peerId) return false
        val peers = runComparePeers.getOrPut(baseId) { mutableStateListOf() }
        if (peerId in peers || peers.size >= 2) return false
        peers.add(peerId)
        return true
    }

    fun clearRunPeers(baseId: String) {
        runComparePeers[baseId]?.clear()
    }

    fun employeeStatus(emp: ShowcaseEmployee): String = employeeStatuses[emp.id] ?: emp.initialStatus

    fun sendToEmployee(emp: ShowcaseEmployee, userText: String): String {
        val clean = normalizeSpeech(userText)
        if (clean.isEmpty()) return ""
        val list = employeeThreads.getOrPut(emp.id) { mutableStateListOf() }
        val stamp = nowStamp()
        list.add(StaffMessage(fromUser = true, text = clean, stamp = stamp))
        val reply = when {
            "复核" in clean || "核查" in clean || "回撤" in clean ->
                "收到，创始人！我（${emp.name}）已启动专项复核，将重点排查近期回撤区间、换手摩擦成本与单标的仓位上限，完成后立即同步到您的右侧简报。"
            "批准" in clean || "通过" in clean || "同意" in clean -> {
                employeeStatuses[emp.id] = "创始人已批准交付 ✓"
                "感谢创始人确认！我（${emp.name}）已归档本轮交付并推进下一阶段工作。"
            }
            "进度" in clean || "进展" in clean || "汇报" in clean ->
                "向您汇报：我当前状态为「${employeeStatus(emp)}」，核心职责是${emp.summary}。您可以点击上方近期交付卡片直接展开核对。"
            else ->
                "收到，创始人。我（${emp.name}）已记下「$clean」，将按${emp.dept}口径优先处理并更新最新交付。"
        }
        if (employeeStatuses[emp.id] != "创始人已批准交付 ✓") {
            employeeStatuses[emp.id] = "已确认指令 · 执行中"
        }
        list.add(StaffMessage(fromUser = false, text = reply, stamp = nowStamp()))
        return reply
    }

    fun approveEmployee(emp: ShowcaseEmployee): String {
        employeeStatuses[emp.id] = "创始人已批准交付 ✓"
        val list = employeeThreads.getOrPut(emp.id) { mutableStateListOf() }
        val reply = "感谢创始人批准！我（${emp.name}）已归档本轮交付，继续按计划推进下一阶段。"
        list.add(StaffMessage(fromUser = true, text = "已审阅并批准你的最新交付。", stamp = nowStamp()))
        list.add(StaffMessage(fromUser = false, text = reply, stamp = nowStamp()))
        return reply
    }

    fun openDetail(
        nav: SpatialNavigator?,
        kind: String,
        id: String,
        tab: String? = null,
        pullDir: String = "center",
        pulled: Boolean = false,
        sourcePane: com.mosenro.one.lab.office.DeskPane = com.mosenro.one.lab.office.DeskPane.CENTER,
    ) {
        activeItemId = id
        lastPullDir = pullDir
        if (pulled) {
            val msg = "✦ 已拉出独立 4K 空间窗：${resolveShowcaseLabel(id).second}"
            lastPullNotice = msg
            space.statusBanner = msg
        }
        if (kind == "report") {
            readReports[id] = true
            deferredReports[id] = false
        }
        if (fullSpaceActive || nav == null) {
            space.openOrFocusFloating(kind, id, tab, pullDir, sourcePane)
            return
        }
        val tag = "showcase:$kind:$id"
        nav.openWindowContainer(SHOWCASE_DETAIL_ID, tag, Bundle().apply {
            putString("kind", kind)
            putString("id", id)
            putString("pullDir", pullDir)
            if (tab != null) putString("tab", tab)
        })
    }

    /**
     * Offline-first Siri-like Jarvis spatial command dispatcher (< 5ms, zero Mac required!).
     * Handles Vosk Chinese homophones so Space Pro judges can speak or tap demo chips seamlessly.
     */
    fun dispatchJarvis(rawInput: String, store: WorkspaceStore, nav: SpatialNavigator?): JarvisActionResult {
        val text = normalizeSpeech(rawInput)
        val q = text.replace(Regex("[。？！?!，,\\s]"), "")
        val ql = q.lowercase()
        val data = ShowcaseRepository.dataset
        bubbleVisible = true
        bubbleListening = false
        bubbleUserText = text

        fun finish(res: JarvisActionResult): JarvisActionResult {
            bubbleReplyText = res.answer
            return res
        }

        // 1. Theme switching
        if (Regex("(切换|换成|改为|开启|用)(浅色|亮色|明亮|白天)").containsMatchIn(q)) {
            store.design.set(null, OfficeTheme.LIGHT)
            return finish(JarvisActionResult("好的，已全局切换为白天浅色主题。", switchedTheme = OfficeTheme.LIGHT))
        }
        if (Regex("(切换|换成|改为|开启|用)(深色|暗色|暗黑|夜间)").containsMatchIn(q)) {
            store.design.set(null, OfficeTheme.DARK)
            return finish(JarvisActionResult("好的，已全局切换为夜间深色主题。", switchedTheme = OfficeTheme.DARK))
        }

        // 2. Open specific AI Employee floating window
        val wantsOpen = Regex("(打开|调出|叫|找|看看|连线|联系|切到|切换|进入|查看)").containsMatchIn(q)
        if (wantsOpen) {
            val empMatch = when {
                Regex("科特勒|市场研究").containsMatchIn(ql) -> {
                    if (Regex("简报|报告|研报").containsMatchIn(q)) null else data.employees.first { it.key == "grok-kotler" }
                }
                Regex("antigravity|研发团队|量化专项").containsMatchIn(ql) -> data.employees.first { it.key == "antigravity" }
                Regex("数币策略|数字货币研究员").containsMatchIn(ql) -> data.employees.first { it.key == "AQS-001" }
                Regex("a股量化|a股研究员").containsMatchIn(ql) -> data.employees.first { it.key == "AQS-002" }
                Regex("codex|工程组|工程师").containsMatchIn(ql) -> data.employees.first { it.key == "codex-engineering" }
                Regex("风险研究|风控|合规").containsMatchIn(ql) -> data.employees.first { it.key == "risk-review" }
                else -> null
            }
            if (empMatch != null) {
                openDetail(nav, "employee", empMatch.id)
                return finish(JarvisActionResult("好的，已为你打开${empMatch.name}的窗口，你可以直接在窗口底部向他语音交代任务。", openedTag = "showcase:employee:${empMatch.id}"))
            }

            // 3. Open reports
            if (Regex("策略报告|实证报告|策略实证|研究报告|研报|简报").containsMatchIn(q)) {
                val rep = if ("盘前" in q || "科特勒" in q) data.reports[0] else data.reports[1]
                openDetail(nav, "report", rep.id)
                return finish(JarvisActionResult("好的，已为你打开「${rep.title}」。", openedTag = "showcase:report:${rep.id}"))
            }

            // 4. Open data center
            if (Regex("数据中心|数据更新").containsMatchIn(q)) {
                openDetail(nav, "datacenter", "dc-01")
                return finish(JarvisActionResult("好的，已为你打开企业数据中心更新状态。", openedTag = "showcase:datacenter:dc-01"))
            }

            // 5. Open specific quote
            val quoteMatch = data.quotes.firstOrNull { quote ->
                val s = quote.symbol.lowercase().replace(" ", "")
                val n = quote.name.lowercase().replace(" ", "")
                ql.contains(s.substringBefore("/")) || ql.contains(n) ||
                    ("比特币" in q && quote.id == "q-btc") ||
                    ("以太坊" in q && quote.id == "q-eth") ||
                    ("英伟达" in q && quote.id == "q-nvda") ||
                    ("黄金" in q && quote.id == "q-gold") ||
                    ("美债" in q && quote.id == "q-us10y")
            }
            if (quoteMatch != null) {
                openDetail(nav, "quote", quoteMatch.id)
                return finish(JarvisActionResult("好的，已为你调出 ${quoteMatch.symbol}（${quoteMatch.name}）行情走势窗口，当前价 ${quoteMatch.price}（${quoteMatch.change}）。", openedTag = "showcase:quote:${quoteMatch.id}"))
            }

            // 6. Switch main desk modes
            val nextMode = when {
                Regex("员工|团队成员").containsMatchIn(q) -> DeskMode.STAFF
                Regex("因子").containsMatchIn(q) -> DeskMode.FACTOR
                Regex("策略池|策略列表|策略").containsMatchIn(q) && "回测" !in q -> DeskMode.STRATEGY
                Regex("回测|历史回测").containsMatchIn(q) -> DeskMode.BACKTEST
                Regex("公司经营|经营总览|经营").containsMatchIn(q) -> DeskMode.COMPANY
                Regex("今日办公|首页|主页").containsMatchIn(q) -> DeskMode.DAY
                else -> null
            }
            if (nextMode != null) {
                store.desk.choose(nextMode)
                return finish(JarvisActionResult("好的，已为你切换到「${nextMode.caption}」。", switchedMode = nextMode))
            }
        }

        // 7. Compare backtests (multi-strategy overlay)
        if (Regex("(对比|比较).*(回测|策略|曲线)").containsMatchIn(q)) {
            val baseRun = data.runs[0]
            addRunPeer(baseRun.id, data.runs[1].id)
            openDetail(nav, "run", baseRun.id, tab = "curve")
            return finish(JarvisActionResult("好的，已为你开启 ${baseRun.label} 与 ${data.runs[1].label} 的同图策略曲线对比。", openedTag = "showcase:run:${baseRun.id}"))
        }

        // 7b. Clear floating windows / reset full-space layout
        if (Regex("(清空|关闭全部|清掉).*(浮窗|窗口)").containsMatchIn(q)) {
            space.clearAllFloating()
            return finish(JarvisActionResult("好的，已为你清空全部悬浮空间窗口。"))
        }
        if (Regex("(重置|复位|整理).*(布局|窗口|桌面)").containsMatchIn(q)) {
            space.resetDeskLayout()
            return finish(JarvisActionResult("好的，已为你重置全空间三窗布局与 3D 光球位置。"))
        }

        // 8. Daily focus / summary
        if (Regex("今天|今日|待办|重点|汇报").containsMatchIn(q)) {
            val tNames = data.tasks.joinToString("、") { it.label }
            return finish(JarvisActionResult("今天共有 ${data.tasks.size} 项重点待办：$tNames。最新研报为科特勒盘前简报与 Antigravity 多周期实证报告，需要我帮你打开哪一份？"))
        }

        // 9. Context-aware explanation of the currently active window
        val activeId = activeItemId
        if (activeId != null) {
            data.quotes.firstOrNull { it.id == activeId }?.let { qt ->
                return finish(JarvisActionResult("${qt.symbol}（${qt.name}）最新价 ${qt.price}，涨跌 ${qt.change}，成交额 ${qt.volume}。你可以在窗口右上角添加最多 3 个标的同图对比。"))
            }
            data.runs.firstOrNull { it.id == activeId }?.let { run ->
                val ann = run.metrics["年化收益"] ?: "—"
                val dd = run.metrics["最大回撤"] ?: "—"
                return finish(JarvisActionResult("${run.title}：年化收益 $ann，最大回撤 $dd，最深回撤区间 ${run.ddRange}。"))
            }
            data.factors.firstOrNull { it.id == activeId }?.let { f ->
                return finish(JarvisActionResult("${f.label}（${f.analysis.factorType}）：${f.analysis.summary}。选标逻辑：${f.analysis.sortLogic}。"))
            }
        }

        if (Regex("你是谁|你能做什么|介绍一下").containsMatchIn(q)) {
            return finish(JarvisActionResult("我是 MOSENRO ONE 的空间总控助理贾维斯。你可以直接语音让我打开科特勒等 AI 员工、策略报告、行情、对比回测，或一键切换白天浅色和夜间深色主题。"))
        }

        return finish(JarvisActionResult("已收到「$text」。你可以对我说“打开科特勒”“打开策略报告”“看看比特币行情”或“对比回测”。"))
    }

    companion object {
        fun normalizeSpeech(raw: String): String {
            var s = raw.trim()
            if (s.isEmpty()) return ""
            val fixes = listOf(
                Regex("(脚意思|加维斯|假维斯|家维斯|佳维斯|贾威斯|夹维斯)") to "贾维斯",
                Regex("(磕头了|克特勒|科特尔|可特勒|客特勒|刻特勒|科特了|柯特勒|课特勒)") to "科特勒",
                Regex("(安提格拉|反重力|安蒂|安提)") to "Antigravity",
                Regex("(抠的克斯|考德克斯|科德克斯|扣德克斯)") to "Codex",
                Regex("(当我|帮我大)(打开|看|找)") to "帮我$2",
                Regex("(打开|查看|看看|调出)(一下)?(策略)?回撤") to "$1$3回测",
                Regex("沪深三百") to "沪深 300",
                Regex("中证一千") to "中证 1000",
                Regex("标普五百") to "标普 500",
            )
            for ((pat, rep) in fixes) s = pat.replace(s, rep)
            return s
        }
    }
}
