package io.github.jovalle.watchtower.tv.cast

import io.github.jovalle.watchtower.tv.api.AudioTrack
import io.github.jovalle.watchtower.tv.api.HttpClients
import io.github.jovalle.watchtower.tv.api.IDENTITY_VERSION_HEADER
import io.github.jovalle.watchtower.tv.api.SessionSnapshot
import io.github.jovalle.watchtower.tv.playback.TrackIntent
import java.io.IOException
import java.net.InetAddress
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class CastMediaRelayTest {
    private val receiverClient = OkHttpClient()
    private val localhost = InetAddress.getByName("127.0.0.1")
    private val root = "/api/v1/playback/movie"

    @Test fun forwardsRangesWithSenderCredentialsAndRevokesAccessOnClose(): Unit = startedServer().use { upstream ->
        upstream.enqueue(response("abc", "video/mp4", 206)
            .newBuilder().addHeader("Content-Range", "bytes 2-4/10").build())
        val relay = relay(upstream, media = "$root/file/part")
        val receiverUrl = relay.mediaUrl
        relay.use {
            assertFalse(receiverUrl.contains("movie"))
            receiverClient.newCall(Request.Builder().url(receiverUrl)
                .header("Range", "bytes=2-4")
                .header("Authorization", "spoofed")
                .header(IDENTITY_VERSION_HEADER, "999")
                .build()).execute().use {
                assertEquals(206, it.code)
                assertEquals("abc", it.body.string())
                assertEquals("bytes 2-4/10", it.header("Content-Range"))
                assertEquals("*", it.header("Access-Control-Allow-Origin"))
            }
        }
        val request = upstream.takeRequest()
        assertEquals("Bearer sender-secret", request.headers["Authorization"])
        assertEquals("7", request.headers[IDENTITY_VERSION_HEADER])
        assertEquals("bytes=2-4", request.headers["Range"])
        assertThrows(IOException::class.java) { request(receiverUrl).close() }
    }

    @Test fun rewritesHlsUrisAndKeepsUpstreamQueriesPrivate() = startedServer().use { upstream ->
        upstream.enqueue(response(
            """
            #EXTM3U
            #EXT-X-MEDIA:TYPE=AUDIO,URI="$root/hls/session/movie/audio.m3u8?upstream=value"
            #EXT-X-STREAM-INF:BANDWIDTH=1000
            $root/hls/session/movie/video.m3u8
            """.trimIndent(),
            "application/vnd.apple.mpegurl",
        ))
        upstream.enqueue(response("#EXTM3U\nsegment.ts\n", "application/vnd.apple.mpegurl"))
        upstream.enqueue(response("segment", "video/mp2t"))
        relay(upstream).use { relay ->
            val playlist = request(relay.mediaUrl).use { it.body.string() }
            assertFalse(playlist.contains("upstream"))
            assertFalse(playlist.contains("/api/v1"))
            assertTrue(playlist.lines()[1].contains("URI=\"http://127.0.0.1:"))
            val video = request(playlist.lines().last()).use { it.body.string() }
            request(video.lines()[1]).use { assertEquals("segment", it.body.string()) }
        }
        assertEquals("$root/hls/start.m3u8", upstream.takeRequest().url.encodedPath)
        assertEquals("$root/hls/session/movie/video.m3u8", upstream.takeRequest().url.encodedPath)
        assertEquals("$root/hls/session/movie/segment.ts", upstream.takeRequest().url.encodedPath)
    }

    @Test fun blocksPlaylistResourcesOutsideTheSelectedPlayback() = startedServer().use { upstream ->
        for (blocked in listOf("https://other.example/segment.ts", "/api/v1/playback/other/hls/start.m3u8",
            "$root/hls/session/other/segment.ts", "$root/hls/stop", "$root/hls/session/movie/stop")) {
            upstream.enqueue(response("#EXTM3U\n$blocked\n", "application/vnd.apple.mpegurl"))
            relay(upstream).use { relay ->
                request(relay.mediaUrl).use {
                    assertEquals(502, it.code)
                    assertFalse(it.body.string().contains(blocked))
                }
            }
        }
    }

    @Test fun rejectsUnknownResourceAndNonReadMethodsWithoutContactingServer() = startedServer().use { upstream ->
        relay(upstream, media = "$root/file/part").use { relay ->
            request(relay.mediaUrl.substringBeforeLast('/') + "/wrong").use { assertEquals(404, it.code) }
            request(relay.mediaUrl + "?path=/api/v1/profile").use { assertEquals(404, it.code) }
            receiverClient.newCall(Request.Builder().url(relay.mediaUrl).delete().build()).execute().use {
                assertEquals(405, it.code)
            }
            receiverClient.newCall(Request.Builder().url(relay.mediaUrl).header("Range", "bytes=-").build()).execute().use {
                assertEquals(416, it.code)
            }
            assertEquals(0, upstream.requestCount)
        }
    }

    @Test fun rejectsOtherNetworkPeers() = startedServer().use { upstream ->
        relay(upstream, media = "$root/file/part", receiverAddress = InetAddress.getByName("127.0.0.2")).use { relay ->
            assertThrows(IOException::class.java) { request(relay.mediaUrl).close() }
            assertEquals(0, upstream.requestCount)
        }
    }

    @Test fun neverForwardsRedirectsOrSetCookie() = startedServer().use { upstream ->
        upstream.enqueue(response("private", "text/plain", 302).newBuilder()
            .addHeader("Location", "https://other.example/?token=private").addHeader("Set-Cookie", "token=private").build())
        relay(upstream, media = "$root/file/part").use { relay ->
            request(relay.mediaUrl).use {
                assertEquals(502, it.code)
                assertNull(it.header("Location"))
                assertNull(it.header("Set-Cookie"))
                assertFalse(it.body.string().contains("private"))
            }
        }
        assertEquals(1, upstream.requestCount)
    }

    @Test fun revokesExistingReceiverUrlAfterAnIdentityChange() = startedServer().use { upstream ->
        val signedIn = AtomicBoolean(true)
        relay(upstream, media = "$root/file/part", isCurrentIdentity = signedIn::get).use { relay ->
            signedIn.set(false)
            request(relay.mediaUrl).use { assertEquals(404, it.code) }
            assertEquals(0, upstream.requestCount)
        }
    }

    private fun startedServer() = MockWebServer().apply { start() }

    private fun response(body: String, type: String, code: Int = 200) =
        MockResponse.Builder().code(code).addHeader("Content-Type", type).body(body).build()

    private fun relay(
        upstream: MockWebServer,
        media: String = "$root/hls/start.m3u8",
        receiverAddress: InetAddress = localhost,
        isCurrentIdentity: () -> Boolean = { true },
    ): CastMediaRelay {
        val snapshot = SessionSnapshot(upstream.url("/"), "sender-secret", "phone", 7, Long.MAX_VALUE)
        return CastMediaRelay(
            client = HttpClients("test").forSession(snapshot),
            snapshot = snapshot,
            playbackId = "movie",
            receiverAddress = receiverAddress,
            bindAddress = localhost,
            media = media,
            sidecar = null,
            isCurrentIdentity = isCurrentIdentity,
        )
    }

    private fun request(url: String) = receiverClient.newCall(Request.Builder().url(url).build()).execute()
}

