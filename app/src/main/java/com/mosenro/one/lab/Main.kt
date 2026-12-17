package com.mosenro.one.lab

import androidx.compose.ui.unit.dp
import com.mosenro.one.lab.office.DeskPane
import com.mosenro.one.lab.office.DeskWindow
import com.mosenro.one.lab.integration.ENTERPRISE_WEB
import com.mosenro.one.lab.integration.EnterpriseWeb
import com.mosenro.one.lab.design.OfficeDesign
import com.mosenro.one.lab.design.OfficeMaterial
import com.mosenro.one.lab.design.OfficeSurface
import com.mosenro.one.lab.design.SpatialWidgets
import com.mosenro.one.lab.design.WIDGETS_ID
import com.mosenro.one.lab.showcase.SHOWCASE_DETAIL_ID
import com.mosenro.one.lab.showcase.SHOWCASE_GUIDE_ID
import com.mosenro.one.lab.showcase.SHOWCASE_STAGE
import com.mosenro.one.lab.showcase.ShowcaseDetailWindow
import com.mosenro.one.lab.showcase.ShowcaseFullStage
import com.mosenro.one.lab.showcase.ShowcaseGuideWindow
import com.mosenro.one.lab.office.ASSISTANT_MENU_ID
import com.mosenro.one.lab.office.OFFICE_ID
import com.mosenro.one.lab.office.OFFICE_STAGE
import com.mosenro.one.lab.office.AssistantMenu
import com.mosenro.one.lab.office.OfficeWindow
import com.mosenro.one.lab.office.ResearchFocus
import com.mosenro.one.lab.office.RESEARCH_FOCUS
import com.mosenro.one.lab.objects.REPORT_FOCUS
import com.mosenro.one.lab.objects.OBJECT_INSPECTOR
import com.mosenro.one.lab.objects.OBJECT_LIBRARY
import com.mosenro.one.lab.objects.OFFICIAL_CHART
import com.mosenro.one.lab.objects.OfficialResearchChart
import com.mosenro.one.lab.objects.OBJECT_DETAIL
import com.mosenro.one.lab.objects.ObjectLibrary
import com.mosenro.one.lab.objects.ObjectDetail
import com.mosenro.one.lab.objects.OBJECT_STAGE
import com.mosenro.one.lab.objects.OBJECT_STAGE_FULL
import com.mosenro.one.lab.objects.ObjectInspector
import com.mosenro.one.lab.objects.ObjectStage
import com.mosenro.one.lab.workspace.Environment
import com.mosenro.one.lab.workspace.ComparisonChart
import com.mosenro.one.lab.workspace.FOREST_STAGE
import com.mosenro.one.lab.workspace.ForestEnvironment
import com.mosenro.one.lab.workspace.INTERACTION_STAGE
import com.mosenro.one.lab.workspace.InteractionLab
import com.mosenro.one.lab.workspace.Panel
import com.mosenro.one.lab.workspace.ResearchWindow
import com.mosenro.one.lab.workspace.WorkspaceConsole
import com.mosenro.one.lab.workspace.WorkspaceHome
import com.mosenro.one.lab.workspace.WorkspaceSettings
import com.mosenro.one.lab.workspace.WorkspaceStore
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.foundation.dsl.DefaultWindowContainer
import com.pico.spatial.ui.foundation.dsl.Form
import com.pico.spatial.ui.foundation.dsl.Placement
import com.pico.spatial.ui.foundation.dsl.SpatialAppScope
import com.pico.spatial.ui.foundation.dsl.Stage
import com.pico.spatial.ui.foundation.dsl.WindowContainer
import com.pico.spatial.ui.foundation.dsl.WindowContainerSize
import com.pico.spatial.ui.platform.resize.ContainerResizeRestriction
import com.pico.spatial.ui.platform.resize.CaptionBarType

