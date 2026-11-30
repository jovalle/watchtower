package io.github.jovalle.watchtower.tv.catalog

import androidx.compose.runtime.Composable
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.test.platform.app.InstrumentationRegistry
import io.github.jovalle.watchtower.tv.api.Guids
import io.github.jovalle.watchtower.tv.api.HttpClients
import io.github.jovalle.watchtower.tv.api.MediaDetail
import io.github.jovalle.watchtower.tv.api.MediaExtras
import io.github.jovalle.watchtower.tv.api.MediaRatingsResponse
import io.github.jovalle.watchtower.tv.api.MediaSummary
import io.github.jovalle.watchtower.tv.api.SessionSnapshot
import io.github.jovalle.watchtower.tv.api.WatchtowerApi
import io.github.jovalle.watchtower.tv.api.WatchtowerJson
import io.github.jovalle.watchtower.tv.api.WatchlistStatusResponse
import io.github.jovalle.watchtower.tv.luma.screens.LumaDetailsScreen
import io.github.jovalle.watchtower.tv.navigation.PlayerRoute
import io.github.jovalle.watchtower.tv.settings.LocalPlaybackPreferences
import java.util.UUID
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlinx.serialization.encodeToString
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest

internal class CatalogServer(
    private val respond: (RecordedRequest) -> MockResponse?,
) : AutoCloseable {
    private val requests = LinkedBlockingQueue<RecordedRequest>()
    private val server = MockWebServer().apply {
        dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val reply = respond(request) ?: when (request.url.encodedPath) {
                    "/api/v1/media/101/extras" -> response(MediaExtras(null, emptyList(), false, "US"))
                    "/api/v1/media/101/ratings" -> response(MediaRatingsResponse())
                    "/api/v1/media/101/watchlist" -> response(WatchlistStatusResponse(false))
                    else -> MockResponse.Builder().code(404).build()
                }
                requests.add(request)
                return reply
            }
        }
        start()
    }
    val profile = UUID.randomUUID().toString()
    val session = SessionSnapshot(server.url("/"), "wtd_catalog_test", "ds_catalog", 1, Long.MAX_VALUE)
    val api = WatchtowerApi(HttpClients("android-tv/catalog-test"))
    val requestCount get() = server.requestCount
    private val playbackPreferences = LocalPlaybackPreferences(InstrumentationRegistry.getInstrumentation().targetContext)

    fun awaitRequest(path: String): RecordedRequest {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
        while (true) {
            val request = requests.poll(deadline - System.nanoTime(), TimeUnit.NANOSECONDS)
                ?: error("No request received for $path")
            if (request.url.encodedPath == "/api/v1/$path") return request
        }
    }

    @Composable
    fun Details(
        ratingKey: String? = "101",
        external: MediaSummary? = null,
        requestsEnabled: Boolean = false,
        onPlay: (PlayerRoute) -> Unit = {},
        onOpenMedia: (MediaSummary) -> Unit = {},
        onToast: (String) -> Unit = {},
        onBack: () -> Unit = {},
        upNext: MediaSummary? = null,
    ) {
        LumaDetailsScreen(
            ratingKey = ratingKey,
            externalFallback = external,
            serverName = "Fixture Server",
            serverMachineId = "fixture",
            profileUserId = profile,
            session = session,
            api = api,
            localPrefs = playbackPreferences,
            imageLoader = null,
            roomsEnabled = false,
            requestsEnabled = requestsEnabled,
            hideUnwatchedSpoilers = false,
            onPlay = onPlay,
            onStartWatchTogether = { _, _ -> },
            onOpenMedia = onOpenMedia,
            onToast = onToast,
            onOpenSidebar = {},
            onBack = onBack,
            upNext = upNext,
        )
    }

    override fun close() {
        playbackPreferences.clear("fixture", profile)
        server.close()
    }
}

internal inline fun <reified T> response(value: T, code: Int = 200): MockResponse =
    MockResponse.Builder().code(code)
        .addHeader("Content-Type", "application/json")
        .body(WatchtowerJson.encodeToString(value))
        .build()

internal fun movieDetail() = MediaDetail(
    ratingKey = "101", type = "movie", title = "Fixture Film", year = 2026,
    posterUrl = null, backdropUrl = null, thumbUrl = null, durationMs = 7_200_000,
    viewOffsetMs = 80_000, viewCount = 0, leafCount = null, viewedLeafCount = null, contentRating = "PG-13",
    showTitle = null, seasonNumber = null, episodeNumber = null, parentRatingKey = null, grandparentRatingKey = null,
    external = null, summary = "A short synopsis.", tagline = null, studio = null, genres = listOf("Drama", "Mystery"),
    directors = listOf("Fixture Director"), cast = emptyList(), audienceRating = null, criticRating = null,
    userRating = null, originallyAvailableAt = null, editionTitle = null, editions = emptyList(),
    guids = Guids(null, null, null, null), versions = emptyList(), markers = emptyList(), onWatchlist = false, playable = true,
)

internal fun media(title: String, key: String? = null, type: String = "movie") = MediaSummary(
    key, type, title, 2026, null, null, null, null, null, 0, null, null, null, null, null, null, null, null, null,
)

internal fun action(label: String): SemanticsMatcher = hasText(label) and hasClickAction()

internal fun ComposeTestRule.waitFor(matcher: SemanticsMatcher) =
    waitUntil(10_000) { onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }
