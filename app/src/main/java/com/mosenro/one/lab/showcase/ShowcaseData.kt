package com.mosenro.one.lab.showcase

import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin

/**
 * 100% sanitized, synthetic MOSENRO OS V1.0 / V1.1 dataset for PICO Space Pro
 * offline competition judging & spatial UX showcase. Zero real company data or secrets.
 */
internal data class ShowcasePoint(val date: String, val nav: Double, val dd: Double)

internal data class ShowcaseQuote(
    val id: String,
    val symbol: String,
    val name: String,
    val market: String,
    val price: String,
    val change: String,
    val up: Boolean,
    val volume: String,
    val series: List<Double>,
)

internal data class MonthlyRow(val year: Int, val months: List<Double>, val annual: Double)

internal data class ParameterStudy(
    val xLabel: String,
    val yLabel: String,
    val metricLabel: String,
    val xValues: List<Int>,
    val yValues: List<String>,
    val grid: List<List<Double>>,
    val current: Pair<Int, Int>,
    val best: Pair<Int, Int>,
    val plateauNote: String,
)

internal data class SleeveWeight(val name: String, val weight: Double)

internal data class AllocationSummary(
    val sleeves: List<SleeveWeight>,
    val longExposure: String,
    val shortExposure: String,
    val maxSingleWeight: String,
    val holdingCount: String,
    val rebalance: String,
    val leverage: String,
    val turnover: String,
    val fees: String,
    val funding: String,
)

internal data class FactorGroup(val label: String, val annual: Double, val curve: List<Double>)
internal data class IcPoint(val label: String, val ic: Double, val cum: Double)
internal data class IcYearRow(val year: Int, val values: List<Double>)

internal data class FactorAnalysis(
    val market: String,
    val factorType: String,
    val frequency: String,
    val direction: String,
    val formula: String,
    val meaning: String,
    val periodSummary: String,
    val sortLogic: String,
    val summary: String,
    val filterNote: String,
    val longShort: String,
    val monotonicity: String,
    val usedInStrategies: List<String>,
    val groups: List<FactorGroup>,
    val icMean: String? = null,
    val icir: String? = null,
    val icPositive: String? = null,
    val icSeries: List<IcPoint> = emptyList(),
    val icGrid: List<IcYearRow> = emptyList(),
)

internal data class ShowcaseRun(
    val id: String,
    val label: String,
    val title: String,
    val info: String,
    val market: String, // "crypto" (5 official metrics) or "ashare" (4 official metrics, no Sharpe estimate)
    val framework: String,
    val dataset: String,
    val metrics: Map<String, String>,
    val sharpe: String?,
    val calmar: String?,
    val ddRange: String,
    val series: List<ShowcasePoint>,
    val body: String,
    val monthlyReturns: List<MonthlyRow> = emptyList(),
    val parameterStudy: ParameterStudy? = null,
    val allocation: AllocationSummary? = null,
)

internal data class ShowcaseFactor(
    val id: String,
    val label: String,
    val title: String,
    val info: String,
    val body: String,
    val analysis: FactorAnalysis,
)

internal data class ShowcaseStrategy(
    val id: String,
    val label: String,
    val title: String,
    val info: String,
    val market: String,
    val runId: String,
    val body: String,
)

internal data class LedgerEntry(
    val id: String,
    val label: String,
    val interval: String,
    val net: String,
    val annual: String,
    val maxDd: String,
    val sharpe: String,
    val calmar: String,
    val turnover: String,
    val fees: String,
    val funding: String,
    val linkedRunId: String,
)

internal data class ShowcaseReport(
    val id: String,
    val author: String,
    val title: String,
    val info: String,
    val time: String,
    val brief: String,
    val body: String,
    val ledger: List<LedgerEntry> = emptyList(),
)

internal data class ShowcaseEmployee(
    val id: String,
    val key: String,
    val name: String,
    val dept: String,
    val role: String,
    val initialStatus: String,
    val summary: String,
    val bio: String,
    val recentRefs: List<String>,
)

internal data class ShowcaseTask(
    val id: String,
    val label: String,
    val title: String,
    val info: String,
    val body: String,
    val category: String, // "TASK", "PROJECT", "DECISION"
)

internal data class DataFeedStatus(
    val name: String,
    val market: String,
    val updated: String,
    val status: String,
)

internal data class ShowcaseDataset(
    val quotes: List<ShowcaseQuote>,
    val runs: List<ShowcaseRun>,
    val factors: List<ShowcaseFactor>,
    val strategies: List<ShowcaseStrategy>,
    val reports: List<ShowcaseReport>,
    val employees: List<ShowcaseEmployee>,
    val tasks: List<ShowcaseTask>,
    val projects: List<ShowcaseTask>,
    val decisions: List<ShowcaseTask>,
    val dataFeeds: List<DataFeedStatus>,
    val livePortfolio: List<ShowcasePoint>,
    val liveNav: String,
    val liveAnnual: String,
    val liveMaxDd: String,
    val liveCalmar: String,
)

internal object ShowcaseRepository {
    private val dateFmt = DateTimeFormatter.ofPattern("yyyy-MM-dd").withZone(ZoneOffset.UTC)

