package com.mosenro.one.lab

import com.mosenro.one.lab.integration.GatewayAddress
import java.net.URI
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GatewayAddressTest {
    @Test fun restrictsWebToAdvertisedHttpsPath() {
        val address = GatewayAddress("https://BASE.example:443/bridge/")
        assertEquals("https://base.example/bridge", address.issuer)
        assertTrue(address.allows(URI("https://base.example:443/bridge/web/report?q=hello"), "/web"))
        for (target in listOf(
            "https://base.example/bridge/web-other", "http://base.example/bridge/web/report",
            "https://base.example:444/bridge/web/report", "https://base.example.evil/bridge/web",
            "https://base.example/bridge/web/../private", "https://base.example/bridge/web/%2e%2e/private",
            "https://user@base.example/bridge/web", "https://base.example/bridge/web/a%2fb",
        )) assertFalse(target, address.allows(URI(target), "/web"))
    }

    @Test fun rejectsCredentialsQueriesAndTraversalInGatewaySetting() {
        for (address in listOf(
            "http://base.example", "https://me:password@base.example",
            "https://base.example/?password=x", "https://base.example/bridge/../private",
            "https://base.example/bridge#fragment",
        )) assertTrue(address, runCatching { GatewayAddress(address) }.isFailure)
    }
}
