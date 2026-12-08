package io.github.jovalle.watchtower.tv.catalog

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import io.github.jovalle.watchtower.tv.api.CreateRequestBody
import io.github.jovalle.watchtower.tv.api.ExternalId
import io.github.jovalle.watchtower.tv.api.RequestAvailability
import io.github.jovalle.watchtower.tv.api.SeasonAvailability
import io.github.jovalle.watchtower.tv.api.WatchtowerJson
import io.github.jovalle.watchtower.tv.luma.theme.LumaTheme
import io.github.jovalle.watchtower.tv.navigation.PlayerRoute
import java.util.concurrent.atomic.AtomicReference
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class ExternalRequestActionsTest {
    @get:Rule val compose = createComposeRule()

    @Test fun availableExternalMoviePlaysTheMatchedLibraryKey() {
        val external = media("Outside Film").copy(external = ExternalId("tmdb", "72", "movie"))
        CatalogServer { request ->
            if (request.url.encodedPath == "/api/v1/requests/availability") {
                response(RequestAvailability("available", "unknown", emptyList(), emptyList(), false, "101"))
            } else null
        }.use { fixture ->
            val played = mutableListOf<PlayerRoute>()
            compose.setContent {
                LumaTheme { fixture.Details(null, external, requestsEnabled = true, onPlay = { played.add(it) }) }
            }

            compose.waitFor(hasContentDescription("Play"))
            compose.onNodeWithContentDescription("Play").performClick()
            compose.runOnIdle { assertEquals("101", played.single().ratingKey) }
            compose.onNode(action("Request")).assertDoesNotExist()
            val request = fixture.awaitRequest("requests/availability")
            assertEquals("movie", request.url.queryParameter("type"))
            assertEquals("72", request.url.queryParameter("tmdbId"))
        }
    }

    @Test fun partialSeriesRequestSendsMissingSelectedSeasonsInOrder() {
        val show = media("Outside Series", type = "show").copy(external = ExternalId("tmdb", "44", "tv"))
        val availability = RequestAvailability(
            "partial", "unknown", emptyList(),
            listOf(SeasonAvailability(3, "unknown", "unknown"), SeasonAvailability(1, "available", "unknown"),
                SeasonAvailability(2, "unknown", "unknown")),
            true,
        )
        CatalogServer { request ->
            when (request.url.encodedPath) {
                "/api/v1/requests/availability" -> response(availability)
                "/api/v1/requests" -> response(availability.copy(status = "pending"), 201)
                else -> null
            }
        }.use { fixture ->
            val toast = AtomicReference<String>()
            compose.setContent {
                LumaTheme { fixture.Details(null, show, requestsEnabled = true, onToast = toast::set) }
            }
            compose.onNode(action("Request")).performClick()
            compose.waitFor(action("Season 3"))
            compose.onNode(action("Season 1")).assertTextContains("Available")
            compose.onNode(action("Submit Request")).performScrollTo().performClick()
            compose.waitUntil(10_000) { toast.get() == "Request submitted" }

            val availabilityRequest = fixture.awaitRequest("requests/availability")
            assertEquals("tv", availabilityRequest.url.queryParameter("type"))
            val request = fixture.awaitRequest("requests")
            assertEquals("POST", request.method)
            assertEquals(CreateRequestBody("tv", 44, false, listOf(2, 3)),
                WatchtowerJson.decodeFromString<CreateRequestBody>(request.body!!.utf8()))
            compose.onNode(action("Requested")).assertIsDisplayed()
        }
    }
}
