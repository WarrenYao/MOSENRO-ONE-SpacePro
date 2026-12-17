package com.mosenro.one.lab.office

import com.mosenro.one.lab.integration.BridgeCatalog
import com.mosenro.one.lab.integration.BridgeCatalogModule
import com.mosenro.one.lab.integration.BridgeResource
import com.mosenro.one.lab.integration.BridgeTask
import org.junit.Assert.*
import org.junit.Test
import java.time.ZonedDateTime

class AssistantTaskPeriodTest {
    private val now = ZonedDateTime.parse("2026-12-15T09:00:00+08:00")
    private val stamp = "2026-12-15T00:00:00Z"
    private val task = BridgeTask("T1", "仅限匹配日期", "成员", "内容", 2, stamp,
        emptyList(), emptyList(), emptyList(), "working", "2026-12-15", ownerId = "antigravity")
    private val resource = BridgeResource("office", task.id, "任务", task.id, "", "2",
        updatedAt = stamp, isolated = true)
    private val members = listOf("antigravity", "grok-kotler").map {
        BridgeCatalogModule(it, "成员", "registered_active", version = "3")
    }
    private val directory = BridgeCatalog("test", members, setOf("office"), setOf(resource.path),
        candidates = listOf(resource), isolated = true)
    private fun ask(words: String) = AssistantRouter.local(words, OfficeIntent.TASKS)
    private fun answer(deadline: String?, period: TaskPeriod = TaskPeriod.TODAY) =
        periodAnswer(period, now, directory, task.copy(deadline = deadline), PersonalAgenda().agendaCounts(now, true))

    private fun hidden(reply: AssistantAnswer) {
        assertFalse(reply.text.contains(task.title))
        assertNull(reply.effect)
        assertEquals("", reply.label)
    }

    @Test fun commonCommandsRespectDateWithoutChangingGeneralQueriesOrSpecificBindings() {
        for (words in listOf("今天有哪些任务？", "今日任务", "打开今日待办", "贾维斯，请帮我查看今天的任务。",
            "今天公司有哪些工作还没有完成？", "今天还有哪些待办")) {
            val turn = ask(words)
            assertEquals(OfficeIntent.TASKS, turn.intent)
            assertEquals(TaskPeriod.TODAY, turn.taskPeriod)
            assertNull(turn.reference)
            assertFalse(turn.canPreview)
        }
        assertEquals(TaskPeriod.EARLIER, ask("历史遗留待办").taskPeriod)
        assertEquals(TaskPeriod.OVERDUE, ask("有哪些逾期任务").taskPeriod)
        assertEquals(TaskPeriod.UNDATED, ask("无截止日期的任务").taskPeriod)
        for (words in listOf("任务进度", "打开待办", "还有哪些任务没完成")) {
            assertEquals(OfficeIntent.TASKS, ask(words).intent)
            assertNull(ask(words).taskPeriod)
        }
        assertEquals(AgendaFilter.TODAY, ask("今天有哪些个人安排").agendaFilter)
        assertNotNull(ask("安排今天 09:00 核对逾期任务").journal)
        assertEquals(StrategyQuestion.PARAMETERS, ask("当前策略的参数").strategyQuestion)
        for (words in listOf("科特勒今天的任务", "他们的今日任务", "今天的策略任务", "明天到期的任务", "提交今日任务")) {
            assertNotNull(ask(words).hint)
            assertNull(ask(words).taskPeriod)
        }
    }

    @Test fun missingMalformedAndClosedAreNotTodayAndCannotOfferAnUnrelatedAction() {
        for (deadline in listOf(null, "", "   ")) {
            val today = answer(deadline)
            hidden(today)
            assertTrue(today.text.contains("未提供截止日期，暂不归入今日"))
            assertTrue(answer(deadline, TaskPeriod.EARLIER).text.contains("无法判断是否逾期"))
            assertTrue(answer(deadline, TaskPeriod.UNDATED).text.contains(task.title))
        }
        for (date in listOf("2026-02-30", "2026-12-15 9点", "2026-12-15T28:00Z")) {
            for (period in TaskPeriod.entries) {
                val invalid = answer(date, period)
                hidden(invalid)
                assertTrue(invalid.text.contains("格式无法识别"))
            }
        }
        for (state in listOf("completed", "cancelled", "delivered", "archived")) {
            hidden(periodAnswer(TaskPeriod.TODAY, now, directory, task.copy(state = state), ""))
        }
    }

