package com.mosenro.one.lab.integration

import java.security.MessageDigest
import org.json.JSONObject

/** Canonical fields, not a JSON serialization. Prefix each UTF-8 value with its byte length.
 * Null is "-:", distinct from the empty string "0:". */
internal fun projectionDigest(vararg fields: String?): String {
    val hash = MessageDigest.getInstance("SHA-256")
    for (field in fields) {
        val data = field?.toByteArray(Charsets.UTF_8)
        hash.update(((data?.size?.toString() ?: "-") + ":").toByteArray(Charsets.US_ASCII))
        if (data != null) hash.update(data)
    }
    return hash.digest().joinToString("") { "%02x".format(it.toInt() and 255) }
}

internal fun BridgeEvent.fingerprint() = projectionDigest(id, type, at, subject, state, source, priority)

internal data class EventGrant(val scope: String, val id: String, val version: String, val sha256: String) {
    fun current(catalog: BridgeCatalog) = catalog.resources.any {
        it.scope == scope && it.id == id && it.version == version
    }
}

// Rechecked against the six approved event projections and the corresponding handoff subjects.
// The two Office execution IDs are child subjects of the one approved Office task.
private val fixedEvents by lazy {
    fun pin(item: BridgeResource, digest: String) = EventGrant(item.scope, item.id, item.version, digest)
    setOf(
        pin(BridgeResource.BAW, "1165dfc14e7deeb0d30c933b54e59aa8b9e5abacd6bd7de9a395ceb2d00d8ff5"),
        pin(BridgeResource.KOTLER, "29e03a9ceabb83a597bd3b7c9935f18536ae537a660c2187eb9eb308e11bd9cd"),
        pin(BridgeResource.OFFICE, "c189fc0ea16dc2d85f44bdaeaad6e9d34f7b00a258c2d22906ce4da1f5ae8aec"),
        pin(BridgeResource.RC124, "c3039b0b229827c47afcbb3e707dcedc4279bdb3e90085b56e2e1db8ba01f4c9"),
        pin(BridgeResource.RC125, "f5d9f3f91dee844a461964d8e91cb817b79df5bb777b8a5076745777c11bc962"),
        pin(BridgeResource.OFFICE, "2b3eb84b220d0e146aa428f3efca59136521e5632ec829ad7e74defe7817b9ff"),
    )
}

internal fun JSONObject.eventGrants(isolated: Boolean, contract: String?): Set<EventGrant> {
    if (contract == null) return if (isolated) emptySet() else fixedEvents
    val items = optJSONArray("event_grants") ?: return emptySet()
    val proposed = List(items.length()) {
        val item = items.getJSONObject(it)
        EventGrant(identifier(item.getString("scope")), identifier(item.getString("id")),
            item.strictPositive("version").toString(), item.getString("sha256").also { digest ->
                require(digest.matches(Regex("[0-9a-f]{64}")))
            })
    }
    require(proposed.distinctBy { it.sha256 }.size == proposed.size)
    return if (isolated) proposed.toSet() else proposed.intersect(fixedEvents)
}

internal fun BridgeCatalog.authorizedEvents(incoming: List<BridgeEvent>): List<BridgeEvent> {
    if (!eventsAvailable) return emptyList()
    val grants = eventGrants.filter { it.current(this) }.associateBy { it.sha256 }
    // Recheck every projection before deduplication. A conflicting duplicate cannot hide the valid event.
    return incoming.filter { event ->
        val grant = grants[event.fingerprint()] ?: return@filter false
        if (isolated) event.subject == grant.id else grant in fixedEvents
    }.distinctBy { it.id }.sortedByDescending { java.time.Instant.parse(it.at) }
}

/** The grant identifies the parent of an Office execution even when another task is
 * selected. Verify the child again in the returned revision before opening or marking read. */
internal fun BridgeCatalog.eventResource(event: BridgeEvent): BridgeResource? {
    if (authorizedEvents(listOf(event)).isEmpty()) return null
    val grant = eventGrants.singleOrNull { it.sha256 == event.fingerprint() } ?: return null
    return resources.singleOrNull {
        it.scope == grant.scope && it.version == grant.version && it.id == grant.id && it.isolated == isolated &&
            (it.scope == "office" || it.id == event.subject)
    }
}

internal val BridgeCatalog.acceptanceAvailable: Boolean get() {
    if ("/v1/acceptance" !in legacyPaths) return false
    if (isolated) return contract == BRIDGE_003 && "lab.acceptance" in scopes
    return "/v1/data-center/datasets" in legacyPaths && modules.singleOrNull { it.id == "DEP-001" }?.let {
        it.permission == "fixed_resource_read" && it.state == "serving"
    } == true && listOf(BridgeResource.RC125, BridgeResource.OFFICE).all { pinned ->
        find(pinned.module, pinned.assetId, pinned.version)?.id == pinned.id
    }
}

/** Published dataset versions change. Pin dataset identity, not the latest publication date. */
internal val BridgeCatalog.standaloneDatasets: Boolean get() =
    !isolated && contract == null && !acceptanceAvailable &&
        "/v1/data-center/datasets" in legacyPaths && modules.singleOrNull { it.id == "DEP-001" }?.let {
            it.permission == "fixed_resource_read" && it.state == "serving"
        } == true

internal fun requireDatasetIdentities(datasets: List<BridgeDataset>, isolated: Boolean) {
    val expected = if (isolated) setOf("8f234bd3bedf811fa5a837e6fae2b1e84aafa955278cae0c0ce6c1104261b296")
        else setOf(
            "92634061d7c74ebf2d32baffac5d7c22d8f6db00c615f8cb53b14db5900f1d31",
            "0180c68f2a4ab6a998023c1f53be5b4cd1e3d1dfda51d5c15e5513a9fd78c233",
            "dfcc7dbe1fc26a1ee30bcabf40fe3aa97055e90c8afc36c3eb8be968dd5f3383",
        )
    val identities = datasets.map { projectionDigest(it.id, it.name, it.market, it.frequency, it.source, it.offset) }
    require(identities.size == expected.size && identities.toSet() == expected)
}

internal fun BridgeAcceptance.requireApprovedProjection(isolated: Boolean) {
    requireDatasetIdentities(datasets, isolated)
    val core = projectionDigest(run.id, run.dataset, run.framework, asset.id, asset.version,
        task.id, task.project, task.revision.toString())
    require(core == if (isolated) "9abdd3f906d44a22919e07aa7ca195285aab3a589cb1c4c46cb116368a99a661"
        else "bb6174416aa7c43774f347e25905ad3a90fa1dae2a362902207316cb97d1e028")
}

// A 404 is a compatibility signal only on the original approved 001 issuer, before this
// installation has ever received a 002 catalog from that issuer. Never downgrade on denial.
internal const val ORIGINAL_BRIDGE_ISSUER = "44a1febab17bef82d39574fa8da4b522ebd914857cbcb21508ee56c93af80a72"
internal fun allowLegacyOnly(status: Int, catalogSeen: Boolean, issuerFingerprint: String) =
    status == 404 && !catalogSeen && issuerFingerprint == ORIGINAL_BRIDGE_ISSUER
