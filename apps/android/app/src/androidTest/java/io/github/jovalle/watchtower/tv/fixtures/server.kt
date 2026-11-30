package io.github.jovalle.watchtower.tv.fixtures

import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import androidx.test.platform.app.InstrumentationRegistry
import io.github.jovalle.watchtower.tv.AppGraph
import io.github.jovalle.watchtower.tv.api.AccountInfo
import io.github.jovalle.watchtower.tv.api.Autoplay
import io.github.jovalle.watchtower.tv.api.Delivery
import io.github.jovalle.watchtower.tv.api.MeFeatures
import io.github.jovalle.watchtower.tv.api.MeResponse
import io.github.jovalle.watchtower.tv.api.MediaIdentity
import io.github.jovalle.watchtower.tv.api.MediaSummary
import io.github.jovalle.watchtower.tv.api.PlaybackDescriptor
import io.github.jovalle.watchtower.tv.api.PlaybackPart
import io.github.jovalle.watchtower.tv.api.PlaybackRequest
import io.github.jovalle.watchtower.tv.api.PlaybackTracks
import io.github.jovalle.watchtower.tv.api.ProfileSummary
import io.github.jovalle.watchtower.tv.api.QualityInfo
import io.github.jovalle.watchtower.tv.api.QualityOption
import io.github.jovalle.watchtower.tv.api.ServerInfo
import io.github.jovalle.watchtower.tv.api.SessionSnapshot
import io.github.jovalle.watchtower.tv.api.SourceInfo
import io.github.jovalle.watchtower.tv.api.TimelineMapping
import io.github.jovalle.watchtower.tv.api.WatchtowerJson
import io.github.jovalle.watchtower.tv.auth.CredentialStore
import io.github.jovalle.watchtower.tv.auth.StoredCredential
import java.io.File
import java.net.InetAddress
import kotlinx.coroutines.cancel
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okio.Buffer
import kotlin.io.path.createTempDirectory

internal const val FIXTURE_DURATION_MS = 60_000L
internal val fixtureMovieJson = """
    {"ratingKey":"101","type":"movie","title":"Fixture Movie","year":2024,"posterUrl":null,"backdropUrl":null,
    "thumbUrl":null,"durationMs":$FIXTURE_DURATION_MS,"viewOffsetMs":0,"viewCount":0,"leafCount":null,
    "viewedLeafCount":null,"contentRating":null,"showTitle":null,"seasonNumber":null,"episodeNumber":null,
    "parentRatingKey":null,"grandparentRatingKey":null,"external":null}
""".trimIndent()

internal val fixtureMovie = WatchtowerJson.decodeFromString<MediaSummary>(fixtureMovieJson)

internal fun fixtureMedia(item: MediaSummary = fixtureMovie): String =
    WatchtowerJson.encodeToString(item).dropLast(1) + ""","tagline":null,"studio":null,"directors":[],"cast":[],
        "audienceRating":null,"criticRating":null,"userRating":null,"originallyAvailableAt":null,
        "editionTitle":null,"editions":[],"guids":{"imdb":null,"tmdb":null,"tvdb":null,"plex":null},
        "versions":[],"markers":[],"onWatchlist":false,"playable":true}"""

internal fun fixturePlayback(
    item: MediaSummary = fixtureMovie,
    startPositionMs: Long = 0,
    requestedQuality: String = "original",
) = PlaybackDescriptor(
    playbackId = "fixture-playback",
    expiresInMs = 600_000L,
    media = MediaIdentity("fixture-server", requireNotNull(item.ratingKey), "media", "part"),
    item = item,
    durationMs = FIXTURE_DURATION_MS,
    startPositionMs = startPositionMs,
    resumeSource = "request",
    delivery = Delivery(
        "file", "direct_play", null, "video/mp4",
        listOf(PlaybackPart("part", 0, 0, FIXTURE_DURATION_MS, "/api/v1/fixture.mp4")),
        0, TimelineMapping("absolute", 0),
    ),
    source = SourceInfo("h264", 320, 180, null, 90, "aac", 2, "mp4"),
    quality = QualityInfo(requestedQuality, listOf(
        QualityOption("original", "Original", null, null),
        QualityOption("720p-4", "720p · 4 Mbps", 4000, "720"),
    ), null),
    tracks = PlaybackTracks(emptyList(), emptyList(), null, null, "none", null),
    markers = emptyList(),
    nextItem = null,
    previousItem = null,
    autoplay = Autoplay(false, false),
    heartbeatIntervalMs = 30_000,
    timelineIntervalMs = 10_000,
    diagnostics = emptyList(),
)

internal fun jsonResponse(body: String, code: Int = 200): MockResponse =
    MockResponse.Builder().code(code).addHeader("Content-Type", "application/json").body(body).build()

internal fun fixtureUnavailable(): MockResponse = jsonResponse(
    """{"error":{"code":"upstream_unavailable","message":"Fixture temporarily unavailable","retryable":true,"requestId":"fixture"}}""",
    503,
)

