package com.mosenro.one.lab.workspace

import android.content.Context
import com.mosenro.one.lab.design.OfficeDesignSettings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.IntSize
import com.mosenro.one.lab.integration.EnterpriseSession
import com.mosenro.one.lab.office.OfficeState
import com.mosenro.one.lab.integration.ReadonlyCache
import com.mosenro.one.lab.objects.ObjectRuntime
import com.mosenro.one.lab.objects.ObjectSession
import java.util.UUID

internal enum class Panel(val id: String, val title: String, val width: Int, val height: Int) {
    A("ResearchObjects", "Research objects", 316, 350),
    B("ResearchChart", "Research chart", 510, 350),
    C("RelatedInformation", "Related information", 328, 350),
}

internal enum class Subject(val label: String, val category: String, val related: String, val baseline: Int) {
    ORION("Orion", "Infrastructure", "Network capacity and delivery milestones", 74),
    CEDAR("Cedar", "Clean energy", "Generation mix and storage demand", 118),
    DELTA("Delta", "Mobility", "Fleet utilization and regional expansion", 53),
}

internal enum class Period(val label: String, val days: Int) {
    MONTH("30D", 30),
    QUARTER("90D", 90),
    YEAR("1Y", 365),
}

internal data class Research(val subject: Subject = Subject.ORION, val period: Period = Period.MONTH)

internal enum class InformationDensity(val title: String) {
    AUTO("自动"), COMPACT("锁定紧凑"), COMFORTABLE("锁定舒展");

    fun compact(widthDp: Float) = when (this) {
        AUTO -> widthDp in 1f..<380f
        COMPACT -> true
        COMFORTABLE -> false
    }
}

internal data class Comparison(val tag: String, val number: Int, val research: Research)
internal data class NamedWorkspace(val id: String, val name: String)

internal enum class Environment { SYSTEM, FOREST_PREVIEW, INTERACTION_LAB, OBJECTS_MIXED, OBJECTS_FULL, OFFICE_MIXED, OFFICE_FOREST }

internal val Environment.isOffice get() = this == Environment.OFFICE_MIXED || this == Environment.OFFICE_FOREST

internal data class PanelMemory(
    val open: Boolean = false,
    val minimized: Boolean = false,
    val viewport: IntSize? = null,
    val research: Research = Research(),
)

internal data class Workspace(
    val primary: Panel = Panel.B,
    val linked: Boolean = true,
    val environment: Environment = Environment.SYSTEM,
    val panorama: Boolean = true,
    val relatedNearConsole: Boolean = false,
    val preferences: WorkspacePreferences = WorkspacePreferences(),
    val shared: Research = Research(),
    val panels: Map<Panel, PanelMemory> = Panel.entries.associateWith { PanelMemory() },
    val comparisons: List<Comparison> = emptyList(),
    val density: InformationDensity = InformationDensity.AUTO,
) {
    fun research(panel: Panel) = if (linked) shared else panels.getValue(panel).research
}

internal class WorkspaceStore(private val context: Context) {
    var storageNotice by mutableStateOf<String?>(null)
        private set

    private fun notice(message: String) { storageNotice = message }
    private val preferences = LayoutJournal.open(context, WINDOWS_FILE, ::notice)
    private val posePreferences = LayoutJournal.open(context, OBJECTS_FILE, ::notice)
    init {
        WorkspaceBackup.restorePending(context, mapOf(WINDOWS_FILE to preferences, OBJECTS_FILE to posePreferences), ::notice)
    }
    var workspaces by mutableStateOf(loadLibrary())
        private set
    var workspaceId by mutableStateOf(preferences.read("active_workspace") { id ->
        require(workspaces.any { it.id == id })
        id
    } ?: "default")
        private set
    var state by mutableStateOf(load(workspaceId))
        private set

    var mounted by mutableStateOf(setOf<Panel>())
        private set
    val desk = com.mosenro.one.lab.office.WorkDesk(context, workspaceId, ::notice)
    val officeBreak = OfficeBreak()
    var started = false
    val readonly = ReadonlyCache()
    val enterprise = EnterpriseSession(context, readonly)
    val design = OfficeDesignSettings(context)
    val showcase = com.mosenro.one.lab.showcase.ShowcaseState(context)
    val office = OfficeState(context).apply { activate(workspaceId) }
    private fun objectSession(workspace: String): ObjectSession =
        ObjectSession(posePreferences, workspace) { owner, id ->
            if (workspaceId == workspace && objects === owner) desk.reveal(id)
        }

    var objects by mutableStateOf(objectSession(workspaceId))
        private set
    var objectRuntime by mutableStateOf<ObjectRuntime?>(null)
    var mountedComparisons by mutableStateOf(emptySet<String>())
        private set
    var activeEnvironment by mutableStateOf(Environment.SYSTEM)
    val stageVisible get() = activeEnvironment != Environment.SYSTEM
    var arranging by mutableStateOf(false)

    fun mount(panel: Panel) {
        mounted = mounted + panel
    }

    fun unmount(panel: Panel) {
        mounted = mounted - panel
    }

    fun research(panel: Panel, value: Research) {
        if (state.linked) save(state.copy(shared = value))
        else updatePanel(panel) { it.copy(research = value) }
    }

    fun toggleLink() {
        if (state.linked) {
            save(state.copy(linked = false, panels = state.panels.mapValues { (_, value) ->
                value.copy(research = state.shared)
            }))
        } else {
            save(state.copy(linked = true, shared = state.research(Panel.A)))
        }
    }

    fun primary(panel: Panel) = save(state.copy(primary = panel))

