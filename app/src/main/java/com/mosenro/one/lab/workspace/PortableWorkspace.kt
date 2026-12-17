package com.mosenro.one.lab.workspace

import com.mosenro.one.lab.objects.ObjectStorage
import com.mosenro.one.lab.objects.ObjectKind
import com.mosenro.one.lab.objects.Provenance
import org.json.JSONArray
import org.json.JSONObject

/** The sole portable format. Decode then encode on BOTH sides of the transfer.
 * Neither the live preference files nor an unfiltered JSON object cross the boundary. */
internal object PortableWorkspace {
    private val sourceTag = Regex("source:[a-f0-9]{64}")
    private val id = Regex("[A-Za-z0-9][A-Za-z0-9._-]*")
    private const val OFFICE = "mos_one_office"
    private const val ENTERPRISE = "mos_one_enterprise"
    private const val DESIGN = "mos_one_design"
    private const val PANORAMA = "office_panorama"
    val files = listOf(WINDOWS_FILE, OBJECTS_FILE, OFFICE, ENTERPRISE, DESIGN, PANORAMA)

    fun sourceId(issuer: String): String =
        if (sourceTag.matches(issuer)) issuer else "source:" + digest(issuer)

    /** Call only after independent, successful authentication, never on URL entry. */
    fun bind(marks: Set<String>, issuer: String): Set<String> {
        if (marks.none { it.startsWith("source:") }) return marks
        val target = sourceId(issuer) + "|"
        return marks.mapTo(linkedSetOf()) {
            if (it.startsWith(target)) issuer + "|" + it.removePrefix(target) else it
        }
    }

    private fun marks(values: Any?, events: Boolean): Set<String> {
        val entries = when (values) {
            is Set<*> -> values.filterIsInstance<String>()
            is JSONArray -> List(values.length()) { values.getString(it) }
            else -> emptyList()
        }
        return entries.mapNotNullTo(linkedSetOf()) { item ->
            val parts = item.split('|')
            if (events) {
                if (parts.size != 4 || parts.last() !in setOf("read", "later")) return@mapNotNullTo null
            } else if (parts.size != 2) return@mapNotNullTo null
            if (parts.first().isBlank() || !parts.drop(1).all(id::matches)) return@mapNotNullTo null
            sourceId(parts.first()) + "|" + item.substringAfter('|')
        }
    }

    private fun portableObjects(raw: String): String {
        val layout = ObjectStorage.decode(JSONObject(raw))
        val safe = layout.copy(objects = layout.objects.mapValues { (_, item) ->
            val ref = item.reference
            if (ref.issuer == null && ref.provenance != Provenance.AUTHORIZED) item
            else {
                require(listOf(ref.module, ref.id, ref.version).all(id::matches))
                val label = if (item.kind == ObjectKind.REPORT) "报告" else item.kind.title
                item.copy(title = "$label · ${ref.id} · v${ref.version}",
                    reference = ref.copy(updatedAt = null, issuer = ref.issuer?.let(::sourceId)))
            }
        })
        // Undo and redo are local editing history and may contain stale titles.
        return ObjectStorage.encode(safe).toString()
    }

    fun encode(input: Map<String, Map<String, *>>): String {
        val document = JSONObject().put("format", 1)
        for ((file, values) in project(input)) {
            val entries = JSONObject()
            for ((key, value) in values) entries.put(key, if (value is Set<*>) JSONArray(value.toList()) else value)
            document.put(file, entries)
        }
        val payload = document.toString()
        return JSONObject().put("payload", payload).put("sha256", digest(payload)).toString()
    }

    fun decode(raw: String): Map<String, Map<String, Any>> {
        val envelope = JSONObject(raw)
        val payload = envelope.getString("payload")
        require(envelope.getString("sha256") == digest(payload))
        val document = JSONObject(payload)
        require(document.getInt("format") == 1)
        return project(files.associateWith { file ->
            // The original v1 envelope predates per-workspace backgrounds.
            if (file == PANORAMA && !document.has(file)) return@associateWith emptyMap<String, Any>()
            val section = document.getJSONObject(file)
            section.keys().asSequence().associateWith { key -> section.get(key) }
        })
    }

