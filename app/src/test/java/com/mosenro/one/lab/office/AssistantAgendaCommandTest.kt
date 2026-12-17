package com.mosenro.one.lab.office

import java.time.LocalDate
import java.time.LocalTime
import org.junit.Assert.*
import org.junit.Test

class AssistantAgendaCommandTest {
    private val today = LocalDate.of(2026, 12, 31)
    private val morning = LocalTime.of(9, 30)

    private fun local(text: String): AssistantTurn {
        val turn = AssistantRouter.local(text, OfficeIntent.TASKS)
        assertEquals(text, OfficeIntent.UNKNOWN, turn.intent)
        assertNull(turn.navigation)
        assertNull(turn.reference)
        assertFalse(AssistantRouter.canSendTest(text))
        return turn
    }

    @Test fun timedNotesPreserveTheirBodyAndRequireALocalConfirmation() {
        val turn = local("贾维斯，安排明天 09:30 查看报告 A B，核对任务。")
        assertEquals(PersonalRequest("查看报告 A B，核对任务。", 1L, morning), turn.journal)
        val answer = requireNotNull(personalAnswer(turn, "work", PersonalAgenda(), today))
        assertTrue(answer.text.contains("2027-01-01 09:30"))
        assertEquals(AssistantEffect.SaveLocal("work", "查看报告 A B，核对任务。", today.plusDays(1), morning),
            answer.effect)
        assertEquals(PersonalRequest("核对任务", 0L, LocalTime.of(14, 5)), local("安排今天14：05核对任务").journal)
        assertEquals(PersonalRequest("核对任务", 0L), local("安排今天核对任务").journal)
        assertEquals(PersonalRequest("09:30 核对任务", null), local("记录想法：09:30 核对任务").journal)
    }

    @Test fun transcribedClockExpressionsUseTheSameMinutePrecisionAsTypedInput() {
        val typed = local("安排明天 9:30 查看报告")
        assertEquals(typed, local("安排明天九点半，查看报告"))
        assertEquals(typed, local("安排明天上午九点三十分查看报告"))
        assertEquals(typed, local("安排明天九点三十查看报告"))
        assertEquals(local("安排明天09:15查看报告"), local("安排明天九点一刻查看报告"))
        assertEquals(local("安排明天09:45查看报告"), local("安排明天九点三刻查看报告"))
        assertNull(local("安排今天九点一刻").journal)
        assertEquals(PersonalRequest("分配任务", 1L, morning), local("安排明天九点30分配任务").journal)
        assertEquals(local("安排今天14:05核对任务"), local("安排今天下午两点零五分核对任务"))
        assertEquals(local("安排今天14:05核对任务"), local("安排今天十四点零五分核对任务"))
        assertEquals(local("安排今天18:00分析任务"), local("安排今天十八点分析任务"))
        assertEquals(PersonalRequest("整理资料", 1L, morning), local("安排明天09:30整理资料").journal)
        assertEquals(local("安排今天09:00整理资料"), local("安排今天九点整理资料"))
        assertEquals(local("安排今天09:00一起核对"), local("安排今天九点一起核对"))
    }

    @Test fun malformedTimesAreNeverSavedAsUndatedTextOrRoutedToCompanyData() {
        for (bad in listOf("25:10", "12：62", "12:5", "10:", "11:10:00", "9:222", "-2:05", "二十四点", "九点六十分")) {
            val turn = local("安排今天$bad 核对任务")
            assertNull(bad, turn.journal)
            assertTrue(bad, turn.hint.orEmpty().contains("时间无效"))
            assertNull(personalAnswer(turn, "work", PersonalAgenda(), today))
        }
        for (phrase in listOf("安排明天 09:30", "安排明天 09:30。", "安排今天 10:10 执行回测", "不要安排今天09:30核对任务")) {
            assertNull(phrase, local(phrase).journal)
        }
    }

    @Test fun typingAndTranscriptionCannotPreviewSavedPersonalText() {
        assertTrue(local("安排今天九点半查看报告").canPreview)
        for (query in listOf("今天有哪些个人安排", "我的遗留安排", "明天的工作安排", "全部个人安排")) {
            for (end in 1..query.length) assertFalse(local(query.take(end)).canPreview)
        }
    }

    @Test fun onlyExactQueriesPreviewLocalPendingItemsAndProposeTheirOwnFilter() {
        val pending = PersonalAgenda().add("临时想法", null)
            .add("过期", today.minusDays(1)).add("明天核对", today.plusDays(1))
            .add("早些", today, morning, sourceKey = "f".repeat(64))
            .add("晚些", today, LocalTime.NOON).add("已结束", today)
        val agenda = pending.update(pending.entries.first().copy(finished = true))
        val cases = listOf(
            Triple("今天有哪些个人安排？", AgendaFilter.TODAY, 2),
            Triple("明天的工作安排", AgendaFilter.TOMORROW, 1),
            Triple("我的遗留安排", AgendaFilter.EARLIER, 1),
            Triple("全部个人安排", AgendaFilter.ALL, 4),
        )
        for ((text, filter, count) in cases) {
            val turn = local(text)
            assertEquals(filter, turn.agendaFilter)
            val answer = requireNotNull(personalAnswer(turn, "work", agenda, today))
            assertTrue(answer.text.contains("未完成 $count 项"))
            assertEquals(AssistantEffect.OpenAgenda("work", filter, today), answer.effect)
            assertFalse(answer.text.contains("临时想法"))
            assertFalse(answer.text.contains("已结束"))
            assertFalse(answer.text.contains("ffff"))
            if (filter == AgendaFilter.TODAY) {
                assertTrue(answer.text.endsWith("09:30 早些\n12:00 晚些"))
                assertFalse(answer.text.contains("明天核对"))
            }
            if (filter == AgendaFilter.ALL) assertTrue(answer.text.contains("还有 1 项"))
        }
        assertEquals(OfficeIntent.TASKS, AssistantRouter.local("今天有哪些任务", OfficeIntent.UNKNOWN).intent)
        for (other in listOf("不要打开全部个人安排", "明天的个人安排和企业任务", "删除我的遗留安排")) {
            assertNull(local(other).agendaFilter)
        }
    }

    @Test fun ownerAndDayArePartOfApprovalAndModelsCannotAccessTheJournal() {
        val agenda = PersonalAgenda().add("我的事项", today)
        for (text in listOf("安排明天 9:30 核对任务", "查看今日安排")) {
            val turn = local(text)
            val action = requireNotNull(personalAnswer(turn, "work", agenda, today)?.effect)
            assertNull(personalAnswer(turn, "work", null, today)?.effect)
            assertNotEquals(action, personalAnswer(turn, "other", agenda, today)?.effect)
            assertNotEquals(action, personalAnswer(turn, "work", agenda, today.plusDays(1))?.effect)
            assertNull(personalAnswer(turn.copy(model = true), "work", agenda, today))
        }
        val unknown = AssistantRouter.fromModel(AssistantRouter.testPhrases.first(), "OpenAgenda")
        assertNull(unknown.agendaFilter)
        assertNull(unknown.journal)
    }
}
