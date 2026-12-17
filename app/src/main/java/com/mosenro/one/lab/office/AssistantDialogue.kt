package com.mosenro.one.lab.office

import java.lang.ref.WeakReference
import java.time.LocalTime
import java.util.Locale

/** A model may suggest only one of these topics. Never accept a URL, identifier or executable action. */
internal enum class OfficeIntent(val label: String) {
    TASKS("工作任务"), MESSAGES("历史消息"), STATUS("企业连接"),
    KOTLER("科特勒情报"), ANTIGRAVITY("科研团队报告"), COMPARE("回测对照"),
    DRAFT("本机科研草稿"), HIDE_OFFICE("收起企业窗"), ORGANIZE("整理办公物品"),
    RESTORE("恢复工作区"), CANCEL("取消"), UNKNOWN("尚未选择话题"),
}

/**
 * Last confirmed or answered topic, for one workspace and one access session only.
 * A weak identity never keeps an old reader, credential, transcript or business record alive.
 */
internal class AssistantDialogue {
    private var owner: WeakReference<Any>? = null
    private var workspace: String? = null
    private var topic = OfficeIntent.UNKNOWN

    fun previous(id: String, session: Any?): OfficeIntent {
        if (workspace != id || session == null || owner?.get() !== session) return OfficeIntent.UNKNOWN
        return topic
    }

    fun remember(id: String, session: Any?, intent: OfficeIntent) {
        if (session == null || intent == OfficeIntent.CANCEL) return clear()
        if (intent == OfficeIntent.UNKNOWN) return clear()
        workspace = id
        owner = WeakReference(session)
        topic = intent
    }

    fun clear() {
        owner = null
        workspace = null
        topic = OfficeIntent.UNKNOWN
    }
}

/** "This report" and "these two runs" are local references, never model-supplied IDs. */
internal enum class AssistantReference { OPEN_REPORT, SELECTED_RUNS, SELECTED_EMPLOYEE_TASK }

/** These questions only inspect the current historical configuration after a local query. */
internal enum class StrategyQuestion { POSITION, PARAMETERS, FACTORS }

internal data class AssistantTurn(
    val intent: OfficeIntent,
    val navigation: VoiceCommand? = null,
    val model: Boolean = false,
    val hint: String? = null,
    val reviewed: Boolean = false,
    val mode: DeskMode? = null,
    val contextRequest: Boolean = false,
    val journal: PersonalRequest? = null,
    val reference: AssistantReference? = null,
    val target: AssistantTarget? = null,
    val agendaFilter: AgendaFilter? = null,
    val strategyQuestion: StrategyQuestion? = null,
    val taskPeriod: TaskPeriod? = null,
) {
    val personal get() = journal != null || agendaFilter != null
    // Never reveal saved personal text from a partial edit or a speech transcript.
    val canPreview get() = agendaFilter == null && taskPeriod == null && (navigation != null || mode != null || contextRequest || journal != null)
    val needsReadConfirmation get() = model && !reviewed && when (intent) {
        OfficeIntent.TASKS, OfficeIntent.MESSAGES, OfficeIntent.KOTLER,
        OfficeIntent.ANTIGRAVITY, OfficeIntent.COMPARE, OfficeIntent.DRAFT -> true
        else -> false
    }
}

/** A private, unconfirmed edit. Preserve punctuation and spacing in the body. */
internal data class PersonalRequest(val text: String, val dayOffset: Long?, val at: LocalTime? = null)

