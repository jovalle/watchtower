package io.github.jovalle.watchtower.tv.cast

import android.os.Parcel
import com.google.android.gms.cast.HlsSegmentFormat
import com.google.android.gms.cast.HlsVideoSegmentFormat
import com.google.android.gms.cast.MediaLoadRequestData
import com.google.android.gms.cast.MediaMetadata
import com.google.android.gms.cast.MediaTrack
import io.github.jovalle.watchtower.tv.api.HttpClients
import io.github.jovalle.watchtower.tv.api.IDENTITY_VERSION_HEADER
import io.github.jovalle.watchtower.tv.api.PlaybackDescriptor
import io.github.jovalle.watchtower.tv.api.SessionSnapshot
import io.github.jovalle.watchtower.tv.api.SubtitleTrack
import io.github.jovalle.watchtower.tv.fixtures.fixturePlayback
import java.net.InetAddress
import java.util.concurrent.TimeUnit
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

class CastLoadTest {
    private val loopback = InetAddress.getByName("127.0.0.1")
    private val upstream = MockWebServer()
    private val receiver = OkHttpClient.Builder()
        .callTimeout(5, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .build()
    private val baseline = fixturePlayback()
    private val playbackPath = "/api/v1/playback/${baseline.playbackId}"
    private lateinit var snapshot: SessionSnapshot

    @Before fun setUp() {
        upstream.start(loopback, 0)
        snapshot = SessionSnapshot(upstream.url("/"), "fixture-sender-token", "cast-fixture", 7, Long.MAX_VALUE)
    }

    @After fun tearDown() = upstream.close()

    @Test fun castSdkLoadCarriesLocalMediaAndSubtitleUrlsAndPreservesResumePosition() {
        val videoPath = "$playbackPath/file/part"
        val subtitlePath = "$playbackPath/subtitles/english"
        val captions = "WEBVTT\n\n00:00:01.000 --> 00:00:03.000\nFixture subtitle\n"
        val descriptor = baseline.copy(
            item = baseline.item.copy(type = "episode", showTitle = "Fixture Show", seasonNumber = 2, episodeNumber = 3),
            delivery = baseline.delivery.copy(parts = listOf(baseline.delivery.parts.single().copy(url = videoPath))),
            tracks = baseline.tracks.copy(
                subtitles = listOf(SubtitleTrack("english", "English", "English", "en", "webvtt", "text",
                    external = true, forced = false, hearingImpaired = false, default = false, selected = true)),
                selectedSubtitleStreamId = "english", subtitleDelivery = "sidecar", sidecarUrl = subtitlePath,
            ),
        )
        upstream.enqueue(MockResponse.Builder().code(206).addHeader("Content-Type", "video/mp4")
            .addHeader("Content-Range", "bytes 2-4/10").body("abc").build())
        upstream.enqueue(MockResponse.Builder().addHeader("Content-Type", "text/vtt").body(captions).build())

        relay(descriptor).use { relay ->
            val part = descriptor.delivery.parts.single()
            val load = parcelRoundTrip(buildMediaRequest(descriptor, part, relay, 1_250, autoplay = false))
            val media = requireNotNull(load.mediaInfo)
            val metadata = requireNotNull(media.metadata)
            val subtitle = requireNotNull(media.mediaTracks).single()
            assertEquals(1_250L, load.currentTime)
            assertEquals(false, load.autoplay)
            assertEquals(part.durationMs, media.streamDuration)
            assertEquals("video/mp4", media.contentType)
            assertEquals(relay.mediaUrl, media.contentId)
            assertEquals(MediaMetadata.MEDIA_TYPE_TV_SHOW, metadata.mediaType)
            assertEquals(descriptor.item.title, metadata.getString(MediaMetadata.KEY_TITLE))
            assertEquals("Fixture Show", metadata.getString(MediaMetadata.KEY_SERIES_TITLE))
            assertEquals(2, metadata.getInt(MediaMetadata.KEY_SEASON_NUMBER))
            assertEquals(3, metadata.getInt(MediaMetadata.KEY_EPISODE_NUMBER))
            assertArrayEquals(longArrayOf(subtitle.id), load.activeTrackIds)
            assertEquals(relay.sidecarUrl, subtitle.contentId)
            assertEquals(MediaTrack.SUBTYPE_SUBTITLES, subtitle.subtype)
            assertEquals("en", subtitle.language)
            assertNull(load.credentials)
            assertFalse(media.contentId.contains(playbackPath))

            receiver.newCall(receiverRequest(media.contentId).header("Range", "bytes=2-4").build()).execute().use { video ->
                assertEquals(206, video.code)
                assertEquals("bytes 2-4/10", video.header("Content-Range"))
                assertEquals("abc", video.body.string())
            }
            receiver.newCall(receiverRequest(requireNotNull(subtitle.contentId)).build()).execute().use { response ->
                assertEquals(200, response.code)
                assertEquals(captions, response.body.string())
            }
        }

        assertUpstreamRequest(videoPath, "bytes=2-4")
        assertUpstreamRequest(subtitlePath)
    }

    @Test fun castSdkLoadAdvertisesTransportStreamAndTheReceiverCanFollowItsPlaylist() {
        val manifest = "$playbackPath/hls/start.m3u8"
        val segment = "$playbackPath/hls/session/${baseline.playbackId}/clip.ts"
        val descriptor = baseline.copy(delivery = baseline.delivery.copy(
            type = "hls", method = "transcode", mimeType = "application/vnd.apple.mpegurl",
            parts = listOf(baseline.delivery.parts.single().copy(url = manifest)),
        ))
        upstream.enqueue(MockResponse.Builder().addHeader("Content-Type", descriptor.delivery.mimeType)
            .body("#EXTM3U\n#EXTINF:2,\n$segment?fixture=upstream\n#EXT-X-ENDLIST\n").build())
        upstream.enqueue(MockResponse.Builder().addHeader("Content-Type", "video/mp2t").body("fixture segment").build())

        relay(descriptor).use { relay ->
            val load = parcelRoundTrip(buildMediaRequest(descriptor, descriptor.delivery.parts.single(), relay, 0, autoplay = true))
            val media = requireNotNull(load.mediaInfo)
            assertEquals(true, load.autoplay)
            assertEquals(HlsSegmentFormat.TS, media.hlsSegmentFormat)
            assertEquals(HlsVideoSegmentFormat.MPEG2_TS, media.hlsVideoSegmentFormat)
            val playlist = receiver.newCall(receiverRequest(media.contentId).build()).execute().use {
                assertEquals(200, it.code)
                it.body.string()
            }
            val receiverSegment = playlist.lineSequence().single { it.startsWith("http://") }
            assertEquals(media.contentId.toHttpUrl().port, receiverSegment.toHttpUrl().port)
            assertNull(receiverSegment.toHttpUrl().query)
            receiver.newCall(receiverRequest(receiverSegment).build()).execute().use {
                assertEquals(200, it.code)
                assertEquals("fixture segment", it.body.string())
            }
        }

        assertUpstreamRequest(manifest)
        assertUpstreamRequest(segment, query = "fixture=upstream")
    }

    private fun relay(descriptor: PlaybackDescriptor) = CastMediaRelay(
        HttpClients("android/instrumentation").forSession(snapshot), snapshot, descriptor.playbackId,
        loopback, requireNotNull(descriptor.delivery.parts.single().url), descriptor.tracks.sidecarUrl, bindAddress = loopback,
    )

    private fun receiverRequest(url: String): Request.Builder {
        val target = url.toHttpUrl()
        assertEquals(loopback.hostAddress, target.host)
        return Request.Builder().url(target)
    }

    private fun assertUpstreamRequest(path: String, range: String? = null, query: String? = null) {
        val request = requireNotNull(upstream.takeRequest(5, TimeUnit.SECONDS)) { "No request for $path" }
        assertEquals(path, request.url.encodedPath)
        assertEquals(query, request.url.encodedQuery)
        assertEquals(range, request.headers["Range"])
        assertEquals("Bearer ${snapshot.accessToken}", request.headers["Authorization"])
        assertEquals("7", request.headers[IDENTITY_VERSION_HEADER])
    }

    private fun parcelRoundTrip(request: MediaLoadRequestData): MediaLoadRequestData {
        val parcel = Parcel.obtain()
        try {
            request.writeToParcel(parcel, 0)
            parcel.setDataPosition(0)
            return MediaLoadRequestData.CREATOR.createFromParcel(parcel)
        } finally {
            parcel.recycle()
        }
    }
}
