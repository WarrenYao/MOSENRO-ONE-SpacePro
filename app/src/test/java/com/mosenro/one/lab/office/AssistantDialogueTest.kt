package com.mosenro.one.lab.office

import com.mosenro.one.lab.integration.AssetRecord
import com.mosenro.one.lab.integration.AssetType
import com.mosenro.one.lab.integration.BridgeResource
import com.mosenro.one.lab.integration.BridgeTask
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AssistantDialogueTest {
    private fun local(phrase: String, prior: OfficeIntent = OfficeIntent.UNKNOWN) =
        AssistantRouter.local(phrase, prior)

    @Test fun preservesNavigationAndSupportsExplicitLocalControls() {
        assertEquals(OfficeAction.Open(OfficePage.TASKS), local("打开今日任务").navigation?.action)
        assertEquals(OfficeAction.Open(OfficePage.RC), local("查看 R C！").navigation?.action)
        assertEquals(OfficeIntent.ORGANIZE, local("帮我整理一下工作区").intent)
        assertEquals(OfficeIntent.HIDE_OFFICE, local("收起当前窗口").intent)
        assertEquals(OfficeIntent.CANCEL, local("先不看了").intent)
        assertEquals(OfficeIntent.RESTORE, local("继续工作").intent)
        assertEquals(OfficeIntent.STATUS, local("公司还在线吗？").intent)
    }

    @Test fun groundedFollowUpsNeedAnUnambiguousTopic() {
        val first = local("今天公司有哪些工作还没有完成？")
        assertEquals(OfficeIntent.TASKS, first.intent)
        assertEquals(OfficeIntent.TASKS, local("它是谁在负责？", first.intent).intent)
        assertEquals(OfficeIntent.ANTIGRAVITY, local("打开 Antigravity 最新科研报告").intent)
        assertEquals(OfficeIntent.COMPARE, local("这两份正式回测有什么区别？").intent)
        assertEquals(OfficeIntent.UNKNOWN, local("打开它").intent)
        assertEquals(OfficeIntent.KOTLER, local("打开它", OfficeIntent.KOTLER).intent)
        assertEquals(OfficeIntent.DRAFT, local("继续研究这份情报", OfficeIntent.KOTLER).intent)
        assertEquals(OfficeIntent.UNKNOWN, local("继续研究这份情报", OfficeIntent.ANTIGRAVITY).intent)
        assertEquals(OfficeIntent.UNKNOWN, local("科特勒和 Antigravity 都打开").intent)
    }

    @Test fun memoryIsScopedAndCanBeDiscarded() {
        val memory = AssistantDialogue()
        val session = Any()
        memory.remember("one", session, OfficeIntent.KOTLER)
        assertEquals(OfficeIntent.KOTLER, memory.previous("one", session))
        assertEquals(OfficeIntent.UNKNOWN, memory.previous("two", session))
        assertEquals(OfficeIntent.UNKNOWN, memory.previous("one", Any()))
        assertEquals(OfficeIntent.UNKNOWN, memory.previous("one", null))
        memory.remember("one", session, OfficeIntent.CANCEL)
        assertEquals(OfficeIntent.UNKNOWN, memory.previous("one", session))
    }

    @Test fun modelCannotConstructAnActionOrInventAnId() {
        val prompt = "这两次实验的表现相差在哪儿"
        for (invalid in listOf("OPEN https://example.invalid", "TASKS;DELETE", "BUY", "compare", "COMPARE ", "")) {
            val denied = AssistantRouter.fromModel(prompt, invalid)
            assertEquals(OfficeIntent.UNKNOWN, denied.intent)
            assertNull(denied.navigation)
        }
        val proposed = AssistantRouter.fromModel(prompt, "COMPARE")
        assertEquals(OfficeIntent.COMPARE, proposed.intent)
        assertTrue(proposed.model)
        assertTrue(proposed.needsReadConfirmation)
        assertFalse(proposed.copy(reviewed = true).needsReadConfirmation)
        assertNull(proposed.navigation)
    }

    @Test fun isolatedEvaluationAcceptsOnlyTheExactSyntheticCorpus() {
        assertEquals(13, AssistantRouter.testPhrases.toSet().size)
        for (sample in AssistantRouter.testPhrases) {
            assertTrue(AssistantRouter.canSendTest(sample))
            assertFalse(AssistantRouter.canSendTest(" $sample"))
            assertFalse(AssistantRouter.canSendTest("$sample\n"))
            assertFalse(AssistantRouter.canSendTest("$sample 附加内容"))
        }
        assertFalse(AssistantRouter.canSendTest("打开今日任务"))
        assertEquals(OfficeIntent.UNKNOWN, AssistantRouter.fromModel("私人谈话", "COMPARE").intent)
    }

    @Test fun negativeWritesAndSensitivePhrasesAreNotSentOrExecuted() {
        for (phrase in listOf("请审批任务", "不要打开报告", "提交科研委托", "取消任务", "打开回测再交易", "删除所有报告")) {
            assertEquals(OfficeIntent.UNKNOWN, local(phrase).intent)
            assertFalse(AssistantRouter.canSendTest(phrase))
            assertEquals(OfficeIntent.UNKNOWN, AssistantRouter.fromModel(phrase, "TASKS").intent)
        }
        for (phrase in listOf("https://example.invalid", "POS-123456", "RUN-EXAMPLE", "私有令牌", "账号12345678",
            "authorization: bearer x", "secret", "密码", "api_key", "a@example.invalid", "第一行\n下一行")) {
            assertFalse(phrase, AssistantRouter.canSendTest(phrase))
        }
    }

    @Test fun reportChoiceRequiresProvenTimelinessNotListOrder() {
        val old = BridgeResource.BAW.copy(updatedAt = "2026-12-01T00:00:00Z")
        val fresh = old.copy(id = "second", updatedAt = "2026-12-10T00:00:00Z")
        assertEquals(old, newestReport(listOf(old)) { null })
        assertEquals(fresh, newestReport(listOf(fresh, old)) { null })
        assertNull(newestReport(listOf(old, fresh.copy(updatedAt = old.updatedAt))) { null })
        assertNull(newestReport(listOf(old, fresh.copy(updatedAt = null))) { null })
        assertNull(newestReport(listOf(old, fresh.copy(updatedAt = "bad"))) { null })
        assertNull(newestReport(emptyList()) { null })
    }

    @Test fun summaryDoesNotInferCompletionOrDeadlineFromAChildRound() {
        val task = BridgeTask("sample", "隔离任务", null, "", 3, "2026-12-13", listOf("completed"),
            emptyList(), emptyList(), null, null)
        val now = ZonedDateTime.parse("2026-12-14T09:00:00+08:00[Asia/Shanghai]")
        val answer = taskAnswer(task, now)
        assertTrue(answer.contains("总状态未提供") && answer.contains("截止时间未提供"))
        assertTrue(answer.contains("无法判断是否已完成"))
        assertFalse(answer.contains("今天到期"))
        assertTrue(taskAnswer(task.copy(deadline = "2026-12-14", state = "running"), now).contains("今天到期"))
        assertFalse(taskAnswer(task.copy(deadline = "2026-12-14", state = "done"), now).contains("今天到期"))
    }

    @Test fun comparisonUsesOnlyApprovedSourceMetricsAndFlagsUnequalPeriods() {
        val a = AssetRecord("sample-a", AssetType.BACKTEST, "sample", "测试对照", "1",
            "2026-12-14", "", emptyMap(), emptyList(), false, "", null,
            mapOf("正式运行" to "A", "参数" to "test"), "2024", "2025", emptyList(), emptyList(),
            nativeMetrics = mapOf("年化收益" to "1.23%"))
        val b = a.copy(id = "sample-b", rangeStart = "2023", parameters = mapOf("正式运行" to "B", "参数" to "case"))
        val comparison = requireNotNull(comparisonAnswer(listOf(a, b)))
        assertTrue(comparison.contains("1.23%"))
        assertTrue(comparison.contains("最大回撤 未提供"))
        assertTrue(comparison.contains("区间不同"))
        assertTrue(comparison.contains("1 项配置差异"))
        assertNull(comparisonAnswer(listOf(a, a)))
        assertNull(comparisonAnswer(listOf(a)))
        assertNull(comparisonAnswer(listOf(a, b.copy(simulated = true))))
        assertNull(comparisonAnswer(listOf(a, b.copy(type = AssetType.REPORT))))
    }
}
