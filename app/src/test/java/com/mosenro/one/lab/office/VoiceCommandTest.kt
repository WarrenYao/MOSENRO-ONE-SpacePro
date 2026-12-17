package com.mosenro.one.lab.office

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VoiceCommandTest {
    @Test fun localSpeechAndTextMapToTheSameNavigation() {
        val examples = mapOf(
            "贾维斯，请帮我打开今日任务。" to OfficePage.TASKS,
            "查看 科研报告" to OfficePage.REPORTS,
            "打开 R C！" to OfficePage.RC,
            "回测结果" to OfficePage.RC,
            "未读消息" to OfficePage.MESSAGES,
            "数据中心" to OfficePage.DATA,
            "看看文件夹" to OfficePage.FILES,
            "连接状态" to OfficePage.CONNECTION,
        )
        for ((words, page) in examples) {
            assertEquals(OfficeAction.Open(page), VoiceCommand.parse(words)?.action)
        }
        assertEquals(OfficeAction.RestoreRecent, VoiceCommand.parse("继续工作")?.action)
    }

    @Test fun rejectAmbiguousNegatedOrWriteRequests() {
        for (words in listOf(
            "", "不要打开报告", "打开报告然后删除", "请审批任务", "导出全部数据",
            "打开 A 股 RC", "执行交易", "发送今日任务", "下载文件", "报告、任务", "打开最新报告并朗读",
        )) assertNull(words, VoiceCommand.parse(words))
    }
}
