package io.github.jovalle.watchtower.tv.ui

import android.view.KeyEvent
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.pressKey
import androidx.test.platform.app.InstrumentationRegistry
import io.github.jovalle.watchtower.tv.api.Items
import io.github.jovalle.watchtower.tv.api.LibrarySection
import io.github.jovalle.watchtower.tv.api.MeFeatures
import io.github.jovalle.watchtower.tv.api.WatchtowerJson
import io.github.jovalle.watchtower.tv.fixtures.TvServer
import io.github.jovalle.watchtower.tv.fixtures.jsonResponse
import io.github.jovalle.watchtower.tv.luma.LumaApp
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class NavigationHeaderTest {
    @get:Rule val compose = createComposeRule()

    @Test fun primaryDestinationsAndLibrariesAppearInTheLeftSidebar() {
        TvServer(
            features = MeFeatures(profiles = true, requests = true, discovery = true, rooms = false),
            respond = { request ->
                when (request.url.encodedPath) {
                    "/api/v1/libraries" -> jsonResponse("""{"items":[
                        {"sectionId":"movies","type":"movie","title":"Movies"},
                        {"sectionId":"series","type":"show","title":"Series"},
                        {"sectionId":"archive","type":"movie","title":"Archive"}
                    ]}""")
                    else -> null
                }
            },
        ).use { fixture ->
            showHome(fixture)
            destination("Archive").assertDoesNotExist()
            destination("Open Menu").performClick()
            compose.waitUntil(5_000) { compose.onAllNodes(hasText("Archive") and hasClickAction()).fetchSemanticsNodes().isNotEmpty() }
            val controls = listOf("My Lists", "Search", "Home", "Discover", "Movies", "Series", "Archive").map {
                destination(it).assertIsDisplayed().getBoundsInRoot()
            }
            assertTrue(controls.zipWithNext().all { (previous, next) -> previous.bottom <= next.top })
            assertTrue(controls.all { it.left == controls.first().left && it.right == controls.first().right })
            assertTrue(controls.first().right < compose.onNodeWithText("Your Library Is Ready").getBoundsInRoot().left)
            listOf("Requests", "Issues", "Settings").forEach { destination(it).performScrollTo().assertIsDisplayed() }
        }
    }

    @Test fun backClosesTheProfileMenuBeforeTheSidebar() {
        TvServer(features = MeFeatures(profiles = true, requests = false, discovery = false, rooms = false)).use { fixture ->
            showHome(fixture)
            destination("Open Menu").performClick()
            val profile = destination("Fixture Profile")
            profile.performClick()
            destination("Switch Profile").assertIsDisplayed()
            destination("Account Info").assertIsDisplayed()
            back()
            destination("Account Info").assertDoesNotExist()
            profile.assertIsDisplayed()
            back()
            profile.assertDoesNotExist()
            destination("Open Menu").assertIsDisplayed()
        }
    }

    @Test fun homeBackOpensTheSidebarAndRightReturnsToHome() {
        TvServer().use { fixture ->
            showHome(fixture)
            back()
            compose.waitUntil(5_000) {
                compose.onAllNodes(hasText("Home") and androidx.compose.ui.test.isFocused()).fetchSemanticsNodes().isNotEmpty()
            }
            destination("Home").assertIsFocused().performKeyInput { pressKey(Key.DirectionRight) }
            destination("Home").assertDoesNotExist()
            compose.onNodeWithText("Your Library Is Ready").assertIsDisplayed()
        }
    }

    @Test fun reopeningTheSidebarFocusesTheSelectedLibraryEvenInALongList() {
        val libraries = List(24) { LibrarySection("$it", "movie", "Library $it") }
        TvServer(respond = { request ->
            if (request.url.encodedPath == "/api/v1/libraries") jsonResponse(WatchtowerJson.encodeToString(Items(libraries))) else null
        }).use { fixture ->
            showHome(fixture)
            destination("Open Menu").performClick()
            compose.waitUntil(5_000) { compose.onAllNodes(hasText("Library 23") and hasClickAction()).fetchSemanticsNodes().isNotEmpty() }
            destination("Library 23").performScrollTo().performClick()
            destination("Recommended").performSemanticsAction(SemanticsActions.RequestFocus)
                .performKeyInput { pressKey(Key.DirectionLeft) }
            compose.waitUntil(5_000) {
                compose.onAllNodes(hasText("Library 23") and androidx.compose.ui.test.isFocused()).fetchSemanticsNodes().isNotEmpty()
            }
            destination("Library 23").assertIsDisplayed().assertIsFocused()
        }
    }

    private fun showHome(fixture: TvServer) {
        compose.setContent { LumaApp(fixture.graph) }
        compose.waitUntil(10_000) { compose.onAllNodes(hasText("Your Library Is Ready")).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun destination(label: String) = compose.onNode(hasText(label) and hasClickAction())

    private fun back() {
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        compose.waitForIdle()
    }
}
