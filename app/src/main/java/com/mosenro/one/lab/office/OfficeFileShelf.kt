package com.mosenro.one.lab.office

import com.mosenro.one.lab.objects.ObjectKind
import com.mosenro.one.lab.objects.ObjectLayout
import com.mosenro.one.lab.objects.Provenance
import com.mosenro.one.lab.objects.SpatialObject

internal const val FILE_DESKTOP = "office.desktop"
internal const val FILE_CLOSED = "office.closed"

internal data class OfficeFileShelf(val id: String, val label: String, val entries: List<SpatialObject>)

/** Project the existing relationship graph. Each direct member counts once, including a whole
 * comparison group. Its children are accessible inside the group, never leaked into the desktop. */
internal fun ObjectLayout.officeFileShelves(): List<OfficeFileShelf> {
    val local = objects.values.filter { it.reference.provenance == Provenance.LOCAL }
    val folders = local.filter { it.kind == ObjectKind.FOLDER }
    val bin = local.firstOrNull { it.kind == ObjectKind.BIN }
    val children = relationships.keys.groupBy { relationships.getValue(it).parent }
    val foldersById = folders.associateBy { it.id }
    val items = objects.values.filter { item ->
        when {
            item.reference.provenance == Provenance.SIMULATED -> false
            item.kind == ObjectKind.BIN -> false
            item.kind == ObjectKind.FOLDER -> item.id in relationships || item.closed
            item.kind == ObjectKind.WIDGET -> item.widget != null
            item.kind == ObjectKind.GROUP -> item.isAssetGroup &&
                !children[item.id].isNullOrEmpty()
            else -> item.reference.provenance == Provenance.AUTHORIZED
        }
    }.sortedBy { it.kind != ObjectKind.GROUP }.groupBy { item ->
        val parent = relationships[item.id]?.parent
        when {
            parent != null -> parent
            item.closed -> FILE_CLOSED
            else -> FILE_DESKTOP
        }
    }
    return buildList {
        add(OfficeFileShelf(FILE_DESKTOP, "桌面", items[FILE_DESKTOP].orEmpty()))
        for ((id, folder) in foldersById) {
            add(OfficeFileShelf(id, folder.title, items[id].orEmpty()))
        }
        if (bin != null) add(OfficeFileShelf(bin.id, "本地忽略", items[bin.id].orEmpty()))
        if (!items[FILE_CLOSED].isNullOrEmpty()) {
            add(OfficeFileShelf(FILE_CLOSED, "已收起", items.getValue(FILE_CLOSED)))
        }
    }
}
