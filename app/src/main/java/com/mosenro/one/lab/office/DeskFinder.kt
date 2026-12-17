package com.mosenro.one.lab.office

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mosenro.one.lab.design.ChoiceStrip
import com.mosenro.one.lab.design.OfficeCard
import com.mosenro.one.lab.design.OfficeChoice
import com.mosenro.one.lab.objects.*
import com.mosenro.one.lab.workspace.SmallButton
import com.mosenro.one.lab.workspace.WorkspaceStore
import com.mosenro.one.lab.workspace.isOffice
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.platform.containers.LocalSpatialNavigator

/** This is a temporary viewing direction. Neither the pose nor the selection belongs in a layout. */
internal data class DeskLook(val id: String, val above: Boolean = false) {
    // Both positions are suggestions for the seated Stage. Neither assumes a measured Planar pose.
    val pose get() = ObjectPose(0f, if (above) 2.08f else .68f, -1.5f, 1.32f)
}

internal enum class DeskSection(val label: String) {
    ASSETS("业务资料"), WIDGETS("组件"), STORAGE("文件夹与垃圾桶")
}

internal fun ObjectLayout.deskSection(item: SpatialObject): DeskSection? {
    if (!visible(item.id) || item.reference.provenance == Provenance.SIMULATED) return null
    return when {
        item.widget != null -> DeskSection.WIDGETS
        item.kind == ObjectKind.BIN || item.kind == ObjectKind.FOLDER -> DeskSection.STORAGE
        item.isAssetGroup && children(item.id).isNotEmpty() -> DeskSection.ASSETS
        item.reference.provenance == Provenance.AUTHORIZED -> DeskSection.ASSETS
        else -> null
    }
}

internal fun ObjectLayout.deskItems(): Map<DeskSection, List<SpatialObject>> =
    objects.values.mapNotNull { item -> deskSection(item)?.let { it to item } }
        .groupBy({ it.first }, { it.second })

@Composable
internal fun ColumnScope.DeskFinder(store: WorkspaceStore, leave: () -> Unit) {
    val desk = store.desk
    val nav = LocalSpatialNavigator.current
    val session = store.objects
    val layout = session.layout
    val sections = remember(layout) { layout.deskItems() }
    val choices = DeskSection.entries.filter { !sections[it].isNullOrEmpty() }
    var pick by remember(session) { mutableStateOf<String?>(null) }
    var above by remember(session) { mutableStateOf(false) }
    val item = pick?.let(layout.objects::get)?.takeIf { layout.deskSection(it) != null }
        ?: choices.firstOrNull()?.let { sections.getValue(it).first() }
    val section = item?.let(layout::deskSection)
    val entries = section?.let(sections::get).orEmpty()
    val index = entries.indexOf(item)
    val ready = session.grabbed == null && !desk.restoring && !store.arranging &&
        store.objectRuntime?.session === session && store.activeEnvironment.isOffice
    val show = ready && desk.readingFocus == null && item != null
    // Only the centre window owns this view. Leaving tools, resting, workspace changes
    // and a report's quiet mode all release it without touching the visibility journal.
    DisposableEffect(session, show, item?.id, above) {
        val request = item?.takeIf { show }?.let { DeskLook(it.id, above) }
        if (request != null) desk.look = request
        onDispose { if (desk.look === request) desk.look = null }
    }
    ChoiceStrip {
        SmallButton("退出查看", onClick = leave)
        for (kind in choices) {
            val rows = sections.getValue(kind)
            OfficeChoice("${kind.label} · ${rows.size}", kind == section) { pick = rows.first().id }
        }
    }
    if (item == null) {
        DailyNote("桌面暂无物品。已收纳和已移除的物品可在业务文件里找回。")
        return
    }
    val list = rememberLazyListState()
    LaunchedEffect(section, item.id) {
        if (list.layoutInfo.visibleItemsInfo.none { it.key == item.id }) list.scrollToItem(index)
    }
    OfficeCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("${index + 1} / ${entries.size}", style = PicoTheme.typography.bodyMedium)
            Text(item.displayName(store), Modifier.weight(1f), maxLines = 2,
                style = PicoTheme.typography.titleMedium, overflow = TextOverflow.Ellipsis)
            if (item.pinned) Text("原位已固定", style = PicoTheme.typography.bodySmall)
        }
        ChoiceStrip {
            SmallButton("上一件", index > 0) { pick = entries[index - 1].id }
            SmallButton("下一件", index < entries.lastIndex) { pick = entries[index + 1].id }
            if (desk.readingFocus != null) SmallButton("还原桌面物品") { desk.readingFocus = null }
            else SmallButton(if (above) "切到下方" else "切到上方", show) { above = !above }
            if (item.widget == null) SmallButton(when {
                item.isAssetGroup -> "查看组合"
                section == DeskSection.STORAGE -> "查看内容"
                else -> "打开选中资料"
            }, show) {
                if (store.objects === session && session.layout === layout && desk.look?.id == item.id && desk.readingFocus == null) {
                    nav.openOfficeItem(store, item)
                }
            }
        }
        DailyNote(when {
            desk.readingFocus != null -> "阅读窗口已暂隐物品。还原后再查看。"
            !ready -> "等待空间场景就绪，请先松开物品。"
            above -> "请看主窗上方。退出查看后恢复原布局。"
            else -> "请看主窗下方。退出查看后恢复原布局。"
        })
    }
    LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = list, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        itemsIndexed(entries, key = { _, entry -> entry.id }) { i, entry ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OfficeChoice("第 ${i + 1} 件", entry.id == item.id) { pick = entry.id }
                Text(entry.displayName(store), Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (entry.isAssetGroup || section == DeskSection.STORAGE) {
                    Text("${layout.children(entry.id).size} 项", style = PicoTheme.typography.bodySmall)
                }
            }
        }
    }
}
