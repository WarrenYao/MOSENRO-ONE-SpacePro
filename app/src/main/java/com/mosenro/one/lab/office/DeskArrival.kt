package com.mosenro.one.lab.office

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/** One daily startup per workspace. A mounted pane stays acknowledged even after its owner
 * closes it. Only a pane that never arrived is eligible for one recovery attempt. */
internal class DeskArrival {
    var missing by mutableStateOf(setOf(DeskPane.LEFT, DeskPane.RIGHT))
        private set

    fun mounted(pane: DeskPane) {
        if (pane in missing) missing = missing - pane
    }

    suspend fun open(
        eligible: () -> Boolean,
        visible: (DeskPane) -> Boolean,
        request: (DeskPane, Boolean) -> Unit,
    ) {
        for (retry in listOf(false, true)) {
            for (pane in missing) {
                if (!eligible()) return
                if (visible(pane)) mounted(pane)
                if (pane !in missing) continue
                request(pane, retry)
                if (pane in missing) withTimeoutOrNull(if (retry) 2000L else 1000L) {
                    snapshotFlow { pane !in missing || !eligible() }.first { it }
                }
            }
        }
    }
}
