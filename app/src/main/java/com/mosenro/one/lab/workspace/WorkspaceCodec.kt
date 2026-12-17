package com.mosenro.one.lab.workspace

import androidx.compose.ui.unit.IntSize
import org.json.JSONObject

/** Shared codec for local recovery and the explicitly allowlisted portable copy. */
internal object WorkspaceCodec {
    fun key(id: String) = if (id == "default") "workspace" else "workspace_$id"

    fun libraryJson(workspaces: List<NamedWorkspace>): String = JSONObject().apply {
        workspaces.forEach { put(it.id, it.name) }
    }.toString()

    fun library(raw: String): List<NamedWorkspace> {
        val data = JSONObject(raw)
        return data.keys().asSequence().map { id ->
            require(validId(id))
            NamedWorkspace(id, requireNotNull(WorkspacePreferences.validName(data.getString(id))))
        }.toList()
    }

    fun validId(id: String) = id == "default" || runCatching {
        java.util.UUID.fromString(id).toString() == id
    }.getOrDefault(false)

    fun encode(next: Workspace): String {
        val panels = JSONObject()
        next.panels.forEach { (panel, memory) ->
            panels.put(panel.name, JSONObject()
                .put("open", memory.open)
                .put("minimized", memory.minimized)
                .put("research", encodeResearch(memory.research))
                .put("width", memory.viewport?.width ?: 0)
                .put("height", memory.viewport?.height ?: 0))
        }
        val comparisons = JSONObject()
        next.comparisons.forEach { item ->
            comparisons.put(item.tag, encodeResearch(item.research).put("number", item.number))
        }
        return JSONObject()
            .put("schema", 1)
            .put("primary", next.primary.name)
            .put("linked", next.linked)
            .put("environment", next.environment.name)
            .put("forestPanorama", next.panorama)
            .put("relatedNearConsole", next.relatedNearConsole)
            .put("workspaceName", next.preferences.name)
            .put("gapHundredths", next.preferences.gapHundredths)
            .put("shared", encodeResearch(next.shared))
            .put("panels", panels)
            .put("comparisons", comparisons)
            .put("density", next.density.name)
            .toString()
    }

    fun decode(raw: String): Workspace {
        val json = JSONObject(raw)
        // Initial PICO builds had neither a schema nor named workspaces.
        if (json.has("schema")) {
            require(json.getInt("schema") == 1)
            require(listOf("environment", "workspaceName", "gapHundredths", "comparisons", "density",
                "forestPanorama", "relatedNearConsole")
                .all(json::has))
        }
        val panels = json.getJSONObject("panels")
        val comparisons = if (json.has("comparisons")) json.getJSONObject("comparisons") else JSONObject()
        val name = if (json.has("workspaceName")) requireNotNull(WorkspacePreferences.validName(
            json.getString("workspaceName"))) else WorkspacePreferences.DEFAULT_NAME
        val gap = if (json.has("gapHundredths")) json.getInt("gapHundredths") else WorkspacePreferences.DEFAULT_GAP
        require(gap in 0..WorkspacePreferences.MAX_GAP)
        return Workspace(
            primary = Panel.valueOf(json.getString("primary")),
            linked = json.getBoolean("linked"),
            environment = if (json.has("environment")) Environment.valueOf(json.getString("environment"))
                else if (json.optBoolean("immersive")) Environment.FOREST_PREVIEW else Environment.SYSTEM,
            panorama = json.optBoolean("forestPanorama", json.optBoolean("panorama", true)),
            relatedNearConsole = json.optBoolean("relatedNearConsole"),
            preferences = WorkspacePreferences(name, gap),
            shared = decodeResearch(json.getJSONObject("shared")),
            comparisons = comparisons.keys().asSequence().map { tag ->
                val item = comparisons.getJSONObject(tag)
                val number = item.getInt("number")
                require(number > 0 && tag.isNotBlank())
                Comparison(tag, number, decodeResearch(item))
            }.sortedBy(Comparison::number).toList(),
            density = if (json.has("density")) InformationDensity.valueOf(json.getString("density"))
                else InformationDensity.AUTO,
            panels = Panel.entries.associateWith { panel ->
                val memory = panels.getJSONObject(panel.name)
                val width = if (json.has("schema")) memory.getInt("width") else memory.optInt("width")
                val height = if (json.has("schema")) memory.getInt("height") else memory.optInt("height")
                if (json.has("schema")) {
                    require(width > 0 && height > 0 || width == 0 && height == 0)
                    require(memory.has("minimized"))
                }
                val open = memory.getBoolean("open")
                PanelMemory(
                    open = open,
                    minimized = open && memory.optBoolean("minimized"),
                    viewport = if (width > 0 && height > 0) IntSize(width, height) else null,
                    research = decodeResearch(memory.getJSONObject("research")),
                )
            },
        )
    }

    private fun encodeResearch(value: Research) = JSONObject()
        .put("subject", value.subject.name)
        .put("period", value.period.name)

    private fun decodeResearch(value: JSONObject) = Research(
        Subject.valueOf(value.getString("subject")), Period.valueOf(value.getString("period")),
    )
}
