package io.github.jovalle.watchtower.tv.auth

import android.content.SharedPreferences
import io.github.jovalle.watchtower.tv.api.ApiException
import io.github.jovalle.watchtower.tv.api.HttpClients
import io.github.jovalle.watchtower.tv.api.WatchtowerApi
import java.lang.reflect.Proxy
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNull
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SessionManagerIdentityTest {
    @Test fun freshInstallStartsAtHostedPairingWithoutRememberingAnUnlinkedServer() = runTest {
        val manager = manager(FakeSessionCredentialStore(null), backgroundScope)

        manager.start()

        val ready = manager.state.value as AuthState.ReadyToPair
        assertEquals("https://watchtower.zip/", ready.baseUrl.toString())
        manager.changeServer()
        assertTrue(manager.state.value is AuthState.NeedsServer)
    }

    @Test fun rememberedServerTakesPrecedenceOverTheBuildDefault() = runTest {
        val manager = manager(
            FakeSessionCredentialStore(null), backgroundScope,
            rememberedServer = "https://remembered.example/",
            configuredServer = "https://configured.example/",
        )
        manager.start()
        assertEquals("https://remembered.example/", (manager.state.value as AuthState.ReadyToPair).baseUrl.toString())
    }

    @Test fun pairingChecksTheConfiguredServerBeforeRequestingADeviceCode() = runTest {
        MockWebServer().use { server ->
            server.start()
            val origin = server.url("/")
            server.enqueue(MockResponse(body = """{
                "apiVersion":1,"product":"Watchtower","serverVersion":"2.0.0","configured":true,
                "features":{"pairing":true,"profiles":false,"rooms":false},
                "compatibility":{"minClientVersionCode":null,"upgradeMessage":null},
                "pairing":{"verificationPath":"/link","platforms":["android-tv","android"]}
            }"""))
            server.enqueue(MockResponse(body = """{
                "userCode":"BCDF-GHJK","verificationUri":"${origin}link",
                "verificationUriComplete":"${origin}link?code=BCDFGHJK","pollingSecret":"synthetic",
                "expiresInMs":120000,"intervalMs":5000
            }"""))
            val manager = manager(
                FakeSessionCredentialStore(null), backgroundScope,
                configuredServer = origin.toString(), allowCleartext = true,
            )

            manager.start()
            val states = manager.pair().take(2).toList()

            assertEquals(PairingState.Requesting, states.first())
            assertEquals("${origin}link?code=BCDFGHJK", (states.last() as PairingState.Waiting).verificationUriComplete)
            assertEquals("/api/v1/instance", server.takeRequest(1, TimeUnit.SECONDS)?.target)
            assertEquals("/api/v1/device-authorizations", server.takeRequest(1, TimeUnit.SECONDS)?.target)
        }
    }

    @Test fun expiredStoredCredentialEmitsOneRemovalBeforeSignedOutState() = runTest {
        val stored = StoredCredential(
            baseUrl = "https://watchtower.test/",
            accessToken = "token",
            deviceSessionId = "device",
            identityVersion = 7,
            expiresAtMs = 1_000,
            me = null,
        )
        val credentialStore = FakeSessionCredentialStore(stored)
        val manager = manager(credentialStore, backgroundScope)
        val observed = mutableListOf<Pair<IdentityChange, AuthState>>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            manager.identityChanges.collect { observed += it to manager.state.value }
        }

        manager.start()

        val (change, stateAtEmission) = observed.single()
        assertEquals("https://watchtower.test/", change.previous?.baseUrl.toString())
        assertEquals("device", change.previous?.deviceSessionId)
        assertEquals(7L, change.previous?.identityVersion)
        assertNull(change.current)
        assertEquals(AuthState.Starting, stateAtEmission)
        assertTrue(manager.state.value is AuthState.ReadyToPair)
        assertEquals(1, credentialStore.clearCount)
    }

    @Test fun malformedStoredCredentialStillRequestsIdentityRemoval() {
        val stored = StoredCredential("not a URL", "token", "device", 7, 1_000, null)

        val action = storedCredentialAction(stored, wallClockMs = 0)
        val change = (action as StoredCredentialAction.Discard).identityChange

        assertNull(change.previous)
        assertNull(change.current)
    }

    @Test fun unexpiredStoredCredentialIsRestored() {
        val stored = StoredCredential("https://watchtower.test/", "token", "device", 7, 10_000, null)

        val action = storedCredentialAction(stored, wallClockMs = 9_999)

        assertEquals("device", (action as StoredCredentialAction.Restore).snapshot.deviceSessionId)
    }

    @Test fun authenticatedFailureEmitsExactlyOneRemovalAndSignsOut() = runTest {
        val stored = StoredCredential("https://watchtower.test/", "token", "device", 7, 100_000_000, null)
        val credentialStore = FakeSessionCredentialStore(stored)
        val managerScope = CoroutineScope(SupervisorJob() + UnconfinedTestDispatcher(testScheduler))
        val manager = manager(credentialStore, managerScope)
        val observed = mutableListOf<Pair<IdentityChange, AuthState>>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            manager.identityChanges.collect { observed += it to manager.state.value }
        }
        manager.start()
        observed.clear()
        val snapshot = requireNotNull(manager.current())

        manager.onAuthenticatedFailure(snapshot, ApiException(401, "session_expired", "Expired", false, null, null))

        val change = observed.single().first
        assertEquals(snapshot, change.previous)
        assertNull(change.current)
        assertTrue(manager.state.value is AuthState.ReadyToPair)
        assertEquals(1, credentialStore.clearCount)
        managerScope.cancel()
    }

    private fun manager(
        store: SessionCredentialStore,
        scope: kotlinx.coroutines.CoroutineScope,
        rememberedServer: String? = null,
        configuredServer: String = "",
        allowCleartext: Boolean = false,
    ) = SessionManager(
        api = WatchtowerApi(HttpClients("session-test")),
        store = store,
        prefs = preferences(rememberedServer),
        appScope = scope,
        device = DeviceInfo("Test TV", null, "test", 1),
        allowCleartext = allowCleartext,
        elapsedRealtime = { 0 },
        wallClock = { 86_401_001 },
        configuredServer = configuredServer,
    )

    private fun preferences(rememberedServer: String?): SharedPreferences = Proxy.newProxyInstance(
        SharedPreferences::class.java.classLoader,
        arrayOf(SharedPreferences::class.java),
    ) { _, method, arguments ->
        when (method.name) {
            "getString" -> if (arguments?.get(0) == "base_url") rememberedServer else arguments?.get(1)
            "contains" -> false
            "getAll" -> emptyMap<String, Any>()
            else -> throw UnsupportedOperationException("Unexpected SharedPreferences call: ${method.name}")
        }
    } as SharedPreferences
}

private class FakeSessionCredentialStore(private var credential: StoredCredential?) : SessionCredentialStore {
    var clearCount = 0
        private set

    override fun read() = credential
    override fun write(credential: StoredCredential) { this.credential = credential }
    override fun clear() { credential = null; clearCount++ }
}
