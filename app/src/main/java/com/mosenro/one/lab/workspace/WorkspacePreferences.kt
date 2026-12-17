package com.mosenro.one.lab.workspace

import java.math.BigDecimal

internal data class WorkspacePreferences(
    val name: String = DEFAULT_NAME,
    val gapHundredths: Int = DEFAULT_GAP,
) {
    fun displayGap(): String = BigDecimal.valueOf(gapHundredths.toLong(), 2)
        .stripTrailingZeros().toPlainString()

    companion object {
        const val DEFAULT_NAME = "我的工作区"
        const val DEFAULT_GAP = 1_200
        const val MAX_GAP = 12_000
        private val gapFormat = Regex("(?:[0-9]{1,3}(?:[.,][0-9]{0,2})?|[.,][0-9]{1,2})")

        fun validName(input: String): String? = input.trim().takeIf {
            it.isNotEmpty() && it.none(Char::isISOControl)
        }

        fun fromInput(name: String, gap: String): WorkspacePreferences? {
            val cleanName = validName(name) ?: return null
            val text = gap.trim()
            if (!gapFormat.matches(text)) return null
            val value = text.replace(',', '.').toBigDecimal().movePointRight(2).intValueExact()
            if (value !in 0..MAX_GAP) return null
            return WorkspacePreferences(cleanName, value)
        }
    }
}
