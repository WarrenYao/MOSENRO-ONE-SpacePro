package com.mosenro.one.lab.office

import com.mosenro.one.lab.integration.BridgeTask
import com.mosenro.one.lab.integration.ConnectionHealth
import com.mosenro.one.lab.integration.EnterpriseSession
import com.mosenro.one.lab.integration.GatewayProfile
import com.mosenro.one.lab.workspace.WorkspaceStore
import java.time.DateTimeException
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

internal fun EnterpriseSession.missingMessageLabel(): String = when {
    authDenied -> "授权已失效，请重新连接。"
    access?.isActive != true -> "企业入口未连接。"
    catalogStale -> "授权目录待核对，未读状态未知。"
    catalog == null -> "尚未同步授权目录。"
    catalog?.eventsAvailable != true -> "暂无历史消息权限。"
    loadingOffice || loadingEvents -> "正在核对历史消息…"
    eventsIssue != null -> "未读状态未知 · $eventsIssue"
    else -> "尚未读取历史消息，未读状态未知。"
}

internal data class DayBrief(
    val source: String,
    val deadline: String,
    val unread: Int?,
    val later: Int?,
    val pending: Int?,
) {
    val summary get() = buildString {
        append(source).append("。")
        if (unread != null && later != null) append("历史消息未读 $unread 条，稍后处理 $later 条。")
        if (pending != null) append("本地待处理 $pending 项。")
        append(deadline).append("。")
    }
}

// No requests, account switching or background access. Redact records if the current catalog no
// longer lists their scope or path, even when a previous response is still in memory.
internal fun dayBrief(store: WorkspaceStore, now: ZonedDateTime = ZonedDateTime.now()): DayBrief {
    val sync = store.enterprise
    val issuer = sync.access?.issuer
    val catalog = sync.catalog?.takeIf { issuer != null && sync.profile == GatewayProfile.BRIDGE }
    val source = when {
        sync.profile != GatewayProfile.BRIDGE -> "请切换至获准的企业入口"
        sync.health == ConnectionHealth.ISSUE && catalog == null -> "连接异常，请重新连接"
        issuer == null -> "企业入口未连接"
        catalog == null -> "尚未同步授权目录"
        !sync.directoryCurrent -> "目录尚未就绪，仅显示上次读取的获准记录"
        else -> "仅统计本机读取的获准记录"
    }
    val tasks = catalog?.resources.orEmpty().filter { it.scope == "office" }
    val taskAllowed = tasks.isNotEmpty()
    val eventsAllowed = catalog?.eventsAvailable == true
    val task = sync.officialTask?.takeIf { tasks.any { entry -> entry.id == it.id && entry.version == it.revision.toString() } }
    val events = sync.officialEvents?.takeIf { eventsAllowed }
    val states = events?.associate { it.id to sync.eventState("bridge002", it.id) }
    val saved = task != null && issuer != null && store.office.taskFavorite(issuer, task.id)
    return composeBrief(source, task, saved, states, now,
        taskUnavailable = catalog != null && !taskAllowed,
        eventsUnavailable = catalog != null && !eventsAllowed)
}

internal fun composeBrief(
    source: String, task: BridgeTask?, saved: Boolean, eventStates: Map<String, String?>?,
    now: ZonedDateTime, taskUnavailable: Boolean = false, eventsUnavailable: Boolean = false,
): DayBrief {
    val events = eventStates?.takeUnless { eventsUnavailable }
    val message = when {
        eventsUnavailable -> "，未获消息授权"
        events == null -> "，尚未读取历史消息"
        else -> ""
    }
    // The parent task state is authoritative. A completed execution or a prepared round does
    // not establish the state of the whole task.
    val finished = when (task?.state?.trim()?.lowercase(Locale.ROOT)) {
        "done", "complete", "completed", "finished", "succeeded", "已完成" -> "任务已完成"
        "cancelled", "canceled", "已取消" -> "任务已取消"
        "closed", "ended", "terminated", "archived", "已关闭", "已结束", "已归档" -> "任务已结束"
        "delivered", "已交付" -> "任务已交付"
        "failed", "执行失败" -> "任务执行失败"
        else -> null
    }
    val deadline = when {
        taskUnavailable -> "未获任务授权"
        task == null -> "尚未读取任务"
        finished != null -> finished
        else -> deadlineLabel(task.deadline, now)
    }
    val pending = when {
        task == null || taskUnavailable -> null
        saved && finished == null -> 1
        else -> 0
    }
    return DayBrief(source + message, deadline, events?.values?.count { it == null },
        events?.values?.count { it == "later" }, pending)
}

private val localDeadline = DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm", Locale.ROOT)

internal fun deadlineLabel(raw: String?, now: ZonedDateTime): String {
    val text = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return "截止时间未提供"
    val today = now.toLocalDate()
    return try {
        if (text.length == 10) {
            // A date-only field has no time of day. Never assume midnight is its deadline.
            val date = LocalDate.parse(text)
            when {
                date < today -> "已过截止日期 $date"
                date == today -> "今天到期，未提供具体时间"
                else -> "截止日期 $date"
            }
        } else {
            val local = try {
                ZonedDateTime.parse(text).withZoneSameInstant(now.zone)
            } catch (_: DateTimeException) {
                LocalDateTime.parse(text).atZone(now.zone)
            }
            when {
                local.isBefore(now) -> "已过截止时间 ${local.format(localDeadline)}"
                local.toLocalDate() == today -> "今天 ${local.toLocalTime().format(DateTimeFormatter.ofPattern("HH:mm"))} 到期"
                else -> "截止时间 ${local.format(localDeadline)}"
            }
        }
    } catch (_: DateTimeException) {
        "截止时间格式无法识别，请查看任务原文"
    }
}
