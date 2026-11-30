package io.github.jovalle.watchtower.tv.playback

import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LanControlServerTest {
    @Test
    fun enforcesBearerTokenAndDispatchesCommands() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val server = LanControlServer(scope = scope, tokenProvider = { "secret-token" }, port = 0)
        val received = mutableListOf<PlaybackIntent>()
        server.attach(object : LanControlServer.Handler {
            override fun snapshot() = PlaybackUiState(title = "Dune: Part Two", isPlaying = true, positionMs = 12000, durationMs = 60000)
            override fun submit(intent: PlaybackIntent) { received += intent }
            override fun selectAudioById(streamId: String) = true
            override fun selectSubtitleById(streamId: String) = true
        })

        val port = server.start()
        try {
            // Unauthorized request rejected
            val unauth = URL("http://127.0.0.1:$port/v1/state").openConnection() as HttpURLConnection
            assertEquals(401, unauth.responseCode)

            // Authorized state read
            val stateConn = (URL("http://127.0.0.1:$port/v1/state").openConnection() as HttpURLConnection).apply {
                setRequestProperty("Authorization", "Bearer secret-token")
            }
            assertEquals(200, stateConn.responseCode)
            val body = stateConn.inputStream.bufferedReader().readText()
            assertTrue(body.contains("Dune: Part Two"))

            // Authorized toggle command
            val toggleConn = (URL("http://127.0.0.1:$port/v1/toggle").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                setRequestProperty("Authorization", "Bearer secret-token")
            }
            assertEquals(200, toggleConn.responseCode)
            assertEquals(listOf(PlaybackIntent.Toggle), received)
        } finally {
            server.stop()
            scope.cancel()
        }
    }
}