class CastAudioSelectionTest {
    private val ac3 = AudioTrack("1", "English", "English", "en", "ac3", 6, default = true, selected = false, audioDescription = false)
    private val aac = AudioTrack("2", "Spanish", "Spanish", "es", "aac", 2, default = false, selected = true, audioDescription = false)

    @Test fun convertsAlternateAudioSelectedOnThePlexServer() {
        assertTrue(castRequiresAudioTranscode(listOf(ac3, aac), aac.streamId))
    }

    @Test fun convertsAudioWhenFileOrderAndEmbeddedDefaultDiffer() {
        assertTrue(castRequiresAudioTranscode(listOf(ac3, aac.copy(default = true)), ac3.streamId))
    }

    @Test fun allowsTheBackendToDirectPlayTheFirstAndDefaultTrack() {
        assertFalse(castRequiresAudioTranscode(listOf(ac3, aac), ac3.streamId))
    }
}

class CastTransportTest {
    @Test fun sendsPauseWhenThePlayingControlRemainsVisibleDuringRebuffering() {
        val rebuffering = CastUiState(isPlaying = true)
        var calls = emptyList<String>()

        rebuffering.toggleTransport(play = { calls += "play" }, pause = { calls += "pause" })

        assertEquals(listOf("pause"), calls)
    }

