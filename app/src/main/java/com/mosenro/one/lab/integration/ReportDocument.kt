package com.mosenro.one.lab.integration

import org.commonmark.ext.gfm.tables.TableBlock
import org.commonmark.ext.gfm.tables.TablesExtension
import org.commonmark.node.BlockQuote
import org.commonmark.node.Code
import org.commonmark.node.FencedCodeBlock
import org.commonmark.node.HardLineBreak
import org.commonmark.node.HtmlBlock
import org.commonmark.node.HtmlInline
import org.commonmark.node.Image
import org.commonmark.node.IndentedCodeBlock
import org.commonmark.node.Link
import org.commonmark.node.LinkReferenceDefinition
import org.commonmark.node.ListBlock
import org.commonmark.node.Node
import org.commonmark.node.OrderedList
import org.commonmark.node.SoftLineBreak
import org.commonmark.node.Text
import org.commonmark.parser.Parser

internal data class ReportBlock(
    val node: Node,
    val indent: Int = 0,
    val marker: String? = null,
    val quote: Boolean = false,
)

private val parser = Parser.builder().extensions(listOf(TablesExtension.create())).build()

private fun Node.children() = generateSequence(firstChild) { it.next }

/** Keep each paragraph independently measurable, including those in long or nested lists. */
internal fun parseReport(markdown: String): List<ReportBlock> = buildList {
    fun collect(block: ReportBlock) {
        val node = block.node
        when (node) {
            is BlockQuote -> node.children().forEach { collect(block.copy(node = it, quote = true)) }
            is ListBlock -> {
                val start = (node as? OrderedList)?.markerStartNumber
                node.children().forEachIndexed { index, item ->
                    val label = if (start == null) "•" else "${start + index}."
                    item.children().forEachIndexed { childIndex, child ->
                        collect(block.copy(node = child, indent = block.indent + 1,
                            marker = label.takeIf { childIndex == 0 }))
                    }
                }
            }
            is LinkReferenceDefinition -> Unit
            else -> add(block)
        }
    }
    parser.parse(markdown).children().forEach { collect(ReportBlock(it)) }
}

internal fun TableBlock.reportRows(): List<List<Node>> =
    children().flatMap { it.children() }.map { row -> row.children().toList() }.toList()

/** All links, images and HTML are inert. A report can never start a fetch or run active content. */
internal fun Node.readingText(): String = when (this) {
    is Text -> literal
    is Code -> literal
    is IndentedCodeBlock -> literal
    is FencedCodeBlock -> literal
    is SoftLineBreak, is HardLineBreak -> "\n"
    is HtmlInline -> if (literal.replace(" ", "").lowercase() in setOf("<br>", "<br/>")) "\n" else ""
    is HtmlBlock -> literal
    else -> children().joinToString("") { it.readingText() }
}

internal fun Node.referenceDestination(): String? = when (this) {
    is Link -> destination
    is Image -> destination
    else -> null
}?.takeUnless { it.isBlank() || it == readingText() }
