package io.github.jovalle.watchtower.tv.catalog

import androidx.compose.ui.input.InputMode
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import io.github.jovalle.watchtower.tv.api.WatchlistMutationRequest
import io.github.jovalle.watchtower.tv.api.WatchtowerJson
import io.github.jovalle.watchtower.tv.luma.theme.LumaTheme
import io.github.jovalle.watchtower.tv.navigation.PlayerRoute
import mockwebserver3.MockResponse
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class DetailsActionsTest {
    @get:Rule val compose = createComposeRule(config = ComposeUiTestConfig(inputMode = InputMode.Keyboard))

    @Test fun resumeAndPlayFromBeginningDispatchDifferentOffsetsForTheSameTitle() {
        val detail = movieDetail()
        CatalogServer { request ->
            if (request.url.encodedPath == "/api/v1/media/101") response(detail) else null
        }.use { fixture ->
            val played = mutableListOf<PlayerRoute>()
            compose.setContent { LumaTheme { fixture.Details(onPlay = { played.add(it) }) } }
            compose.waitFor(hasContentDescription("Resume") and isFocused())

            compose.onNodeWithContentDescription("Resume").assertIsFocused().performClick()
            compose.onNodeWithContentDescription("Play from Beginning").performClick()
            compose.onNodeWithContentDescription("Resume").performClick()
            compose.runOnIdle {
                assertEquals(listOf("101", "101", "101"), played.map { it.ratingKey })
                assertEquals(listOf(null, 0L, null), played.map { it.startPositionMs })
            }
        }
    }

    @Test fun watchlistAndWatchedActionsSendTheCorrectMutationsAndUpdateTheirLabels() {
        CatalogServer { request ->
            when (request.url.encodedPath to request.method) {
                "/api/v1/media/101" to "GET" -> response(movieDetail())
                "/api/v1/watchlist" to "PUT", "/api/v1/media/101/watched" to "PUT" ->
                    MockResponse.Builder().code(204).build()
                else -> null
            }
        }.use { fixture ->
            compose.setContent { LumaTheme { fixture.Details() } }
            compose.waitFor(hasContentDescription("Add to Watchlist"))
            compose.onNodeWithContentDescription("Add to Watchlist").performClick()
            compose.waitFor(hasContentDescription("Remove from Watchlist"))
            val watchlist = fixture.awaitRequest("watchlist")
            assertEquals("PUT", watchlist.method)
            assertEquals(WatchlistMutationRequest("101", null), WatchtowerJson.decodeFromString<WatchlistMutationRequest>(watchlist.body!!.utf8()))

            compose.onNodeWithContentDescription("Mark as Watched").performClick()
            compose.waitFor(hasContentDescription("Mark as Unwatched"))
            assertEquals("PUT", fixture.awaitRequest("media/101/watched").method)
        }
    }
}
