package com.mosenro.one.lab.office

import android.content.Context
import android.content.SharedPreferences
import java.io.File
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.mosenro.one.lab.objects.ObjectPose

internal const val OFFICE_FOREST_STAGE = "EnterpriseForestStage"
internal const val OFFICE_ID = "EnterpriseOffice"
internal const val OFFICE_STAGE = "EnterpriseOfficeStage"
internal const val ASSISTANT_MENU_ID = "SpatialAssistantMenu"

internal enum class OfficePage(val label: String) {
    RC("MOSENRO RC"), DATA("数据中心"), REPORTS("报告"), TASKS("待办"), FILES("业务文件"), MESSAGES("消息"), CONNECTION("连接设置"),
}

// Future language adapters may select one of these local actions after user confirmation.
internal sealed interface OfficeAction {
    data class Open(val page: OfficePage) : OfficeAction
    data object RestoreRecent : OfficeAction
}

internal class OfficeState(private val preferences: SharedPreferences, draftDirectory: File) {
    constructor(context: Context) : this(
        context.getSharedPreferences("mos_one_office", Context.MODE_PRIVATE), context.noBackupFilesDir,
    )

    val dialogue = AssistantDialogue()
    val drafts = DraftBook(draftDirectory)
    val secretary = SecretaryBook(draftDirectory)
    var journalOpen by mutableStateOf(false)
    var showPlans by mutableStateOf(false)
    var agendaFilter by mutableStateOf(AgendaFilter.ALL)
    fun openAgenda(filter: AgendaFilter) {
        showPlans = true
        agendaFilter = filter
        journalOpen = true
    }

    // Keep the whole sphere and action bubble within the simulator's seated front view.
    // Only the fallback changes. activate() gives explicit user coordinates precedence.
    private val defaultPosition = ObjectPose(-.77f, 2.03f, -1.5f)
    private var workspace = "default"
    var pose by mutableStateOf(defaultPosition)
        private set
    val customPlacement get() = preferences.contains("${workspace}_orb_x")
    var focused by mutableStateOf(false)
        private set
    var hidden by mutableStateOf(false)
        private set
    var pinned by mutableStateOf(false)
        private set
    // Head-follow starts only after an explicit request in the active Stage.
    var follow by mutableStateOf(false)
        private set
    var recent by mutableStateOf(OfficePage.RC)
        private set
    private var favorites by mutableStateOf(preferences.getStringSet("task_favorites", emptySet()).orEmpty().toSet())

    var comparisonFocus by mutableStateOf<ComparisonFocus?>(null)
        private set

    fun consumed(request: ComparisonFocus) {
        if (comparisonFocus === request) comparisonFocus = null
    }

    fun activate(workspaceId: String) {
        comparisonFocus = null
        workspace = workspaceId
        journalOpen = false
        agendaFilter = AgendaFilter.ALL
        fun number(axis: String, fallback: Float) =
            preferences.getFloat("${workspace}_orb_$axis", fallback).takeIf { it.isFinite() } ?: fallback
        pose = ObjectPose(number("x", defaultPosition.x), number("y", defaultPosition.y),
            number("z", defaultPosition.z)).inBounds()
        focused = preferences.getBoolean("${workspace}_focus", false)
        hidden = preferences.getBoolean("${workspace}_orb_hidden", false)
        pinned = preferences.getBoolean("${workspace}_orb_pinned", false)
        follow = false
        recent = OfficePage.entries.firstOrNull {
            it.name == preferences.getString("${workspace}_office_recent", null)
        } ?: OfficePage.RC
    }

    // Save the local presentation before publishing the new layout in the library.
    // Do not copy transient follow, conversation, identity, drafts or business state.
    fun copyLayout(target: String): Boolean {
        if (target.isBlank() || target == workspace) return false
        return preferences.edit()
            .putBoolean("${target}_focus", focused)
            .putBoolean("${target}_orb_hidden", hidden)
            .putBoolean("${target}_orb_pinned", pinned)
            .putFloat("${target}_orb_x", pose.x)
            .putFloat("${target}_orb_y", pose.y)
            .putFloat("${target}_orb_z", pose.z)
            .putString("${target}_office_recent", recent.name)
            .commit()
    }

    fun opened(page: OfficePage, focus: ComparisonFocus? = null) {
        comparisonFocus = focus?.takeIf { page == OfficePage.FILES && it.workspace == workspace }
        recent = page
        preferences.edit().putString("${workspace}_office_recent", page.name).apply()
    }

    fun focus(enabled: Boolean) {
        focused = enabled
        preferences.edit().putBoolean("${workspace}_focus", enabled).apply()
    }

    fun show(visible: Boolean) {
        hidden = !visible
        if (hidden) follow = false
        preferences.edit().putBoolean("${workspace}_orb_hidden", hidden).apply()
    }

    fun pin(value: Boolean) {
        pinned = value
        if (value) follow = false
        preferences.edit().putBoolean("${workspace}_orb_pinned", value).apply()
    }

    fun previewFollow(value: Boolean) {
        if (!hidden && !pinned) follow = value
    }

    fun move(next: ObjectPose) {
        if (pinned || follow || next.values().any { !it.isFinite() }) return
        pose = next.inBounds()
        preferences.edit().putFloat("${workspace}_orb_x", pose.x)
            .putFloat("${workspace}_orb_y", pose.y).putFloat("${workspace}_orb_z", pose.z).apply()
    }

    fun taskFavorite(issuer: String, id: String) = "$issuer|$id" in favorites

    fun toggleTaskFavorite(issuer: String, id: String) {
        val key = "$issuer|$id"
        favorites = if (key in favorites) favorites - key else favorites + key
        preferences.edit().putStringSet("task_favorites", favorites).apply()
    }

    internal fun restoreSource(issuer: String) {
        val rebound = com.mosenro.one.lab.workspace.PortableWorkspace.bind(favorites, issuer)
        if (favorites == rebound) return
        favorites = rebound
        preferences.edit().putStringSet("task_favorites", favorites).apply()
    }
}
