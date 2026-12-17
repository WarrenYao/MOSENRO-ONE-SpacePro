package com.mosenro.one.lab.integration

import com.mosenro.one.lab.office.draftId

/** A display preference, never a data cache, grant, or instruction to download. */
internal data class CurveBookmark(
    val window: CurveWindow = CurveWindow.FULL,
    val evidence: Boolean = false,
    val focus: Int? = null,
) {
    fun encode() = listOf(window.name, if (evidence) "1" else "0", focus?.toString() ?: "-").joinToString("/")

    companion object {
        fun decode(raw: String?, count: Int, aligned: Boolean): CurveBookmark {
            val parts = raw?.split('/') ?: return CurveBookmark()
            if (parts.size != 3 || count !in 1..2) return CurveBookmark()
            val window = CurveWindow.entries.find { it.name == parts[0] } ?: return CurveBookmark()
            if (parts[1] !in setOf("0", "1")) return CurveBookmark()
            val focus = when {
                parts[2] == "-" -> null
                count == 2 && parts[2] in setOf("0", "1") -> parts[2].toInt()
                else -> return CurveBookmark()
            }
            return CurveBookmark(if (aligned) window else CurveWindow.FULL, aligned && parts[1] == "1", focus)
        }
    }
}

// Do not share reading state between two instances, issuers, versions or reversed comparison pairs.
internal data class CurveReader(val workspace: String, val instance: String? = null) {
    fun key(issuer: String, sources: List<BridgeRunCurve>): String {
        require(sources.size == if (instance == null) 2 else 1)
        val identities = sources.map { source ->
            val ref = source.resource
            draftId(ref.module, ref.id, ref.assetId, ref.version, source.expectedSha256, ref.isolated.toString())
        }
        return draftId("chart-view-v1", workspace, instance.orEmpty(), issuer, *identities.toTypedArray())
    }
}
