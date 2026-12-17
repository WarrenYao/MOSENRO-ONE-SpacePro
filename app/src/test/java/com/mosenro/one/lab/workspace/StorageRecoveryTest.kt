package com.mosenro.one.lab.workspace

import android.content.SharedPreferences
import com.mosenro.one.lab.office.OfficeState
import com.mosenro.one.lab.office.OfficePage
import java.io.File
import androidx.compose.ui.unit.IntSize
import com.mosenro.one.lab.objects.*
import java.lang.reflect.Proxy
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class StorageRecoveryTest {
    // The fake models Android's documented in-memory effect even on a failed commit.
    private class Preferences {
        val values = mutableMapOf<String, Any>()
        var failNext = false
        val api: SharedPreferences = proxy { _, method, args ->
            when (method.name) {
                "getAll" -> values.toMap()
                "getString", "getStringSet", "getBoolean", "getFloat" -> values[args!![0]] ?: args[1]
                "edit" -> editor()
                else -> error(method.name)
            }
        }

        private fun editor(): SharedPreferences.Editor {
            val changes = mutableMapOf<String, Any?>()
            return proxy { editor, method, args ->
                when (method.name) {
                    "putString", "putBoolean", "putFloat" -> {
                        changes[args!![0] as String] = args[1]
                        editor
                    }
                    "commit", "apply" -> {
                        for ((key, value) in changes) {
                            if (value == null) values.remove(key) else values[key] = value
                        }
                        (!failNext).also { failNext = false }
                    }
                    else -> error(method.name)
                }
            }
        }
        private inline fun <reified T> proxy(handler: java.lang.reflect.InvocationHandler): T =
            Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java), handler) as T
    }

    private val reports = mutableListOf<String>()
    private val primary = Preferences()
    private val local = Preferences()
    private val journal = LayoutJournal(primary.api, local.api) { reports.add(it) }
    private val original = Workspace(
        preferences = WorkspacePreferences("晨会", 1725),
        primary = Panel.A, density = InformationDensity.COMPACT, environment = Environment.OFFICE_MIXED,
        panels = Panel.entries.associateWith { PanelMemory(open = true, viewport = IntSize(4600, 350)) },
        comparisons = listOf(Comparison("p2", 2, Research(Subject.DELTA, Period.YEAR))),
    )

    @Test fun followUpdatesReferenceButDoesNotExposeSourceInTransientStatus() {
        val session = ObjectSession(journal, "refresh")
        val original = ResourceRef("research", "LAB-ASSET", "100", Provenance.AUTHORIZED,
            issuer = "https://example.invalid")
        val live = requireNotNull(session.importReference(ObjectKind.REPORT, "本机引用", original))
        val locked = requireNotNull(session.importReference(ObjectKind.REPORT, "锁定引用", original))
        session.toggleSync(live)
        val newer = original.copy(version = "101")
        session.refreshFromGateway(newer, ObjectKind.REPORT)
        assertEquals("已更新本机引用", session.status)
        val restored = ObjectSession(journal, "refresh").layout.objects
        assertEquals(newer, restored.getValue(live).reference)
        assertEquals(original, restored.getValue(locked).reference)
    }

    @Test fun namedCopyRetainsFocusAndSphereEvenAfterRestart() {
        val prefs = Preferences()
        val first = OfficeState(prefs.api, File("."))
        first.activate("original")
        first.focus(true)
        first.opened(OfficePage.MESSAGES)
        first.move(ObjectPose(.48f, 1.7f, -1.9f))
        first.pin(true)
        first.show(false)
        val before = prefs.values.toMap()
        assertTrue(first.copyLayout("copy"))
        assertEquals(before, prefs.values.filterKeys { it.startsWith("original_") })
        val copy = OfficeState(prefs.api, File("."))
        copy.activate("copy")
        assertTrue(copy.focused && copy.hidden && copy.pinned)
        assertEquals(first.pose, copy.pose)
        assertEquals(OfficePage.MESSAGES, copy.recent)
        copy.focus(false)
        copy.pin(false)
        copy.show(true)
        copy.activate("original")
        assertTrue(copy.focused && copy.hidden && copy.pinned)
        copy.activate("fresh")
        assertFalse(copy.focused || copy.hidden || copy.pinned)
    }

    @Test fun namedCopyExcludesLiveFollowAndReportsFailedCommit() {
        val prefs = Preferences()
        val office = OfficeState(prefs.api, File("."))
        office.activate("original")
        office.previewFollow(true)
        assertTrue(office.follow)
        assertFalse(office.copyLayout("original"))
        assertFalse(office.copyLayout(""))
        prefs.failNext = true
        assertFalse(office.copyLayout("unpublished"))
        assertTrue(office.copyLayout("saved"))
        assertEquals(setOf("focus", "orb_x", "orb_y", "orb_z", "orb_hidden", "orb_pinned", "office_recent"),
            prefs.values.keys.filter { it.startsWith("saved_") }.map { it.removePrefix("saved_") }.toSet())
        office.activate("saved")
        assertFalse(office.follow || office.focused)
    }

    @Test fun emptyInstallDoesNotWarnAndUpgradePreservesExactFields() {
        assertNull(journal.read("workspace", WorkspaceCodec::decode))
        val legacy = JSONObject(WorkspaceCodec.encode(original)).apply { remove("schema") }
        primary.values["workspace"] = legacy.toString()
        assertEquals(original, journal.read("workspace", WorkspaceCodec::decode))
        assertEquals(primary.values, local.values)
        assertTrue(reports.isEmpty())
    }

    @Test fun olderPanelFormatWithoutOptionalFieldsStillLoads() {
        val legacy = JSONObject(WorkspaceCodec.encode(original)).apply {
            for (key in listOf("schema", "workspaceName", "density", "gapHundredths", "comparisons",
                "environment", "forestPanorama")) remove(key)
            put("immersive", true)
            put("panorama", false)
        }
        val loaded = WorkspaceCodec.decode(legacy.toString())
        assertEquals(original.panels, loaded.panels)
        assertEquals(Environment.FOREST_PREVIEW, loaded.environment)
        assertFalse(loaded.panorama)
        assertEquals(WorkspacePreferences(), loaded.preferences)
    }

    @Test fun truncatedAndMissingWorkspaceRecoversAndDoesNotForgetDamagedInput() {
        val raw = WorkspaceCodec.encode(original)
        assertTrue(journal.save("workspace" to raw))
        for (broken in listOf("{", "{}", JSONObject(raw).apply { remove("panels") }.toString(),
            JSONObject(raw).put("schema", 1000).toString())) {
            primary.values["workspace"] = broken
            assertEquals(original, journal.read("workspace", WorkspaceCodec::decode))
            assertEquals(raw, primary.values["workspace"])
            assertTrue(broken in local.values.values)
        }
        primary.values.clear()
        assertEquals(original, journal.read("workspace", WorkspaceCodec::decode))
        assertEquals(5, reports.size)
    }

    @Test fun interruptedAfterPrimaryCommitDoesNotRollBackToOlderMirror() {
        val next = original.copy(primary = Panel.C, linked = false)
        primary.values["workspace"] = WorkspaceCodec.encode(next)
        local.values["workspace"] = WorkspaceCodec.encode(original)
        assertEquals(next, journal.read("workspace", WorkspaceCodec::decode))
        assertEquals(primary.values, local.values)
        assertTrue(reports.isEmpty())
    }

    @Test fun partialViewportRecoversBothDimensionsTogether() {
        val record = JSONObject(WorkspaceCodec.encode(original))
        local.values["workspace"] = record.toString()
        record.getJSONObject("panels").getJSONObject("A").remove("height")
        primary.values["workspace"] = record.toString()
        assertEquals(original, journal.read("workspace", WorkspaceCodec::decode))
        assertTrue(reports.isNotEmpty())
    }

    @Test fun corruptMirrorIsRetainedEvenWhenNoPrimaryRemains() {
        local.values["workspace"] = "broken backup"
        assertNull(journal.read("workspace", WorkspaceCodec::decode))
        assertTrue(journal.save("workspace" to WorkspaceCodec.encode(original)))
        assertTrue(local.values.any { it.key.startsWith("damaged:") && it.value == "broken backup" })
    }

    @Test fun failedCommitDoesNotLeakUncommittedStateIntoMirrorOrReadback() {
        assertTrue(journal.save("workspace" to WorkspaceCodec.encode(original)))
        primary.failNext = true
        assertFalse(journal.save("workspace" to WorkspaceCodec.encode(Workspace()), "active_workspace" to "absent"))
        assertEquals(original, journal.read("workspace", WorkspaceCodec::decode))
        assertFalse(primary.values.containsKey("active_workspace"))
        assertEquals(primary.values, local.values)
        assertTrue(reports.isNotEmpty())
    }

    @Test fun corruptOnlyCopyCannotBeLostWhenQuarantineFails() {
        primary.values["workspace"] = "private damaged content"
        local.failNext = true
        assertNull(journal.read("workspace", WorkspaceCodec::decode))
        assertFalse(journal.save("workspace" to WorkspaceCodec.encode(original)))
        assertEquals("private damaged content", primary.values["workspace"])
        assertTrue(reports.none { "private" in it })
    }

    @Test fun corruptObjectsDoNotMasqueradeAsLegacyThreeObjectLayout() {
        val base = ObjectLayout.initial()
        val clock = WidgetKind.CLOCK.create(base, "clock").copy(pinned = true)
        val layout = base.copy(objects = base.objects + ("clock" to clock),
            poses = base.poses + ("clock" to ObjectPose(.3f, 1.41f, -1.2f)))
        val json = ObjectStorage.encode(layout)
        val key = "poses_default"
        assertTrue(journal.save(key to json.toString()))
        json.remove("objects")
        primary.values[key] = json.toString()
        assertEquals(layout, journal.read(key) { ObjectStorage.decode(JSONObject(it)) })
        assertEquals(layout, ObjectStorage.decode(JSONObject(primary.values.getValue(key) as String)))
        assertTrue(reports.isNotEmpty())
    }

    @Test fun malformedObjectGraphAndUnsupportedVersionRejected() {
        val loop = ObjectLayout.initial().copy(relationships = mapOf("FOLDER" to
            ObjectRelationship("FOLDER", ObjectPose(0f, 1f, -1f), DropAction.CONTAIN)))
        val data = ObjectStorage.encode(ObjectLayout.initial())
        assertThrows(IllegalArgumentException::class.java) { ObjectStorage.decode(ObjectStorage.encode(loop)) }
        assertThrows(IllegalArgumentException::class.java) { ObjectStorage.decode(data.put("schema", 99)) }
    }

    @Test fun r2ObjectArchiveRestoresFolderAndPreviousPose() {
        val data = ObjectStorage.encode(ObjectLayout.initial())
        val legacy = JSONObject().put("poses", data.getJSONObject("poses"))
            .put("destination", "FOLDER").put("returnPose", data.getJSONObject("poses").getJSONArray("REPORT"))
        val actual = ObjectStorage.decode(legacy)
        val link = actual.relationships.getValue("REPORT")
        assertEquals("FOLDER", link.parent)
        assertEquals(ObjectKind.REPORT.initial, link.returnPose)
    }

    @Test fun importProtectsNotYetRepairedMirrorAndExistingPrimary() {
        local.values["workspace"] = WorkspaceCodec.encode(original)
        primary.values["active_workspace"] = "default"
        assertFalse(journal.canImport("workspace"))
        assertFalse(journal.canImport("active_workspace"))
        assertTrue(journal.canImport("workspace_library"))
    }

    private fun loadArchive() = journal.read("poses_default", ObjectStorage::archive, ObjectStorage.Archive::complete,
        { a, b -> a.layout == b.layout })

    @Test fun brokenUndoCanRecoverFromMirrorOnlyForTheExactCurrentLayout() {
        val base = ObjectLayout.initial()
        val changed = base.moving("BIN", ObjectPose(1f, .55f, -1.4f))
        val valid = ObjectStorage.encode(changed).put("undo", ObjectStorage.encode(base)).toString()
        val broken = ObjectStorage.encode(changed).put("undo", "{").toString()
        local.values["poses_default"] = valid
        primary.values["poses_default"] = broken
        val record = requireNotNull(loadArchive())
        assertTrue(record.complete)
        assertEquals(changed, record.layout)
        assertEquals(base, record.undo)
        assertEquals(valid, primary.values["poses_default"])
        assertTrue(broken in local.values.values)
        assertTrue(reports.isNotEmpty())
    }

    @Test fun brokenRedoNeverRollsBackNewerValidLayoutOrItsUndo() {
        val base = ObjectLayout.initial()
        val changed = base.moving("BIN", ObjectPose(1f, .55f, -1.4f))
        val broken = ObjectStorage.encode(changed).put("undo", ObjectStorage.encode(base))
            .put("redo", JSONObject()).toString()
        local.values["poses_default"] = ObjectStorage.encode(base).toString()
        primary.values["poses_default"] = broken
        val record = requireNotNull(loadArchive())
        assertFalse(record.complete)
        assertEquals(changed, record.layout)
        assertEquals(base, record.undo)
        assertNull(record.redo)
        assertTrue(local.values.any { it.key.startsWith("damaged:") && it.value == broken })
        assertTrue(reports.single().contains("部分撤销"))
    }
}
