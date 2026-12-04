package io.github.jovalle.watchtower.tv.catalog

import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import io.github.jovalle.watchtower.tv.api.DiscoverItem
import io.github.jovalle.watchtower.tv.api.DiscoverResponse
import io.github.jovalle.watchtower.tv.api.DiscoverRow
import io.github.jovalle.watchtower.tv.api.HomeResponse
import io.github.jovalle.watchtower.tv.api.HomeRow
import io.github.jovalle.watchtower.tv.api.MediaSummary
import io.github.jovalle.watchtower.tv.luma.screens.LumaDiscoverScreen
import io.github.jovalle.watchtower.tv.luma.screens.LumaHomeScreen
import io.github.jovalle.watchtower.tv.luma.theme.LumaTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class CatalogControlsTest {
    @get:Rule val compose = createComposeRule(config = ComposeUiTestConfig(inputMode = InputMode.Keyboard))

    @Test fun homeStartsAtFirstPosterAndMovingRightChangesHeroAndOpenedTitle() {
        val first = media("Local Film", "101").copy(summary = "A local film synopsis.")
        val second = media("Another Film", "102").copy(summary = "A different synopsis.")
        val row = HomeRow("new", "recent", "Recently Added", listOf(first, second))
        val opened = mutableListOf<MediaSummary>()
        compose.setContent {
            LumaTheme {
                LumaHomeScreen(
                    HomeResponse(emptyList(), listOf(row), emptyList()), false, null, "Fixture Server",
                    emptyList(), null, {}, { opened.add(it) }, {}, {}, {},
                )
            }
        }

        compose.waitFor(action(first.title) and isFocused())
        compose.onNode(action(first.title)).performKeyInput { pressKey(Key.DirectionRight) }
        compose.onNode(action(second.title)).assertIsFocused()
        compose.onNodeWithText("A different synopsis.").assertIsDisplayed()
        compose.onNodeWithText("A local film synopsis.").assertDoesNotExist()
        compose.onNode(action(second.title)).performKeyInput { pressKey(Key.DirectionCenter) }
        compose.runOnIdle { assertEquals(listOf(second), opened) }
    }

    @Test fun changingFromAShortHeroTitleToALongOneKeepsTheShelfInPlace() {
        val first = media("Short Title", "101")
        val second = media("A Much Longer Film Title That Stretches Across the Home Hero at Larger Text Sizes", "102")
            .copy(summary = "This synopsis fills the space underneath the longer title.", genres = listOf("Drama", "Fantasy"))
        val row = HomeRow("new", "recent", "Recently Added", listOf(first, second))
        compose.setContent {
            LumaTheme {
                LumaHomeScreen(
                    HomeResponse(emptyList(), listOf(row), emptyList()), false, null, "Fixture Server",
                    emptyList(), null, {}, {}, {}, {}, {},
                )
            }
        }
        val heading = compose.onNodeWithText("Recently Added")
        val initialShelf = heading.getBoundsInRoot()
        compose.waitFor(action(first.title) and isFocused())
        compose.onNode(action(first.title)).performKeyInput { pressKey(Key.DirectionRight) }
        compose.onNode(action(second.title)).assertIsFocused().assertIsDisplayed()
        compose.onNodeWithText(second.summary!!).assertIsDisplayed()
        assertEquals(initialShelf, heading.getBoundsInRoot())
    }

    @Test fun homeMenuKeyOpensActionsForTheFocusedPoster() {
        val episode = media("Unfinished Episode", "103", "episode").copy(
            showTitle = "Fixture Show", seasonNumber = 1, episodeNumber = 3, viewOffsetMs = 20_000, durationMs = 100_000,
        )
        val row = HomeRow("continue", "continue_watching", "Continue Watching", listOf(episode))
        val actions = mutableListOf<MediaSummary>()
        val opened = mutableListOf<MediaSummary>()
        compose.setContent {
            LumaTheme {
                LumaHomeScreen(
                    HomeResponse(emptyList(), listOf(row), emptyList()), false, null, "Fixture Server",
                    emptyList(), null, {}, { opened.add(it) }, { actions.add(it) }, {}, {},
                )
            }
        }
        compose.waitFor(action("Fixture Show") and isFocused())
        compose.onNode(action("Fixture Show")).performKeyInput { pressKey(Key.Menu) }
        compose.runOnIdle {
            assertEquals(listOf(episode), actions)
            assertEquals(emptyList<MediaSummary>(), opened)
        }
    }

    @Test fun discoverFiltersSeriesAndOpensItsExternalIdentity() {
        val film = DiscoverItem(31, "movie", "Outside Film")
        val series = DiscoverItem(42, "tv", "Outside Series")
        val discover = DiscoverResponse(listOf(DiscoverRow("popular", "Popular", listOf(film, series))))
        CatalogServer { request ->
            if (request.url.encodedPath == "/api/v1/discover") response(discover) else null
        }.use { fixture ->
            val opened = mutableListOf<MediaSummary>()
            compose.setContent {
                LumaTheme {
                    LumaDiscoverScreen(fixture.session, fixture.api, null, { opened.add(it) }, {})
                }
            }
            compose.waitFor(action(film.title))
            compose.onNode(action("Series")).performClick()
            compose.onNode(action(film.title)).assertDoesNotExist()
            compose.onNode(action(series.title)).performClick()
            compose.runOnIdle {
                assertEquals("42", opened.single().external?.id)
                assertEquals("tv", opened.single().external?.type)
                assertEquals(null, opened.single().ratingKey)
            }
        }
    }
}
