package io.github.jovalle.watchtower.tv.catalog

import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import io.github.jovalle.watchtower.tv.api.ExternalId
import io.github.jovalle.watchtower.tv.api.MediaSummary
import io.github.jovalle.watchtower.tv.api.SearchResponse
import io.github.jovalle.watchtower.tv.luma.screens.LumaSearchScreen
import io.github.jovalle.watchtower.tv.luma.theme.LumaTheme
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class CatalogSearchTest {
    @get:Rule val compose = createComposeRule(config = ComposeUiTestConfig(inputMode = InputMode.Keyboard))

    @Test fun dpadAndKeyboardActionsEditTheLumaQuery() {
        CatalogServer { null }.use { fixture ->
            showSearch(fixture)
            compose.onNode(action("a")).assertIsFocused().performKeyInput {
                pressKey(Key.DirectionRight)
                pressKey(Key.DirectionCenter)
            }
            compose.onNode(hasText("b") and !hasClickAction()).assertIsDisplayed()
            compose.onNodeWithContentDescription("Space").performClick()
            compose.onNodeWithText("b ").assertIsDisplayed()
            compose.onNodeWithContentDescription("Backspace").performClick()
            compose.onNode(hasText("b") and !hasClickAction()).assertIsDisplayed()
            compose.onNodeWithContentDescription("Clear").performClick()
            compose.onNodeWithText("Search Fixture Server & Discover").assertIsDisplayed()
            assertEquals(0, fixture.requestCount)
        }
    }

    @Test fun searchShowsBothSourcesAndOpeningAResultStoresProfileHistory() {
        val local = media("Abandoned Planet", "101")
        val external = media("Absolute Zero").copy(external = ExternalId("tmdb", "34", "movie"))
        val store = RecentSearches(InstrumentationRegistry.getInstrumentation().targetContext)
        CatalogServer { request ->
            if (request.url.encodedPath == "/api/v1/search") response(SearchResponse(listOf(local), listOf(external))) else null
        }.use { fixture ->
            store.remember("fixture", "other-${fixture.profile}", "alien")
            try {
                val opened = mutableListOf<MediaSummary>()
                showSearch(fixture) { opened.add(it) }

                compose.onNode(action("a")).performClick()
                compose.onNode(action("b")).performClick()
                compose.waitFor(action(external.title))
                compose.onNodeWithText("On Fixture Server").assertIsDisplayed()
                compose.onNodeWithText("More to Request & Discover").assertIsDisplayed()
                assertEquals("ab", fixture.awaitRequest("search").url.queryParameter("q"))

                compose.onNode(action(external.title)).performClick()
                compose.runOnIdle { assertEquals(listOf(external), opened) }
                assertEquals(listOf("ab"), store.get("fixture", fixture.profile))

                compose.onNode(action("Clear Search History")).performScrollTo().performClick()
                compose.onNode(action("ab")).assertDoesNotExist()
                assertEquals(emptyList<String>(), store.get("fixture", fixture.profile))
                assertEquals(listOf("alien"), store.get("fixture", "other-${fixture.profile}"))
            } finally {
                store.clear("fixture", fixture.profile)
                store.clear("fixture", "other-${fixture.profile}")
            }
        }
    }

    @Test fun searchHistoryIsBoundedUniqueAndScopedToServerAndProfile() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val server = UUID.randomUUID().toString()
        val store = RecentSearches(context)
        try {
            store.remember(server, "main", "resident")
            store.remember("other-$server", "main", "alien")
            repeat(12) { store.remember(server, "bounded", "query$it") }
            store.remember(server, "bounded", "query5")
            val reopened = RecentSearches(context)
            assertEquals(10, reopened.get(server, "bounded").size)
            assertEquals(10, reopened.get(server, "bounded").distinct().size)
            assertEquals("query5", reopened.get(server, "bounded").first())
            assertEquals(listOf("resident"), reopened.get(server, "main"))
            assertEquals(listOf("alien"), reopened.get("other-$server", "main"))
        } finally {
            store.clear(server, "main")
            store.clear(server, "bounded")
            store.clear("other-$server", "main")
        }
    }

    private fun showSearch(fixture: CatalogServer, onOpen: (MediaSummary) -> Unit = {}) = compose.setContent {
        LumaTheme {
            LumaSearchScreen("Fixture Server", "fixture", fixture.profile, fixture.session, fixture.api, null, onOpen, {}, {})
        }
    }
}
