package com.mosenro.one.lab.office

import com.mosenro.one.lab.integration.AssetRecord
import com.mosenro.one.lab.integration.AssetType
import com.mosenro.one.lab.integration.BridgeCatalog
import com.mosenro.one.lab.integration.BridgeResource
import com.mosenro.one.lab.integration.BridgeRunCurve
import org.junit.Assert.*
import org.junit.Test

class AssistantStrategyTest {
    private val first = BridgeResource.RC124
    private val second = BridgeResource.RC125
    private val catalog = BridgeCatalog("test", emptyList(), setOf("rc"), setOf(first.path, second.path),
        candidates = listOf(first, second))
    private val factors = "[('alpha', False, 1.00, 1e-3), ('alpha', True, -2, 0)]"
    private val selected = "{'hold_period': '24H', 'factor_list': $factors}"
    private val pool = "[{'strategy_list':[]}, {'name':'group-b', 'strategy_list':[{'slot': 1}, $selected]}]"
    private fun record(run: BridgeResource, text: String) = AssetRecord(
        run.assetId, AssetType.BACKTEST, run.module, run.title, run.version,
        "2026-12-13T00:00:00Z", "", emptyMap(), emptyList(), false, "", null,
        mapOf("strategy_pool" to text), null, null, emptyList(), emptyList(),
        curveSource = BridgeRunCurve(run, 52_079))
    private val records = listOf(record(first, pool), record(second, pool.replace("24H", "72H")))
    private val entries = DeskRuns("space", "issuer", catalog)
    private val token = requireNotNull(entries.keyFor(first, second))
    private val page = ResearchPage(ResearchPage.bind(token, DeskMode.BACKTEST, records), ParameterView.POOL, 2, 2)
    private val desk = AssistantSelection("space", "issuer", 8, DeskMode.BACKTEST, catalog, token, emptyMap(), page)
    private fun ask(words: String) = AssistantRouter.local(words, OfficeIntent.COMPARE)

    @Test fun explicitRequestsAreLocalAndDoNotPreviewConfigurationWhileTyping() {
        for ((words, question) in listOf("我在看哪个策略？" to StrategyQuestion.POSITION,
            "贾维斯，请查看当前策略参数。" to StrategyQuestion.PARAMETERS,
            "当前策略用了哪些因子？" to StrategyQuestion.FACTORS)) {
            val request = ask(words)
            assertEquals(question, request.strategyQuestion)
            assertEquals(OfficeIntent.UNKNOWN, request.intent)
            assertFalse(request.canPreview)
            assertFalse(AssistantRouter.canSendTest(words))
            assertTrue(desk.bind(request).matches(desk))
            assertNull(desk.bind(request.copy(model = true)).target)
        }
        for (words in listOf("提交当前策略参数", "不要查看当前策略", "记录想法：当前策略参数", "当前策略收益预测")) {
            assertNull(ask(words).strategyQuestion)
        }
    }

    @Test fun contextGivesPositionOnlyAndOriginalTermsAreFromThePrimarySelection() {
        val target = requireNotNull(desk.strategyTarget())
        val line = requireNotNull(target.strategyText(records))
        assertTrue(line.contains("中窗选中 · 第 2 组 · 策略 2 · 所属回测 ${first.assetId} v${first.version}"))
        assertFalse(line.contains("alpha"))
        val parameters = requireNotNull(target.strategyText(records, StrategyQuestion.PARAMETERS))
        assertTrue(parameters.contains("'group-b'"))
        assertTrue(parameters.endsWith(selected))
        assertFalse(parameters.contains("72H"))
        val answer = requireNotNull(target.strategyText(records, StrategyQuestion.FACTORS))
        assertTrue(answer.contains(factors))
        assertFalse(answer.contains("hold_period"))
        val missing = target.copy(page = page.copy(strategy = 1))
        assertTrue(requireNotNull(missing.strategyText(records, StrategyQuestion.FACTORS)).contains("未提供 factor_list"))
    }

    @Test fun noAnswerFromMissingChangedOrOutOfOrderRecordsOrInvalidPositions() {
        val target = requireNotNull(desk.strategyTarget())
        assertNull(target.strategyText(records.take(1)))
        assertNull(target.strategyText(records.reversed()))
        assertNull(target.strategyText(listOf(records.first(), record(second, pool))))
        assertNull(target.strategyText(listOf(record(first, pool.replace("1.00", "1.0")), records.last())))
        assertNull(target.copy(page = page.copy(group = 1, strategy = 1)).strategyText(records))
        assertNull(target.copy(page = page.copy(strategy = 3)).strategyText(records))
        assertNull(target.copy(mode = DeskMode.STRATEGY).strategyText(records))
        assertNull(target.copy(page = null).strategyText(records))
    }

    @Test fun aChangedDeskInvalidatesBothTheQuestionAndTheComparisonPrompt() {
        for (words in listOf("当前策略参数", "对比当前的回测", "当前比较", "我在比较什么？")) {
            val bound = desk.bind(ask(words))
            assertEquals(page, bound.target?.page)
            assertTrue(bound.matches(desk))
            for (changed in listOf(null, desk.copy(epoch = 9), desk.copy(mode = DeskMode.DAY),
                desk.copy(workspace = "other"), desk.copy(issuer = "other"), desk.copy(page = null),
                desk.copy(page = page.copy(strategy = 1)), desk.copy(checkpoint = entries.keyFor(second, first)),
                desk.copy(catalog = catalog.copy(paths = setOf(first.path))))) {
                assertFalse(bound.matches(changed))
            }
        }
        assertNull(desk.copy(page = null).bind(ask("当前策略参数")).target)
        assertNull(desk.copy(checkpoint = null).bind(ask("当前比较")).target)
        val soloToken = requireNotNull(entries.keyFor(first))
        val solo = desk.copy(checkpoint = soloToken, mode = DeskMode.STRATEGY,
            page = page.copy(binding = ResearchPage.bind(soloToken, DeskMode.STRATEGY, records.take(1))))
        assertNotNull(solo.strategyTarget()?.strategyText(records.take(1)))
    }
}
