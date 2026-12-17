package com.mosenro.one.lab.integration

import com.mosenro.one.lab.objects.*
import com.mosenro.one.lab.workspace.SuspendedWindow
import org.junit.Assert.*
import org.junit.Test

class TaskObjectTest {
    private val source = BridgeResource("office", "item", "name", "item", "", "2")
    private val task = BridgeTask("item", "private label", "assignee", "confidential",
        2, "2026-02-01T00:00:00Z", emptyList(), listOf("delivery body"), emptyList(), null, null,
        executionIds = listOf("execution"))
    private val record = source.taskRecord(task)
    private val ref = record.reference("test-source")
    private val item = SpatialObject("one", record.kind(), record.title, ref)
    private val catalog = BridgeCatalog("test", emptyList(), setOf("office"), setOf(source.path), candidates = listOf(source))

    @Test fun taskOnlyAcceptsThePermittedRevisionAndExactChildId() {
        for (other in listOf(source.copy(id = "other"), source.copy(assetId = "different"),
            source.copy(scope = "rc"), source.copy(version = "4"), source.copy(updatedAt = "2026-02-02T00:00:00Z"))) {
            assertThrows(IllegalArgumentException::class.java) { other.taskRecord(task) }
        }
        assertTrue(task.includesSubject(task.id))
        assertTrue(task.includesSubject("execution"))
        assertEquals("delivery body", task.executionFor("execution"))
        assertNull(task.copy(executionIds = emptyList()).executionFor("execution"))
        assertNull(task.copy(executions = listOf("a", "b"),
            executionIds = listOf("execution", "execution")).executionFor("execution"))
        val other = task.copy(executions = listOf("first", "second"), executionIds = listOf("execution", "next"))
        assertEquals("second", other.executionFor("next"))
        for (bad in listOf("exec", "execution · ", "delivery body", "")) assertFalse(task.includesSubject(bad))
        assertEquals(ObjectKind.TASK, record.kind())
        assertEquals(Provenance.SIMULATED, source.copy(isolated = true).taskRecord(task).reference("test").provenance)
    }

    @Test fun eventUsesCurrentGrantAndExactTaskInsteadOfTheSelectedEmployee() {
        val local = source.copy(isolated = true)
        val event = BridgeEvent("test", "task", task.updatedAt, local.id, "done", "office", null)
        val directory = catalog.copy(scopes = setOf("office", "events"), paths = setOf(local.path, "/v2/events"),
            candidates = listOf(local), isolated = true, eventGrants = setOf(EventGrant("office", local.id, "2", event.fingerprint())))
        assertEquals(local, directory.eventResource(event))
        assertNull(directory.eventResource(event.copy(state = "new")))
        assertNull(directory.copy(scopes = setOf("events")).eventResource(event))
        assertNull(directory.copy(candidates = listOf(local.copy(version = "3"))).eventResource(event))
        assertNull(directory.copy(eventGrants = emptySet()).eventResource(event))
    }

    @Test fun previewAndWindowMustReferToSameRevisionBeforeReceipt() {
        val window = SuspendedWindow(OBJECT_DETAIL, "work:one", null)
        val target = EventDetail("work", item.id, ref)
        assertTrue(target.loaded(item, record, listOf(window)))
        assertFalse(target.loaded(item, record.copy(task = null), listOf(window)))
        assertFalse(target.loaded(item, record.copy(task = task.copy(revision = 3)), listOf(window)))
        assertFalse(target.loaded(item, record, listOf(window.copy(tag = "work:two"))))
        assertFalse(item.referenceLabel("test-source", false, catalog.copy(scopes = emptySet()), true).verified)
        assertFalse(item.referenceLabel("other", false, catalog, true).verified)
        assertTrue(item.referenceLabel("test-source", false, catalog, false).verified)
    }

    @Test fun executionHighlightIsScopedToOneVerifiedWindowAndRevision() {
        val focus = ExecutionFocus(EventDetail("work", item.id, ref), "execution")
        assertEquals("delivery body", focus.delivery("work", item.id, record))
        assertNull(focus.delivery("elsewhere", item.id, record))
        assertNull(focus.delivery("work", "another", record))
        assertNull(focus.delivery("work", item.id, record.copy(version = "3")))
        assertNull(focus.delivery("work", item.id, record.copy(task = null)))
        assertNull(focus.delivery("work", item.id, record.copy(task = task.copy(executionIds = listOf("sibling")))))
    }

    @Test fun onlyReferencesAndIndependentPosesSurviveStorage() {
        val base = ObjectLayout.initial()
        val other = item.copy(id = "two")
        val first = ObjectPose(0f, 1f, -1f)
        val second = ObjectPose(1f, 1f, -1f)
        val layout = base.copy(objects = base.objects + listOf(item.id to item, other.id to other),
            poses = base.poses + mapOf(item.id to first, other.id to second))
        assertTrue(ObjectRules.evaluate(layout, item.id, "FOLDER").allowed)
        assertTrue(ObjectRules.evaluate(layout, item.id, "BIN").allowed)
        assertFalse(ObjectRules.evaluate(layout, item.id, "REPORT").allowed)
        val filed = layout.copy(relationships = mapOf(item.id to ObjectRelationship("FOLDER", first, DropAction.CONTAIN)))
        val raw = ObjectStorage.encode(filed).toString()
        for (privateField in listOf(task.title, task.brief, task.owner!!, task.executions.first())) {
            assertFalse(raw.contains(privateField))
        }
        val restored = ObjectStorage.archive(raw).layout
        assertEquals(filed, restored)
        assertFalse(restored.visible(item.id))
        assertTrue(restored.visible(other.id))
        assertEquals(SyncMode.LOCKED, restored.objects.getValue(item.id).sync)
    }
}