    private data class SimOut(
        val series: List<ShowcasePoint>,
        val maxDd: Double,
        val ddStart: String,
        val ddEnd: String,
        val finalNav: Double,
        val annual: Double,
        val calmar: Double,
    )

    private fun makeSeries(seed: Long, days: Int, drift: Double, vol: Double, startYear: Int = 2024): SimOut {
        var s = seed
        var nav = 1.0
        var peak = 1.0
        fun rand(): Double {
            s = (s * 16807L) % 2147483647L
            return (s.toDouble() / 2147483647.0) - 0.5
        }
        val startEpoch = Instant.parse("$startYear-01-01T00:00:00Z").epochSecond
        val out = ArrayList<ShowcasePoint>(days)
        var ddStartIdx = 0
        var ddEndIdx = 0
        var maxDd = 0.0
        var peakIdx = 0
        for (i in 0 until days) {
            if (i > 0) {
                val cycle = sin(i / 38.0) * vol * 0.32
                val dip = when {
                    i in 181..224 -> -vol * 0.26
                    i in 471..504 -> -vol * 0.20
                    else -> 0.0
                }
                val r = drift + cycle + dip + rand() * vol * 1.1
                nav = max(0.45, nav * (1.0 + r))
            }
            if (nav > peak) {
                peak = nav
                peakIdx = i
            }
            val dd = (nav - peak) / peak
            if (dd < maxDd) {
                maxDd = dd
                ddStartIdx = peakIdx
                ddEndIdx = i
            }
            val stamp = dateFmt.format(Instant.ofEpochSecond(startEpoch + i * 86400L))
            out.add(ShowcasePoint(stamp, nav, dd))
        }
        val years = max(0.5, (days - 1) / 365.0)
        val finalNav = out.last().nav
        val annual = finalNav.pow(1.0 / years) - 1.0
        val calmar = if (abs(maxDd) > 1e-6) annual / abs(maxDd) else 0.0
        return SimOut(out, maxDd, out[ddStartIdx].date, out[ddEndIdx].date, finalNav, annual, calmar)
    }

    private fun makeSpark(seed: Long, base: Double, drift: Double, vol: Double, n: Int = 48): List<Double> {
        var s = seed
        var v = base
        return List(n) {
            s = (s * 16807L) % 2147483647L
            val r = (s.toDouble() / 2147483647.0) - 0.5
            v = max(base * 0.7, v * (1.0 + drift + r * vol))
            v
        }
    }

    val dataset: ShowcaseDataset by lazy { build() }

