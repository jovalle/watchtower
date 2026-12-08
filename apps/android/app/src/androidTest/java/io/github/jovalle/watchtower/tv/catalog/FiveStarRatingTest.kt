package io.github.jovalle.watchtower.tv.catalog

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import io.github.jovalle.watchtower.tv.api.RatingBody
import io.github.jovalle.watchtower.tv.api.WatchtowerJson
import io.github.jovalle.watchtower.tv.luma.theme.LumaTheme
import java.util.concurrent.atomic.AtomicReference
import mockwebserver3.MockResponse
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class FiveStarRatingTest {
    @get:Rule val compose = createComposeRule()

    @Test fun halfStarRatingSendsPlexScaleAndCanBeCleared() {
        val detail = movieDetail()
        CatalogServer { request ->
            when (request.url.encodedPath) {
                "/api/v1/media/101" -> response(detail)
                "/api/v1/media/101/rating" -> MockResponse.Builder().code(204).build()
                else -> null
            }
        }.use { fixture ->
            val toast = AtomicReference<String>()
            compose.setContent { LumaTheme { fixture.Details(onToast = toast::set) } }
            compose.waitFor(hasContentDescription("Rate"))

            compose.onNodeWithContentDescription("Rate").performClick()
            compose.onNode(hasText("3.5 / 5", substring = true) and hasClickAction()).performScrollTo().performClick()
            compose.waitUntil(10_000) { toast.get() == "Rated 3.5★" }
            val rating = fixture.awaitRequest("media/101/rating")
            assertEquals("PUT", rating.method)
            assertEquals(7.0, WatchtowerJson.decodeFromString<RatingBody>(rating.body!!.utf8()).rating)
            compose.onNodeWithText("Rate ${detail.title}").assertDoesNotExist()

            compose.onNodeWithContentDescription("Rate").performClick()
            compose.onNode(action("Clear Rating")).performScrollTo().performClick()
            compose.waitUntil(10_000) { toast.get() == "Rating cleared" }
            val clear = fixture.awaitRequest("media/101/rating")
            assertEquals("PUT", clear.method)
            assertEquals(null, WatchtowerJson.decodeFromString<RatingBody>(clear.body!!.utf8()).rating)
            compose.onNodeWithContentDescription("Rate").performClick()
            compose.onNode(action("Clear Rating")).assertDoesNotExist()
        }
    }
}
