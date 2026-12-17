package com.mosenro.one.lab.integration

/** The reader and assistant use the same source, including older layered reports. */
internal val AssetRecord.founderBrief: String
    get() = summary.ifBlank { reportLayers["创始人研究简报"].orEmpty() }

private val conclusion = Regex("""^[一二三四五六七八九十\d.、)）\s]*(?:核心|主要|研究|最终|关键|一句话)?(?:结论|发现|摘要|总结|观点|判断)""")
private val metadata = Regex(
    """^(?:[a-zA-Z][\w.-]*|标题|作者|日期|时间|创建时间|更新时间|发布时间|来源|版本|状态|编号|任务|报告编号|任务编号|负责人|附件|证据|链接)\s*[:：=]"""
)
private val listMarker = Regex("""^(?:[-+*>]|\d+[.)、])\s+""")
private val boldLabel = Regex("""^\*\*([^*]+?)\*\*\s*[:：]\s*""")

/** Pick one source line. Never join Markdown nodes or interpolate conclusions between paragraphs. */
private fun AssetRecord.quoteFrom(source: String, preferConclusion: Boolean): String? {
    var first: String? = null
    var technical: String? = null
    var inConclusion = false
    var fence: String? = null
    for (raw in source.lineSequence()) {
        val line = raw.trim()
        if (fence != null) {
            if (line.startsWith(fence)) fence = null
            continue
        }
        if (line.startsWith("```") || line.startsWith("~~~")) {
            fence = line.take(3)
            continue
        }
        val quote = line.replaceFirst(listMarker, "").trim()
        val label = quote.trimStart('#', '*', ' ', '_').replace("**", "")
        val heading = conclusion.find(label)
        if (line.startsWith('#') || label.trimEnd(':', '：', ' ') == heading?.value) {
            inConclusion = heading != null
            continue
        }
        if (label.isBlank() || label == title || metadata.containsMatchIn(label) ||
            quote.startsWith('|') || quote.startsWith('<') || quote.startsWith('[') ||
            quote.startsWith("![") || quote.startsWith('`') || label.none(Char::isLetter) ||
            label.all { it.code < 128 && !it.isWhitespace() }) continue
        if (!preferConclusion) return quote
        if (inConclusion || heading != null) {
            if ('`' !in quote) return quote
            if (technical == null) technical = quote
        }
        if (first == null) first = quote
    }
    return technical ?: first
}

internal fun AssetRecord.assistantReportExcerpt(): String {
    val brief = founderBrief
    val native = brief.takeIf(String::isNotBlank)?.let { quoteFrom(it, preferConclusion = false) }
    val note = when {
        native != null -> "创始人简报摘录"
        brief.isBlank() -> "未提供创始人简报。报告原文摘录"
        else -> "报告原文摘录"
    }
    val quote = native ?: quoteFrom(content, preferConclusion = true)
        ?: return if (brief.isBlank()) "未提供创始人简报，未找到可摘录的正文。" else "请在阅读窗核对原文。"
    val label = boldLabel.find(quote)?.takeIf { it.value.length < quote.length }
    val context = label?.let { " · ${it.groupValues[1]}" }.orEmpty()
    val body = quote.drop(label?.value?.length ?: 0)
    val excerpt = body.previewSentence()
    val clipped = if (excerpt.length < body.length) "（已截取）" else ""
    return "$note$context$clipped\n「$excerpt」"
}

// Aim for the existing preview length. Let a single long sentence finish before cutting it.
private fun String.previewSentence(): String {
    val target = 90
    val size = codePointCount(0, length)
    if (size <= target) return this
    val prefix = take(offsetByCodePoints(0, target))
    val sentence = prefix.indexOfLast { it in "。！？" }
    if (sentence >= 0) return prefix.take(sentence + 1)
    val next = take(offsetByCodePoints(0, minOf(size, target * 2))).indexOfFirst { it in "。！？" }
    if (next >= 0) return take(next + 1)
    val pause = prefix.indexOfLast { it in "；，、 " }
    return if (pause >= 0) prefix.take(pause + 1) else prefix
}
