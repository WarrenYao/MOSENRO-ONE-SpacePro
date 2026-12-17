package com.mosenro.one.lab.integration

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReportExcerptTest {
    private fun report(body: String, summary: String = "", layers: Map<String, String> = emptyMap()) =
        AssetRecord("test", AssetType.REPORT, "fixture", "隔离样例", "1", "2026-01-01", summary,
            emptyMap(), emptyList(), true, body, null, emptyMap(), null, null, emptyList(), emptyList(),
            reportLayers = layers)

    @Test fun assistantAndReaderPreferTheProvidedBriefAndShareTheLegacyLayer() {
        val layered = mapOf("创始人研究简报" to "分层简报。", "技术证据" to "不能代作简报。")
        val record = report("原文。", "来源简报。", layered)
        assertEquals("来源简报。", record.founderBrief)
        assertEquals("创始人简报摘录\n「来源简报。」", record.assistantReportExcerpt())
        val legacy = record.copy(summary = " ")
        assertEquals("分层简报。", legacy.founderBrief)
        assertEquals("创始人简报摘录\n「分层简报。」", legacy.assistantReportExcerpt())
    }

    @Test fun missingBriefQuotesOneReadableConclusionAndRetainsOriginalNumbers() {
        val line = "差值保持在 -0.0150%，需要继续核验。"
        val body = """
            # 隔离样例
            - 日期：2026-01-01
            - 本文另附结论。
            ## 六、结论与建议
            ### 1. 总结
            - **技术字段**：请核对 `field_name`。
            - **复查要点**：$line${"下一句待查".repeat(20)}
            - **补充**：不能与上一行拼接。
        """.trimIndent()
        val result = report(body).assistantReportExcerpt()
        assertEquals("未提供创始人简报。报告原文摘录 · 复查要点（已截取）\n「$line」", result)
        assertTrue(body.contains(result.substringAfter("「").substringBeforeLast("」")))
    }

    @Test fun fallbackSkipsHeadingsMetadataFencesAndInertLinks() {
        val scaffold = """
            # 隔离样例
            隔离样例
            **任务编号**：example-id
            [不读取引用](https://example.invalid)
            | 项目 | 字段 |
            ```text
            ## 结论
            只在代码块内。
            ```
            `field_id`
            ---
        """.trimIndent()
        val empty = report(scaffold, layers = mapOf("技术证据" to "只供证据页使用。"))
        assertEquals("未提供创始人简报，未找到可摘录的正文。", empty.assistantReportExcerpt())
        val raw = "第一段含 **+0.05%**，原格式保持不变。"
        val result = report("$scaffold\n$raw\n另一段正文。").assistantReportExcerpt()
        assertEquals("未提供创始人简报。报告原文摘录\n「$raw」", result)
    }

    @Test fun aLongSentenceKeepsTheWholeNumberAndItsQualification() {
        val line = "核验".repeat(44) + "-0.000032% 仍然存在差异。"
        assertEquals("未提供创始人简报。报告原文摘录\n「$line」", report(line).assistantReportExcerpt())
    }

    @Test fun previewDoesNotSplitSupplementaryCharactersOrUseAnotherRecord() {
        val line = "中".repeat(89) + "𠀀"
        val summary = report("其他内容。", line + "后续内容").assistantReportExcerpt()
        assertTrue(summary.endsWith("「$line」"))
        assertFalse(report("").assistantReportExcerpt().contains(line))
    }
}
