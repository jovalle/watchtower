package io.github.jovalle.watchtower.tv.luma

import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.platform.app.InstrumentationRegistry
import io.github.jovalle.watchtower.tv.api.HttpClients
import io.github.jovalle.watchtower.tv.api.MediaSummary
import io.github.jovalle.watchtower.tv.api.SessionSnapshot
import io.github.jovalle.watchtower.tv.api.WatchtowerApi
import io.github.jovalle.watchtower.tv.api.WatchtowerJson
import io.github.jovalle.watchtower.tv.luma.screens.LumaDetailsScreen
import io.github.jovalle.watchtower.tv.luma.theme.LumaTheme
import io.github.jovalle.watchtower.tv.settings.LocalPlaybackPreferences
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlinx.serialization.json.Json
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Rule
import org.junit.Test

class RequestTest {
    @get:Rule val compose = createComposeRule()

    @Test fun requests4kWhileTheStandardMovieRequestIsProcessing() {
        MockWebServer().use { server ->
            server.start()
            server.enqueue(availabilityResponse(200, "unknown"))
            server.enqueue(availabilityResponse(201, "pending"))
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            val api = WatchtowerApi(HttpClients("android-tv/test"))
            val prefs = LocalPlaybackPreferences(context)
            val session = SessionSnapshot(server.url("/"), "wtd_test_token", "ds_1", 7, Long.MAX_VALUE)
            val toast = AtomicReference<String>()
            val movie = WatchtowerJson.decodeFromString<MediaSummary>(
                """{
                    "ratingKey":null,"type":"movie","title":"Fixture Movie","year":2026,
                    "posterUrl":null,"backdropUrl":null,"thumbUrl":null,"durationMs":null,
                    "viewOffsetMs":null,"viewCount":0,"leafCount":null,"viewedLeafCount":null,
                    "contentRating":null,"showTitle":null,"seasonNumber":null,"episodeNumber":null,
                    "parentRatingKey":null,"grandparentRatingKey":null,
                    "external":{"provider":"tmdb","id":"101","type":"movie"}
                }""".trimIndent(),
            )
            compose.setContent {
                LumaTheme {
                    LumaDetailsScreen(
                        ratingKey = null, externalFallback = movie, serverName = "Fixture Server",
                        serverMachineId = "fixture", profileUserId = "1", session = session, api = api,
                        localPrefs = prefs, imageLoader = null, roomsEnabled = false,
                        requestsEnabled = true, hideUnwatchedSpoilers = false, onPlay = {},
                        onStartWatchTogether = { _, _ -> }, onOpenMedia = {}, onToast = toast::set,
                        onOpenSidebar = {}, onBack = {},
                    )
                }
            }

            compose.waitUntil(10_000) {
                compose.onAllNodes(hasText("Requested")).fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithText("Requested").performClick()
            compose.onNodeWithText("Seasons").assertDoesNotExist()
            compose.onNodeWithText("Request in 4K UHD").performClick()
            compose.onNodeWithText("Submit 4K Request").performClick()
            compose.waitUntil(10_000) { toast.get() != null }

            assertEquals("Request Submitted", toast.get())
            compose.onNodeWithText("Submit 4K Request").assertDoesNotExist()
            val lookup = server.takeRequest(1, TimeUnit.SECONDS)
            assertEquals("/api/v1/requests/availability", lookup?.url?.encodedPath)
            assertEquals("movie", lookup?.url?.queryParameter("type"))
            assertEquals("101", lookup?.url?.queryParameter("tmdbId"))
            val request = server.takeRequest(1, TimeUnit.SECONDS)
            assertNotNull(request)
            assertEquals("POST", request!!.method)
            assertEquals("/api/v1/requests", request.url.encodedPath)
            assertEquals(
                Json.parseToJsonElement("""{"type":"movie","tmdbId":101,"is4k":true}"""),
                Json.parseToJsonElement(request.body!!.utf8()),
            )
            assertEquals(2, server.requestCount)
        }
    }

    private fun availabilityResponse(code: Int, status4k: String) = MockResponse.Builder()
        .code(code)
        .addHeader("Content-Type", "application/json")
        .body(
            """{
                "status":"processing","status4k":"$status4k","seasons":[],"canRequest":false,
                "requests":[{"id":17,"status":"unknown","is4k":false,"mine":true}]
            }""".trimIndent(),
        )
        .build()
}
