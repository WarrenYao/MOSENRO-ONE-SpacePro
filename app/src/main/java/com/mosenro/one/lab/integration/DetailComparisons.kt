package com.mosenro.one.lab.integration

import androidx.compose.runtime.mutableStateMapOf

// Transient per-session references. The caller rechecks both grants and versions on every render.
internal class DetailComparisons {
    private val windows = mutableStateMapOf<Pair<String?, String?>, Pair<BridgeResource, BridgeResource>>()

    fun peer(window: Pair<String?, String?>, source: BridgeResource?): BridgeResource? =
        windows[window]?.takeIf { it.first == source }?.second

    fun select(window: Pair<String?, String?>, source: BridgeResource, peer: BridgeResource) {
        windows[window] = source to peer
    }

    fun close(window: Pair<String?, String?>) { windows.remove(window) }
    fun clear() = windows.clear()
}
