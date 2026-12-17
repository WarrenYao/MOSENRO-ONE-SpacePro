package com.mosenro.one.lab.office

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import com.mosenro.one.lab.design.OfficeDesign
import com.mosenro.one.lab.integration.CurveReader
import com.mosenro.one.lab.integration.OfficialCurveComparison
import com.mosenro.one.lab.workspace.SmallButton
import com.mosenro.one.lab.workspace.WorkspaceStore
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.platform.containers.LocalSpatialNavigator

internal const val RESEARCH_FOCUS = "ResearchComparison"

// The larger reader uses the same authorised session, curve cache and original records.
// A workspace and non-secret reference fingerprints identify the pair across Planar windows.
@Composable
internal fun ResearchFocus(store: WorkspaceStore, workspace: String?, request: android.os.Bundle?) {
    val navigator = LocalSpatialNavigator.current
    if (workspace != store.workspaceId) {
        LaunchedEffect(workspace) { navigator.closeWindowContainer() }
        return
    }
    val enterprise = store.enterprise
    val issuer = enterprise.access?.issuer
    val available = enterprise.catalog?.resources.orEmpty().filter { it.scope == "rc" }
    val keys = request?.getStringArray("pair")
    val selected = when {
        keys == null -> available.take(2)
        issuer == null || request.getString("origin") != draftId(issuer) -> emptyList()
        else -> keys.mapNotNull { key -> available.singleOrNull {
            draftId(it.module, it.assetId, it.version, it.digest) == key
        } }.distinct()
    }
    val pair = selected.mapNotNull { if (issuer != null) store.readonly.official(issuer, it) else null }
    Column(Modifier.fillMaxSize().padding(OfficeDesign.inset), verticalArrangement = Arrangement.spacedBy(OfficeDesign.gap)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(OfficeDesign.inset),
            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Text("RC    /    历史回测比较", style = PicoTheme.typography.titleLarge)
            Text(enterprise.freshnessLabel, Modifier.weight(1f), style = PicoTheme.typography.bodySmall,
                color = PicoTheme.colorScheme.labelSecondary)
            SmallButton("关闭大屏比较") { navigator.closeWindowContainer() }
        }
        if (pair.size == 2) {
            Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(OfficeDesign.gap)) {
                val reader = CurveReader(store.workspaceId)
                key(store.desk.chartRevision(reader)) {
                    OfficialCurveComparison(enterprise, pair[0], pair[1], wide = true, reader = reader)
                }
            }
        } else Text("当前会话未提供两份获准结果。请返回科研工作区重新同步。")
    }
}
