package com.mosenro.one.lab.office

import com.mosenro.one.lab.integration.AssetRecord
import com.mosenro.one.lab.integration.AssetType
import com.mosenro.one.lab.integration.BridgeCatalog
import com.mosenro.one.lab.integration.BridgeResource
import com.mosenro.one.lab.integration.BridgeRunCurve
import com.mosenro.one.lab.integration.BridgeTask
import com.mosenro.one.lab.integration.CurveSeal
import com.mosenro.one.lab.integration.reference
import com.mosenro.one.lab.objects.ObjectKind
import com.mosenro.one.lab.objects.Provenance
import com.mosenro.one.lab.objects.SpatialObject
import org.junit.Assert.*
import org.junit.Test

class AgendaSourceTest {
    private val task = BridgeTask("T", "跟进任务", null, "正文", 2, "2026-12-13T18:00:00Z",
        emptyList(), emptyList(), emptyList(), null, null)
    private val office = BridgeResource("office", task.id, "任务", task.id, "", "2", isolated = true)
    private val report = BridgeResource("baw", "B", "报告", "B", "", "4", isolated = true)
    private val first = BridgeResource("rc", "R1", "结果", "P1", "", "1", curve = CurveSeal(2, 48), isolated = true)
    private val second = BridgeResource("rc", "R2", "结果", "P2", "", "1", curve = CurveSeal(2, 48), isolated = true)
    private val items = listOf(office, report, first, second)
    private val catalog = BridgeCatalog("test", emptyList(), items.map { it.scope }.toSet(),
        items.map { it.path }.toSet(), candidates = items, isolated = true)
    private val day = AssistantSelection("work", "issuer", 1, DeskMode.DAY, catalog, null, emptyMap())
    private val runs = DeskRuns(day.workspace, day.issuer, catalog)
    private val taskKey = task.dailyKey(day.workspace, day.issuer)

    private val taskRecord = office.taskRecord(task)
    private val experiment = AssetRecord(first.assetId, AssetType.BACKTEST, first.module, first.title,
        first.version, task.updatedAt, "", emptyMap(), emptyList(), true, "", null, emptyMap(), null, null,
        emptyList(), emptyList(), curveSource = BridgeRunCurve(first, 2))
    private val taskObject = SpatialObject("a", ObjectKind.TASK, "旧的本机标签", taskRecord.reference(day.issuer))
    private val runObject = SpatialObject("b", ObjectKind.BACKTEST, "旧的本机标签", experiment.reference(day.issuer))

    @Test fun individualRestoresAreAvailableWithoutChangingWhatIsSelectedOnTheDesk() {
        val entries = mapOf(
            requireNotNull(catalog.detailFor(day.issuer, taskObject, taskRecord)) to taskRecord,
            requireNotNull(catalog.detailFor(day.issuer, runObject, experiment)) to experiment,
        )
        val opened = day.agendaSources(null, null, entries)
        assertEquals(listOf("Office · 跟进任务 · 修订 2", "RC · P1 v1"), opened.map { it.label })
        assertEquals(listOf(office, first), opened.map { catalog.agendaResource(day.workspace, day.issuer, it.key) })
        val selected = day.copy(checkpoint = runs.keyFor(first))
        assertEquals(opened, selected.agendaSources(taskKey, task, entries))
        assertEquals(opened, selected.agendaSources(taskKey, task))
        assertTrue(day.agendaSources(null, null).isEmpty())
        assertTrue(day.copy(catalog = catalog.copy(paths = emptySet())).agendaSources(null, null, entries).isEmpty())
    }

