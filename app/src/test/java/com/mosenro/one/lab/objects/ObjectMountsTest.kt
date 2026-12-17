package com.mosenro.one.lab.objects

import android.content.SharedPreferences
import com.mosenro.one.lab.workspace.LayoutJournal
import java.lang.reflect.Proxy
import org.junit.Assert.*
import org.junit.Test

/** Exercise the real drag/session code with opaque stand-ins for SDK transform handles.
 * No platform gesture or physical device coverage is implied by these tests. */
class ObjectMountsTest {
    private val report = ObjectKind.REPORT.name
    private val folder = ObjectKind.FOLDER.name
    private val bin = ObjectKind.BIN.name
    private val alternative = DragInput.ALTERNATIVE

    private fun preferences(commit: () -> Boolean = { true }): SharedPreferences {
        val saved = mutableMapOf<String, String>()
        val type = SharedPreferences::class.java
        return Proxy.newProxyInstance(type.classLoader, arrayOf(type)) { _, method, _ ->
            when (method.name) {
                "getAll" -> saved.toMap()
                "edit" -> {
                    val change = SharedPreferences.Editor::class.java
                    Proxy.newProxyInstance(change.classLoader, arrayOf(change)) { editor, action, args ->
                        when (action.name) {
                            "putString" -> {
                                val key = args!![0] as String
                                val value = args[1] as String?
                                if (value == null) saved.remove(key) else saved[key] = value
                                editor
                            }
                            "commit" -> commit()
                            "apply" -> null
                            else -> error(action.name)
                        }
                    }
                }
                else -> error(method.name)
            }
        } as SharedPreferences
    }

    private fun session() = ObjectSession(LayoutJournal(preferences(), preferences()) { error(it) }, "test")

    private val runs = listOf("A", "B").map {
        ResourceRef("bridge002.rc", it, "1", Provenance.AUTHORIZED,
            updatedAt = "2026-01-19T10:00:00Z", issuer = "https://primary.example") to it
    }

    @Test fun mergingMissingResultsCommitsTogetherAndUndoesBothAfterColdStart() {
        var writes = 0
        val storage = LayoutJournal(preferences { writes++; true }, preferences()) { error(it) }
        val session = ObjectSession(storage, "test")
        val before = session.layout
        assertTrue(session.combineBacktests(before, runs))
        assertEquals(1, writes)
        val grouped = session.layout
        val refs = runs.map { it.first }
        val group = session.selected
        assertEquals(BacktestPair.Grouped(group), grouped.backtestPair(refs.reversed()))
        assertEquals(refs, grouped.children(group).map { grouped.objects.getValue(it).reference })
        assertFalse(session.combineBacktests(grouped, runs))
        val restored = ObjectSession(storage, "test")
        assertEquals(grouped, restored.layout)
        restored.undoDrop()
        assertEquals(before, restored.layout)
        restored.redoDrop()
        assertEquals(grouped, restored.layout)
        restored.transfer(group, folder)
        assertTrue(restored.layout.backtestPair(refs) is BacktestPair.Blocked)
        assertFalse(restored.combineBacktests(restored.layout, runs))
        restored.extract(group, true)
        restored.split(group)
        assertEquals(BacktestPair.Ready(emptyList()), restored.layout.backtestPair(refs))
    }

    @Test fun mergeUsesPortableResultOnceAndLeavesConfigurationExtractsAlone() {
        val session = session()
        val refs = runs.map { it.first }
        val existing = requireNotNull(session.importReference(ObjectKind.BACKTEST, "原版", refs[0].copy(updatedAt = null)))
        val extract = requireNotNull(session.importReference(ObjectKind.BACKTEST, "摘录", refs[1], "f".repeat(64)))
        val before = session.layout
        assertEquals(BacktestPair.Ready(listOf(1)), before.backtestPair(refs))
        assertTrue(session.combineBacktests(before, runs))
        assertEquals(existing, session.layout.children(session.selected).first())
        assertEquals(before.objects.size + 2, session.layout.objects.size)
        assertTrue(session.layout.visible(extract))
        session.undoDrop()
        assertEquals(before, session.layout)
    }

