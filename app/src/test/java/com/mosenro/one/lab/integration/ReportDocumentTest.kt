package com.mosenro.one.lab.integration

import org.commonmark.ext.gfm.tables.TableBlock
import org.commonmark.node.Heading
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReportDocumentTest {
    @Test fun preservesHeadingLevelsListNestingAndQuotedNumbers() {
        val items = parseReport("# 一\n\n## 二\n\n> **12.50%**\n\n6. 第一项\n   - 子项\n7. 第二项")
        assertEquals(listOf(1, 2), items.mapNotNull { (it.node as? Heading)?.level })
        assertEquals(listOf("一", "二", "12.50%", "第一项", "子项", "第二项"), items.map { it.node.readingText() })
        assertTrue(items[2].quote)
        assertEquals(listOf("6.", "•", "7."), items.mapNotNull { it.marker })
        assertEquals(listOf(1, 2, 1), items.takeLast(3).map { it.indent })
    }

    @Test fun preservesAllColumnsAndExactValuesIncludingMissingEntries() {
        val columns = (1..11).map { "指标$it" }
        val values = listOf("**0.00%**", "-10.125", "", "甲\\|乙", "01.70", "未提供", "A", "B", "C", "D", "E")
        val markdown = listOf(columns, columns.map { "---" }, values).joinToString("\n") { it.joinToString("|", "|", "|") }
        val rows = (parseReport(markdown).single().node as TableBlock).reportRows()
        assertEquals(columns, rows[0].map { it.readingText() })
        assertEquals(listOf("0.00%", "-10.125", "", "甲|乙") + values.drop(4), rows[1].map { it.readingText() })
    }

    @Test fun preservesCodeAndInertReferences() {
        val rows = parseReport("[来源](https://example.org/)\n\n`x_y`<br/>**正文**\n\n```text\n*literal*\n```")
        assertEquals("来源", rows.first().node.readingText())
        assertEquals("https://example.org/", rows.first().node.firstChild.referenceDestination())
        assertEquals("x_y\n正文", rows[1].node.readingText())
        assertEquals("*literal*\n", rows[2].node.readingText())
        assertTrue(parseReport("  ").isEmpty())
    }
}