    private fun project(input: Map<String, Map<String, *>>): Map<String, Map<String, Any>> {
        val result = files.associateWith { mutableMapOf<String, Any>() }
        val windows = input[WINDOWS_FILE].orEmpty()
        val output = result.getValue(WINDOWS_FILE)
        val names = mutableMapOf("default" to WorkspacePreferences.DEFAULT_NAME)
        (windows["workspace_library"] as? String)?.let { library ->
            WorkspaceCodec.library(library).forEach { names[it.id] = it.name }
        }
        for ((key, raw) in windows) {
            val workspace = when {
                key == "workspace" -> "default"
                key.startsWith("workspace_") -> key.removePrefix("workspace_")
                else -> continue
            }
            if (!WorkspaceCodec.validId(workspace)) continue
            val state = WorkspaceCodec.decode(raw as String)
            output[WorkspaceCodec.key(workspace)] = WorkspaceCodec.encode(state)
            names[workspace] = state.preferences.name
        }
        output["workspace_library"] = WorkspaceCodec.libraryJson(names.map { NamedWorkspace(it.key, it.value) })
        output["active_workspace"] = (windows["active_workspace"] as? String)?.takeIf { it in names } ?: "default"
        val office = input[OFFICE].orEmpty()
        val design = input[DESIGN].orEmpty()
        val panorama = input[PANORAMA].orEmpty()
        val backgrounds = result.getValue(PANORAMA)
        val appearance = result.getValue(DESIGN)
        val position = result.getValue(OFFICE)
        for (key in listOf("global", "GENERAL", "REPORT", "RESEARCH", "ASSISTANT")) {
            (design[key] as? String)?.takeIf { it in setOf("AUTO", "LIGHT", "DARK", "HOLOGRAPHIC") }
                ?.let { appearance[key] = it }
        }
        (design["red_for_gains"] as? Boolean)?.let { appearance["red_for_gains"] = it }
        for (workspace in names.keys) {
            // Only names of bundled images and the saved direction of each image. Never a URI or image data.
            val image = "image.$workspace"
            for (backdrop in OfficeBackdrop.entries) {
                if (panorama[image] == backdrop.name) backgrounds[image] = backdrop.name
                val angle = "$image.${backdrop.name}.angle"
                (panorama[angle] as? Int)?.takeIf { it in 0..359 }?.let { backgrounds[angle] = it }
            }
            val objects = "poses_$workspace"
            (input[OBJECTS_FILE]?.get(objects) as? String)?.let {
                result.getValue(OBJECTS_FILE)[objects] = portableObjects(it)
            }
            val height = "desk_cm_$workspace"
            (design[height] as? Int)?.let { appearance[height] = it }
            for (suffix in listOf("orb_x", "orb_y", "orb_z", "orb_hidden", "orb_pinned", "focus", "office_recent")) {
                val key = "${workspace}_$suffix"
                val value = office[key]
                when {
                    suffix == "office_recent" && value is String && value in setOf(
                        "RC", "DATA", "REPORTS", "TASKS", "FILES", "MESSAGES", "CONNECTION") -> position[key] = value
                    suffix in setOf("orb_x", "orb_y", "orb_z") && value is Number &&
                        value.toFloat().isFinite() -> position[key] = value.toFloat()
                    suffix in setOf("orb_hidden", "orb_pinned", "focus") && value is Boolean -> position[key] = value
                }
            }
        }
        position["task_favorites"] = marks(office["task_favorites"], events = false)
        result.getValue(ENTERPRISE)["events"] = marks(input[ENTERPRISE]?.get("events"), events = true)
        return result
    }
}