    @Test fun failedOrAmbiguousMergeLeavesNoNewInstance() {
        val failing = ObjectSession(LayoutJournal(preferences { false }, preferences()) {}, "test")
        val old = failing.layout
        assertFalse(failing.combineBacktests(old, runs))
        assertSame(old, failing.layout)
        for (reason in listOf("filed", "ignored", "closed", "duplicate", "live", "changed")) {
            val session = session()
            val initial = session.layout
            val ref = runs[0].first
            val imported = if (reason == "changed") ref.copy(updatedAt = "2026-01-19T11:00:00Z") else ref
            val id = requireNotNull(session.importReference(ObjectKind.BACKTEST, "原版", imported))
            assertFalse(session.combineBacktests(initial, runs))
            when (reason) {
                "filed" -> session.transfer(id, folder)
                "ignored" -> session.transfer(id, bin)
                "closed" -> session.close(id, true)
                "duplicate" -> session.importReference(ObjectKind.BACKTEST, "另开", ref)
                "live" -> session.toggleSync(id)
            }
            val before = session.layout
            assertFalse(reason, session.combineBacktests(before, runs))
            assertSame(before, session.layout)
        }
    }

    @Test fun coldStartRevealsOnlyCommittedReturnsFromStorageOrClosedState() {
        var writable = true
        val journal = LayoutJournal(preferences { writable }, preferences()) {}
        val prior = ObjectSession(journal, "test")
        prior.transfer(report, folder)
        prior.close(folder, true)
        val revealed = mutableListOf<String>()
        val current = ObjectSession(journal, "test") { owner, id ->
            assertTrue(owner.layout.visible(id))
            revealed.add(id)
        }
        assertTrue(revealed.isEmpty())
        writable = false
        current.extract(report, true)
        assertFalse(current.layout.visible(report))
        assertTrue(revealed.isEmpty())
        writable = true
        current.extract(report, true)
        current.undoDrop()
        current.redoDrop()
        current.close(folder, false)
        current.createWidget(WidgetKind.CLOCK)
        assertEquals(listOf(report, report, folder), revealed)
    }

    @Test fun splitRevealsAllMembersButNotTheUnchangedDesktop() {
        val journal = LayoutJournal(preferences(), preferences()) { error(it) }
        val prior = ObjectSession(journal, "test")
        val first = requireNotNull(prior.createStock("600519", 30))
        val second = requireNotNull(prior.createStock("600000", 30))
        prior.transfer(first, second)
        val revealed = mutableListOf<String>()
        val current = ObjectSession(journal, "test") { _, id -> revealed.add(id) }
        current.split(prior.selected)
        assertEquals(setOf(first, second), revealed.toSet())
    }

    @Test fun occupiedReturnPoseKeepsOriginalScaleAndQuaternionAndLeavesOccupantAlone() {
        val session = session()
        val pose = ObjectPose(.25f, 1.55f, -1.4f, 1.35f, qy = .6f, qw = .8f)
        val stage = session.Mounts<Any>(log = {}) { true }
        stage.bind(report, Any())
        stage.bind(bin, Any())
        assertTrue(stage.begin(report, alternative))
        stage.release(alternative, pose)
        session.transfer(report, folder)
        assertTrue(stage.begin(bin, alternative))
        stage.release(alternative, pose)
        session.extract(report, true)
        val restored = session.layout.poses.getValue(report)
        assertEquals(pose, session.layout.poses[bin])
        assertTrue(restored.distanceSquared(pose) >= .2f * .2f)
        assertEquals(pose.copy(x = restored.x, y = restored.y, z = restored.z), restored)
    }

