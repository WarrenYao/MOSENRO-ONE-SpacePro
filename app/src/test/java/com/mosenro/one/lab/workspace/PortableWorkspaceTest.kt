package com.mosenro.one.lab.workspace

import com.mosenro.one.lab.objects.*
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class PortableWorkspaceTest {
    private val approved = "https://official.example:9443"
    private val other = "https://other.example"
    private val personal = Workspace(preferences = WorkspacePreferences("我的桌面", 1725))
    private val session = "83d6f4e9-139a-4cae-9d9f-8ac1ccf02738"

    private fun fixture(): Map<String, Map<String, *>> {
        val base = ObjectLayout.initial()
        val report = SpatialObject("test", ObjectKind.REPORT, "sensitive research",
            ResourceRef("research", "id-10", "8", Provenance.AUTHORIZED, "private-timestamp", approved))
        val added = base.copy(objects = base.objects + ("test" to report),
            poses = base.poses + ("test" to ObjectPose(.3f, 1.6f, -1.3f)))
        val contained = requireNotNull(ObjectRules.batch(added, listOf("test"), "FOLDER") { error("unexpected") })
        val raw = ObjectStorage.encode(contained).put("undo", ObjectStorage.encode(added))
            .put("unknown", "sensitive extension")
        return mapOf(
            WINDOWS_FILE to mapOf("workspace_$session" to WorkspaceCodec.encode(personal),
                "active_workspace" to session, "system" to "private Endpoint"),
            OBJECTS_FILE to mapOf("poses_$session" to raw.toString()),
            "mos_one_office" to mapOf("task_favorites" to setOf("$approved|task-11"),
                "${session}_orb_x" to -.44f, "${session}_focus" to true, "notes" to "private draft"),
            "mos_one_design" to mapOf("desk_cm_$session" to 98, "global" to "DARK", "extra" to "private key"),
            "mos_one_enterprise" to mapOf("events" to setOf("$approved|office|id-7|later", "$other|reports|id-8|read"),
                "endpoint" to approved, "credential" to "private credential", "profile" to "privateProfile"),
            "mos_one_object_layout_local_copy" to mapOf("damaged:test" to "private raw bytes"),
        )
    }

    @Test fun onlyAllowlistedLayoutAndReferencesAreInBackup() {
        val encoded = PortableWorkspace.encode(fixture())
        for (forbidden in listOf("sensitive", "private", "official.example", "other.example", "https",
            "credential", "endpoint", "undo", "profile", "damaged")) assertFalse(forbidden, forbidden in encoded)
        val restored = PortableWorkspace.decode(encoded)
        assertEquals(session, restored.getValue(WINDOWS_FILE)["active_workspace"])
        assertEquals(personal, WorkspaceCodec.decode(restored.getValue(WINDOWS_FILE)["workspace_$session"] as String))
        assertEquals(-.44f, restored.getValue("mos_one_office")["${session}_orb_x"])
        assertEquals(true, restored.getValue("mos_one_office")["${session}_focus"])
        assertEquals(98, restored.getValue("mos_one_design")["desk_cm_$session"])
        val layout = ObjectStorage.decode(JSONObject(restored.getValue(OBJECTS_FILE)["poses_$session"] as String))
        assertEquals("FOLDER", layout.relationships.getValue("test").parent)
        assertEquals("报告 · id-10 · v8", layout.objects.getValue("test").title)
        assertEquals(ResourceRef("research", "id-10", "8", Provenance.AUTHORIZED,
            issuer = PortableWorkspace.sourceId(approved)), layout.objects.getValue("test").reference)
        assertEquals(ObjectPose(.3f, 1.6f, -1.3f), layout.poses["test"])
    }

    @Test fun importedMarksBindOnlyTheSameAuthenticatedOriginAndSurviveAnotherTransfer() {
        val first = PortableWorkspace.decode(PortableWorkspace.encode(fixture()))
        val second = PortableWorkspace.decode(PortableWorkspace.encode(first))
        val marks = (second.getValue("mos_one_enterprise").getValue("events") as Set<*>).filterIsInstance<String>().toSet()
        assertEquals(2, marks.size)
        val rebound = PortableWorkspace.bind(marks, approved)
        assertTrue("$approved|office|id-7|later" in rebound)
        assertFalse("$approved|reports|id-8|read" in rebound)
        assertTrue("${PortableWorkspace.sourceId(other)}|reports|id-8|read" in rebound)
        val favorite = (second.getValue("mos_one_office").getValue("task_favorites") as Set<*>)
        assertEquals(setOf("${PortableWorkspace.sourceId(approved)}|task-11"), favorite)
    }

    @Test fun backupDoesNotTruncateMessageOrFavoriteHistory() {
        val many = fixture() + mapOf(
            "mos_one_enterprise" to mapOf("events" to (1..508).map { "$approved|b|event-$it|read" }.toSet()),
            "mos_one_office" to mapOf("task_favorites" to (1..206).map { "$approved|task-$it" }.toSet()),
        )
        val restored = PortableWorkspace.decode(PortableWorkspace.encode(many))
        assertEquals(508, (restored.getValue("mos_one_enterprise").getValue("events") as Set<*>).size)
        assertEquals(206, (restored.getValue("mos_one_office").getValue("task_favorites") as Set<*>).size)
    }

    @Test fun onlyBundledWorkspacePanoramasAndTheirIntegerDirectionsSurviveTransfer() {
        val accepted = mapOf("image.$session" to "STUDIO", "image.$session.STUDIO.angle" to 330,
            "image.$session.FOREST.angle" to 0)
        val excluded = mapOf("image.default" to "file:///private.jpg", "image.default.STUDIO.angle" to 360,
            "image.default.FOREST.angle" to "90", "image.private.STUDIO.angle" to 55,
            "image.$session.external.angle" to 30, "bytes" to "private image")
        val encoded = PortableWorkspace.encode(fixture() + ("office_panorama" to (accepted + excluded)))
        assertFalse(encoded.contains("private"))
        assertEquals(accepted, PortableWorkspace.decode(encoded).getValue("office_panorama"))
    }

    @Test fun prePanoramaV1StillRestoresAndMissingRequiredSectionsStillFail() {
        val contents = JSONObject(JSONObject(PortableWorkspace.encode(fixture())).getString("payload"))
        fun transfer() = contents.toString().let { body ->
            JSONObject().put("payload", body).put("sha256", digest(body)).toString()
        }
        contents.remove("office_panorama")
        val restored = PortableWorkspace.decode(transfer())
        assertTrue(restored.getValue("office_panorama").isEmpty())
        assertEquals(session, restored.getValue(WINDOWS_FILE)["active_workspace"])
        contents.remove(WINDOWS_FILE)
        assertThrows(org.json.JSONException::class.java) { PortableWorkspace.decode(transfer()) }
    }

    @Test fun malformedOrCorruptedTransferCannotBeApplied() {
        val envelope = JSONObject(PortableWorkspace.encode(fixture()))
        val changed = envelope.put("payload", envelope.getString("payload").replace("1725", "1721"))
        assertThrows(IllegalArgumentException::class.java) { PortableWorkspace.decode(changed.toString()) }
        assertThrows(org.json.JSONException::class.java) { PortableWorkspace.decode("{") }
    }

    @Test fun manifestAndBothAndroidRuleFormatsOnlyAdmitTheStagedFile() {
        val main = listOf(File("src/main"), File("app/src/main")).first { it.isDirectory }
        val parser = DocumentBuilderFactory.newInstance().newDocumentBuilder()
        val app = parser.parse(File(main, "AndroidManifest.xml")).getElementsByTagName("application").item(0)
        assertEquals("true", app.attributes.getNamedItem("android:fullBackupOnly").nodeValue)
        assertEquals(".workspace.WorkspaceBackup", app.attributes.getNamedItem("android:backupAgent").nodeValue)
        assertEquals("@xml/backup_rules", app.attributes.getNamedItem("android:fullBackupContent").nodeValue)
        assertEquals("@xml/data_extraction_rules", app.attributes.getNamedItem("android:dataExtractionRules").nodeValue)
        fun verify(name: String, categories: Set<String>) {
            val document = parser.parse(File(main, "res/xml/$name.xml"))
            val includes = document.getElementsByTagName("include")
            assertEquals(categories.size, includes.length)
            assertEquals(categories, (0 until includes.length).map { i ->
                val entry = includes.item(i)
                assertEquals("file", entry.attributes.getNamedItem("domain").nodeValue)
                assertEquals("workspace-transfer-v1.json", entry.attributes.getNamedItem("path").nodeValue)
                val parent = entry.parentNode
                if (parent.nodeName == "cloud-backup")
                    assertEquals("true", parent.attributes.getNamedItem("disableIfNoEncryptionCapabilities").nodeValue)
                if (parent.nodeName == "full-backup-content")
                    assertEquals("clientSideEncryption", entry.attributes.getNamedItem("requireFlags").nodeValue)
                parent.nodeName
            }.toSet())
        }
        verify("backup_rules", setOf("full-backup-content"))
        verify("data_extraction_rules", setOf("cloud-backup", "device-transfer"))
    }
}
