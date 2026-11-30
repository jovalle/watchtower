package io.github.jovalle.watchtower.tv.pairing

import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import androidx.test.platform.app.InstrumentationRegistry
import io.github.jovalle.watchtower.tv.WatchtowerApp
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Test

class LanDiscoveryTest {
    @Test fun discoversAndValidatesAnAdvertisedServer() = runBlocking {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as WatchtowerApp
        val manager = checkNotNull(app.getSystemService(NsdManager::class.java))
        MockWebServer().use { server ->
            server.start()
            val origin = server.url("/")
            server.enqueue(MockResponse.Builder().body("""
                {"apiVersion":1,"product":"Watchtower","serverVersion":"1.9.0","configured":true,
                "features":{"pairing":true,"profiles":false,"rooms":false},
                "compatibility":{"minClientVersionCode":null,"upgradeMessage":null},
                "pairing":{"verificationPath":"/link"}}
            """.trimIndent()).build())
            val advertised = NsdServiceInfo().apply {
                serviceName = "Watchtower TV test ${server.port}"
                serviceType = "_watchtower._tcp."
                port = server.port
                setAttribute("url", origin.toString())
            }
            val registered = CompletableDeferred<Unit>()
            val listener = object : NsdManager.RegistrationListener {
                override fun onServiceRegistered(info: NsdServiceInfo) { registered.complete(Unit) }
                override fun onRegistrationFailed(info: NsdServiceInfo, errorCode: Int) {
                    registered.completeExceptionally(AssertionError("DNS-SD registration failed: $errorCode"))
                }
                override fun onUnregistrationFailed(info: NsdServiceInfo, errorCode: Int) = Unit
                override fun onServiceUnregistered(info: NsdServiceInfo) = Unit
            }
            manager.registerService(advertised, NsdManager.PROTOCOL_DNS_SD, listener)
            try {
                withTimeout(7_000) { registered.await() }
                val found = CompletableDeferred<DiscoveredServer>()
                val scan = launch {
                    discoverServers(manager, true, { it == origin && app.graph.session.canPair(it) }) { found.complete(it) }
                }
                try {
                    assertEquals(origin, withTimeout(8_000) { found.await() }.origin)
                    assertEquals("/api/v1/instance", server.takeRequest().target)
                } finally {
                    scan.cancelAndJoin()
                }
            } finally {
                manager.unregisterService(listener)
            }
        }
    }
}