    @Test fun savedButHiddenTargetsCannotHighlightOrReceiveEitherInput() {
        for (input in DragInput.entries) {
            val session = session()
            val shown = mutableSetOf(report)
            val stage = session.Mounts<Any>(log = {}) { it.id in shown }
            stage.bind(report, Any())
            stage.bind(folder, Any()) // already sheltered but not yet disposed
            shown.add(bin) // allowed by the layout but never mounted
            assertFalse(stage.begin(bin, input))
            assertFalse(stage.begin(folder, input))
            for (id in listOf(folder, bin)) {
                val pose = session.layout.poses.getValue(id)
                assertTrue(stage.begin(report, input))
                stage.update(input, pose)
                assertNull(session.target)
                assertNull(session.evaluation)
                stage.release(input, pose)
                assertTrue(session.layout.relationships.isEmpty())
                assertEquals(pose, session.layout.poses[report])
            }
        }
    }

    @Test fun targetIsRecheckedOnReleaseAndExplicitListFilingStillWorks() {
        val session = session()
        val stage = session.Mounts<Any>(log = {}) { true }
        val target = Any()
        stage.bind(report, Any())
        stage.bind(folder, target)
        val pose = session.layout.poses.getValue(folder)
        assertTrue(stage.begin(report, alternative))
        stage.update(alternative, pose)
        assertEquals(folder, session.target)
        assertTrue(session.evaluation?.allowed == true)
        stage.unbind(folder, target)
        assertNull(session.target)
        assertEquals(report, session.grabbed)
        stage.release(alternative, pose)
        assertNull(session.layout.relationships[report])
        session.transfer(report, folder)
        assertEquals(folder, session.layout.relationships[report]?.parent)
        session.undoDrop()
        assertTrue(session.batch(listOf(report), bin))
        assertEquals(DropAction.IGNORE, session.layout.relationships[report]?.action)
    }

    @Test fun sourceDetachCancelsAndOldDisposalCannotDetachItsReplacement() {
        val session = session()
        val stage = session.Mounts<Any>(log = {}) { true }
        val before = session.layout
        val first = Any()
        val replacement = Any()
        stage.bind(report, first)
        stage.bind(bin, Any())
        val pose = before.poses.getValue(bin)
        assertTrue(stage.begin(report, alternative))
        stage.update(alternative, pose)
        assertEquals(bin, session.target)
        stage.unbind(report, first)
        assertNull(session.grabbed)
        assertEquals(before, session.layout)
        assertFalse(session.canUndo)
        stage.bind(report, replacement)
        assertTrue(stage.begin(report, alternative))
        stage.unbind(report, first)
        assertSame(replacement, stage[report])
        assertEquals(report, session.grabbed)
        stage.release(alternative, pose)
        assertEquals(bin, session.layout.relationships[report]?.parent)
    }

    @Test fun pauseAndStageSwitchCannotCommitLateInput() {
        val session = session()
        var paused = false
        val stage = session.Mounts<Any>(log = {}) { !paused }
        stage.bind(report, Any())
        stage.bind(folder, Any())
        val before = session.layout
        val pose = before.poses.getValue(folder)
        val input = DragInput.SPATIAL_GESTURE
        assertTrue(stage.begin(report, input))
        stage.update(input, pose)
        paused = true
        assertNull(session.target)
        stage.release(input, pose)
        assertNull(session.grabbed)
        assertEquals(before, session.layout)
        paused = false
        assertTrue(stage.begin(report, input))
        stage.update(input, pose)
        stage.dispose()
        assertEquals(before, session.layout)
        assertNull(session.grabbed)
        stage.bind(report, Any())
        assertFalse(stage.begin(report, input))

        val next = session.Mounts<Any>(log = {}) { true }
        next.bind(report, Any())
        next.bind(folder, Any())
        assertTrue(next.begin(report, input))
        stage.cancel(input)
        stage.release(input, pose)
        assertEquals(report, session.grabbed)
        next.update(input, pose)
        assertEquals(folder, session.target)
        next.release(input, pose)
        assertEquals(folder, session.layout.relationships[report]?.parent)
    }