    @Test fun detailRequiresAnExactVersionAndAValidatedBodyEvenIfItsLabelIsAvailable() {
        val ref = taskObject.reference
        val portable = taskObject.copy(reference = ref.copy(updatedAt = null))
        assertEquals(office, catalog.detailFor(day.issuer, portable, taskRecord))
        assertNull(catalog.detailFor(day.issuer, portable, null))
        assertNull(catalog.detailFor("other", taskObject, taskRecord))
        assertNull(catalog.detailFor(day.issuer, taskObject.copy(closed = true), taskRecord))
        assertNull(catalog.detailFor(day.issuer, taskObject.copy(kind = ObjectKind.GROUP), taskRecord))
        for (changed in listOf(ref.copy(version = "3"), ref.copy(id = "sibling"),
            ref.copy(updatedAt = "2026-12-13T18:00:01Z"), ref.copy(provenance = Provenance.AUTHORIZED))) {
            assertNull(catalog.detailFor(day.issuer, taskObject.copy(reference = changed), taskRecord))
        }
        assertNull(catalog.detailFor(day.issuer, taskObject, taskRecord.copy(task = task.copy(revision = 3))))
        assertNull(catalog.detailFor(day.issuer, runObject, experiment.copy(curveSource = null)))
        assertNull(catalog.detailFor(day.issuer, runObject, experiment.copy(curveSource = BridgeRunCurve(second, 2))))
        for (grant in listOf(catalog.copy(scopes = emptySet()), catalog.copy(paths = emptySet()),
            catalog.copy(isolated = false), catalog.copy(candidates = items + items))) {
            assertNull(grant.detailFor(day.issuer, taskObject, taskRecord))
            assertNull(grant.detailFor(day.issuer, runObject, experiment))
        }
    }

    @Test fun comparisonMembersAreSeparateAndRepeatedReadersShareOneSource() {
        val desk = day.copy(mode = DeskMode.BACKTEST, checkpoint = runs.keyFor(second, first),
            reports = mapOf(("a" to "1") to report, ("b" to "2") to report, ("c" to "3") to null))
        val sources = desk.agendaSources(taskKey, task)
        assertEquals(listOf(office, second, first, report), sources.map {
            catalog.agendaResource(day.workspace, day.issuer, it.key)
        })
        assertTrue(sources.all { it.key.matches(Regex("[0-9a-f]{64}")) })
        assertEquals("Office · 跟进任务 · 修订 2", sources.first().label)
        assertEquals("报告 · 版本 4", sources.last().label)
        assertTrue(day.agendaSources(null, task).isEmpty())
        assertEquals(report, catalog.agendaResource(day.workspace, day.issuer, sources.last().key))
    }

    @Test fun taskNeedsExactSelectionAndRevisionButPresentationIsNotStoredInKey() {
        val original = day.agendaSources(taskKey, task).single()
        val changed = day.agendaSources(taskKey, task.copy(title = "更新标题", brief = "更新正文")).single()
        assertEquals(original.key, changed.key)
        assertNotEquals(original.label, changed.label)
        assertTrue(day.agendaSources(taskKey, task.copy(revision = 3)).isEmpty())
        assertTrue(day.agendaSources(task.dailyKey("other", day.issuer), task).isEmpty())
    }

    @Test fun sourceCannotCrossWorkspaceIssuerRevisionOrGrant() {
        val reader = day.copy(reports = mapOf(("a" to "1") to report))
        val key = reader.agendaSources(null, null).single().key
        assertNull(catalog.agendaResource("other", day.issuer, key))
        assertNull(catalog.agendaResource(day.workspace, "other", key))
        assertNull(catalog.agendaResource(day.workspace, day.issuer, key + " "))
        val revised = report.copy(version = "5")
        for (grant in listOf(catalog.copy(paths = emptySet()), catalog.copy(scopes = emptySet()),
            catalog.copy(isolated = false), catalog.copy(candidates = listOf(report, report)),
            catalog.copy(candidates = listOf(revised), paths = setOf(revised.path)))) {
            assertNull(grant.agendaResource(day.workspace, day.issuer, key))
            assertTrue(reader.copy(catalog = grant).agendaSources(null, null).isEmpty())
        }
    }
}