    @Test fun sendsPlayWhenTheControlShowsResume() {
        val paused = CastUiState(isPlaying = false)
        var calls = emptyList<String>()

        paused.toggleTransport(play = { calls += "play" }, pause = { calls += "pause" })

        assertEquals(listOf("play"), calls)
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class CastLoadTest {
    @Test fun clearsLoadingIfTheNewestRequestIsCanceledWhileQueued() = runTest {
        val lock = Mutex()
        val firstStarted = CompletableDeferred<Unit>()
        val releaseFirst = CompletableDeferred<Unit>()
        var isLoading = true
        var generation = 1
        var queuedLoadRan = false
        val first = launch {
            lock.withCastLoad(onFinished = { if (generation == 1) isLoading = false }) {
                firstStarted.complete(Unit)
                releaseFirst.await()
            }
        }
        firstStarted.await()

        generation = 2
        val queued = launch {
            lock.withCastLoad(onFinished = { if (generation == 2) isLoading = false }) {
                queuedLoadRan = true
            }
        }
        runCurrent()
        assertTrue(isLoading)
        queued.cancelAndJoin()
        assertTrue(queued.isCancelled)
        assertFalse(isLoading)
        assertFalse(queuedLoadRan)
        releaseFirst.complete(Unit)
        first.join()
    }
}

class CastMultipartTrackTest {
    @Test fun keepsExactHandoffIdsEvenWhenPartOneHasDifferentTracks() {
        val handoff = TrackIntent("23", "24", false)
        val firstPart = TrackIntent("2", null, true)
        assertEquals(handoff, castTrackIntent(handoff, firstPart))
    }

    @Test fun keepsSubtitlesOffAcrossParts() {
        assertEquals(TrackIntent("3", null, true),
            castTrackIntent(TrackIntent("3", "24", true), TrackIntent("2", "4", false)))
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class CastResumeWindowTest {
    private val session = Any()
    private val receiver = InetAddress.getByName("127.0.0.1")

    @Test fun preservesPlaybackWhenTheSameSessionAndReceiverResumeBeforeDeadline() = runTest {
        var expired = false
        val window = CastResumeWindow<Any>(this)
        window.start(session, receiver) { expired = true }
        advanceTimeBy(14_999)
        assertTrue(window.resume(session, receiver))
        advanceTimeBy(1)
        runCurrent()
        assertFalse(expired)
    }

    @Test fun duplicateSuspensionDoesNotExtendTheDeadline() = runTest {
        var expirations = 0
        val window = CastResumeWindow<Any>(this)
        window.start(session, receiver) { expirations++ }
        advanceTimeBy(14_999)
        window.start(session, receiver) { expirations++ }
        advanceTimeBy(1)
        runCurrent()
        assertEquals(1, expirations)
        assertFalse(window.resume(session, receiver))
    }

    @Test fun willNotHandPlaybackToAChangedSessionOrReceiver() = runTest {
        val window = CastResumeWindow<Any>(this)
        window.start(session, receiver) { error("The replacement should cancel expiration.") }
        assertFalse(window.resume(Any(), receiver))
        window.start(session, receiver) { error("The replacement should cancel expiration.") }
        assertFalse(window.resume(session, InetAddress.getByName("127.0.0.2")))
    }
}
