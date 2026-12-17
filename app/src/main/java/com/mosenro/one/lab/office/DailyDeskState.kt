package com.mosenro.one.lab.office

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.mosenro.one.lab.integration.BridgeCatalog
import com.mosenro.one.lab.integration.BridgeEvent
import com.mosenro.one.lab.integration.BridgeResource
import com.mosenro.one.lab.integration.BridgeTask
import com.mosenro.one.lab.integration.ConnectionHealth
import com.mosenro.one.lab.integration.EnterpriseSession
import com.mosenro.one.lab.integration.GatewayProfile
import com.mosenro.one.lab.integration.fingerprint
import com.mosenro.one.lab.integration.projectionDigest
import com.mosenro.one.lab.workspace.WorkspaceStore
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZonedDateTime

private val deskTime = java.time.format.DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm", java.util.Locale.ROOT)

internal fun localDeskStamp(value: String, zone: java.time.ZoneId = java.time.ZoneId.systemDefault()): String =
    runCatching { java.time.OffsetDateTime.parse(value).atZoneSameInstant(zone).format(deskTime) + " 本地" }
        .getOrDefault(value)

/** A selection is only a lookup key. Never restore a title, a task body or a permission from it. */
internal class DailyDeskState {
    var taskKey by mutableStateOf<String?>(null)
        private set
    var ownerKey by mutableStateOf<String?>(null)
        private set

    fun restore(taskKey: String?, ownerKey: String?) {
        this.taskKey = taskKey?.takeIf { it.matches(keyFormat) }
        this.ownerKey = ownerKey?.takeIf { it.matches(keyFormat) }
    }

    fun clear() = restore(null, null)
    fun selectTask(key: String?) = restore(key, ownerKey)
    fun selectOwner(key: String?) = restore(taskKey, key)

    private companion object {
        val keyFormat = Regex("[0-9a-f]{64}")
    }
}

/** A child HTTPS request temporarily sets CONNECTING. Keep its initiating composition alive.
 * Display is not authorization to open or restore an asset. Actions require dailyDirectory(). */
internal fun EnterpriseSession.dailyDisplayDirectory(): BridgeCatalog? = catalog?.takeIf {
    profile == GatewayProfile.BRIDGE && access?.isActive == true && access?.isolated == it.isolated &&
        !authDenied && !catalogStale && (directoryCurrent || busy && health == ConnectionHealth.CONNECTING)
}

internal fun EnterpriseSession.dailyDirectory(): BridgeCatalog? =
    if (directoryCurrent && !busy) dailyDisplayDirectory() else null

internal fun BridgeCatalog.dailyTask(task: BridgeTask?): BridgeTask? = task?.takeIf { candidate ->
    resources.singleOrNull { it.scope == "office" && it.id == candidate.id &&
        it.version == candidate.revision.toString() && it.isolated == isolated } != null
}

internal fun BridgeTask.dailyKey(workspace: String, issuer: String) =
    projectionDigest("office.task", workspace, issuer, id, revision.toString())

// Keep the heading tied to the same visible task as DailyDesk during a GET.
// Actions and restores must continue to use currentDailyTaskKey, which requires a fresh grant.
internal fun WorkspaceStore.displayedTaskKey(): String? {
    val issuer = enterprise.access?.issuer ?: return null
    return enterprise.dailyDisplayDirectory()?.dailyTask(enterprise.officialTask)?.dailyKey(workspaceId, issuer)
}

internal fun WorkspaceStore.currentDailyTaskKey(): String? {
    val issuer = enterprise.access?.issuer ?: return null
    return enterprise.dailyDirectory()?.dailyTask(enterprise.officialTask)?.dailyKey(workspaceId, issuer)
}

internal val BridgeResource.dailyReport get() = scope == "kotler" || scope == "baw"

