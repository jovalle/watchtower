package io.github.jovalle.watchtower.tv.playback

import androidx.activity.ComponentActivity
import androidx.media3.common.Player
import androidx.test.core.app.ActivityScenario
import io.github.jovalle.watchtower.tv.api.WatchtowerJson
import io.github.jovalle.watchtower.tv.fixtures.TvServer
import io.github.jovalle.watchtower.tv.fixtures.fixturePlayback
import io.github.jovalle.watchtower.tv.fixtures.jsonResponse
import io.github.jovalle.watchtower.tv.navigation.PlayerRoute
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class PlaybackLifecycleTest {
    @Test fun onlinePlaybackWaitsForStartWhenNegotiationFinishesAfterStop() {
        val negotiating = CountDownLatch(1)
        val finishNegotiating = CountDownLatch(1)
        val mediaRequested = CountDownLatch(1)
        TvServer { request ->
            when (request.url.encodedPath) {
                "/api/v1/playback" -> {
                    negotiating.countDown()
                    check(finishNegotiating.await(10, TimeUnit.SECONDS))
                    jsonResponse(WatchtowerJson.encodeToString(fixturePlayback()))
                }
                "/api/v1/fixture.mp4" -> {
                    mediaRequested.countDown()
                    null
                }
                else -> null
            }
        }.use { fixture ->
            runBlocking { fixture.graph.session.start() }
            ActivityScenario.launch(ComponentActivity::class.java).use { scenario ->
                lateinit var controller: PlaybackController
                scenario.onActivity { activity ->
                    controller = PlaybackController(activity, fixture.graph, PlayerRoute("101"), {}, {})
                }
                try {
                    assertTrue("Playback negotiation never started", negotiating.await(5, TimeUnit.SECONDS))
                    scenario.onActivity { controller.onStop() }
                    finishNegotiating.countDown()
                    runBlocking { withTimeout(5_000) { controller.state.first { it.descriptor != null } } }

                    var playbackState = Player.STATE_BUFFERING
                    var playWhenReady = true
                    scenario.onActivity {
                        playbackState = controller.surfacePlayer.playbackState
                        playWhenReady = controller.surfacePlayer.playWhenReady
                    }
                    assertEquals(Player.STATE_IDLE, playbackState)
                    assertFalse(playWhenReady)
                    assertFalse("Media was requested before onStart", mediaRequested.await(250, TimeUnit.MILLISECONDS))

                    scenario.onActivity {
                        controller.onStart()
                        playWhenReady = controller.surfacePlayer.playWhenReady
                    }
                    assertTrue(playWhenReady)
                    assertTrue("Deferred playback did not request media", mediaRequested.await(5, TimeUnit.SECONDS))

                    scenario.onActivity {
                        controller.onStop()
                        controller.onStart()
                        playWhenReady = controller.surfacePlayer.playWhenReady
                    }
                    assertFalse("An ordinary restart should remain paused", playWhenReady)
                } finally {
                    finishNegotiating.countDown()
                    scenario.onActivity { controller.dispose() }
                }
            }
        }
    }
}