    @Test fun sameDeadlineMovesBetweenDaysInLocalZoneAndDateOnlyIsNotMidnight() {
        val value = "2026-12-14T16:01:00Z"
        assertTrue(answer(value).text.contains("已过截止时间 2026-12-15 00:01"))
        assertTrue(answer(value, TaskPeriod.OVERDUE).text.contains(task.title))
        hidden(answer(value, TaskPeriod.EARLIER))
        hidden(answer("2026-12-15", TaskPeriod.OVERDUE))
        hidden(answer("2026-12-15T09:00", TaskPeriod.OVERDUE))
        assertTrue(answer("2026-12-15T08:59", TaskPeriod.OVERDUE).text.contains(task.title))
        hidden(answer("2026-12-15T16:02:00Z"))
        hidden(answer("2026-12-14T15:59:00Z"))
        assertTrue(answer("2026-12-14", TaskPeriod.EARLIER).text.contains(task.title))
        val before = periodAnswer(TaskPeriod.TODAY, now, directory, task, "")
        assertTrue(before.text.contains("今天到期，未提供具体时间"))
        assertEquals(AssistantEffect.Navigate(OfficeAction.Open(OfficePage.TASKS)), before.effect)
        val after = periodAnswer(TaskPeriod.TODAY, now.plusDays(1), directory, task, "")
        hidden(after)
        assertTrue(after.text.contains("今日待办 · 2026-12-16"))
        assertTrue(after.text.contains("历史遗留"))
    }

    @Test fun unavailableScopesOrStaleRevisionsNeverFallBackToAnOfficeSnapshot() {
        for (source in listOf(null, directory.copy(scopes = emptySet()), directory.copy(paths = emptySet()),
            directory.copy(isolated = false), directory.copy(candidates = listOf(resource, resource)))) {
            hidden(periodAnswer(TaskPeriod.TODAY, now, source, task, ""))
        }
        for (data in listOf(null, task.copy(revision = 4), task.copy(updatedAt = "2026-12-15T00:00:01Z"))) {
            hidden(periodAnswer(TaskPeriod.TODAY, now, directory, data, ""))
        }
    }

    @Test fun onlyPersonalCountsTravelAlongsideAnOfficeAnswerEvenWhenDisconnected() {
        val day = now.toLocalDate()
        val items = PersonalAgenda().add("零散想法", null).add("过往", day.minusDays(1))
            .add("私密内容", day).add("明天", day.plusDays(1)).add("办完", day)
        val agenda = items.update(items.entries.first().copy(finished = true))
        val label = agenda.agendaCounts(now, true)
        assertEquals("本机安排 · 今日 1 项 · 遗留 1 项", label)
        assertEquals("本机安排 · 今日 1 项 · 遗留 2 项", agenda.agendaCounts(now.plusDays(1), true))
        assertEquals("本机安排 · 尚未读取", null.agendaCounts(now, true))
        assertEquals("", PersonalAgenda().agendaCounts(now, false))
        assertEquals("本机安排 · 今日 0 项 · 遗留 0 项", PersonalAgenda().agendaCounts(now, true))
        val offline = periodAnswer(TaskPeriod.TODAY, now, null, task, label)
        hidden(offline)
        assertTrue(offline.text.endsWith(label))
        assertFalse(offline.text.contains("私密内容"))
    }

    @Test fun datesOnlyNarrowAnEmployeeMatchAndNeverOverrideIdentity() {
        val company = AssistantSelection("work", "issuer", 3, DeskMode.COMPANY, directory, null, emptyMap())
        fun select(id: String) = company.copy(ownerKey = directory.dailyMembers(task)
            .single { it.id == id }.key(company.workspace, company.issuer))
        val selected = select("antigravity")
        val query = ask("这位员工今天有哪些任务")
        assertEquals(TaskPeriod.TODAY, query.taskPeriod)
        val bound = selected.bind(query, task)
        assertEquals("返回这位员工的任务", employeeTaskAnswer(bound, selected, task, now).label)
        hidden(employeeTaskAnswer(bound, select("grok-kotler"), task, now))
        hidden(employeeTaskAnswer(bound, selected, task, now.plusDays(1)))
        val missing = task.copy(deadline = null)
        hidden(employeeTaskAnswer(selected.bind(query, missing), selected, missing, now))
    }
}
