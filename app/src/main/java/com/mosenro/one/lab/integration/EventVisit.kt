package com.mosenro.one.lab.integration

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import com.mosenro.one.lab.objects.OBJECT_DETAIL
import com.mosenro.one.lab.objects.ResourceRef
import com.mosenro.one.lab.objects.SpatialObject
import com.mosenro.one.lab.workspace.SuspendedWindow
import com.mosenro.one.lab.workspace.WorkspaceStore
import com.pico.spatial.ui.platform.containers.SpatialNavigator
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/** Track() supplies this tag from the detail window's own workspace and object arguments.
 * A second reader of the same resource, an imported reference or an empty preview is not a visit. */
internal data class EventDetail(val workspace: String, val id: String, val reference: ResourceRef) {
    fun loaded(item: SpatialObject?, preview: AssetRecord?, windows: List<SuspendedWindow>): Boolean {
        val issuer = reference.issuer ?: return false
        if (item == null || item.id != id || preview == null || item.kind != preview.kind()) return false
        // Portable workspaces omit timestamps. The current verified preview includes one.
        if (item.reference.copy(updatedAt = null) != reference.copy(updatedAt = null) ||
            preview.reference(issuer) != reference) return false
        if (preview.type == AssetType.REPORT && preview.content.isBlank()) return false
        if (preview.type == AssetType.TASK && (preview.task?.id != reference.id ||
                preview.task.revision.toString() != reference.version)) return false
        return windows.any { it.id == OBJECT_DETAIL && it.tag == "$workspace:$id" }
    }
}

/** A request for a particular Office delivery. Neither this request nor its contents are
 * saved with the layout. Opening a sibling task window is not a receipt for this execution. */
internal class ExecutionFocus(val target: EventDetail, val subject: String) {
    var displayed by mutableStateOf(false)
    fun delivery(workspace: String, id: String, record: AssetRecord): String? {
        if (target.workspace != workspace || target.id != id ||
            record.reference(target.reference.issuer ?: return null) != target.reference) return null
        return record.task?.executionFor(subject)
    }
}

/** Only update this device. A user action such as "later" while waiting takes precedence. */
internal fun unchangedUnread(states: Map<String, String?>, now: (String) -> String?) =
    states.filter { (id, before) -> before != "read" && before == now(id) }.keys

/** Pending is null. A lost grant terminates the request, even if a new one arrives later. */
internal suspend fun Flow<Boolean?>.awaitEventDetail(timeoutMs: Long = 6000): Boolean =
    withTimeoutOrNull(timeoutMs) { first { it != null } } == true

/** Capture the initiating workspace, identity, grant and event state before any suspended read.
 * read()/readOfficial() call back while still CONNECTING, so await the mount after they return. */
internal class EventVisit(
    private val store: WorkspaceStore,
    private val module: String,
    ids: List<String>,
    private val sourceCurrent: () -> Boolean,
) {
    private val sync = store.enterprise
    private val reader = sync.access
    private val epoch = sync.authEpoch
    private val workspace = store.workspaceId
    private val session = store.objects
    private val initial = ids.associateWith { sync.eventState(module, it) }

    fun current() = reader != null && reader.isActive && sync.access === reader && sync.authEpoch == epoch &&
        !sync.authDenied && store.workspaceId == workspace && store.objects === session &&
        !store.officeBreak.requested && !store.officeBreak.active && sourceCurrent()

    private fun ready() = current() && !sync.busy && sync.directoryCurrent

    suspend fun open(navigator: SpatialNavigator, record: AssetRecord, separate: Boolean = false,
                     taskSubject: String? = null): Boolean {
        if (taskSubject != null && record.task?.includesSubject(taskSubject) != true) return false
        val issuer = reader?.issuer ?: return false
        val ref = record.reference(issuer)
        if (!ready() || store.readonly.preview(ref) != record) return false
        val id = (if (separate) navigator.openNewEnterpriseInstance(store, record, issuer)
            else navigator.openEnterpriseObject(store, record, issuer)) ?: return false
        val target = EventDetail(workspace, id, ref)
        val focus = taskSubject?.takeIf { it != record.id }?.let { ExecutionFocus(target, it) }
        if (record.type == AssetType.TASK) sync.executionFocus = focus
        fun loaded() = target in sync.renderedDetails &&
            target.loaded(session.layout.objects[id], store.readonly.preview(ref), store.officeBreak.windows()) &&
            (focus == null || sync.executionFocus === focus && focus.displayed)
        val attached = snapshotFlow {
            when {
                !ready() || store.readonly.preview(ref) != record -> false
                focus != null && sync.executionFocus !== focus -> false
                loaded() -> true
                else -> null
            }
        }.awaitEventDetail()
        if (!attached || !ready() || store.readonly.preview(ref) != record || !loaded()) return false
        unchangedUnread(initial) { sync.eventState(module, it) }.forEach { sync.mark(module, it, "read") }
        return true
    }
}
