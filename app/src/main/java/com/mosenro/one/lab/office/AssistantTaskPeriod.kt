package com.mosenro.one.lab.office

import com.mosenro.one.lab.integration.BridgeCatalog
import com.mosenro.one.lab.integration.BridgeTask
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoField

internal enum class TaskPeriod(val title: String) {
    TODAY("今日待办"), EARLIER("历史遗留待办"), OVERDUE("逾期任务"), UNDATED("无截止日期的任务"),
}

// The desk groups by local day. An explicit overdue question also covers a passed
// time today. A date alone never creates an implicit deadline at midnight.
private fun BridgeTask.timePassed(now: ZonedDateTime): Boolean = runCatching {
    val time = DateTimeFormatter.ISO_DATE_TIME.parse(deadline.orEmpty().trim())
    val instant = if (time.isSupported(ChronoField.INSTANT_SECONDS)) Instant.from(time)
        else LocalDateTime.from(time).atZone(now.zone).toInstant()
    instant.isBefore(now.toInstant())
}.getOrDefault(false)

/** Only a match can expose the title or offer navigation. Never substitute an update,
 * a round, a personal reminder, or an execution date for the parent deadline. */
internal fun BridgeTask.outsidePeriod(period: TaskPeriod, now: ZonedDateTime): String? {
    val day = taskDay(now)
    if (day == TaskDay.CLOSED) return composeBrief("", this, false, null, now).deadline + "，不计入待办。"
    if (day == TaskDay.UNDATED) {
        if (period == TaskPeriod.UNDATED && deadline.isNullOrBlank()) return null
        val why = if (deadline.isNullOrBlank()) "未提供截止日期" else "截止时间格式无法识别"
        val limit = when (period) {
            TaskPeriod.TODAY -> "暂不归入今日"
            TaskPeriod.UNDATED -> "请核对任务原文"
            else -> "无法判断是否逾期"
        }
        return "当前获准任务$why，$limit。"
    }
    val matches = when (period) {
        TaskPeriod.TODAY -> day == TaskDay.TODAY
        TaskPeriod.EARLIER -> day == TaskDay.EARLIER
        TaskPeriod.OVERDUE -> day == TaskDay.EARLIER || day == TaskDay.TODAY && timePassed(now)
        TaskPeriod.UNDATED -> false
    }
    if (matches) return null
    val reason = when (day) {
        TaskDay.EARLIER -> "属于历史遗留"
        TaskDay.FUTURE -> "尚未到期"
        else -> "今日到期"
    }
    return "当前获准任务$reason，${deadlineLabel(deadline, now)}。"
}

/** This is one visible Office record, never a company-wide count. */
internal fun periodAnswer(
    period: TaskPeriod, now: ZonedDateTime, directory: BridgeCatalog?, visible: BridgeTask?, plans: String,
): AssistantAnswer {
    val title = "${period.title} · ${now.toLocalDate()}"
    fun notice(message: String) = AssistantAnswer("$title\nOffice · $message\n$plans")
    if (directory == null) return notice("当前任务无法核验，请先连接并同步企业目录。")
    val grants = directory.resources.filter { it.scope == "office" && it.isolated == directory.isolated }
    if (grants.isEmpty()) return notice("当前目录未授权任务。")
    val task = directory.dailyTask(visible) ?: return notice(when {
        visible != null -> "当前任务版本无法核验，请重新同步。"
        grants.size > 1 -> "有多项获准任务，请先在待办选择。"
        else -> "尚未读取获准任务。"
    })
    val source = grants.singleOrNull { it.id == task.id && it.version == task.revision.toString() }
        ?: return notice("无法核对唯一版本，请重新同步。")
    if (source.assetId != task.id || source.updatedAt != null && !runCatching {
            Instant.parse(source.updatedAt) == Instant.parse(task.updatedAt)
        }.getOrDefault(false)) return notice("任务来源或更新时间已变化，请重新同步。")
    task.outsidePeriod(period, now)?.let { return notice(it) }
    return AssistantAnswer("$title\n${taskAnswer(task, now)}\n$plans", "确认打开${OfficePage.TASKS.label}",
        AssistantEffect.Navigate(OfficeAction.Open(OfficePage.TASKS)))
}