/** An app graph with its own stored identity and a loopback-only server. */
internal class TvServer(
    features: MeFeatures = MeFeatures(profiles = false, requests = false, discovery = false, rooms = false),
    respond: (RecordedRequest) -> MockResponse? = { null },
) : AutoCloseable {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val storage = createTempDirectory(context.cacheDir.toPath(), "tv-test-").toFile()
    private val preferences = mutableSetOf<String>()
    private val app = object : Application() {
        init { attachBaseContext(context) }
        override fun getNoBackupFilesDir(): File = storage
        override fun getCacheDir(): File = storage
        // The manifest service belongs to the installed app, while this graph has isolated storage.
        override fun startForegroundService(service: Intent): ComponentName = requireNotNull(service.component)
        override fun getSharedPreferences(name: String, mode: Int): SharedPreferences =
            super.getSharedPreferences("${storage.name}-$name".also { preferences += it }, mode)
    }
    val server = MockWebServer()
    val me = MeResponse(
        "fixture-device", 1, System.currentTimeMillis() + 3_600_000L,
        ServerInfo("fixture-server", "Fixture Server"), AccountInfo("fixture-user", "Fixture Account"),
        ProfileSummary("fixture-user", "Fixture Profile", false, true, false), features,
    )
    val session: SessionSnapshot
    val graph: AppGraph

    // Rebuild the longer control-test clip from the existing two-second sample:
    // ffmpeg -stream_loop 29 -i playback-sample.mp4 -c copy -movflags +faststart controls.mp4
    private val clip by lazy { instrumentation.context.assets.open("controls.mp4").use { it.readBytes() } }

    init {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                respond(request)?.let { return it }
                val path = request.url.encodedPath.removePrefix("/api/v1")
                return when (path) {
                    "/instance" -> jsonResponse("""{"apiVersion":1,"product":"Watchtower",
                        "serverVersion":"1.0.0","configured":true,
                        "features":{"pairing":true,"profiles":false,"rooms":false},
                        "compatibility":{"minClientVersionCode":null,"upgradeMessage":null},
                        "pairing":{"verificationPath":"/link","platforms":["android-tv","android"]}}""")
                    "/me" -> jsonResponse(WatchtowerJson.encodeToString(me))
                    "/home" -> jsonResponse("""{"hero":[],"rows":[],"errors":[]}""")
                    "/libraries", "/devices" -> jsonResponse("""{"items":[]}""")
                    "/notifications" -> jsonResponse("""{"items":[],"unreadCount":0}""")
                    "/preferences" -> jsonResponse("""{"autoSkipIntro":false,"autoPlayNextEpisode":false,
                        "showContinueWatching":true,"showRecentlyAdded":true,"showTrending":true,
                        "showCollections":true,"discoveryDisabled":false}""")
                    "/media/101" -> jsonResponse(fixtureMedia())
                    "/media/101/watchlist" -> jsonResponse("""{"onWatchlist":false}""")
                    "/media/101/ratings" -> jsonResponse("""{"ratings":[]}""")
                    "/media/101/extras" -> jsonResponse("""{"trailerId":null,"providers":[],
                        "providersUnavailable":false,"region":"US"}""")
                    "/playback" -> {
                        val body = WatchtowerJson.decodeFromString<PlaybackRequest>(requireNotNull(request.body).utf8())
                        jsonResponse(WatchtowerJson.encodeToString(fixturePlayback(
                            startPositionMs = body.startPositionMs ?: 0, requestedQuality = body.quality,
                        )))
                    }
                    "/fixture.mp4" -> media(request)
                    "/playback/fixture-playback/timeline" -> jsonResponse("""{"accepted":true}""")
                    "/playback/fixture-playback/heartbeat", "/playback/fixture-playback/stop" ->
                        MockResponse.Builder().code(204).build()
                    else -> MockResponse.Builder().code(404).build()
                }
            }
        }
        server.start(InetAddress.getLoopbackAddress(), 0)
        session = SessionSnapshot(server.url("/"), "wtd_synthetic_instrumentation", me.deviceSessionId, me.identityVersion, me.expiresAtMs)
        CredentialStore(app).write(StoredCredential(
            session.baseUrl.toString(), session.accessToken, session.deviceSessionId, session.identityVersion,
            session.expiresAtMs, me,
        ))
        graph = AppGraph(app)
    }

    private fun media(request: RecordedRequest): MockResponse {
        val range = request.headers["Range"]?.let { Regex("""bytes=(\d+)-(\d*)""").matchEntire(it) }
        val start = range?.groupValues?.get(1)?.toIntOrNull() ?: 0
        val end = (range?.groupValues?.get(2)?.toIntOrNull() ?: clip.lastIndex).coerceAtMost(clip.lastIndex)
        if (start !in clip.indices || start > end) {
            return MockResponse.Builder().code(416).addHeader("Content-Range", "bytes */${clip.size}").build()
        }
        return MockResponse.Builder().code(if (range == null) 200 else 206)
            .addHeader("Content-Type", "video/mp4").addHeader("Accept-Ranges", "bytes")
            .apply { if (range != null) addHeader("Content-Range", "bytes $start-$end/${clip.size}") }
            .body(Buffer().write(clip, start, end - start + 1))
            .build()
    }

    override fun close() {
        graph.lanControl.stop()
        graph.appScope.cancel()
        server.close()
        preferences.forEach(context::deleteSharedPreferences)
        storage.deleteRecursively()
    }
}
