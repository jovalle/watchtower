package io.github.jovalle.watchtower.tv.catalog

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import io.github.jovalle.watchtower.tv.api.Page
import io.github.jovalle.watchtower.tv.luma.theme.LumaTheme
import io.github.jovalle.watchtower.tv.navigation.PlayerRoute
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class SeriesDetailsTest {
    @get:Rule val compose = createComposeRule()

    @Test fun openingAnEpisodeDirectlyFocusesTheSelectedLateEpisode() = assertEpisodeAnchor(openShow = false)

    @Test fun showDetailsFocusesTheSuppliedUpNextEpisodeInItsSeason() = assertEpisodeAnchor(openShow = true)

    private fun assertEpisodeAnchor(openShow: Boolean) {
        val show = movieDetail().copy(ratingKey = "series", type = "show", title = "Fixture Series", playable = false)
        val earlySeason = media("Season 1", "season1", "season").copy(seasonNumber = 1, leafCount = 1)
        val lateSeason = media("Season 2", "season2", "season").copy(seasonNumber = 2, leafCount = 12)
        val lateEpisodes = (1..12).map { number ->
            show.copy(
                ratingKey = "episode${number}", type = "episode", title = "Episode ${number} Title", showTitle = show.title,
                seasonNumber = 2, episodeNumber = number, parentRatingKey = lateSeason.ratingKey,
                grandparentRatingKey = show.ratingKey, viewOffsetMs = if (number == 1) 80_000 else null, playable = true,
            )
        }
        val selectedEpisode = lateEpisodes[10]
        CatalogServer { request ->
            when (request.url.encodedPath) {
                "/api/v1/media/series" -> response(show)
                "/api/v1/media/series/children" -> response(Page(listOf(earlySeason, lateSeason), null, 2))
                "/api/v1/media/season2/children" -> response(Page(lateEpisodes.map { it.toSummary() }, null, 12))
                "/api/v1/media/${selectedEpisode.ratingKey}" -> response(selectedEpisode)
                else -> null
            }
        }.use { fixture ->
            val played = mutableListOf<PlayerRoute>()
            val instrumentation = InstrumentationRegistry.getInstrumentation()
            instrumentation.setInTouchMode(false)
            compose.setContent {
                LumaTheme {
                    fixture.Details(
                        ratingKey = if (openShow) show.ratingKey else selectedEpisode.ratingKey,
                        upNext = selectedEpisode.toSummary().takeIf { openShow },
                        onPlay = { played.add(it) },
                    )
                }
            }

            val card = hasContentDescription(selectedEpisode.title) and hasClickAction()
            compose.waitFor(card and isFocused())
            compose.onNodeWithText("Season 2").assertIsDisplayed()
            compose.onNodeWithText(show.title).assertIsDisplayed()
            compose.onNode(card).assertIsFocused().assertIsDisplayed().performKeyInput { pressKey(Key.DirectionCenter) }
            compose.runOnIdle { assertEquals(selectedEpisode.ratingKey, played.single().ratingKey) }
        }
    }
}
