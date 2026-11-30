package io.github.jovalle.watchtower.tv.catalog

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import io.github.jovalle.watchtower.tv.api.ExternalId
import io.github.jovalle.watchtower.tv.api.Items
import io.github.jovalle.watchtower.tv.api.MediaSummary
import io.github.jovalle.watchtower.tv.api.Page
import io.github.jovalle.watchtower.tv.api.PlaylistItem
import io.github.jovalle.watchtower.tv.api.PlaylistSummary
import io.github.jovalle.watchtower.tv.api.WatchlistCounts
import io.github.jovalle.watchtower.tv.api.WatchlistItem
import io.github.jovalle.watchtower.tv.api.WatchlistResponse
import io.github.jovalle.watchtower.tv.luma.screens.LumaListsScreen
import io.github.jovalle.watchtower.tv.luma.theme.LumaTheme
import io.github.jovalle.watchtower.tv.navigation.PlayerRoute
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class ListsUxTest {
    @get:Rule val compose = createComposeRule()

    @Test fun watchlistOpensLocalAndExternalTitlesWithTheCorrectIdentity() {
        val movie = WatchlistItem(
            "local", "Local Match", "movie", 2026, null, listOf("plex"), "101", null,
            ExternalId("tmdb", "55", "movie"), null, null,
        )
        val show = movie.copy(
            id = "external", title = "External Match", type = "tv", sources = listOf("trakt"),
            ratingKey = null, external = ExternalId("tmdb", "55", "tv"),
        )
        val counts = WatchlistCounts(2, 1, 1, 0)
        CatalogServer { request ->
            if (request.url.encodedPath != "/api/v1/watchlist") return@CatalogServer null
            val items = if (request.url.queryParameter("source") == "imdb") emptyList() else listOf(movie, show)
            response(WatchlistResponse(items, counts, listOf("Trakt unavailable")))
        }.use { fixture ->
            val opened = mutableListOf<MediaSummary>()
            compose.setContent {
                LumaTheme { LumaListsScreen(0, fixture.session, fixture.api, null, { opened.add(it) }, {}, {}, {}) }
            }
            compose.waitFor(action(show.title))
            compose.onNode(action(movie.title)).performClick()
            compose.onNode(action(show.title)).performClick()
            compose.runOnIdle {
                assertEquals(listOf("101", null), opened.map { it.ratingKey })
                assertEquals(listOf(movie.external, show.external), opened.map { it.external })
            }
            assertEquals("all", fixture.awaitRequest("watchlist").url.queryParameter("source"))

            compose.onNode(action("IMDb")).performClick()
            compose.waitFor(hasText("Your Watchlist Is Empty"))
            compose.onNode(action(movie.title)).assertDoesNotExist()
            assertEquals("imdb", fixture.awaitRequest("watchlist").url.queryParameter("source"))
        }
    }

    @Test fun smartPlaylistShowsDistinctYearsAndPlaysTheFirstItem() {
        val smart = PlaylistSummary("smart", "Smart Movie List", 2, null, true, null)
        val original = PlaylistItem(
            "101", "movie", "Same Film", 1982, null, null, null, null, null, 0, null, null,
            null, null, null, null, null, null, null, "first",
        )
        val remake = original.copy(ratingKey = "102", year = 2011, playlistItemId = "second")
        CatalogServer { request ->
            when (request.url.encodedPath) {
                "/api/v1/playlists" -> response(Items(listOf(smart)))
                "/api/v1/playlists/smart/items" -> response(Page(listOf(original, remake), null, 2))
                else -> null
            }
        }.use { fixture ->
            val opened = mutableListOf<MediaSummary>()
            val played = mutableListOf<PlayerRoute>()
            compose.setContent {
                LumaTheme {
                    LumaListsScreen(2, fixture.session, fixture.api, null, { opened.add(it) }, { played.add(it) }, {}, {})
                }
            }

            compose.waitFor(action(smart.title))
            compose.onNode(action(smart.title)).performClick()
            compose.waitFor(action("Play All"))
            compose.onNodeWithText("1982").assertIsDisplayed()
            compose.onNodeWithText("2011").assertIsDisplayed()
            compose.onNodeWithText("Remove").assertDoesNotExist()
            compose.onNode(action("Play All")).performClick()
            compose.onAllNodes(action("Same Film"))[1].performClick()
            compose.runOnIdle {
                assertEquals("101", played.single().ratingKey)
                assertEquals("102", opened.single().ratingKey)
            }
        }
    }
}
