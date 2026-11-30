package io.github.jovalle.watchtower.tv.ui

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.pressKey
import androidx.test.platform.app.InstrumentationRegistry
import io.github.jovalle.watchtower.tv.api.HomeResponse
import io.github.jovalle.watchtower.tv.api.HomeRow
import io.github.jovalle.watchtower.tv.api.MeFeatures
import io.github.jovalle.watchtower.tv.api.WatchtowerJson
import io.github.jovalle.watchtower.tv.fixtures.TvServer
import io.github.jovalle.watchtower.tv.fixtures.fixtureMovie
import io.github.jovalle.watchtower.tv.fixtures.jsonResponse
import io.github.jovalle.watchtower.tv.luma.LumaApp
import org.junit.Rule
import org.junit.Test

class NavigationRouteTest {
    @get:Rule val compose = createComposeRule()

    @Test fun selectingAnotherLibraryUsesItsOwnSectionAndDefaultTab() {
        TvServer(
            features = MeFeatures(profiles = false, requests = true, discovery = false, rooms = false),
            respond = { request ->
                when (request.url.encodedPath) {
                    "/api/v1/libraries" -> jsonResponse("""{"items":[
                        {"sectionId":"movies","type":"movie","title":"Movies"},
                        {"sectionId":"series","type":"show","title":"Series"}
                    ]}""")
                    "/api/v1/requests" -> jsonResponse("""{"items":[],"page":1,"pages":1,"totalResults":0}""")
                    else -> null
                }
            },
        ).use { fixture ->
            compose.setContent { LumaApp(fixture.graph) }
            awaitText("Your Library Is Ready")
            action("Open Menu").performClick()
            awaitText("Movies")
            action("Movies").performClick()
            action("Collections").performClick()
            compose.onNodeWithText("No Collections in Movies").assertIsDisplayed()

            openSidebarFrom("Recommended")
            action("Requests").performScrollTo().performClick()
            awaitText("No Requests Here")
            openSidebarFrom("All")
            action("Series").performScrollTo().performClick()
            compose.onNodeWithText("No Collections in Movies").assertDoesNotExist()
            action("Collections").performClick()
            compose.onNodeWithText("No Collections in Series").assertIsDisplayed()
        }
    }

    @Test fun homeFromAnotherDestinationReturnsToTheShelvesAfterOpeningDetails() {
        val home = HomeResponse(emptyList(), listOf(HomeRow("home", "recently_added", "Recently Added", listOf(fixtureMovie))), emptyList())
        TvServer(respond = { request ->
            if (request.url.encodedPath == "/api/v1/home") jsonResponse(WatchtowerJson.encodeToString(home)) else null
        }).use { fixture ->
            compose.setContent { LumaApp(fixture.graph) }
            awaitText("Recently Added")
            action(fixtureMovie.title).performClick()
            val play = compose.onNodeWithContentDescription("Play")
            compose.waitUntil(5_000) {
                compose.onAllNodes(androidx.compose.ui.test.hasContentDescription("Play") and hasClickAction())
                    .fetchSemanticsNodes().isNotEmpty()
            }
            play.performSemanticsAction(SemanticsActions.RequestFocus).performKeyInput { pressKey(Key.DirectionLeft) }
            action("Search").performClick()
            compose.onNodeWithText("Recently Added").assertDoesNotExist()
            InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
            awaitText("Recently Added")
            compose.onNodeWithText("Recently Added").assertIsDisplayed()
            play.assertDoesNotExist()
        }
    }

    private fun openSidebarFrom(label: String) {
        action(label).performSemanticsAction(SemanticsActions.RequestFocus)
            .performKeyInput { pressKey(Key.DirectionLeft) }
    }

    private fun awaitText(label: String) {
        compose.waitUntil(5_000) { compose.onAllNodes(hasText(label)).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun action(label: String) = compose.onNode(hasText(label) and hasClickAction())
}
