package com.mosenro.one.lab.workspace

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.pico.spatial.ui.design.Button
import com.pico.spatial.ui.design.ButtonDefaults
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.design.TextField
import com.pico.spatial.ui.platform.containers.LocalSpatialNavigator
import com.pico.spatial.ui.platform.containers.SpatialNavigator
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

@Composable
internal fun WorkspaceSettings(store: WorkspaceStore) {
    val navigator = LocalSpatialNavigator.current
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    val saved = store.state.preferences
    var name by remember(saved) { mutableStateOf(saved.name) }
    var gap by remember(saved) { mutableStateOf(saved.displayGap()) }
    var message by remember { mutableStateOf("") }
    var layoutName by remember { mutableStateOf("") }
    var showLayouts by remember { mutableStateOf(false) }

    fun show(workspace: NamedWorkspace) {
        if (store.arranging || workspace.id == store.workspaceId) return
        focusManager.clearFocus()
        store.arranging = true
        scope.launch {
            try {
                message = switchWorkspace(navigator, store, workspace)
            } finally {
                store.arranging = false
            }
        }
    }

    fun create(copy: Boolean) {
        val workspace = store.createWorkspace(layoutName, copy)
        if (workspace == null) {
            message = "请使用未重复的单行名称，并检查本机存储。"
        } else {
            layoutName = ""
            if (copy) message = "已另存布局 · ${workspace.name}" else show(workspace)
        }
    }

    val scroll = key(showLayouts) { rememberScrollState() }
    Column(
        Modifier.fillMaxSize().verticalScroll(scroll).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (showLayouts) {
            Text("工作空间与命名布局", style = PicoTheme.typography.titleMedium)
            TextField(
                value = layoutName,
                onValueChange = { layoutName = it },
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = "新工作区或布局名称" },
                singleLine = true,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                SmallButton("新建空白工作区", !store.arranging) { create(copy = false) }
                SmallButton("另存命名布局", !store.arranging) { create(copy = true) }
                SmallButton("返回输入设置", !store.arranging) {
                    message = ""
                    showLayouts = false
                }
            }
            if (message.isNotEmpty()) Text(message, style = PicoTheme.typography.bodySmall)
            for (item in store.workspaces) {
                if (item.id == store.workspaceId) Text("当前 · ${item.name}")
                else SmallButton("切换到 ${item.name}", !store.arranging) { show(item) }
            }
            return@Column
        }
        Text("工作区设置", style = PicoTheme.typography.titleMedium)
        Text("工作区名称", style = PicoTheme.typography.bodySmall)
        TextField(
            value = name,
            onValueChange = {
                name = it
                message = ""
            },
            modifier = Modifier.fillMaxWidth().semantics { contentDescription = "工作区名称输入" },
            singleLine = true,
        )
        Text("窗口横向间距（dp）", style = PicoTheme.typography.bodySmall)
        TextField(
            value = gap,
            onValueChange = {
                gap = it
                message = ""
            },
            modifier = Modifier.fillMaxWidth().semantics { contentDescription = "窗口横向间距输入" },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            singleLine = true,
        )
        Text("间距在新开窗口或手动排列时应用。", style = PicoTheme.typography.bodySmall)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(enabled = !store.arranging, size = ButtonDefaults.Small, onClick = {
                val next = WorkspacePreferences.fromInput(name, gap)
                if (next == null) {
                    message = "请输入单行名称和 0–120 dp 的间距，最多两位小数。"
                } else {
                    focusManager.clearFocus()
                    message = if (store.workspacePreferences(next)) "工作区设置已保存" else "未能保存，请重试。"
                }
            }) { Text("保存工作区设置") }
            Button(enabled = !store.arranging, size = ButtonDefaults.Small, onClick = { navigator.closeWindowContainer() }) {
                Text("关闭设置")
            }
        }
        if (message.isNotEmpty()) Text(message, style = PicoTheme.typography.bodySmall)
        Text("信息密度", style = PicoTheme.typography.titleSmall)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (density in InformationDensity.entries) {
                SmallButton(density.title, density != store.state.density && !store.arranging) { store.density(density) }
            }
            SmallButton("管理命名布局", !store.arranging) {
                focusManager.clearFocus()
                message = ""
                showLayouts = true
            }
        }
    }
}

private suspend fun switchWorkspace(
    navigator: SpatialNavigator, store: WorkspaceStore, target: NamedWorkspace,
): String {
    val previous = store.state
    if (store.desk.restoring || store.enterprise.busy || store.objects.grabbed != null ||
        store.officeBreak.requested) return "请等待当前操作结束再切换工作区。"
    if (!store.desk.capture(store.desk.snapshot(store))) return "原工作区现场未保存，已停止切换。"
    if (store.stageVisible) {
        navigator.closeStage()
        val exited = withTimeoutOrNull(2_500) { snapshotFlow { store.stageVisible }.first { !it } } == false
        if (!exited) return "当前场景未能关闭，仍在原工作区。"
    }
    val sharedShells = setOf(com.mosenro.one.lab.office.OFFICE_ID, com.mosenro.one.lab.objects.OBJECT_LIBRARY,
        com.mosenro.one.lab.design.WIDGETS_ID, com.mosenro.one.lab.office.ASSISTANT_MENU_ID)
    val documents = store.officeBreak.windows().filter { it.args?.containsKey("workspace") == true || it.id in sharedShells }
    documents.forEach { navigator.closeWindowContainer(it.id, it.tag) }
    for (panel in Panel.entries) {
        if (previous.panels.getValue(panel).open) navigator.closeWindowContainer(panel.id, panel.name)
    }
    for (comparison in previous.comparisons) navigator.closeWindowContainer(Panel.B.id, comparison.tag)
    val closed = withTimeoutOrNull(2_500) {
        snapshotFlow { store.mounted.isEmpty() && store.mountedComparisons.isEmpty() &&
            store.officeBreak.windows().none { window -> window in documents } }.first { it }
    } == true
    if (!closed || !store.activate(target)) {
        for (doc in documents) if (doc !in store.officeBreak.windows()) {
            navigator.openWindowContainer(doc.id, doc.tag, doc.args)
        }
        openSavedWindows(navigator, store, previous)
        switchEnvironment(navigator, store, previous.environment)
        return "未能切换，仍在原工作区。"
    }
    val next = store.state
    val windows = openSavedWindows(navigator, store, next)
    val stageError = switchEnvironment(navigator, store, next.environment)
    return if (windows && stageError == null) "已切换到 ${target.name}"
    else "已切换到 ${target.name}，部分窗口或场景未恢复。"
}
