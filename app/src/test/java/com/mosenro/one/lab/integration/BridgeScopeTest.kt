package com.mosenro.one.lab.integration

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BridgeScopeTest {
    @Test fun offlineAndOnlineViewsRequireBothEventScopeAndExactPath() {
        val authorized = BridgeCatalog("test", emptyList(), setOf("events"), setOf("/v2/events"))
        assertTrue(authorized.eventsAvailable)
        assertFalse(authorized.copy(scopes = emptySet()).eventsAvailable)
        assertFalse(authorized.copy(paths = emptySet()).eventsAvailable)
        assertFalse(authorized.copy(paths = setOf("/v2/events/other")).eventsAvailable)
    }
}
