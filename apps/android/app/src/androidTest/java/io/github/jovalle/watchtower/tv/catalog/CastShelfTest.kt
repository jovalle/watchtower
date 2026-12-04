package io.github.jovalle.watchtower.tv.catalog

import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import io.github.jovalle.watchtower.tv.api.Person
import io.github.jovalle.watchtower.tv.api.PersonProfile
import io.github.jovalle.watchtower.tv.luma.theme.LumaTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class CastShelfTest {
    @get:Rule val compose = createComposeRule(config = ComposeUiTestConfig(inputMode = InputMode.Keyboard))

    @Test fun castDoesNotStealPlaybackFocusAndDpadOpensTheSelectedCastMember() {
        val first = Person("Ada Torres", "Detective", null, "ada")
        val second = Person("Noah Chen", "Witness", null, "noah")
        val profile = PersonProfile(
            "noah", second.name, second.role, null, "A film and stage performer.", null, null, null,
            "Acting", emptyList(), emptyList(), emptyList(),
        )
        CatalogServer { request ->
            when (request.url.encodedPath) {
                "/api/v1/media/101" -> response(movieDetail().copy(cast = listOf(first, second)))
                "/api/v1/media/101/cast/noah" -> response(profile)
                else -> null
            }
        }.use { fixture ->
            compose.setContent { LumaTheme { fixture.Details() } }
            compose.waitFor(action("AT"))
            compose.onNodeWithContentDescription("Resume").assertIsFocused()

            compose.onNode(action("AT")).performSemanticsAction(SemanticsActions.RequestFocus)
                .performKeyInput { pressKey(Key.DirectionRight) }
            compose.onNode(action("NC")).assertIsFocused().performKeyInput { pressKey(Key.DirectionCenter) }
            compose.waitFor(hasText("A film and stage performer."))
            compose.onNodeWithText("Acting").assertIsDisplayed()
            assertEquals("GET", fixture.awaitRequest("media/101/cast/noah").method)
        }
    }
}
