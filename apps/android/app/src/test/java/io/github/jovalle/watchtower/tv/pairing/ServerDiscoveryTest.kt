package io.github.jovalle.watchtower.tv.pairing

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ServerDiscoveryTest {
    @Test fun configuredAndRememberedAddressesAreValidatedEvenWithoutLanDiscovery() = runBlocking {
        val checked = mutableListOf<String>()
        val found = mutableListOf<DiscoveredServer>()
        discoverServers(
            manager = null,
            allowCleartext = false,
            canPair = {
                checked.add(it.host)
                it.host == "play.example"
            },
            knownAddresses = listOf("https://play.example", "play.example", "https://plex.example", "http://insecure.example"),
            onFound = { found.add(it) },
        )
        assertEquals(listOf("play.example", "plex.example"), checked.sorted())
        assertEquals(listOf("https://play.example/"), found.map { it.origin.toString() })
    }

    @Test fun advertisedHttpsOriginTakesPrecedenceOverLocalAddress() {
        assertEquals(
            "https://watchtower.example/",
            discoveredOrigin("https://watchtower.example", "192.168.1.20", 9001, false)?.toString(),
        )
    }

    @Test fun localHttpOnlyWorksInDebugBuilds() {
        assertEquals("http://192.168.1.20:9001/", discoveredOrigin(null, "192.168.1.20", 9001, true)?.toString())
        assertNull(discoveredOrigin(null, "192.168.1.20", 9001, false))
    }

    @Test fun barePublishedLanOriginRespectsCleartextPolicy() {
        assertEquals("http://watchtower.local/", discoveredOrigin("http://watchtower.local", "192.168.1.20", 80, true)?.toString())
        assertNull(discoveredOrigin("http://watchtower.local", "192.168.1.20", 80, false))
        assertEquals(
            "https://watchtower.example:8443/",
            discoveredOrigin("https://watchtower.example:8443", "192.168.1.20", 8443, false)?.toString(),
        )
    }

    @Test fun invalidAdvertisementDoesNotFallBackToHttp() {
        assertNull(discoveredOrigin("https://watchtower.example/link", "192.168.1.20", 9001, true))
        assertNull(discoveredOrigin(null, "192.168.1.20", 0, true))
    }
}