internal const val CONSOLE_ID = "WorkspaceConsole"
internal const val HOME_ID = "WorkspaceHome"
internal const val SETTINGS_ID = "WorkspaceSettings"

internal fun mainApp(scope: SpatialAppScope, store: WorkspaceStore) = with(scope) {
    DefaultWindowContainer {
        PicoTheme { WorkspaceHome(store) }
    }

    for (side in listOf(DeskPane.LEFT, DeskPane.RIGHT)) {
        WindowContainer(
            id = side.window,
            form = Form.Planar,
            defaultSize = WindowContainerSize(width = 500.dp, height = 640.dp),
            defaultResizeRestriction = ContainerResizeRestriction.NonUniformResizable,
            enableMaterialBackground = true,
            placement = {
                containers.firstOrNull { it.id == HOME_ID }?.let { center ->
                    if (side == DeskPane.LEFT) Placement.left(center, 12.dp) else Placement.right(center, 12.dp)
                } ?: Placement.none()
            },
        ) {
            store.officeBreak.Track(side.window, side.name)
            DeskWindow(store, side)
        }
    }

    WindowContainer(
        id = SHOWCASE_DETAIL_ID,
        form = Form.Planar,
        defaultSize = WindowContainerSize(width = 760.dp, height = 640.dp),
        defaultResizeRestriction = ContainerResizeRestriction.NonUniformResizable,
        enableMaterialBackground = false,
        placement = {
            containers.lastOrNull { it.id == SHOWCASE_DETAIL_ID }
                ?.let { if (store.showcase.lastPullDir == "left") Placement.left(it, 16.dp) else Placement.right(it, 16.dp) }
                ?: Placement.none()
        },
    ) {
        val kind = bundle?.getString("kind") ?: "quote"
        val itemId = bundle?.getString("id") ?: "q-btc"
        val tab = bundle?.getString("tab")
        store.officeBreak.Track(SHOWCASE_DETAIL_ID, "$kind:$itemId", bundle)
        ShowcaseDetailWindow(store, kind, itemId, tab)
    }

    WindowContainer(
        id = SHOWCASE_GUIDE_ID,
        form = Form.Planar,
        defaultSize = WindowContainerSize(width = 660.dp, height = 640.dp),
        defaultResizeRestriction = ContainerResizeRestriction.NonUniformResizable,
        enableMaterialBackground = false,
        placement = { Placement.none() },
    ) {
        store.officeBreak.Track(SHOWCASE_GUIDE_ID, "guide")
        ShowcaseGuideWindow(store)
    }

    WindowContainer(
        id = OFFICE_ID,
        form = Form.Planar,
        defaultSize = OfficeDesign.main,
        enableMaterialBackground = true,
        placement = { Placement.none() },
    ) {
        store.officeBreak.Track(OFFICE_ID, "office")
        PicoTheme { OfficeWindow(store) }
    }

    WindowContainer(
        id = RESEARCH_FOCUS, form = Form.Planar, defaultSize = OfficeDesign.research,
        enableMaterialBackground = true, placement = { Placement.none() },
    ) {
        val workspace = bundle?.getString("workspace")
        store.officeBreak.Track(RESEARCH_FOCUS, workspace, bundle)
        OfficeMaterial(store.design, OfficeSurface.RESEARCH) { ResearchFocus(store, workspace, bundle) }
    }

    WindowContainer(
        id = REPORT_FOCUS, form = Form.Planar, defaultSize = OfficeDesign.reader,
        // The report already draws an opaque, full-window reading surface.
        enableMaterialBackground = false, placement = { Placement.none() },
    ) {
        val workspace = bundle?.getString("workspace")
        val item = bundle?.getString("object")
        store.officeBreak.Track(REPORT_FOCUS, "$workspace:$item", bundle)
        PicoTheme { ObjectDetail(store, item, workspace, portrait = true) }
    }

    WindowContainer(
        id = ASSISTANT_MENU_ID,
        form = Form.Planar,
        defaultSize = OfficeDesign.small,
        enableMaterialBackground = true,
        placement = { Placement.none() },
    ) {
        store.officeBreak.Track(ASSISTANT_MENU_ID, "assistant")
        OfficeMaterial(store.design, OfficeSurface.ASSISTANT) { AssistantMenu(store) }
    }

    WindowContainer(
        id = WIDGETS_ID,
        form = Form.Planar,
        defaultSize = OfficeDesign.supporting,
        enableMaterialBackground = true,
        placement = { Placement.none() },
    ) {
        store.officeBreak.Track(WIDGETS_ID, "widgets", bundle)
        OfficeMaterial(store.design, OfficeSurface.GENERAL) {
            SpatialWidgets(store, bundle?.getBoolean("manage") == true)
        }
    }

    WindowContainer(
        id = CONSOLE_ID,
        form = Form.Planar,
        defaultSize = WindowContainerSize(width = 580.dp, height = 235.dp),
        enableMaterialBackground = true,
        placement = { containers.firstOrNull { it.id == HOME_ID }?.let { Placement.top(it, 6.dp) } ?: Placement.none() },
    ) {
        store.officeBreak.Track(CONSOLE_ID)
        PicoTheme { WorkspaceConsole(store) }
    }

    WindowContainer(
        id = SETTINGS_ID,
        form = Form.Planar,
        defaultSize = WindowContainerSize(width = 440.dp, height = 380.dp),
        enableMaterialBackground = true,
        placement = { containers.firstOrNull { it.id == HOME_ID }?.let { Placement.right(it, 12.dp) } ?: Placement.none() },
    ) {
        store.officeBreak.Track(SETTINGS_ID)
        PicoTheme { WorkspaceSettings(store) }
    }

    WindowContainer(
        id = OBJECT_INSPECTOR,
        form = Form.Planar,
        defaultSize = WindowContainerSize(width = 490.dp, height = 380.dp),
        enableMaterialBackground = true,
        placement = {
            val x = store.objects.layout.poses[store.objects.selected]?.x ?: 0f
            containers.firstOrNull { it.id == HOME_ID || it.id == OFFICE_ID }?.let {
                if (x >= 0f) Placement.left(it, 16.dp) else Placement.right(it, 16.dp)
            } ?: Placement.none()
        },
    ) {
        store.officeBreak.Track(OBJECT_INSPECTOR, "inspector", bundle)
        PicoTheme { ObjectInspector(store, bundle?.getString("fromWidgets")) }
    }

    WindowContainer(
        id = OBJECT_LIBRARY,
        form = Form.Planar,
        defaultSize = WindowContainerSize(width = 590.dp, height = 510.dp),
        enableMaterialBackground = true,
        placement = { containers.firstOrNull { it.id == HOME_ID }?.let { Placement.right(it, 20.dp) } ?: Placement.none() },
    ) {
        store.officeBreak.Track(OBJECT_LIBRARY, "library")
        PicoTheme { ObjectLibrary(store) }
    }
    WindowContainer(
        id = OBJECT_DETAIL,
        form = Form.Planar,
        defaultSize = OfficeDesign.supporting,
        enableMaterialBackground = true,
        // Use the focused system position for the first reader. Only subsequent independent
        // readers are placed side by side, never chained beneath the current window.
        placement = { containers.lastOrNull { it.id == OBJECT_DETAIL }
            ?.let { Placement.right(it, 16.dp) } ?: Placement.none() },
    ) {
        store.officeBreak.Track(OBJECT_DETAIL, "${bundle?.getString("workspace")}:${bundle?.getString("object")}", bundle)
        PicoTheme { ObjectDetail(store, bundle?.getString("object"), bundle?.getString("workspace")) }
    }

    WindowContainer(
        id = OFFICIAL_CHART,
        form = Form.Planar,
        defaultSize = OfficeDesign.chartWindow,
        enableMaterialBackground = true,
        placement = {
            store.desk.chartPlacement.current?.let { anchor ->
                containers.singleOrNull { it.id == OBJECT_DETAIL && it.tag == anchor.tag }?.let { detail ->
                    if (anchor.left) Placement.left(detail, 12.dp) else Placement.right(detail, 12.dp)
                }
            } ?: Placement.none()
        },
    ) {
        store.officeBreak.Track(OFFICIAL_CHART, "${bundle?.getString("workspace")}:${bundle?.getString("object")}", bundle)
        OfficialResearchChart(store, bundle?.getString("object"), bundle?.getString("workspace"), bundle?.getBoolean("startsLeft") == true)
    }

    WindowContainer(
        id = ENTERPRISE_WEB,
        form = Form.Planar,
        defaultSize = WindowContainerSize(width = 650.dp, height = 500.dp),
        placement = {
            containers.lastOrNull { it.id == ENTERPRISE_WEB }?.let { Placement.bottom(it, 12.dp) }
                ?: containers.lastOrNull { it.id == OBJECT_LIBRARY }?.let { Placement.left(it, 12.dp) }
                ?: Placement.none()
        },
    ) {
        store.officeBreak.Track(ENTERPRISE_WEB,
            "${bundle?.getString("workspace")}:${bundle?.getString("issuer")}:${bundle?.getString("module")}", bundle)
        PicoTheme { EnterpriseWeb(store, bundle?.getString("issuer"), bundle?.getString("module"), bundle?.getString("workspace")) }
    }

    Panel.entries.forEach { panel ->
        WindowContainer(
            id = panel.id,
            form = Form.Planar,
            defaultSize = WindowContainerSize(width = panel.width.dp, height = panel.height.dp),
            defaultCaptionBarType = CaptionBarType.Default,
            defaultResizeRestriction = ContainerResizeRestriction.NonUniformResizable,
            placement = {
                val home = containers.firstOrNull { it.id == HOME_ID }
                val chart = containers.firstOrNull { it.id == Panel.B.id && it.tag == Panel.B.name }
                val gap = (store.state.preferences.gapHundredths / 100f).dp
                when (panel) {
                    Panel.A -> (chart ?: home)?.let { Placement.left(it, gap) }
                    Panel.B -> containers.lastOrNull { it.id == Panel.B.id }?.let { Placement.bottom(it, gap) }
                        ?: home?.let { Placement.bottom(it, 6.dp) }
                    Panel.C -> (if (store.state.relatedNearConsole) home else chart ?: home)
                        ?.let { Placement.right(it, gap) }
                } ?: Placement.none()
            },
        ) {
            val comparisonTag = bundle?.getString("comparison")
            PicoTheme {
                if (panel == Panel.B && comparisonTag != null) ComparisonChart(comparisonTag, store)
                else ResearchWindow(panel, store)
            }
        }
    }

    Stage(id = SHOWCASE_STAGE) {
        PicoTheme { ShowcaseFullStage(store) }
    }
    Stage(id = com.mosenro.one.lab.office.OFFICE_FOREST_STAGE) {
        PicoTheme { ObjectStage(store, Environment.OFFICE_FOREST) }
    }
    Stage(id = OFFICE_STAGE) {
        PicoTheme { ObjectStage(store, Environment.OFFICE_MIXED) }
    }
    Stage(id = FOREST_STAGE) {
        PicoTheme { ForestEnvironment(store) }
    }
    Stage(id = INTERACTION_STAGE) {
        PicoTheme { InteractionLab(store) }
    }
    Stage(id = OBJECT_STAGE) {
        PicoTheme { ObjectStage(store, Environment.OBJECTS_MIXED) }
    }
    Stage(id = OBJECT_STAGE_FULL) {
        PicoTheme { ObjectStage(store, Environment.OBJECTS_FULL) }
    }
}