    fun environment(value: Environment) = save(state.copy(environment = value))

    fun togglePanorama() = save(state.copy(panorama = !state.panorama))

    fun placeRelated(nearConsole: Boolean) = save(state.copy(relatedNearConsole = nearConsole))

    fun workspacePreferences(value: WorkspacePreferences): Boolean {
        if (workspaces.any { it.id != workspaceId && it.name == value.name }) return false
        return save(state.copy(preferences = value), requirePersisted = true)
    }

    fun density(value: InformationDensity) = save(state.copy(density = value))

    fun comparison(): Comparison? {
        val number = (state.comparisons.maxOfOrNull { it.number } ?: 0) + 1
        val item = Comparison(UUID.randomUUID().toString(), number, state.research(Panel.B))
        return item.takeIf { save(state.copy(comparisons = state.comparisons + item), requirePersisted = true) }
    }

    fun comparison(tag: String, research: Research) = save(state.copy(comparisons = state.comparisons.map {
        if (it.tag == tag) it.copy(research = research) else it
    }))

    fun closeComparison(tag: String) = save(state.copy(comparisons = state.comparisons.filterNot { it.tag == tag }))

    fun mountComparison(tag: String) { mountedComparisons = mountedComparisons + tag }

    fun unmountComparison(tag: String) { mountedComparisons = mountedComparisons - tag }

    fun createWorkspace(value: String, copy: Boolean): NamedWorkspace? {
        val name = WorkspacePreferences.validName(value) ?: return null
        if (workspaces.any { it.name == name }) return null
        val workspace = NamedWorkspace(UUID.randomUUID().toString(), name)
        val initial = if (copy) state else Workspace()
        val snapshot = initial.copy(preferences = initial.preferences.copy(name = name))
        if (copy) {
            if (!posePreferences.save("poses_${workspace.id}" to objects.savedSnapshot())) return null
            if (!office.copyLayout(workspace.id)) return null
        }
        val next = workspaces + workspace
        if (!preferences.save(WorkspaceCodec.key(workspace.id) to WorkspaceCodec.encode(snapshot),
                "workspace_library" to WorkspaceCodec.libraryJson(next))) return null
        workspaces = next
        return workspace
    }

    fun activate(workspace: NamedWorkspace): Boolean {
        if (officeBreak.active || officeBreak.requested) return false
        if (workspaces.none { it.id == workspace.id }) return false
        val loaded = load(workspace.id)
        if (!preferences.save("active_workspace" to workspace.id)) return false
        workspaceId = workspace.id
        desk.activate(workspaceId)
        office.activate(workspaceId)
        readonly.clear()
        objects = objectSession(workspaceId)
        state = loaded
        return true
    }

    fun opening(panel: Panel) = updatePanel(panel) { it.copy(open = true, minimized = false) }

    fun closing(panel: Panel) = updatePanel(panel) { it.copy(open = false, minimized = false) }

    fun minimized(panel: Panel) = updatePanel(panel) { it.copy(minimized = true) }

    fun viewport(panel: Panel, size: IntSize) {
        if (size.width > 0 && size.height > 0) updatePanel(panel) { it.copy(viewport = size) }
    }

    private fun updatePanel(panel: Panel, transform: (PanelMemory) -> PanelMemory) {
        save(state.copy(panels = state.panels + (panel to transform(state.panels.getValue(panel)))))
    }

    private fun save(next: Workspace, requirePersisted: Boolean = false): Boolean {
        if (next == state && !requirePersisted) return true
        val library = workspaces.map { if (it.id == workspaceId) it.copy(name = next.preferences.name) else it }
        val item = WorkspaceCodec.key(workspaceId) to WorkspaceCodec.encode(next)
        val persisted = if (library != workspaces) {
            preferences.save(item, "workspace_library" to WorkspaceCodec.libraryJson(library))
        } else preferences.save(item)
        if (persisted) workspaces = library
        else if (requirePersisted) return false
        state = next
        return persisted
    }

    private fun load(id: String): Workspace {
        val key = WorkspaceCodec.key(id)
        preferences.read(key, WorkspaceCodec::decode)?.let { return it }
        if (id != "default" && key !in preferences.keys()) {
            notice("命名布局缺少窗口记录，已保留原名称和独立对象。")
        }
        val name = workspaces.firstOrNull { it.id == id }?.name ?: WorkspacePreferences.DEFAULT_NAME
        return Workspace(preferences = WorkspacePreferences(name))
    }

    private fun loadLibrary(): List<NamedWorkspace> {
        val entries = preferences.read("workspace_library", WorkspaceCodec::library).orEmpty()
        val default = preferences.read("workspace", WorkspaceCodec::decode)
        val initial = NamedWorkspace("default", default?.preferences?.name
            ?: entries.firstOrNull { it.id == "default" }?.name ?: WorkspacePreferences.DEFAULT_NAME)
        val known = listOf(initial) + entries.filterNot { it.id == "default" }
        // Named layouts survive an incomplete legacy library even on the very first upgrade.
        val recovered = preferences.keys().filter { it.startsWith("workspace_") }
            .map { it.removePrefix("workspace_") }
            .filter { id -> WorkspaceCodec.validId(id) && known.none { it.id == id } }
            .mapNotNull { id ->
                preferences.read(WorkspaceCodec.key(id), WorkspaceCodec::decode)?.let {
                    NamedWorkspace(id, it.preferences.name)
                }
            }
        if (recovered.isNotEmpty()) notice("已从本机布局重建工作区目录，请核对。")
        return known + recovered
    }
}
