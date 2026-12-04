package io.github.jovalle.watchtower.tv.catalog

import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import io.github.jovalle.watchtower.tv.api.LibraryFiltersResponse
import io.github.jovalle.watchtower.tv.api.LibraryLetter
import io.github.jovalle.watchtower.tv.api.LibraryLettersResponse
import io.github.jovalle.watchtower.tv.api.LibraryRecommendationsResponse
import io.github.jovalle.watchtower.tv.api.Page
import io.github.jovalle.watchtower.tv.luma.screens.LumaLibraryScreen
import io.github.jovalle.watchtower.tv.luma.theme.LumaTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class CatalogCategoriesTest {
    @get:Rule val compose = createComposeRule(config = ComposeUiTestConfig(inputMode = InputMode.Keyboard))

    @Test fun categoriesUseFourColumnsAndTheRemoteOpensFilteredBrowse() {
        val genres = listOf("Action", "Comedy", "Drama", "Mystery", "Thriller")
        CatalogServer { request ->
            when (request.url.encodedPath) {
                "/api/v1/libraries/movies/recommendations" -> response(LibraryRecommendationsResponse(emptyList()))
                "/api/v1/libraries/movies/filters" -> response(LibraryFiltersResponse(genres, emptyList()))
                "/api/v1/libraries/movies/items" -> response(Page(listOf(media("Fixture Comedy", "101")), null, 1))
                "/api/v1/libraries/movies/letters" -> response(LibraryLettersResponse(emptyList()))
                else -> null
            }
        }.use { fixture ->
            showLibrary(fixture)
            compose.onNode(action("Categories")).performClick()
            compose.waitFor(action("Thriller"))
            val first = compose.onNode(action("Action")).getBoundsInRoot()
            val second = compose.onNode(action("Comedy")).getBoundsInRoot()
            val fourth = compose.onNode(action("Mystery")).getBoundsInRoot()
            val fifth = compose.onNode(action("Thriller")).getBoundsInRoot()
            assertEquals(first.top, fourth.top)
            assertEquals(first.left, fifth.left)
            assertEquals(16f, (second.left - first.right).value, 1f)

            compose.onNode(action("Comedy")).performSemanticsAction(SemanticsActions.RequestFocus)
                .performKeyInput { pressKey(Key.DirectionCenter) }
            compose.waitFor(action("Fixture Comedy"))
            assertEquals("Comedy", fixture.awaitRequest("libraries/movies/items").url.queryParameter("genre"))
            compose.onNode(action("Comedy")).assertIsDisplayed()
        }
    }

    @Test fun alphabetIndexLoadsTheServerCursorForItsLetter() {
        CatalogServer { request ->
            when (request.url.encodedPath) {
                "/api/v1/libraries/movies/recommendations" -> response(LibraryRecommendationsResponse(emptyList()))
                "/api/v1/libraries/movies/items" -> {
                    val title = if (request.url.queryParameter("cursor") == "j-cursor") "Jupiter" else "Alien"
                    response(Page(listOf(media(title, title)), null, 1))
                }
                "/api/v1/libraries/movies/letters" ->
                    response(LibraryLettersResponse(listOf(LibraryLetter("J", "j-cursor"))))
                else -> null
            }
        }.use { fixture ->
            showLibrary(fixture)
            compose.onNode(action("Browse")).performClick()
            compose.waitFor(action("J"))
            assertEquals(null, fixture.awaitRequest("libraries/movies/items").url.queryParameter("cursor"))
            compose.onNode(action("J")).performSemanticsAction(SemanticsActions.RequestFocus)
                .performKeyInput { pressKey(Key.DirectionCenter) }
            compose.waitFor(action("Jupiter"))
            assertEquals("j-cursor", fixture.awaitRequest("libraries/movies/items").url.queryParameter("cursor"))
        }
    }

    private fun showLibrary(fixture: CatalogServer) = compose.setContent {
        LumaTheme {
            LumaLibraryScreen(
                "movies", "Movies", "movie", "Fixture Server", fixture.session, fixture.api,
                null, {}, {}, {}, {}, {},
            )
        }
    }
}
