package com.mosenro.one.lab.office

import com.mosenro.one.lab.integration.BridgeCatalog
import com.mosenro.one.lab.integration.BridgeCatalogModule
import com.mosenro.one.lab.integration.BridgeResource
import com.mosenro.one.lab.integration.BridgeTask
import org.junit.Assert.*
import org.junit.Test
import java.time.ZonedDateTime

class AssistantEmployeeTaskTest {
    private val day = ZonedDateTime.parse("2026-12-15T09:00:00+08:00")
    private val stamp = "2026-12-12T00:00:00Z"
    private val task = BridgeTask("T1", "不可误配的任务标题", "同名成员", "内容", 2, stamp,
        emptyList(), emptyList(), emptyList(), "working", null, ownerId = "antigravity")
    private val resource = BridgeResource("office", task.id, "任务", task.id, "", "2",
        updatedAt = stamp, isolated = true)
    private val modules = listOf("antigravity", "grok-kotler").map {
        BridgeCatalogModule(it, "同名成员", "registered_active", version = "3")
    }
    private val catalog = BridgeCatalog("test", modules, setOf("office"), setOf(resource.path),
        candidates = listOf(resource), isolated = true)
    private val company = AssistantSelection("work", "issuer", 1, DeskMode.COMPANY, catalog, null, emptyMap())
    private fun select(id: String) = company.copy(ownerKey = catalog.dailyMembers(task)
        .single { it.id == id }.key(company.workspace, company.issuer))
    private val current = select("antigravity")
    private val other = select("grok-kotler")
    private fun ask(words: String) = AssistantRouter.local(words, OfficeIntent.TASKS)
    private val request = ask("这位员工的任务是什么？")

    private fun unavailable(result: AssistantAnswer) {
        assertFalse(result.text.contains(task.title))
        assertTrue(result.label.isEmpty())
        assertNull(result.effect)
    }

    @Test fun pointedQuestionNeverBecomesGenericTasksAndOrdinaryQueriesRemainAvailable() {
        for (words in listOf("这位员工的任务是什么？", "请查看该员工的工作进度", "当前成员有哪些任务",
            "贾维斯，选中的员工今天有什么待办？", "这名负责人的任务进度")) {
            val local = ask(words)
            assertEquals(AssistantReference.SELECTED_EMPLOYEE_TASK, local.reference)
            assertEquals(OfficeIntent.UNKNOWN, local.intent)
            assertFalse(local.canPreview)
            assertFalse(AssistantRouter.canSendTest(words))
        }
        for (words in listOf("这位员工和那位员工的任务", "科特勒的任务", "他们的任务", "他的任务",
            "请审批该员工的任务", "不要打开该成员的任务")) {
            assertNotNull(ask(words).hint)
            assertNull(ask(words).reference)
        }
        assertNotNull(ask("记录想法：这位员工的任务是什么").journal)
        for (words in listOf("今日任务", "打开今日待办", "今天有哪些任务", "还有哪些任务没完成")) {
            val regular = ask(words)
            assertEquals(OfficeIntent.TASKS, regular.intent)
            assertNull(regular.reference)
            assertEquals(regular, other.bind(regular, task))
        }
    }

    @Test fun matchingMemberHasOnlyTheExactTaskAndReturnsToThatEmployee() {
        val turn = current.bind(request, task)
        assertTrue(turn.matches(current, task))
        assertEquals(listOf(resource), turn.target?.sources)
        val answer = employeeTaskAnswer(turn, current, task, day)
        assertTrue(answer.text.contains(task.title))
        assertTrue(answer.text.contains("修订 2"))
        assertEquals("返回这位员工的任务", answer.label)
        assertEquals(AssistantEffect.SwitchDesk(DeskMode.COMPANY), answer.effect)
    }

    @Test fun sameNameAbsentOwnerMissingSelectionOrWrongVersionNeverExposeTitleOrAction() {
        for ((desk, data) in listOf(other to task, company to task, current to null,
            current to task.copy(ownerId = null), current to task.copy(ownerId = ""),
            current to task.copy(revision = 3), current to task.copy(updatedAt = "2026-12-13T00:00:00Z"),
            current.copy(mode = DeskMode.DAY) to task,
            current.copy(catalog = catalog.copy(modules = modules + modules.first())) to task)) {
            val turn = desk.bind(request, data)
            assertNotNull(turn.hint)
            assertNull(turn.target)
            unavailable(employeeTaskAnswer(turn, desk, data, day))
        }
        assertNull(current.bind(request.copy(model = true), task).target)
        unavailable(employeeTaskAnswer(request, null, null, day))
    }

    @Test fun changingEmployeeSourceSessionOrRevisionVoidsAnEarlierConfirmation() {
        val turn = current.bind(request, task)
        val revised = catalog.copy(modules = modules.map { it.copy(version = "4") })
        for (desk in listOf(null, other, company, current.copy(issuer = "other"),
            current.copy(workspace = "other"), current.copy(epoch = 2), current.copy(catalog = revised),
            current.copy(catalog = catalog.copy(scopes = emptySet())),
            current.copy(catalog = catalog.copy(paths = emptySet())),
            current.copy(catalog = catalog.copy(candidates = listOf(resource, resource))))) {
            val answer = employeeTaskAnswer(turn, desk, task, day)
            unavailable(answer)
            assertTrue(answer.selectionChanged)
        }
        for (data in listOf(null, task.copy(ownerId = "grok-kotler"), task.copy(revision = 3))) {
            unavailable(employeeTaskAnswer(turn, current, data, day))
        }
    }
}
