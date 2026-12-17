package com.mosenro.one.lab.objects

import com.mosenro.one.lab.integration.BridgeCatalog
import com.mosenro.one.lab.workspace.WorkspaceStore

/** Only a verified label carries metadata. Local ordinals never use the resource or object ID. */
internal class ReferenceLabel(val name: String, private val visible: ResourceRef?) {
    val verified get() = visible != null
    val detail get() = visible?.let { "v${it.version}   ·   ${it.updatedAt ?: it.module}" } ?: "仅保留本地引用"
    val reportHeading get() = visible?.let { "$name · v${it.version}" } ?: name

    fun tileCaption(sync: String) = visible?.let { ref ->
        "v${ref.version}   ·   $sync" + (ref.updatedAt?.let { "   ·   ${it.take(10)}" } ?: "")
    } ?: detail

    fun extractName(reports: Boolean) = if (reports) name else visible?.id ?: name
    fun memberDetail(reports: Boolean) = visible?.let { "${extractName(reports)} v${it.version}" } ?: name
}

internal fun SpatialObject.referenceLabel(
    activeIssuer: String?, authDenied: Boolean, catalog: BridgeCatalog?, hasPreview: Boolean, ordinal: Int? = null,
): ReferenceLabel {
    val ref = reference
    val reason = when {
        ref.issuer == null -> if (ref.provenance == Provenance.AUTHORIZED) "引用 · 来源待核验" else null
        authDenied -> "引用 · 授权失效"
        activeIssuer != ref.issuer -> "引用 · 请连接原来源"
        ref.module.startsWith("bridge002.") ->
            if (catalog?.find(ref.module, ref.id, ref.version) == null) "引用 · 版本未获核验" else null
        hasPreview -> null
        else -> "已保存引用 · 待读取"
    }
    if (reason == null) return ReferenceLabel(title, ref)
    return ReferenceLabel(if (ordinal == null) reason else "$reason · $ordinal", null)
}

internal fun SpatialObject.referenceLabel(store: WorkspaceStore, ordinal: Int? = null): ReferenceLabel {
    val active = store.enterprise
    return referenceLabel(active.access?.takeIf { it.isActive }?.issuer, active.authDenied, active.catalog,
        reference.issuer != null && !reference.module.startsWith("bridge002.") && store.readonly.preview(reference) != null,
        ordinal)
}

internal fun SpatialObject.displayName(store: WorkspaceStore): String = referenceLabel(store).name

/** An absent or stale catalog alone is not proof of withdrawal. */
internal fun ResourceRef.withdrawnRun(
    issuerNow: String?, directory: BridgeCatalog?, chartOnly: Boolean,
): Boolean {
    if (issuer == null || issuer != issuerNow || directory == null || module != "bridge002.rc") return false
    val run = directory.find(module, id, version) ?: return true
    return chartOnly && "${run.path}/curve.csv" !in directory.paths
}
