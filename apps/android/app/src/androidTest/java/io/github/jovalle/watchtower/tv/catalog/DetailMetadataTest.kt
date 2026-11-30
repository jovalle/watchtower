package io.github.jovalle.watchtower.tv.catalog

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import io.github.jovalle.watchtower.tv.api.MediaRatingsResponse
import io.github.jovalle.watchtower.tv.api.ProviderRating
import io.github.jovalle.watchtower.tv.luma.theme.LumaTheme
import org.junit.Rule
import org.junit.Test

class DetailMetadataTest {
    @get:Rule val compose = createComposeRule()

    @Test fun metadataDisplaysTitleFactsAndEnrichedProviderRatingsOnTheirOwnScales() {
        val detail = movieDetail().copy(ratings = listOf(ProviderRating("IMDb", "audience", 6.1, 10)))
        val ratings = MediaRatingsResponse(
            ratings = listOf(
                ProviderRating("IMDb", "audience", 8.2, 10),
                ProviderRating("Rotten Tomatoes", "critic", 93.0, 100),
            ),
        )
        CatalogServer { request ->
            when (request.url.encodedPath) {
                "/api/v1/media/101" -> response(detail)
                "/api/v1/media/101/ratings" -> response(ratings)
                else -> null
            }
        }.use { fixture ->
            compose.setContent { LumaTheme { fixture.Details() } }
            compose.waitFor(hasText("93%"))
            for (text in listOf(detail.title, "2026", "2h 0m", "Drama, Mystery", "PG-13",
                "A short synopsis.", "Directed by Fixture Director", "8.2", "93%")) {
                compose.onNodeWithText(text).assertIsDisplayed()
            }
            compose.onNodeWithContentDescription("IMDb").assertIsDisplayed()
            compose.onNodeWithText("6.1").assertDoesNotExist()
        }
    }
}
