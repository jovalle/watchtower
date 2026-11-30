package io.github.jovalle.watchtower.tv.playback

import android.view.KeyEvent
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.performClick
import androidx.core.view.descendants
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.PlayerView
import androidx.test.platform.app.InstrumentationRegistry
import io.github.jovalle.watchtower.tv.api.Autoplay
import io.github.jovalle.watchtower.tv.api.Marker
import io.github.jovalle.watchtower.tv.api.PlaybackDescriptor
import io.github.jovalle.watchtower.tv.api.PlaybackRequest
import io.github.jovalle.watchtower.tv.api.QualityOption
import io.github.jovalle.watchtower.tv.api.WatchtowerJson
import io.github.jovalle.watchtower.tv.fixtures.TvServer
import io.github.jovalle.watchtower.tv.fixtures.fixturePlayback
import io.github.jovalle.watchtower.tv.fixtures.jsonResponse
import io.github.jovalle.watchtower.tv.luma.screens.LumaPlayerScreen
import io.github.jovalle.watchtower.tv.luma.theme.LumaTheme
import io.github.jovalle.watchtower.tv.navigation.PlayerRoute
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule

@androidx.annotation.OptIn(UnstableApi::class)
abstract class PlayerScreenTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private lateinit var fixture: TvServer
    protected val playbackId = "fixture-playback"
    protected val playbackRequests = CopyOnWriteArrayList<PlaybackRequest>()
    protected val openedItems = CopyOnWriteArrayList<PlayerRoute>()
    protected val exited = AtomicBoolean()

    @After fun closePlayer() {
        // Dispose the player while its loopback API is still reachable.
        try {
            compose.activityRule.scenario.close()
        } finally {
            if (::fixture.isInitialized) fixture.close()
        }
    }

    protected fun launchPlayer(
        startPositionMs: Long = 0,
        pause: Boolean = true,
        configure: (PlaybackDescriptor) -> PlaybackDescriptor = { it },
    ) {
        fixture = TvServer { request ->
            if (request.url.encodedPath != "/api/v1/playback") {
                null
            } else {
                val body = WatchtowerJson.decodeFromString<PlaybackRequest>(requireNotNull(request.body).utf8())
                playbackRequests += body
                val baseline = fixturePlayback(startPositionMs = body.startPositionMs ?: 0, requestedQuality = body.quality)
                val descriptor = baseline.copy(quality = baseline.quality.copy(options = qualityOptions))
                jsonResponse(WatchtowerJson.encodeToString(configure(descriptor)))
            }
        }
        runBlocking { fixture.graph.session.start() }
        assertEquals("The fixture session must be restored before playback", fixture.session, fixture.graph.session.current())
        compose.setContent {
            LumaTheme {
                LumaPlayerScreen(
                    graph = fixture.graph,
                    route = PlayerRoute("101", startPositionMs = startPositionMs),
                    imageLoader = null,
                    onExit = { exited.set(true) },
                    onOpenItem = { openedItems += it },
                )
            }
        }
        compose.waitUntil(10_000) {
            compose.runOnIdle { playerView().player?.playbackState == Player.STATE_READY }
        }
        if (pause) {
            compose.waitUntil(5_000) { compose.onAllNodes(controlMatcher("Pause")).fetchSemanticsNodes().isNotEmpty() }
            control("Pause").performClick()
            compose.waitUntil(5_000) { compose.runOnIdle { playerView().player?.playWhenReady == false } }
        }
    }

    protected fun playerView() = compose.activity.findViewById<ViewGroup>(android.R.id.content)
        .descendants.filterIsInstance<PlayerView>().single()

    protected fun player(): Player = requireNotNull(playerView().player)

    protected fun playerPositionMs(): Long = player().currentPosition

    protected fun awaitPlayerPosition(positionMs: Long) {
        compose.waitUntil(5_000) { compose.runOnIdle { playerPositionMs() == positionMs } }
    }

    protected fun profilePrefs(profileId: String = fixture.me.profile.userId) =
        fixture.graph.localPlaybackPrefs.get(fixture.me.server.machineId, profileId)

    protected fun controlMatcher(label: String) = hasContentDescription(label)

    protected fun rowMatcher(label: String) = hasText(label) and hasClickAction()

    protected fun control(label: String) = compose.onNode(controlMatcher(label))

    protected fun row(label: String) = compose.onNode(rowMatcher(label))

    protected fun awaitFocus(matcher: SemanticsMatcher) {
        compose.waitUntil(3_000) {
            compose.onAllNodes(matcher and isFocused()).fetchSemanticsNodes().isNotEmpty()
        }
    }

    protected fun hardwareBack() = pressRemoteKey(KeyEvent.KEYCODE_BACK)

    protected fun pressRemoteKey(keyCode: Int) {
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(keyCode)
        compose.waitForIdle()
    }

    protected fun PlaybackDescriptor.withNextEpisode(autoPlay: Boolean): PlaybackDescriptor {
        val next = item.copy(ratingKey = "102", title = "Next Episode", episodeNumber = 2)
        return copy(
            item = item.copy(type = "episode", episodeNumber = 1),
            nextItem = next.copy(type = "episode"),
            autoplay = Autoplay(false, autoPlay),
            markers = if (autoPlay) listOf(Marker("credits", 0, durationMs, true)) else emptyList(),
        )
    }
}

private val qualityOptions = listOf(
    QualityOption("original", "Original", null, null),
    QualityOption("1080p-20", "1080p · 20 Mbps", 20_000, "1920x1080"),
    QualityOption("480p-1.5", "480p · 1.5 Mbps", 1_500, "720x480"),
)