/** Local rules are deliberately small. Distinct from the optional model and from execution. */
internal object AssistantRouter {
    private val blocked = Regex(
        "买入|卖出|下单|转账|支付|实盘|交易|开户|删除|清空|审批|批准|提交|发送|发给|执行回测|启动回测|" +
            "取消任务|撤单|推送|写入|上传|下载|导出|密码|密钥|凭证|口令|令牌|验证码|不要|不用|别再|别打开|禁止|不想|不需要|不允许",
    )
    private val note = Regex(
        """^(?:(?:贾维斯|jarvis)[，, ]*)?(?:请)?(?:帮我)?(记录想法|记下想法|安排今天|安排明天)[，,:： ]*(.*)$""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
    )
    private val scheduleQuery = Regex(
        """(?:打开|查看|看看|查询)?(?:我的|我)?(今天|今日|明天|明日|遗留|全部|所有)(?:的|有哪些|还有哪些|有什么)?(?:个人|本机|工作)?安排(?:有哪些|有什么)?""",
    )
    private val timePrefix = Regex(
        """^(上午|下午|早上|晚上)?\s*([+-]?[0-9零〇一二两三四五六七八九十]+)\s*(?:[:：]\s*([0-9:：]*)|点(半|整(?!理)|[一三]刻|[0-9:：]+|""" +
            """[零〇一二两三四五六七八九十]+(?=分)|[一二三四五六七八九]?十[一二三四五六七八九]?|[零〇][一二三四五六七八九])?)""",
    )
    private val cancel = setOf("取消", "先不看了", "算了", "结束对话", "停止", "不用了")
    private val compare = Regex("(回测|曲线|净值|回撤|实验).*(比较|差别|差异|对照|对比|区别|不同|哪个|哪份)|" +
        "(比较|差别|差异|对照|对比|区别|不同|哪个|哪份).*(回测|曲线|净值|回撤|实验)")
    private val currentReport = Regex("(这份|这篇|当前|眼前|正在看|正在读|打开的)(的|这份|这篇)?(科研|研究|专业|投资|行业)?(研报|报告|情报)")
    private val selectedPair = Regex("(这|那)两(个|份|次|组)|选中|当前|眼前|正在比较")
    private val comparePair = Regex("^(?:比较|对照|对比)?(?:这|那)两(?:个|份|次|组)(?:的|有|怎么|哪|之|表现|什么)*?(?:差别|差异|对照|比较|对比|区别|不同)")
    private val followUp = Regex("^(它|它们|这个|那份|这份|刚才的|上一个|刚才那份|刚说的|两份|这两份|那两份|打开它|再打开|给我看看|继续看|还有呢)")
    // A named or ambiguous employee must never resolve to the one available Office task.
    private val employee = Regex("""(?:这位|这名|这个|该|当前(?:选中)?的?|选中的?|正在查看的)(?:员工|成员|负责人)""")
    private val employeeTask = Regex(
        """(?:查看|看看|查询|打开|告诉我)?${employee.pattern}的?(?:今天|今日|历史遗留|遗留|已?逾期|无截止日期)?的?(?:正在)?(?:负责|在做)?的?""" +
            """(?:还有|有)?(?:什么|哪些)?(?:工作|待处理|未完成)?(?:任务|待办|工作进度)""" +
            """(?:是什么|是哪些|是什么情况|有什么|有哪些|还有哪些|进度|状态|怎么样|如何|完成了吗|什么时候到期|的截止日期)?""",
    )
    private val ambiguousEmployee = Regex("员工|成员|他们|她们|科特勒|antigravity|codex|科研团队|^(?:查看|看看|查询|打开)?[他她]")
    private val noDeadline = Regex("(?:无|没有|缺少|未填|未提供|未注明|未设置)截止(?:日[期]?|时间)?")
    private val otherDates = Regex("明天|明日|昨天|昨日|后天|前天|本周|下周|上周|本月|下月|上月")
    private fun taskPeriod(words: String) = when {
        noDeadline.containsMatchIn(words) -> TaskPeriod.UNDATED
        "遗留" in words || "历史逾期" in words || "历史待办" in words -> TaskPeriod.EARLIER
        "逾期" in words || "过期" in words -> TaskPeriod.OVERDUE
        "今天" in words || "今日" in words -> TaskPeriod.TODAY
        else -> null
    }
    private val tasks = Regex("待办|任务|未完成|到期|截止|没[有做]*完|尚未处理|未处理|谁在负责|谁负责|工作进度")

    private fun compact(text: String) = text.filterNot(Char::isWhitespace).lowercase(Locale.ROOT)
        .trimEnd('。', '，', '！', '？', '.', ',', '!', '?')
        .removePrefix("贾维斯").removePrefix("jarvis")
        .trimStart('，', ',').removePrefix("请").removePrefix("帮我")

    /** Exact synthetic corpus shared with tools/astra2/intent.py. No trimming or fuzzy matches. */
    val testPhrases = listOf(
        "帮我捋捋今天还有哪些事没收尾",
        "这两次实验的表现相差在哪儿",
        "把研究团队最近一次交付的那份给我看看",
        "拿刚才那条情报拟一个研究问题，先别发出去",
        "这件事最晚哪天交",
        "有谁给我留了消息吗",
        "眼前这扇先放一边",
        "帮我把散在桌上的东西排整齐",
        "外面天气怎么样",
        "不要执行了",
        "我想再读读产业情报员写的分析",
        "能回到上次的办公现场吗",
        "现在连得上公司吗",
    )

    fun canSendTest(text: String) = text in testPhrases

    fun fromModel(text: String, suggested: String): AssistantTurn {
        val selection = OfficeIntent.entries.singleOrNull { it.name == suggested }
        if (!canSendTest(text) || selection == null || selection == OfficeIntent.UNKNOWN) {
            return AssistantTurn(OfficeIntent.UNKNOWN, model = true, hint = "没有可核对的操作。请换个问法，或使用本机指令。")
        }
        return AssistantTurn(selection, model = true, reference = comparisonReference(selection, text),
            taskPeriod = if (selection == OfficeIntent.TASKS) taskPeriod(text) else null)
    }

    private fun comparisonReference(intent: OfficeIntent, words: String): AssistantReference? {
        return if (intent == OfficeIntent.COMPARE && selectedPair.containsMatchIn(words)) AssistantReference.SELECTED_RUNS else null
    }

    // The offline recognizer may transcribe 九点半 or 十四点零五分 instead of digits.
    private fun clockNumber(raw: String): Int? {
        if (raw.matches(Regex("[0-9]{1,2}"))) return raw.toInt()
        val digits = "零一二三四五六七八九"
        val number = raw.replace('两', '二').replace('〇', '零')
        if (number.length == 1 && number[0] in digits) return digits.indexOf(number[0])
        if (number.length == 2 && number[0] == '零' && number[1] in digits) return digits.indexOf(number[1])
        val (tens, ones) = Regex("([一二三四五]?)十([一二三四五六七八九]?)")
            .matchEntire(number)?.destructured ?: return null
        return digits.indexOf(tens.ifEmpty { "一" }) * 10 + digits.indexOf(ones.ifEmpty { "零" })
    }

    private fun journal(raw: String, offset: Long?): AssistantTurn {
        val clock = if (offset == null) null else timePrefix.find(raw)
        var text = raw
        var at: LocalTime? = null
        if (clock != null) {
            fun invalid() = AssistantTurn(OfficeIntent.UNKNOWN, hint = "时间无效，请用 00:00 至 23:59，例如「安排明天 09:30 查看报告」。")
            val (period, hour, digits, spoken) = clock.destructured
            var h = clockNumber(hour) ?: return invalid()
            if (period.isNotEmpty()) {
                if (h !in 1..12) return invalid()
                h = h % 12 + if (period == "下午" || period == "晚上") 12 else 0
            }
            text = raw.drop(clock.value.length)
            val m = if (clock.groups[3] != null) digits else when (spoken) {
                "", "整" -> "00"
                "一刻" -> "15"
                "半" -> "30"
                "三刻" -> "45"
                else -> {
                    // 分 can start the user's verb, e.g. 九点30分配任务.
                    if (!text.startsWith("分析") && !text.startsWith("分配")) text = text.removePrefix("分")
                    clockNumber(spoken)?.toString()?.padStart(2, '0') ?: return invalid()
                }
            }
            at = PersonalEntry.parseTime("$h:$m") ?: return invalid()
            text = text.trimStart { it.isWhitespace() || it == '，' || it == ',' }
        }
        if (text.isBlank() || text.all { it in "，。！？!?,." }) {
            return AssistantTurn(OfficeIntent.UNKNOWN, hint = "请接着说出要记下的内容。")
        }
        return AssistantTurn(OfficeIntent.UNKNOWN, journal = PersonalRequest(text, offset, at))
    }

    fun local(text: String, previous: OfficeIntent): AssistantTurn {
        val words = compact(text)
        if (words in cancel) return AssistantTurn(OfficeIntent.CANCEL)
        if (blocked.containsMatchIn(words)) {
            return AssistantTurn(OfficeIntent.UNKNOWN, hint = "未匹配指令。这里只能查询获准资料、编辑本机草稿或调整布局。")
        }
        note.matchEntire(text.trim())?.let { match ->
            val body = match.groupValues[2].trim()
            val offset = when (match.groupValues[1]) {
                "安排今天" -> 0L
                "安排明天" -> 1L
                else -> null
            }
            return journal(body, offset)
        }
        val filter = when (scheduleQuery.matchEntire(words)?.groupValues?.get(1)) {
            "今天", "今日" -> AgendaFilter.TODAY
            "明天", "明日" -> AgendaFilter.TOMORROW
            "遗留" -> AgendaFilter.EARLIER
            "全部", "所有" -> AgendaFilter.ALL
            else -> null
        }
        if (filter != null) return AssistantTurn(OfficeIntent.UNKNOWN, agendaFilter = filter)
        if ("个人安排" in words || "本机安排" in words) {
            return AssistantTurn(OfficeIntent.UNKNOWN, hint = "请指定今日、明天、遗留或全部个人安排。")
        }
        if (words in setOf("当前上下文", "我在看什么", "当前在看什么", "当前工作", "当前选择")) {
            return AssistantTurn(OfficeIntent.UNKNOWN, contextRequest = true)
        }
        if (employeeTask.matches(words)) {
            return AssistantTurn(OfficeIntent.UNKNOWN, reference = AssistantReference.SELECTED_EMPLOYEE_TASK,
                taskPeriod = taskPeriod(words))
        }
        if (tasks.containsMatchIn(words) &&
            (employee.containsMatchIn(words) || ambiguousEmployee.containsMatchIn(words))) {
            return AssistantTurn(OfficeIntent.UNKNOWN, hint = "请在「员工」中选中一位员工，再问「这位员工的任务是什么」。")
        }
        val query = words.removePrefix("查看").removePrefix("查询")
        if (query in setOf("当前比较", "当前对比", "当前比较有什么差异", "正在比较什么", "我在比较什么")) {
            return AssistantTurn(OfficeIntent.COMPARE, reference = AssistantReference.SELECTED_RUNS)
        }
        val strategy = when (query) {
            "当前策略", "当前选中策略", "当前选中的策略", "我在看哪个策略", "我在看哪条策略" -> StrategyQuestion.POSITION
            "当前策略参数", "当前策略的参数", "当前策略配置", "当前策略的原始参数", "这条策略的参数" -> StrategyQuestion.PARAMETERS
            "当前策略因子", "当前策略的因子", "当前策略用了哪些因子", "这条策略用了哪些因子",
            "当前策略有哪些因子", "当前策略的因子配置" -> StrategyQuestion.FACTORS
            else -> null
        }
        if (strategy != null) return AssistantTurn(OfficeIntent.UNKNOWN, strategyQuestion = strategy)
        val mode = when (words.removePrefix("切换到").removePrefix("进入").removePrefix("打开")) {
            "因子模式", "因子研究", "因子工作台" -> DeskMode.FACTOR
            "策略模式", "策略研究", "策略工作台" -> DeskMode.STRATEGY
            "回测模式", "回测工作台" -> DeskMode.BACKTEST
            "员工", "员工团队", "AI 员工", "查看员工" -> DeskMode.STAFF
            "公司管理", "企业管理", "企业管理模式", "公司经营" -> DeskMode.COMPANY
            "今日办公", "日常办公", "办公首页" -> DeskMode.DAY
            else -> null
        }
        if (mode != null) return AssistantTurn(OfficeIntent.UNKNOWN, mode = mode)
        val direct = VoiceCommand.parse(words)
        if (direct != null) {
            val topic = when ((direct.action as? OfficeAction.Open)?.page) {
                OfficePage.TASKS -> OfficeIntent.TASKS
                OfficePage.MESSAGES -> OfficeIntent.MESSAGES
                OfficePage.CONNECTION -> OfficeIntent.STATUS
                null -> OfficeIntent.RESTORE
                else -> OfficeIntent.UNKNOWN
            }
            return AssistantTurn(topic, direct, taskPeriod = if (topic == OfficeIntent.TASKS) taskPeriod(words) else null)
        }
        val kotler = "科特勒" in words || "市场情报" in words || "产业情报" in words
        val baw = "antigravity" in words || "baw" in words || "科研团队" in words
        val draft = "继续研究" in words || "科研委托" in words || "委托草稿" in words || "研究草稿" in words
        // A visible report takes precedence over a different topic in short-term memory.
        // The existing “继续研究这份情报” shortcut also works before a reader is opened.
        if (currentReport.containsMatchIn(words) && !kotler && !baw) {
            if (!draft) return AssistantTurn(OfficeIntent.UNKNOWN, reference = AssistantReference.OPEN_REPORT)
            if (previous in setOf(OfficeIntent.KOTLER, OfficeIntent.DRAFT)) {
                return AssistantTurn(OfficeIntent.DRAFT, reference = AssistantReference.OPEN_REPORT)
            }
        }
        val next = when {
            words in setOf("收起当前窗口", "隐藏当前窗口", "收起办公窗", "收起企业办公", "隐藏企业窗口", "关闭企业办公") ->
                OfficeIntent.HIDE_OFFICE
            words in setOf("整理办公物品", "整理工作区", "整理一下工作区", "摆好桌面", "整理桌面", "整理空间", "调整工作区") ->
                OfficeIntent.ORGANIZE
            draft && !baw && (kotler || previous in setOf(OfficeIntent.KOTLER, OfficeIntent.DRAFT)) ->
                OfficeIntent.DRAFT
            draft -> return AssistantTurn(OfficeIntent.UNKNOWN, hint = "请先选定科特勒情报，再说「继续研究这份情报」。")
            baw && kotler -> return AssistantTurn(OfficeIntent.UNKNOWN, hint = "要看科特勒情报，还是科研团队报告？")
            baw -> OfficeIntent.ANTIGRAVITY
            kotler -> OfficeIntent.KOTLER
            compare.containsMatchIn(words) || comparePair.containsMatchIn(words) -> OfficeIntent.COMPARE
            "未读" in words || "消息" in words || "事件" in words -> OfficeIntent.MESSAGES
            "连接" in words || "联网" in words || "在线吗" in words -> OfficeIntent.STATUS
            tasks.containsMatchIn(words) -> OfficeIntent.TASKS
            followUp.containsMatchIn(words) && previous in setOf(OfficeIntent.KOTLER, OfficeIntent.ANTIGRAVITY,
                OfficeIntent.COMPARE, OfficeIntent.TASKS, OfficeIntent.MESSAGES) -> previous
            else -> OfficeIntent.UNKNOWN
        }
        if (next == OfficeIntent.TASKS) {
            if (otherDates.containsMatchIn(words)) return AssistantTurn(OfficeIntent.UNKNOWN,
                hint = "可按今日、历史遗留、逾期或无截止日期查询获准任务。")
            if (listOf("方案", "实验", "策略", "因子", "这份报告", "这份情报").any { it in words }) {
                return AssistantTurn(OfficeIntent.UNKNOWN, hint = "无法确认此资料关联的任务，请在企业管理中核对。")
            }
            return AssistantTurn(next, taskPeriod = taskPeriod(words))
        }
        return AssistantTurn(next, reference = comparisonReference(next, words))
    }
}