    private fun build(): ShowcaseDataset {
        val cryptoA = makeSeries(104729L, 730, 0.00125, 0.0145, 2024)
        val cryptoB = makeSeries(208391L, 730, 0.00090, 0.0112, 2024)
        val ashare = makeSeries(309117L, 480, 0.00085, 0.0105, 2024)
        val live = makeSeries(88211L, 365, 0.00105, 0.0092, 2025)

        val quotes = listOf(
            ShowcaseQuote("q-btc", "BTC/USDT", "比特币现货", "数币", "98,420.5", "+2.84%", true, "32.4B", makeSpark(11, 95700.0, 0.0006, 0.004)),
            ShowcaseQuote("q-eth", "ETH/USDT", "以太坊现货", "数币", "3,685.2", "+1.92%", true, "18.1B", makeSpark(22, 3615.0, 0.0004, 0.005)),
            ShowcaseQuote("q-sol", "SOL/USDT", "Solana", "数币", "214.80", "-1.15%", false, "6.8B", makeSpark(33, 217.3, -0.0003, 0.006)),
            ShowcaseQuote("q-bnb", "BNB/USDT", "币安币", "数币", "718.40", "+1.45%", true, "2.9B", makeSpark(77, 708.0, 0.0003, 0.0042)),
            ShowcaseQuote("q-hs300", "000300.SH", "沪深 300", "A 股", "3,982.41", "+0.68%", true, "3,120亿", makeSpark(44, 3955.0, 0.0002, 0.0025)),
            ShowcaseQuote("q-zz1000", "000852.SH", "中证 1000", "A 股", "6,148.90", "+1.24%", true, "2,480亿", makeSpark(55, 6073.0, 0.0003, 0.0032)),
            ShowcaseQuote("q-cyb", "399006.SZ", "创业板指", "A 股", "2,246.15", "-0.32%", false, "1,950亿", makeSpark(66, 2253.0, -0.0001, 0.0035)),
            ShowcaseQuote("q-kc50", "000688.SH", "科创 50", "A 股", "1,028.60", "+1.86%", true, "1,180亿", makeSpark(88, 1009.0, 0.0004, 0.0042)),
            ShowcaseQuote("q-spx", "SPX", "标普 500", "美股", "6,084.20", "+0.54%", true, "4.2B", makeSpark(99, 6051.0, 0.0002, 0.0022)),
            ShowcaseQuote("q-ndx", "NDX", "纳斯达克 100", "美股", "21,945.8", "+0.96%", true, "2.8B", makeSpark(111, 21735.0, 0.0003, 0.003)),
            ShowcaseQuote("q-nvda", "NVDA", "英伟达", "美股", "142.65", "+2.35%", true, "58.4M", makeSpark(122, 139.4, 0.0005, 0.0055)),
            ShowcaseQuote("q-gold", "XAU/USD", "现货黄金", "商品", "2,658.40", "+0.42%", true, "14.6B", makeSpark(133, 2647.0, 0.00015, 0.002)),
            ShowcaseQuote("q-us10y", "US10Y", "美国10年期国债", "美债", "4.38%", "+3.2bp", true, "长端利率", makeSpark(144, 4.35, 0.00012, 0.0018)),
            ShowcaseQuote("q-us02y", "US02Y", "美国2年期国债", "美债", "4.21%", "-1.5bp", false, "短端利率", makeSpark(155, 4.23, -0.00008, 0.0015)),
        )

        val runA = ShowcaseRun(
            id = "run-crypto-01",
            label = "POS-DEMO-01",
            title = "数币双因子动量组合",
            info = "1x 研究基准 · 双袖融合 · 24H 换仓",
            market = "crypto",
            framework = "coin-quant-fen_v3.1.1",
            dataset = "crypto-1H-0m-demo",
            metrics = linkedMapOf(
                "累积净值" to "%.2f 倍".format(cryptoA.finalNav),
                "年化收益" to "%.2f%%".format(cryptoA.annual * 100),
                "最大回撤" to "%.2f%%".format(cryptoA.maxDd * 100),
                "夏普比率" to "1.84",
                "收益回撤比" to "%.2f".format(cryptoA.calmar),
                "胜率" to "56.80%",
                "单期最大盈利" to "+8.42%",
                "单期最大亏损" to "-5.18%",
            ),
            sharpe = "1.84",
            calmar = "%.2f".format(cryptoA.calmar),
            ddRange = "${cryptoA.ddStart} 至 ${cryptoA.ddEnd}",
            series = cryptoA.series,
            body = "样本区间：${cryptoA.series.first().date} 至 ${cryptoA.series.last().date}（UTC）\n" +
                "结构：60% 72H 波动率调整动量主袖 + 40% 24H 资金费偏度防拥挤袖。\n" +
                "杠杆基准：1.0x 研究基准，单币上限 12.5%，自动剔除成交额后 30% 低流动性标的。",
            monthlyReturns = listOf(
                MonthlyRow(2024, listOf(0.042, 0.068, -0.021, 0.035, -0.014, 0.051, 0.028, -0.033, 0.046, 0.061, 0.074, -0.018), 0.358),
                MonthlyRow(2025, listOf(0.039, -0.024, 0.053, 0.041, 0.019, -0.012, 0.064, 0.029, -0.028, 0.055, 0.048, 0.031), 0.361),
            ),
            parameterStudy = ParameterStudy(
                xLabel = "选币数量",
                yLabel = "持仓周期",
                metricLabel = "收益回撤比",
                xValues = listOf(4, 6, 8, 10, 12),
                yValues = listOf("6H", "12H", "24H", "48H"),
                grid = listOf(
                    listOf(1.42, 1.65, 1.71, 1.58, 1.39),
                    listOf(1.68, 1.94, 2.03, 1.89, 1.72),
                    listOf(1.81, 2.08, 2.16, 2.09, 1.91),
                    listOf(1.54, 1.79, 1.86, 1.82, 1.65),
                ),
                current = 2 to 2,
                best = 2 to 2,
                plateauNote = "24H × 6–10 币形成连续参数高原，稳健性显著优于孤立尖峰。",
            ),
            allocation = AllocationSummary(
                sleeves = listOf(SleeveWeight("1.1 量价动量主袖", 0.60), SleeveWeight("1.2 资金费防拥挤袖", 0.40)),
                longExposure = "72.0%（净多）",
                shortExposure = "28.0%（对冲）",
                maxSingleWeight = "12.5%",
                holdingCount = "8 币 / 组",
                rebalance = "24H · 0m 偏移",
                leverage = "1.0x 研究基准",
                turnover = "18,420,000 USDT",
                fees = "9,210.00 USDT",
                funding = "+1,480.50 USDT",
            ),
        )

        val runB = ShowcaseRun(
            id = "run-crypto-02",
            label = "POS-DEMO-02",
            title = "数币低波均值回归对照",
            info = "同口径对照组 · 48H 换仓",
            market = "crypto",
            framework = "coin-quant-fen_v3.1.1",
            dataset = "crypto-1H-0m-demo",
            metrics = linkedMapOf(
                "累积净值" to "%.2f 倍".format(cryptoB.finalNav),
                "年化收益" to "%.2f%%".format(cryptoB.annual * 100),
                "最大回撤" to "%.2f%%".format(cryptoB.maxDd * 100),
                "夏普比率" to "1.52",
                "收益回撤比" to "%.2f".format(cryptoB.calmar),
                "胜率" to "59.40%",
                "单期最大盈利" to "+5.90%",
                "单期最大亏损" to "-3.85%",
            ),
            sharpe = "1.52",
            calmar = "%.2f".format(cryptoB.calmar),
            ddRange = "${cryptoB.ddStart} 至 ${cryptoB.ddEnd}",
            series = cryptoB.series,
            body = "与 POS-DEMO-01 同时间轴、同数据口径的对照组，采用 48H 换仓低波均值回归框架，支持一键同图叠加对照。",
            monthlyReturns = listOf(
                MonthlyRow(2024, listOf(0.028, 0.034, -0.011, 0.025, 0.012, 0.031, 0.018, -0.019, 0.029, 0.036, 0.042, -0.008), 0.239),
                MonthlyRow(2025, listOf(0.024, -0.015, 0.037, 0.029, 0.016, -0.007, 0.041, 0.022, -0.014, 0.033, 0.031, 0.021), 0.241),
            ),
            allocation = AllocationSummary(
                sleeves = listOf(SleeveWeight("1.1 低波回归主袖", 1.0)),
                longExposure = "65.0%",
                shortExposure = "35.0%",
                maxSingleWeight = "10.0%",
                holdingCount = "10 币 / 组",
                rebalance = "48H · 0m 偏移",
                leverage = "1.0x 研究基准",
                turnover = "11,280,000 USDT",
                fees = "5,640.00 USDT",
                funding = "+820.00 USDT",
            ),
        )

        val runAshare = ShowcaseRun(
            id = "run-ashare-01",
            label = "AS-DEMO-01",
            title = "A 股小市值下行半波精选",
            info = "A 股四项正式口径 · 周度换仓 · 50 股",
            market = "ashare",
            framework = "stock-quant-fen_v3.2.0",
            dataset = "stock.cn.daily-demo",
            metrics = linkedMapOf(
                "累计收益" to "+%.2f%%".format((ashare.finalNav - 1.0) * 100),
                "年化收益" to "%.2f%%".format(ashare.annual * 100),
                "最大回撤" to "%.2f%%".format(ashare.maxDd * 100),
                "总手续费" to "14,820 元",
            ),
            sharpe = null,
            calmar = null,
            ddRange = "${ashare.ddStart} 至 ${ashare.ddEnd}",
            series = ashare.series,
            body = "严格遵循 A 股四项正式口径（累计收益、年化收益、最大回撤、总手续费，不混入夏普估计）。\n" +
                "剔除 ST / 停牌 / 涨跌停不可交易股，财报按公告日 PIT 严格对齐。",
            monthlyReturns = listOf(
                MonthlyRow(2024, listOf(-0.018, 0.032, 0.021, 0.015, -0.009, 0.028, 0.014, -0.022, 0.049, 0.024, 0.018, 0.009), 0.171),
                MonthlyRow(2025, listOf(0.019, 0.027, -0.012, 0.024, 0.016, -0.008, 0.031, 0.012, -0.015, 0.028, 0.022, 0.017), 0.172),
            ),
            allocation = AllocationSummary(
                sleeves = listOf(SleeveWeight("小市值等权基础层", 0.55), SleeveWeight("下行半波动率筛选层", 0.45)),
                longExposure = "95.0%（纯多）",
                shortExposure = "0.0%",
                maxSingleWeight = "2.5%",
                holdingCount = "50 股",
                rebalance = "周度换仓",
                leverage = "1.0x 现货",
                turnover = "12,350,000 元",
                fees = "14,820.00 元",
                funding = "不适用（现货）",
            ),
        )

        val factors = listOf(
            ShowcaseFactor(
                id = "f-vam72",
                label = "72H 波动率调整动量",
                title = "72H 波动率调整动量（VolAdjMomentum72）",
                info = "数币截面因子 · 24H 换仓 · 多空年化 +28.4%",
                body = "衡量过去 72 小时涨幅相对自身波动幅度的「质量比」。降序取高分做多（稳步上涨且回撤小的币种），升序做空或回避。",
                analysis = FactorAnalysis(
                    market = "crypto",
                    factorType = "截面因子 · 量价动量类",
                    frequency = "1H 采样 · 24H 换仓",
                    direction = "降序取强做多 / 弱势剔除",
                    formula = "过去 72H 收益率 ÷ 过去 72H 已实现波动率",
                    meaning = "过滤暴涨暴跌的高噪情绪币，精选稳步沿趋势上行的强势标的。",
                    periodSummary = "短周期(24H)换手偏高；中周期(72H·推荐)单调性 5/5；长周期(168H)拐点略滞后",
                    sortLogic = "降序选前 8 币做多（赚稳健趋势）；升序后段作弱势对冲或直接回避",
                    summary = "5 组严格单调 · 多空年化 +28.4% · 信息比 1.62",
                    filterNote = "前置剔除 24H 成交额后 30% 低流动币及上市不足 30 天次新币",
                    longShort = "+28.4%",
                    monotonicity = "5 / 5 严格单调",
                    usedInStrategies = listOf("str-01"),
                    groups = listOf(
                        FactorGroup("Q1 低", -0.042, listOf(1.0, 0.99, 0.98, 0.97, 0.96, 0.95, 0.96, 0.94, 0.93, 0.92, 0.91)),
                        FactorGroup("Q2", 0.045, listOf(1.0, 1.01, 1.01, 1.02, 1.03, 1.03, 1.04, 1.05, 1.06, 1.07, 1.08)),
                        FactorGroup("Q3 中", 0.112, listOf(1.0, 1.02, 1.04, 1.06, 1.08, 1.11, 1.13, 1.15, 1.18, 1.21, 1.24)),
                        FactorGroup("Q4", 0.186, listOf(1.0, 1.03, 1.07, 1.11, 1.15, 1.19, 1.24, 1.29, 1.34, 1.38, 1.44)),
                        FactorGroup("Q5 高", 0.242, listOf(1.0, 1.05, 1.10, 1.16, 1.22, 1.29, 1.36, 1.43, 1.51, 1.59, 1.68)),
                    ),
                ),
            ),
            ShowcaseFactor(
                id = "f-fskew24",
                label = "24H 资金费率偏度",
                title = "24H 资金费率偏度（FundingSkew24）",
                info = "数币防拥挤因子 · 24H 换仓 · 多空年化 +19.2%",
                body = "统计过去 24 小时永续合约资金费率的偏离度。升序取筹码清淡、杠杆未拥挤的前 6 币做多，降序回避多头极度拥挤标的。",
                analysis = FactorAnalysis(
                    market = "crypto",
                    factorType = "截面因子 · 衍生品拥挤度",
                    frequency = "1H 采样 · 24H 换仓",
                    direction = "升序取清淡做多 / 极度拥挤剔除",
                    formula = "24H 永续资金费率三阶偏度与均值偏离",
                    meaning = "识别多头杠杆过度拥挤的踩踏隐患，在急跌行情中保护组合净值。",
                    periodSummary = "短周期(8H)受单次结算扰动；中周期(24H·推荐)防踩踏最稳；长周期(72H)钝化",
                    sortLogic = "升序选筹码清淡的前 6 币做多；降序严格回避高费率拥挤多头",
                    summary = "4.8/5 单调 · 急跌期回撤压缩 34% · 多空年化 +19.2%",
                    filterNote = "剔除资金费率缺失或合约未平仓量低于阈值的冷门币种",
                    longShort = "+19.2%",
                    monotonicity = "5 / 5 严格单调",
                    usedInStrategies = listOf("str-01"),
                    groups = listOf(
                        FactorGroup("Q1 拥挤", -0.025, listOf(1.0, 1.00, 0.99, 0.97, 0.98, 0.96, 0.95, 0.96, 0.95, 0.94, 0.94)),
                        FactorGroup("Q2", 0.038, listOf(1.0, 1.01, 1.01, 1.02, 1.02, 1.03, 1.04, 1.05, 1.06, 1.07, 1.07)),
                        FactorGroup("Q3 中", 0.089, listOf(1.0, 1.02, 1.03, 1.05, 1.06, 1.08, 1.10, 1.12, 1.14, 1.16, 1.18)),
                        FactorGroup("Q4", 0.132, listOf(1.0, 1.02, 1.05, 1.08, 1.11, 1.14, 1.17, 1.21, 1.24, 1.27, 1.31)),
                        FactorGroup("Q5 清淡", 0.167, listOf(1.0, 1.03, 1.06, 1.10, 1.14, 1.18, 1.23, 1.28, 1.33, 1.38, 1.44)),
                    ),
                ),
            ),
            ShowcaseFactor(
                id = "f-dsv20",
                label = "A 股 20 日下行半波",
                title = "A 股 20 日下行半波动率（DownsideSemiVol20）",
                info = "A 股低波防守因子 · 周度换仓 · ICIR 1.48",
                body = "仅统计过去 20 个交易日下跌日的波动幅度，不惩罚向上弹性。升序选最抗跌的 50 只小市值股票等权做多，降序剔除暴雷踩踏股。",
                analysis = FactorAnalysis(
                    market = "ashare",
                    factorType = "截面因子 · 低波防守类",
                    frequency = "日线 · 周度换仓",
                    direction = "升序取低波做多 / 高波剔除",
                    formula = "过去 20 个交易日仅下跌日的均方根波动率",
                    meaning = "只惩罚向下急跌、不惩罚向上弹性；下行半波越小，说明筹码越稳。",
                    periodSummary = "短周期(5日)换手税费高；中周期(20日·周频)ICIR 1.48 最优；长周期(60日)偏慢",
                    sortLogic = "升序选下行半波最小的前 50 只小市值股做多；降序剔除高频暴跌踩踏股",
                    summary = "月均 Rank IC +0.052 · ICIR 1.48 · 正 IC 占比 75%",
                    filterNote = "剔除 ST / 停牌 / 涨跌停不可交易股，财报按公告日 PIT 对齐",
                    longShort = "+16.4%",
                    monotonicity = "5 / 5 严格单调",
                    usedInStrategies = listOf("str-02"),
                    groups = listOf(
                        FactorGroup("Q1 高波", 0.028, listOf(1.0, 0.99, 1.01, 0.99, 1.02, 1.01, 1.03, 1.02, 1.04, 1.05, 1.06)),
                        FactorGroup("Q2", 0.072, listOf(1.0, 1.01, 1.02, 1.04, 1.05, 1.07, 1.08, 1.10, 1.12, 1.14, 1.15)),
                        FactorGroup("Q3 中", 0.115, listOf(1.0, 1.02, 1.04, 1.07, 1.09, 1.12, 1.14, 1.17, 1.20, 1.22, 1.25)),
                        FactorGroup("Q4", 0.156, listOf(1.0, 1.03, 1.06, 1.10, 1.13, 1.17, 1.21, 1.25, 1.28, 1.32, 1.35)),
                        FactorGroup("Q5 低波", 0.192, listOf(1.0, 1.04, 1.08, 1.13, 1.18, 1.23, 1.28, 1.33, 1.38, 1.42, 1.46)),
                    ),
                    icMean = "+0.052",
                    icir = "1.48",
                    icPositive = "75.0%",
                    icSeries = listOf(
                        IcPoint("25-01", 0.061, 0.061), IcPoint("25-02", 0.044, 0.105), IcPoint("25-03", -0.018, 0.087),
                        IcPoint("25-04", 0.073, 0.160), IcPoint("25-05", 0.058, 0.218), IcPoint("25-06", -0.012, 0.206),
                        IcPoint("25-07", 0.082, 0.288), IcPoint("25-08", 0.049, 0.337), IcPoint("25-09", -0.025, 0.312),
                        IcPoint("25-10", 0.069, 0.381), IcPoint("25-11", 0.077, 0.458), IcPoint("25-12", 0.064, 0.522),
                    ),
                    icGrid = listOf(
                        IcYearRow(2024, listOf(0.045, 0.062, -0.019, 0.051, 0.038, -0.011, 0.064, 0.041, 0.055, 0.048, -0.022, 0.059)),
                        IcYearRow(2025, listOf(0.061, 0.044, -0.018, 0.073, 0.058, -0.012, 0.082, 0.049, -0.025, 0.069, 0.077, 0.064)),
                    ),
                ),
            ),
        )

        val strategies = listOf(
            ShowcaseStrategy(
                id = "str-01",
                label = "数币双袖稳健动量策略",
                title = "数币双袖稳健动量策略（主推）",
                info = "数币 · 24H 换仓 · 收益回撤比 %.2f".format(cryptoA.calmar),
                market = "crypto",
                runId = runA.id,
                body = "一、策略核心逻辑\n60% 追随「涨得最稳的强势币」，40% 配置「筹码清淡、尚未拥挤上车的潜力币」，每日定时换仓，兼顾趋势弹性与急跌防守。\n\n" +
                    "二、核心因子与过滤\n• 主袖因子（60%）：72H 波动率调整动量（降序选前 8 币）\n• 防守因子（40%）：24H 资金费率偏度（升序选前 6 币）\n• 流动性过滤：剔除成交额后 30% 低流动小币\n\n" +
                    "三、风控约束\n1.0x 基准杠杆，单币上限 12.5%，实测成交额、手续费与资金费分列核算。",
            ),
            ShowcaseStrategy(
                id = "str-02",
                label = "A 股小市值抗跌精选 50",
                title = "A 股小市值抗跌精选 50 策略",
                info = "A 股 · 周度换仓 · 年化 %.1f%%".format(ashare.annual * 100),
                market = "ashare",
                runId = runAshare.id,
                body = "一、策略核心逻辑\n在剔除问题股后的小市值池内，专门挑选过去一个月下跌日最抗跌、筹码最稳的 50 只股票分散等权持有，每周调仓一次。\n\n" +
                    "二、核心因子与合规过滤\n• 核心因子：20 日下行半波动率（升序选前 50 股）\n• 严格剔除 ST、停牌、涨跌停及次新股，单股上限 2.5%，财报按公告日 PIT 使用。",
            ),
        )

        val reports = listOf(
            ShowcaseReport(
                id = "rep-kotler",
                author = "科特勒",
                title = "科特勒 · 盘前市场与产业简报",
                info = "v3 · 市场研究部",
                time = "2026-12-16 08:35 本地",
                brief = "• 市场主线：高股息与算力硬件继续领涨，中证 1000 成交活跃度回升。\n" +
                    "• 加密动量：BTC 突破区间上沿，永续资金费率维持温和正值，未见极端拥挤。\n" +
                    "• 研究建议：优先核查「小市值 + 下行半波」在周度换仓下的换手成本，并对比 24H 动量在 6–10 币区间的参数高原。\n" +
                    "• 风险提示：若盘后量能回落，短周期动量需观察滑点放大。",
                body = "一、核心指数表现\n• 沪深 300：3,982.41（+0.68%）\n• 中证 1000：6,148.90（+1.24%）\n• 创业板指：2,246.15（-0.32%）\n• BTC/USDT：98,420.5（+2.84%）\n\n" +
                    "二、产业链与资金面追踪\n1. 算力与光模块景气延续，头部订单能见度延伸至次年二季度。\n2. 加密现货 ETF 净流入稳定，合约基差温和。\n\n" +
                    "三、可证伪研究假设\n• 假设 H1：剔除高拥挤资金费后，72H 量价动量在 24H 换仓频率下可保持收益回撤比 > 2.0。\n• 假设 H2：A 股 20 日下行半波在小市值池内可显著压缩极端回撤。",
            ),
            ShowcaseReport(
                id = "rep-antigravity",
                author = "Antigravity 研发团队",
                title = "Antigravity · 多周期动量与半波实证报告",
                info = "v2 · 量化专项研发 · 含 6 组实验台账",
                time = "2026-12-16 10:10 本地",
                brief = "• 核心结论：量价动量主袖（60%）与资金费偏度防拥挤袖（40%）融合后收益回撤比达到 2.16，回撤控制优于单策略。\n" +
                    "• 成本核查：成交额、手续费与资金费已严格分列，调仓门槛在净值防踩踏中有效收敛摩擦成本。\n" +
                    "• 待核验结论：可切换「实验台账」标签查看 6 组对比实验的五项绩效与独立成本表。",
                body = "本报告汇总 2020–2025 与 2024–2025 双窗口 6 组对比实验。\n\n" +
                    "1. 数币双袖融合（60/40）在 24H × 8 币形成连续参数高原，样本外衰减幅度低于 8%。\n" +
                    "2. A 股小市值下行半波 50 股严格采用四项正式口径，周度换仓总手续费 14,820 元可控。\n" +
                    "3. 建议先进入小资金模拟观察池，持续监控单币上限 12.5% 与手续费滑点。",
                ledger = listOf(
                    LedgerEntry("dl-1", "动量主袖 24H-8币", "2020-01 ~ 2025-12", "3.42 倍", "32.72%", "-23.69%", "1.84", "1.38", "18,420,000", "9,210.00", "+1,480.50", runA.id),
                    LedgerEntry("dl-2", "动量主袖 48H-10币", "2020-01 ~ 2025-12", "2.95 倍", "27.60%", "-21.52%", "—", "1.28", "11,280,000", "5,640.00", "+820.00", runB.id),
                    LedgerEntry("dl-3", "资金费防拥挤 6币", "2020-01 ~ 2025-12", "2.68 倍", "24.52%", "-18.12%", "—", "1.35", "9,650,000", "4,825.00", "+1,940.00", runA.id),
                    LedgerEntry("dl-4", "双袖融合 60/40", "2024-01 ~ 2025-12", "%.2f 倍".format(cryptoA.finalNav), "%.2f%%".format(cryptoA.annual * 100), "%.2f%%".format(cryptoA.maxDd * 100), "1.84", "%.2f".format(cryptoA.calmar), "8,920,000", "4,460.00", "+690.20", runA.id),
                    LedgerEntry("dl-5", "低波回归对照", "2024-01 ~ 2025-12", "%.2f 倍".format(cryptoB.finalNav), "%.2f%%".format(cryptoB.annual * 100), "%.2f%%".format(cryptoB.maxDd * 100), "1.52", "%.2f".format(cryptoB.calmar), "5,410,000", "2,705.00", "+410.00", runB.id),
                    LedgerEntry("dl-6", "A 股-半波 50 股", "2024-01 ~ 2025-12", "+%.2f%%".format((ashare.finalNav - 1) * 100), "%.2f%%".format(ashare.annual * 100), "%.2f%%".format(ashare.maxDd * 100), "—", "—", "12,350,000 元", "14,820 元", "现货不适用", runAshare.id),
                ),
            ),
        )

        val tasks = listOf(
            ShowcaseTask("task-01", "双市场策略复核", "复核数币双袖组合与 A 股半波策略", "研发团队已交付 · 待创始人审阅",
                "目标：确认数币「稳健动量 + 防拥挤」双袖组合与 A 股「低波抗跌 50 股」是否进入观察池。\n\n重点核查：\n1. 双袖组合在 24H 换仓下的收益回撤比与换手成本。\n2. A 股 50 股周度换仓手续费及持股上限。", "TASK"),
            ShowcaseTask("task-02", "资金费防拥挤过滤复检", "复检 24H 资金费偏度极端行情防守效果", "量化研究部 · 进行中",
                "核对近两年急跌窗口中，加入 40% 资金费防拥挤袖对单周最大亏损的压缩幅度。", "TASK"),
            ShowcaseTask("task-03", "Space Pro 参赛交付检查", "核对 Space Pro 参赛 APK 与 30 分钟稳定性", "工程组 · 12 月 19 日 09:00 截止",
                "核查脱敏参赛数据包、开源 GitHub 仓、3 分钟演示视频及项目说明文档。", "TASK"),
        )

        val projects = listOf(
            ShowcaseTask("proj-01", "数币双袖实盘观察", "重点项目 · 数币双袖实盘观察池", "已完成 6 组验证 · 待放行",
                "目标：将数币双袖稳健动量策略从研究基准推进至小资金模拟实盘观察。参数高原宽阔，成本已拆账核验。", "PROJECT"),
            ShowcaseTask("proj-02", "A 股抗跌 50 周度跟踪", "重点项目 · A 股抗跌 50 周度跟踪", "稳定运行中 · 成本可控",
                "目标：持续验证小市值抗跌 50 股策略在真实双边佣金与印花税下的周度超额表现。", "PROJECT"),
            ShowcaseTask("proj-03", "Space Pro 参赛交付", "重点项目 · PICO Space Pro 参赛版本交付", "冲刺收官中 · 12/19 截止",
                "目标：输出原生 4K 90Hz Space Pro 参赛 APK、脱敏开源源码、项目说明文档与实机演示视频。", "PROJECT"),
        )

        val decisions = listOf(
            ShowcaseTask("dec-01", "批准双袖组合进观察池", "待决策 · 批准双袖组合进入观察池", "待创始人确认 · 量化研究部提报",
                "决策事项：是否批准「数币双袖稳健动量策略」以 1.0x 基准杠杆进入实盘观察池？风控已核对单币 12.5% 上限。", "DECISION"),
            ShowcaseTask("dec-02", "确认 Space Pro 参赛口径", "待决策 · 确认 Space Pro 参赛演示口径", "待最终拍板 · 工程组提报",
                "决策事项：确认参赛版本 100% 采用脱敏演示数据、支持离线零配置开箱体验，零公司真实交易或凭证暴露。", "DECISION"),
        )

        val employees = listOf(
            ShowcaseEmployee("emp-kotler", "grok-kotler", "科特勒", "市场研究部", "市场与产业情报研究员",
                "已提交今日盘前简报", "每天盘前汇总宏观、A 股与币圈重点动态",
                "职责：每天盘前盯盘汇总全球市场、A 股产业链景气度及数字货币资金流向，提炼 3 分钟创始人简报。",
                listOf("rep-kotler", "proj-02")),
            ShowcaseEmployee("emp-ag", "antigravity", "Antigravity 研发团队", "技术研发部", "量化专项研发团队",
                "已完成 6 组策略实证", "负责多策略对比回测与实验台账核验",
                "职责：承接创始人投资想法，编写策略、跑多周期对比回测、核查手续费和资金费，沉淀清晰实验台账。",
                listOf("rep-antigravity", "task-01", "str-01")),
            ShowcaseEmployee("emp-aqs1", "AQS-001", "数币策略研究员", "量化研究部", "数字货币策略研究员",
                "正在验证动量组合稳定性", "专注数字货币动量与防拥挤策略研发",
                "职责：负责数字货币永续合约选币因子挖掘与多策略组合优化，重点控制极端行情回撤。",
                listOf("str-01", "f-vam72", "f-fskew24", "task-02")),
            ShowcaseEmployee("emp-aqs2", "AQS-002", "A 股量化研究员", "量化研究部", "A 股量化研究员",
                "正在追踪小市值低波选股", "专注 A 股基本面与低波防守策略",
                "职责：负责 A 股全市场因子研究与股票组合构建，严格避开停牌、ST 及财务造假风险。",
                listOf("str-02", "f-dsv20", "proj-02")),
            ShowcaseEmployee("emp-codex", "codex-engineering", "Codex 工程组", "技术研发部", "平台与系统工程组",
                "保障数据中心与 Space Pro 同步", "负责科研平台、数据管道与空间端维护",
                "职责：维护统一科研平台、自动化数据更新管道及 Space Pro 原生空间端稳定运行。",
                listOf("proj-03", "task-03")),
            ShowcaseEmployee("emp-risk", "risk-review", "风险研究岗", "风险管理部", "风控与合规专员",
                "盯控杠杆上限与回撤红线", "负责组合仓位上限、回撤预警与成本审计",
                "职责：独立盯控所有策略单标的仓位上限、多空敞口平衡、最大回撤红线及真实摩擦成本。",
                listOf("dec-01", "dec-02")),
        )

        val dataFeeds = listOf(
            DataFeedStatus("币安永续 1H 行情（0m 主线）", "数字货币", "2026-12-16 15:00 本地", "正常 · 已核验"),
            DataFeedStatus("币安永续 1H 偏移（20m / 40m）", "数字货币", "2026-12-16 14:40 本地", "正常 · 多偏移对齐"),
            DataFeedStatus("永续合约资金费率与持仓量", "数字货币", "2026-12-16 16:00 本地", "正常 · 实时跟进"),
            DataFeedStatus("A 股全市场日线与复权因子", "A 股", "2026-12-16 15:15 本地", "正常 · 盘后已更新"),
            DataFeedStatus("A 股财报原始发布日（PIT）", "A 股", "2026-12-16 08:30 本地", "正常 · 无未来函数"),
            DataFeedStatus("全球主要股指、美债与黄金快照", "全球宏观", "2026-12-16 18:10 本地", "已同步 · 14 标的"),
        )

        return ShowcaseDataset(
            quotes = quotes,
            runs = listOf(runA, runB, runAshare),
            factors = factors,
            strategies = strategies,
            reports = reports,
            employees = employees,
            tasks = tasks,
            projects = projects,
            decisions = decisions,
            dataFeeds = dataFeeds,
            livePortfolio = live.series,
            liveNav = "%.2f 倍".format(live.finalNav),
            liveAnnual = "+%.1f%%".format(live.annual * 100),
            liveMaxDd = "%.1f%%".format(live.maxDd * 100),
            liveCalmar = "%.2f".format(live.calmar),
        )
    }
}