/** Match explicit references only. An unversioned, ambiguous asset id cannot pick a revision. */
internal fun BridgeCatalog.dailyLinks(task: BridgeTask, reportOrigin: (BridgeResource) -> String?): List<BridgeResource> {
    if (dailyTask(task) == null) return emptyList()
    val eligible = resources.filter { (it.scope == "rc" || it.dailyReport) && it.isolated == isolated }
    val explicit = task.assets.mapNotNull { ref ->
        eligible.singleOrNull { ref == it.assetId || ref == it.id }
    }.toSet()
    return eligible.filter { item ->
        val origin = if (item.dailyReport) reportOrigin(item) else null
        if (origin != null) origin == task.id else item in explicit
    }
}

internal fun WorkspaceStore.dailyTaskLinks(): List<BridgeResource> {
    val issuer = enterprise.access?.issuer ?: return emptyList()
    val directory = enterprise.dailyDirectory() ?: return emptyList()
    val task = directory.dailyTask(enterprise.officialTask) ?: return emptyList()
    return directory.dailyLinks(task) { readonly.official(issuer, it)?.reportTaskId }
}

/** The Office member registration is the provenance of a report. A matching registration
 * does not bind that report to an unrelated task owned by the same person. */
internal data class DailyMember(
    val id: String, val name: String, val revision: String?, val registration: String?, val reportScope: String?,
) {
    fun key(workspace: String, issuer: String) =
        projectionDigest("office.member", workspace, issuer, id, revision)
}

internal fun BridgeCatalog.dailyMembers(task: BridgeTask?): List<DailyMember> {
    val current = dailyTask(task)
    // B01 grants three member registrations. Other module labels are not employees.
    val registered = modules.mapNotNull { module ->
        val id = module.id ?: return@mapNotNull null
        val scope = when (id) {
            "grok-kotler" -> "kotler"
            "antigravity" -> "baw"
            "codex-engineering" -> null
            else -> return@mapNotNull null
        }
        DailyMember(id, module.label, module.version, module.state, scope)
    }.groupBy { it.id }.values.mapNotNull { it.singleOrNull() }
    val id = current?.ownerId ?: return registered
    if (registered.any { it.id == id }) return registered
    return registered + DailyMember(id, current.owner?.takeIf(String::isNotBlank) ?: id, null, null, null)
}

/** A report event has a subject, module and granted version. Never choose by title alone. */
internal fun BridgeCatalog.reportEvents(events: List<BridgeEvent>): Map<BridgeResource, List<BridgeEvent>> {
    if (!eventsAvailable) return emptyMap()
    val grants = eventGrants.filter { it.current(this) }.associateBy { it.sha256 }
    return events.mapNotNull { event ->
        val grant = grants[event.fingerprint()] ?: return@mapNotNull null
        val resource = resources.singleOrNull {
            it.dailyReport && it.scope == grant.scope && it.id == grant.id && it.id == event.subject &&
                it.version == grant.version && it.isolated == isolated
        } ?: return@mapNotNull null
        resource to event
    }.distinctBy { it.second.id }.groupBy({ it.first }, { it.second })
}

internal enum class TaskDay { EARLIER, TODAY, FUTURE, UNDATED, CLOSED }

internal fun BridgeTask.taskDay(now: ZonedDateTime): TaskDay {
    // Use the same parent-status policy as the assistant and existing local follow-up list.
    if (composeBrief("", this, true, null, now).pending == 0) return TaskDay.CLOSED
    val value = deadline?.trim() ?: return TaskDay.UNDATED
    val due = runCatching { LocalDate.parse(value) }
        .recoverCatching { ZonedDateTime.parse(value).withZoneSameInstant(now.zone).toLocalDate() }
        .recoverCatching { LocalDateTime.parse(value).toLocalDate() }.getOrNull() ?: return TaskDay.UNDATED
    return when {
        due.isBefore(now.toLocalDate()) -> TaskDay.EARLIER
        due.isAfter(now.toLocalDate()) -> TaskDay.FUTURE
        else -> TaskDay.TODAY
    }
}
