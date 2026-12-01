package io.github.jovalle.watchtower.tv.touch

import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.core.view.descendants
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.PlayerView
import androidx.test.platform.app.InstrumentationRegistry
import io.github.jovalle.watchtower.tv.api.IDENTITY_VERSION_HEADER
import io.github.jovalle.watchtower.tv.api.PlaybackPart
import io.github.jovalle.watchtower.tv.api.PlaybackRequest
import io.github.jovalle.watchtower.tv.api.WatchtowerJson
import io.github.jovalle.watchtower.tv.fixtures.TvServer
import io.github.jovalle.watchtower.tv.fixtures.fixtureMovie
import io.github.jovalle.watchtower.tv.fixtures.fixtureMovieJson
import io.github.jovalle.watchtower.tv.fixtures.fixturePlayback
import io.github.jovalle.watchtower.tv.fixtures.jsonResponse
import io.github.jovalle.watchtower.tv.offline.OfflineStatus
import io.github.jovalle.watchtower.tv.offline.OfflineTitle
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mockwebserver3.MockResponse
import mockwebserver3.RecordedRequest
import okio.Buffer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test

@androidx.annotation.OptIn(UnstableApi::class)
class TouchDownloadsTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun retriesAnIncompleteDownloadAndDeletesTheSavedFileFromLibrary() {
        val clip = InstrumentationRegistry.getInstrumentation().context.assets
            .open("playback-sample.mp4").use { it.readBytes() }
        val baseline = fixturePlayback()
        val path = "/api/v1/playback/${baseline.playbackId}/file/${baseline.media.partId}"
        val descriptor = baseline.copy(delivery = baseline.delivery.copy(
            parts = listOf(baseline.delivery.parts.single().copy(url = path)),
        ))
        val negotiations = CopyOnWriteArrayList<PlaybackRequest>()
        val transfers = CopyOnWriteArrayList<RecordedRequest>()
        TvServer { request ->
            when (request.url.encodedPath) {
                "/api/v1/home" -> jsonResponse("""{"hero":[$fixtureMovieJson],"rows":[],"errors":[]}""")
                "/api/v1/playback" -> {
                    negotiations += WatchtowerJson.decodeFromString<PlaybackRequest>(requireNotNull(request.body).utf8())
                    jsonResponse(WatchtowerJson.encodeToString(descriptor))
                }
                path -> {
                    transfers += request
                    if (transfers.size == 1) MockResponse.Builder().code(206).addHeader("Content-Type", "video/mp4")
                        .addHeader("Content-Range", "bytes 0-7/${clip.size}").body(Buffer().write(clip, 0, 8)).build()
                    else MockResponse.Builder().addHeader("Content-Type", "video/mp4").body(Buffer().write(clip)).build()
                }
                else -> null
            }
        }.use { fixture ->
            try {
                val key = requireNotNull(fixtureMovie.ratingKey)
                val downloads = fixture.graph.downloads
                runBlocking { fixture.graph.session.start() }
                compose.setContent {
                    val auth by fixture.graph.session.state.collectAsState()
                    TouchApp(fixture.graph, auth)
                }
                waitForDownloadText("Details")
                compose.onNodeWithText("Details").performClick()
                waitForDownloadText("Download")
                compose.onNodeWithText("Download").performClick()
                compose.onNodeWithText("Start Download").performClick()
                compose.waitUntil(10_000) {
                    compose.onAllNodes(androidx.compose.ui.test.hasContentDescription("Retry Download")).fetchSemanticsNodes().isNotEmpty()
                }
                compose.onNodeWithText("Retry").assertIsDisplayed()
                assertEquals(OfflineStatus.Failed, downloads.items.value.single().status)
                assertNull(runBlocking { downloads.playback(key) })

                compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
                compose.onNodeWithText("Library").performClick()
                compose.onNodeWithText("Downloads").performClick()
                compose.onNodeWithText("Play Download").assertDoesNotExist()
                compose.onNodeWithText("Retry Download").performClick()
                waitForDownloadText("Play Download")
                val file = requireNotNull(runBlocking { downloads.playback(key) }).file
                assertArrayEquals(clip, file.readBytes())
                assertEquals(listOf(key, key), negotiations.map { it.ratingKey })
                assertEquals(listOf("original", "original"), negotiations.map { it.quality })
                assertEquals(2, transfers.size)
                transfers.forEach { transfer ->
                    assertEquals("GET", transfer.method)
                    assertEquals("Bearer ${fixture.session.accessToken}", transfer.headers["Authorization"])
                    assertEquals(fixture.session.identityVersion.toString(), transfer.headers[IDENTITY_VERSION_HEADER])
                }

                compose.onNodeWithText("Delete Download").performClick()
                compose.onNode(hasText("Delete Download") and hasAnyAncestor(isDialog())).performClick()
                waitForDownloadText("No Downloads")
                assertFalse(file.exists())
                assertNull(runBlocking { downloads.playback(key) })
            } finally {
                compose.activityRule.scenario.close()
            }
        }
    }

    @Test fun playsBothDownloadedPartsWithTheOriginOffline() {
        val assets = InstrumentationRegistry.getInstrumentation().context.assets
        val firstClip = assets.open("playback-sample.mp4").use { it.readBytes() }
        val secondClip = assets.open("controls.mp4").use { it.readBytes() }
        val title = "Multipart Fixture"
        val firstPath = "/api/v1/playback/fixture-playback/file/part"
        val secondPath = "/api/v1/playback/fixture-playback/file/part-two"
        val baseline = fixturePlayback()
        val parts = listOf(
            PlaybackPart("part", 0, 0, 2_000, firstPath),
            PlaybackPart("part-two", 1, 2_000, 60_619, secondPath),
        )
        val duration = parts.sumOf { it.durationMs }
        val descriptor = baseline.copy(
            item = baseline.item.copy(title = title, durationMs = duration),
            durationMs = duration,
            delivery = baseline.delivery.copy(parts = parts),
        )
        val assetsByPath = mapOf(firstPath to firstClip, secondPath to secondClip)
        val fetched = CopyOnWriteArrayList<String>()

        TvServer { request ->
            val path = request.url.encodedPath
            when {
                path == "/api/v1/playback" && request.method == "POST" ->
                    jsonResponse(WatchtowerJson.encodeToString(descriptor))
                request.method == "GET" && path in assetsByPath -> {
                    fetched += path
                    MockResponse.Builder().code(200).addHeader("Content-Type", "video/mp4")
                        .body(Buffer().write(assetsByPath.getValue(path))).build()
                }
                else -> null
            }
        }.use { fixture ->
            try {
                val download = runBlocking {
                    fixture.graph.session.start()
                    val downloads = fixture.graph.downloads
                    downloads.start(fixture.session, OfflineTitle("101", title))
                    withTimeout(15_000) {
                        downloads.items.first { rows ->
                            rows.any { it.status != OfflineStatus.Queued && it.status != OfflineStatus.Downloading }
                        }.single()
                    }
                }
                assertEquals(download.error, OfflineStatus.Ready, download.status)
                assertEquals(parts.map { it.url }, fetched.toList())
                assertEquals((firstClip.size + secondClip.size).toLong(), download.bytesDownloaded)

                compose.setContent {
                    val auth by fixture.graph.session.state.collectAsState()
                    TouchApp(fixture.graph, auth)
                }
                compose.onNodeWithText("Library").performClick()
                compose.onNodeWithText("Downloads").performClick()
                compose.onNodeWithText(title).assertIsDisplayed()

                fixture.server.close()
                compose.onNodeWithText("Play Download").performClick()
                awaitPlayingPart(0)
                awaitPlayingPart(1)
            } finally {
                compose.activityRule.scenario.close()
            }
        }
    }

    private fun awaitPlayingPart(index: Int) {
        compose.waitUntil(10_000) {
            compose.runOnIdle {
                val content = compose.activity.findViewById<ViewGroup>(android.R.id.content)
                val player = content.descendants.filterIsInstance<PlayerView>().singleOrNull()?.player
                player?.let {
                    it.mediaItemCount == 2 && it.isPlaying && it.currentMediaItemIndex == index &&
                        it.currentPosition >= 250 && it.currentMediaItem?.localConfiguration?.uri?.scheme == "file"
                } == true
            }
        }
    }

    private fun waitForDownloadText(text: String) {
        compose.waitUntil(10_000) { compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText(text).assertIsDisplayed()
    }
}
