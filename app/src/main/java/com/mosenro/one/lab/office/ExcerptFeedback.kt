package com.mosenro.one.lab.office

import com.mosenro.one.lab.objects.DropAction
import com.mosenro.one.lab.objects.ObjectKind
import com.mosenro.one.lab.objects.ObjectLayout
import com.mosenro.one.lab.objects.ObjectRelationship
import com.mosenro.one.lab.objects.Provenance
import com.mosenro.one.lab.objects.SpatialObject

/** Resolve the warning from the currently mounted windows. An absent window may simply
 * have been closed. Neither closing it nor reloading data commits a manual bookmark. */
internal fun excerptSaveNotice(
    other: String?, retry: Boolean, busy: Boolean, pending: () -> Int,
): String? {
    if (other != null || !retry) return other
    if (busy) return "读取中，未改写手动现场。"
    val count = pending()
    return if (count > 0) "配置摘录或所属曲线尚未核验（$count 窗），未改写手动现场。请读取已保存的版本。"
        else "上次未改写手动现场。如需保留当前窗口，请再次「保存现场」。"
}

/** Only direct changes of an excerpt's local parent count. Selecting a card, moving it
 * through space, or attempting a drop that failed to commit cannot produce a receipt. */
internal fun ObjectLayout.excerptMoveNotice(
    before: Map<String, ObjectRelationship>, verified: (SpatialObject) -> Boolean,
): String? {
    val moved = objects.values.filter { it.configPart != null &&
        before[it.id]?.parent != relationships[it.id]?.parent }
    if (moved.isEmpty()) return null
    val destinations = moved.map { item ->
        val link = relationships[item.id]
        when (link?.action) {
            DropAction.CONTAIN -> {
                val folder = objects[link.parent]?.takeIf {
                    it.kind == ObjectKind.FOLDER && it.reference.provenance == Provenance.LOCAL
                }
                "已收纳到" + (folder?.title?.take(10) ?: "本地文件夹")
            }
            DropAction.IGNORE -> "已在本地忽略"
            null -> when {
                item.closed -> "已收起"
                before[item.id]?.action == DropAction.IGNORE -> "已恢复到桌面"
                else -> "已取出到桌面"
            }
            else -> return null
        }
    }
    val action = destinations.distinct().singleOrNull() ?: "本地位置已更新"
    val one = moved.singleOrNull()
    val name = when {
        one == null -> "${moved.size} 份配置摘录"
        verified(one) -> one.title.substringBefore(" · ")
        else -> "配置摘录"
    }
    return "$action · $name"
}