    @Test fun reopeningPlacementClearsEarlierFeedbackButNeverInterruptsAGrab() {
        val session = ObjectSession(LayoutJournal(preferences(), preferences()) { error(it) }, "test")
        val stage = session.Mounts<Any>(log = {}) { true }
        stage.bind(report, Any())
        val original = session.savedSnapshot()
        session.startPlacement(report)
        val initial = session.status
        assertTrue(stage.previewReadingSpot(report, null))
        session.startPlacement(folder)
        assertEquals(report, session.selected)
        assertTrue(session.previewing)
        stage.cancel(alternative)
        assertTrue(session.status.contains("已取消预览"))
        session.startPlacement(report)
        assertEquals(initial, session.status)
        assertEquals(original, session.savedSnapshot())
    }

    @Test fun placementPreviewCanCancelCommitUndoAndSurviveRelaunch() {
        val storage = LayoutJournal(preferences(), preferences()) { error(it) }
        val session = ObjectSession(storage, "test")
        val stage = session.Mounts<Any>(log = {}) { true }
        val node = Any()
        stage.bind(report, node)
        val snapshot = session.savedSnapshot()
        val old = session.layout
        assertTrue(stage.previewReadingSpot(report, null))
        val next = session.layout
        assertNull(session.target)
        assertEquals(snapshot, session.savedSnapshot())
        assertEquals(old, ObjectSession(storage, "test").layout)
        stage.update(alternative, old.poses.getValue(bin))
        assertEquals(next, session.layout)
        stage.cancel(alternative)
        assertEquals(old, session.layout)
        assertTrue(stage.previewReadingSpot(report, null))
        stage.unbind(report, node)
        assertEquals(old, session.layout)
        stage.bind(report, node)
        assertTrue(stage.previewReadingSpot(report, null))
        stage.release(alternative, next.poses.getValue(report))
        assertFalse(session.previewing)
        assertNotEquals(old.poses[report], next.poses[report])
        assertEquals(old.poses - report, next.poses - report)
        val restored = ObjectSession(storage, "test")
        assertEquals(next, restored.layout)
        restored.undoDrop()
        assertEquals(old, restored.layout)
        restored.redoDrop()
        assertEquals(next, restored.layout)
    }

    @Test fun failedPlacementAndLateTargetsCannotCommitOrDrop() {
        val session = ObjectSession(LayoutJournal(preferences { false }, preferences()) {}, "test")
        val stage = session.Mounts<Any>(log = {}) { true }
        stage.bind(report, Any())
        val old = session.layout
        assertTrue(stage.previewReadingSpot(report, null))
        stage.release(alternative, session.layout.poses.getValue(report))
        assertEquals(old, session.layout)
        assertTrue(session.status.startsWith("未能保存"))
        assertTrue(stage.previewReadingSpot(report, null))
        stage.release(alternative, old.poses.getValue(bin))
        assertEquals(old, session.layout)
        assertNull(session.grabbed)
        val other = this.session()
        val mounts = other.Mounts<Any>(log = {}) { true }
        mounts.bind(bin, Any())
        val destination = requireNotNull(other.layout.readingSpot(report, setOf(report), null))
        assertTrue(mounts.begin(bin, alternative))
        mounts.release(alternative, destination)
        val before = other.layout
        mounts.bind(report, Any())
        val target = requireNotNull(mounts[bin])
        mounts.unbind(bin, target)
        assertTrue(mounts.previewReadingSpot(report, null))
        mounts.bind(bin, target)
        assertNull(other.target)
        mounts.release(alternative, destination)
        assertEquals(before, other.layout)
        assertNull(other.grabbed)
    }
}
