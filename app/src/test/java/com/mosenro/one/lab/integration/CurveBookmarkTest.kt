package com.mosenro.one.lab.integration

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CurveBookmarkTest {
    private val a = BridgeRunCurve(BridgeResource.RC124, 52079)
    private val b = BridgeRunCurve(BridgeResource.RC125, 52079)

    @Test fun isolatedByOrderedPairVersionWorkspaceAndIssuer() {
        val reader = CurveReader("alpha")
        val pair = listOf(a, b)
        val key = reader.key("issuer", pair)
        assertTrue(key.matches(Regex("[0-9a-f]{64}")))
        assertNotEquals(key, reader.key("issuer", pair.reversed()))
        assertNotEquals(key, reader.key("other", pair))
        assertNotEquals(key, CurveReader("beta").key("issuer", pair))
        assertNotEquals(key, reader.key("issuer", listOf(a, b.copy(resource = b.resource.copy(isolated = true)))))
    }

    @Test fun separateInstancesHaveDifferentScopes() {
        val single = listOf(a)
        assertNotEquals(CurveReader("a", "1").key("issuer", single), CurveReader("a", "2").key("issuer", single))
    }

    @Test fun freshFilesMustBeAlignedForSavedRange() {
        val s = CurveBookmark(CurveWindow.QUARTER, true, 1)
        assertEquals(s, CurveBookmark.decode(s.encode(), 2, true))
        assertEquals(CurveBookmark(focus = 1), CurveBookmark.decode(s.encode(), 2, false))
        assertEquals(CurveBookmark(), CurveBookmark.decode(s.encode(), 1, true))
        val single = CurveBookmark(CurveWindow.YEAR)
        assertEquals(single, CurveBookmark.decode(single.encode(), 1, true))
    }

    @Test fun malformedOrMissingPreferencesFallBackToAllCurves() {
        for (bad in listOf(null, "", "FULL/2/0", "YEAR/1/2", "QUARTER/0/1/1", "bad/0/-")) {
            assertEquals(CurveBookmark(), CurveBookmark.decode(bad, 2, true))
        }
    }
}
