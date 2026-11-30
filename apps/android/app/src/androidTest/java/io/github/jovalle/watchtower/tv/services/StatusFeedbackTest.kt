package io.github.jovalle.watchtower.tv.services

import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import io.github.jovalle.watchtower.tv.api.RequestSummary
import io.github.jovalle.watchtower.tv.api.ServicePage
import io.github.jovalle.watchtower.tv.api.WatchtowerJson
import io.github.jovalle.watchtower.tv.fixtures.TvServer
import io.github.jovalle.watchtower.tv.fixtures.jsonResponse
import io.github.jovalle.watchtower.tv.luma.screens.LumaRequestsScreen
import io.github.jovalle.watchtower.tv.luma.theme.LumaTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class StatusFeedbackTest {
    @get:Rule val compose = createComposeRule()

    @Test fun availableStatusKeepsItsGreenTextWhenItsCardIsFocused() {
        val movie = RequestSummary(1, "movie", 1, "Available Movie", null, "101", "available", true, "2026-11-04")
        TvServer(respond = { request ->
            if (request.url.encodedPath == "/api/v1/requests") {
                jsonResponse(WatchtowerJson.encodeToString(ServicePage(listOf(movie), 1, 1, 1)))
            } else {
                null
            }
        }).use { fixture ->
            compose.setContent {
                LumaTheme { LumaRequestsScreen(fixture.session, fixture.graph.api, null, {}, {}, {}) }
            }
            val card = hasText(movie.title) and hasClickAction()
            compose.waitUntil(5_000) { compose.onAllNodes(card).fetchSemanticsNodes().isNotEmpty() }
            compose.onNode(card).performSemanticsAction(SemanticsActions.RequestFocus).assertIsFocused()
            val pixels = compose.onNodeWithText("Available 4K", useUnmergedTree = true).captureToImage().toPixelMap()
            var green = 0
            for (y in 0 until pixels.height) for (x in 0 until pixels.width) {
                val p = pixels[x, y]
                if (p.green > 0.7f && p.green > p.red * 1.25f && p.green > p.blue * 1.1f) green++
            }
            assertTrue("Available status must remain visibly green on a focused card", green > 12)
        }
    }
}
