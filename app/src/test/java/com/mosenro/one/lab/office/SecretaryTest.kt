package com.mosenro.one.lab.office

import com.mosenro.one.lab.integration.BridgeTask
import java.time.LocalDate
import java.time.ZonedDateTime
import org.junit.Assert.*
import org.junit.Test

class SecretaryTest {
    private val today = LocalDate.parse("2026-12-14")
    private val now = ZonedDateTime.parse("2026-12-14T20:00:00+08:00")
    private val task = BridgeTask("T", "隔离任务", null, "", 1, "2026-12-10T00:00:00Z", emptyList(),
        listOf("子任务已交付"), emptyList(), "working", null)

    @Test fun personalEntriesRollOverByLocalDateAndCanBeFinishedAndRestored() {
        val agenda = PersonalAgenda().add("想法", null).add("昨日", today.minusDays(1))
            .add("  今天  ", today).add("明天", today.plusDays(1))
        val restored = PersonalAgenda.decode(agenda.encode())
        assertEquals(agenda, restored)
        assertEquals("今天", restored.entries.single { it.due(today, false) }.text)
        assertEquals("昨日", restored.entries.single { it.due(today, true) }.text)
        assertEquals(2, restored.entries.count { it.due(today.plusDays(1), true) })
        val item = agenda.entries.single { it.date == today }
        val finished = agenda.update(item.copy(finished = true))
        assertFalse(finished.entries.any { it.due(today, false) })
        assertEquals(agenda, PersonalAgenda.decode(finished.encode()).update(item))
        val edited = agenda.update(item.copy(text = "已改期", date = today.plusDays(1)))
        assertEquals(2, edited.entries.count { it.due(today.plusDays(1), false) })
        assertEquals(4, edited.entries.size)
    }

    @Test fun damagedOrAmbiguousNotesAreNotSilentlyReplaced() {
        val agenda = PersonalAgenda().add("草稿", null)
        val note = agenda.entries.first()
        assertTrue(runCatching { agenda.add("  ", today) }.isFailure)
        assertTrue(runCatching { note.copy(finished = true) }.isFailure)
        assertTrue(runCatching { PersonalAgenda(listOf(note, note)) }.isFailure)
        assertTrue(runCatching { PersonalAgenda.decode("[{}]") }.isFailure)
        assertTrue(runCatching { PersonalAgenda.decode("[{\"text\":\"abc\"}]") }.isFailure)
        assertNull(PersonalEntry.parseDate("2026-02-29"))
        assertNull(PersonalEntry.parseDate("12-14"))
        assertNull(PersonalEntry.parseDate("昨天"))
        assertEquals(today, PersonalEntry.parseDate(" 2026-12-14 "))
    }

    @Test fun workspaceProfileAndConnectionBindTheLocalJournal() {
        val key = agendaKey("original", "BRIDGE", "endpoint")
        assertTrue(key.matches(Regex("[0-9a-f]{64}")))
        assertNotEquals(key, agendaKey("copy", "BRIDGE", "endpoint"))
        assertNotEquals(key, agendaKey("original", "lab", "endpoint"))
        assertNotEquals(key, agendaKey("original", "BRIDGE", "another"))
        assertNotEquals(agendaKey("a", "bc", ""), agendaKey("ab", "c", ""))
    }

    @Test fun baselineIsHistoricalAndPartialResponsesCannotReplayAlerts() {
        val baseline = InboxDelta.observe(null, setOf("a", "b"))
        assertTrue(baseline.added.isEmpty())
        val subset = InboxDelta.observe(baseline.known, setOf("b"))
        assertTrue(subset.added.isEmpty())
        val refresh = InboxDelta.observe(subset.known, setOf("a", "b", "c"))
        assertEquals(setOf("c"), refresh.added)
        assertTrue(InboxDelta.observe(refresh.known, setOf("c")).added.isEmpty())
        assertEquals(setOf("a"), InboxDelta.observe(emptySet(), setOf("a")).added)
    }

    @Test fun parentDeadlineAndDeliveryAreNotInferredFromChildExecution() {
        assertNull(deadlineReminder(task, now))
        assertNull(deadlineReminder(task.copy(deadline = "2026-12-16"), now))
        assertEquals("明天到期", deadlineReminder(task.copy(deadline = "2026-12-15"), now))
        assertTrue(deadlineReminder(task.copy(deadline = "2026-12-14"), now)!!.startsWith("今天"))
        assertTrue(deadlineReminder(task.copy(deadline = "2026-12-13"), now)!!.startsWith("已过"))
        assertNull(deadlineReminder(task.copy(deadline = "2026-12-10", state = "completed"), now))
        assertEquals("任务已交付", deadlineReminder(task.copy(state = "delivered"), now))
    }

    @Test fun localDictationNeverTriggersReportOrTaskQueriesAndPreservesText() {
        val request = AssistantRouter.local("贾维斯，记录想法：复核 A B 区间，查看报告。", OfficeIntent.KOTLER)
        assertEquals(PersonalRequest("复核 A B 区间，查看报告。", null), request.journal)
        assertNull(request.navigation)
        assertEquals(OfficeIntent.UNKNOWN, request.intent)
        assertEquals(PersonalRequest("核对任务", 0L), AssistantRouter.local("安排今天核对任务", OfficeIntent.UNKNOWN).journal)
        assertEquals(PersonalRequest("查看报告", 1L), AssistantRouter.local("安排明天查看报告", OfficeIntent.UNKNOWN).journal)
        assertNull(AssistantRouter.local("安排明天：", OfficeIntent.UNKNOWN).journal)
        assertNull(AssistantRouter.local("记录想法：执行回测", OfficeIntent.UNKNOWN).journal)
        assertNull(AssistantRouter.fromModel(AssistantRouter.testPhrases.first(), "SAVE").journal)
        assertFalse(AssistantRouter.canSendTest("安排今天核对任务"))
    }

    @Test fun deskSelectionIsLocalAndNeverAnExecutableModelIntent() {
        val phrases = mapOf("打开企业管理" to DeskMode.COMPANY, "贾维斯，切换到策略模式" to DeskMode.STRATEGY,
            "进入回测工作台" to DeskMode.BACKTEST, "打开因子研究" to DeskMode.FACTOR, "切换到今日办公" to DeskMode.DAY)
        for ((phrase, mode) in phrases) {
            val request = AssistantRouter.local(phrase, OfficeIntent.UNKNOWN)
            assertEquals(mode, request.mode)
            assertNull(request.navigation)
            assertFalse(AssistantRouter.canSendTest(phrase))
            assertNull(AssistantRouter.fromModel(AssistantRouter.testPhrases.first(), mode.name).mode)
        }
        assertTrue(AssistantRouter.local("我在看什么？", OfficeIntent.UNKNOWN).contextRequest)
        for (invalid in listOf("不要切换到策略模式", "打开因子模式并提交", "运行回测", "执行回测", "打开回测模式再下单")) {
            val request = AssistantRouter.local(invalid, OfficeIntent.UNKNOWN)
            assertNull(request.mode)
            assertNull(request.navigation)
        }
    }
}
