package com.mosenro.one.lab.office

/** Closed, local navigation grammar. Recognition never dispatches an action by itself. */
internal data class VoiceCommand(val action: OfficeAction, val label: String) {
    companion object {
        fun parse(input: String): VoiceCommand? {
            val request = input.filterNot(Char::isWhitespace).lowercase()
                .trimEnd('。', '，', '！', '？', '.', ',', '!', '?')
                .removePrefix("贾维斯").trimStart('，', ',')
                .removePrefix("请").removePrefix("帮我")
            if (request in setOf("继续工作", "恢复最近办公", "恢复最近工作", "回到工作区")) {
                return VoiceCommand(OfficeAction.RestoreRecent, "恢复最近办公")
            }
            val phrase = when {
                request.startsWith("打开") -> request.removePrefix("打开")
                request.startsWith("查看") -> request.removePrefix("查看")
                request.startsWith("看看") -> request.removePrefix("看看")
                else -> request
            }
            val page = when (phrase) {
                "任务", "今日任务", "今天的任务", "今日待办", "待办", "未完成事项", "工作简报", "今日简报", "今天有哪些任务", "企业总部", "公司", "任务进度", "截止时间" -> OfficePage.TASKS
                "科研报告", "研究报告", "报告", "科特勒", "科研团队" -> OfficePage.REPORTS
                "消息", "未读消息", "企业消息", "公司消息" -> OfficePage.MESSAGES
                "rc", "数字货币rc", "回测", "回测结果", "科研工作区" -> OfficePage.RC
                "数据中心", "数据版本" -> OfficePage.DATA
                "文件", "业务文件", "文件夹", "公司档案" -> OfficePage.FILES
                "连接", "连接状态", "设置", "连接设置" -> OfficePage.CONNECTION
                else -> return null
            }
            return VoiceCommand(OfficeAction.Open(page), "打开${page.label}")
        }
    }
}
