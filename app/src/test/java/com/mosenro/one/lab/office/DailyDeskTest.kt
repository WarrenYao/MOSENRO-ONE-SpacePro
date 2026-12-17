package com.mosenro.one.lab.office

import com.mosenro.one.lab.integration.BridgeCatalog
import com.mosenro.one.lab.integration.BridgeCatalogModule
import com.mosenro.one.lab.integration.BridgeEvent
import com.mosenro.one.lab.integration.BridgeResource
import com.mosenro.one.lab.integration.BridgeTask
import com.mosenro.one.lab.integration.EventGrant
import com.mosenro.one.lab.integration.authorizedEvents
import com.mosenro.one.lab.integration.fingerprint
import java.security.MessageDigest
import java.time.ZonedDateTime
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class DailyDeskTest {
    private val timestamp = "2026-12-13T18:00:00Z"
    private val task = BridgeTask("T", "隔离任务", "A", "", 2, timestamp, emptyList(),
        listOf("E · delivered"), emptyList(), "working", timestamp, "agent-x")
    private val entry = BridgeResource("office", task.id, "任务", task.id, "", "2", isolated = true)
    private val report = BridgeResource("baw", "B", "报告", "B", "", "4", isolated = true)
    private val run = BridgeResource("rc", "R", "结果", "P", "", "1", isolated = true)
    private val resources = listOf(entry, report, run)
    private val catalog = BridgeCatalog("lab", emptyList(), setOf("office", "baw", "rc", "events"),
        resources.map { it.path }.toSet() + "/v2/events", candidates = resources, isolated = true)

    @Test fun summaryTranslatesOnlyTheRoundStateAndRetainsTheSourceTimestamp() {
        val row = "第 4 轮 · delivered · $timestamp"
        assertEquals("第 4 轮 · 已交付", officeRoundLabel(row))
        assertEquals("第 4 轮 · 已交付   ·   " + localDeskStamp(timestamp), officeRoundLabel(row, true))
        assertEquals("第 4 轮 · pending_review", officeRoundLabel(row.replace("delivered","pending_review")))
        assertEquals("原始记录", officeRoundLabel("原始记录"))
    }

    @Test fun dayUsesLocalDateAndTaskStatusRatherThanDeliveryStatus() {
        val now = ZonedDateTime.parse("2026-12-14T09:00:00+08:00")
        assertEquals(TaskDay.TODAY, task.taskDay(now))
        assertEquals(TaskDay.TODAY, task.copy(deadline = "2026-12-14").taskDay(now))
        assertEquals(TaskDay.EARLIER, task.copy(deadline = "2026-12-13T23:40:00").taskDay(now))
        assertEquals(TaskDay.FUTURE, task.copy(deadline = "2026-12-15").taskDay(now))
        assertEquals(TaskDay.UNDATED, task.copy(deadline = null).taskDay(now))
        assertEquals(TaskDay.UNDATED, task.copy(deadline = "不可用").taskDay(now))
        assertEquals(TaskDay.CLOSED, task.copy(state = "delivered").taskDay(now))
        assertEquals(TaskDay.CLOSED, task.copy(state = "已取消").taskDay(now))
    }

    @Test fun savedHandlesAreBoundToWorkspaceIssuerAndRevision() {
        val state = DailyDeskState()
        val member = catalog.dailyMembers(task).single()
        val taskKey = task.dailyKey("w", "s")
        val ownerKey = member.key("w", "s")
        state.selectTask(taskKey)
        state.selectOwner(ownerKey)
        assertEquals(taskKey, state.taskKey)
        assertEquals(ownerKey, state.ownerKey)
        assertNotEquals(taskKey, task.dailyKey("w", "other"))
        assertNotEquals(taskKey, task.dailyKey("other", "s"))
        assertNotEquals(taskKey, task.copy(revision = 3).dailyKey("w", "s"))
        assertNotEquals(ownerKey, member.copy(revision = "2").key("w", "s"))
        state.restore("plain title", ownerKey)
        assertNull(state.taskKey)
        assertEquals(ownerKey, state.ownerKey)
        state.clear()
        assertNull(state.ownerKey)
        assertNull(state.taskKey)
    }

    @Test fun linksUseGrantedIdsAndNeverInferFromOwnerOrTitles() {
        assertTrue(catalog.dailyLinks(task) { null }.isEmpty())
        assertEquals(listOf(report), catalog.dailyLinks(task) { task.id })
        val explicit = task.copy(assets = listOf(run.id, run.assetId, report.id))
        assertEquals(listOf(report, run), catalog.dailyLinks(explicit) { null })
        assertEquals(listOf(run), catalog.dailyLinks(explicit) { "T-elsewhere" })
        val denied = catalog.copy(scopes = setOf("rc"))
        assertNull(denied.dailyTask(task))
        assertTrue(denied.dailyLinks(explicit) { task.id }.isEmpty())
        assertTrue(catalog.dailyLinks(explicit.copy(revision = 3)) { null }.isEmpty())
        val twoRuns = catalog.copy(candidates = resources + run.copy(version = "2"))
        assertEquals(listOf(report), twoRuns.dailyLinks(explicit) { null })
        assertTrue(catalog.copy(isolated = false).dailyLinks(explicit) { task.id }.isEmpty())
    }

    @Test fun memberSelectionRequiresRegistrationOrCurrentTaskOwnerId() {
        val modules = listOf(
            BridgeCatalogModule("antigravity", "A", "registered_active", version = "2"),
            BridgeCatalogModule("office", "Office", "serving"),
            BridgeCatalogModule("department", "部门", "serving"),
        )
        val selected = catalog.copy(modules = modules)
        assertEquals(listOf("antigravity", "agent-x"), selected.dailyMembers(task).map { it.id })
        assertEquals("baw", selected.dailyMembers(task).first().reportScope)
        assertNull(selected.dailyMembers(task).last().reportScope)
        assertEquals(1, selected.dailyMembers(task.copy(ownerId = "antigravity")).size)
        assertEquals(1, selected.dailyMembers(task.copy(ownerId = null)).size)
        assertEquals(1, selected.dailyMembers(task.copy(revision = 1)).size)
    }

    @Test fun reportsMatchOnlyVerifiedEventsForTheCurrentSubjectAndVersion() {
        val event = BridgeEvent("E", "report", timestamp, report.id, "issued", "lab", null)
        val grant = EventGrant(report.scope, report.id, report.version, event.fingerprint())
        val allowed = catalog.copy(eventGrants = setOf(grant))
        val invalid = event.copy(state = "changed")
        assertEquals(mapOf(report to listOf(event)), allowed.reportEvents(listOf(invalid, event, event)))
        assertTrue(allowed.reportEvents(listOf(event.copy(subject = run.id))).isEmpty())
        assertTrue(allowed.copy(eventGrants = setOf(grant.copy(version = "5"))).reportEvents(listOf(event)).isEmpty())
        assertTrue(allowed.copy(scopes = setOf("events")).reportEvents(listOf(event)).isEmpty())
        assertTrue(allowed.copy(scopes = setOf("baw")).reportEvents(listOf(event)).isEmpty())
    }

    @Test fun allMessagesCountIdsWhileOneReportCanHaveBothUnreadAndDeferredEvents() {
        val release = BridgeEvent("E1", "report", timestamp, report.id, "issued", "lab", null)
        val update = release.copy(id = "E2", type = "update")
        val work = release.copy(id = "E3", subject = task.id, type = "task")
        fun grant(resource: BridgeResource, event: BridgeEvent) =
            EventGrant(resource.scope, resource.id, resource.version, event.fingerprint())
        val allowed = catalog.copy(eventGrants = setOf(grant(report, release), grant(report, update), grant(entry, work)))
        val events = allowed.authorizedEvents(listOf(release.copy(state = "unverified"), release, update, update, work))
        val local = mutableMapOf(release.id to "later")
        fun brief() = composeBrief("仅本机", task, false, events.associate { it.id to local[it.id] },
            ZonedDateTime.parse(timestamp))
        val reports = allowed.reportEvents(events)
        fun label(): String {
            val related = reports.getValue(report)
            return reportEventLabel(related.count { local[it.id] == null }, related.count { local[it.id] == "later" })
        }

        assertEquals(3, events.size)
        assertEquals(setOf(report), reports.keys)
        assertEquals(2, reports.getValue(report).size)
        assertEquals(2, brief().unread)
        assertEquals(1, brief().later)
        assertEquals("未读 1 条 · 稍后 1 条", label())
        local[update.id] = "read"
        assertEquals("稍后处理 1 条", label())
        local[release.id] = "read"
        assertEquals("已读", label())
        assertEquals(1, brief().unread)
        assertEquals(0, brief().later)
    }

    @Test fun parserRetainsOnlyStructuredOwnerAndTaskReferences() {
        val body = "隔离验证"
        val digest = MessageDigest.getInstance("SHA-256").digest(body.toByteArray())
            .joinToString("") { "%02x".format(it.toInt() and 255) }
        val office = JSONObject().put("id", task.id).put("title", task.title).put("revision", 2)
            .put("brief", "A").put("updatedAt", timestamp)
        assertNull(entry.task(office).ownerId)
        office.put("assignee", JSONObject().put("name", "A").put("id", "agent-x"))
        assertEquals(task.ownerId, entry.task(office).ownerId)
        val doc = JSONObject().put("id", report.id).put("updatedAt", timestamp)
            .put("report_md", body).put("sha256", digest).put("number", 4)
            .put("report_artifact_id", "attachment").put("taskId", task.id)
        val record = report.copy(digest = digest).record(doc)
        assertEquals(task.id, record.reportTaskId)
        assertEquals(body, record.content)
    }
}
