package io.github.jovalle.watchtower.tv.catalog

import android.view.KeyEvent
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import io.github.jovalle.watchtower.tv.api.ExternalId
import io.github.jovalle.watchtower.tv.api.MediaSummary
import io.github.jovalle.watchtower.tv.api.Person
import io.github.jovalle.watchtower.tv.api.PersonProfile
import io.github.jovalle.watchtower.tv.luma.theme.LumaTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class PersonProfileScreenTest {
    @get:Rule val compose = createComposeRule()

    @Test fun dpadNavigatesAppearancesAndOpensTheExactExternalTitle() {
        val person = Person("Ada Torres", "Detective", null, "ada")
        val local = media("A Local Credit", "106")
        val external = media("A Requestable Credit").copy(external = ExternalId("tmdb", "86", "movie"))
        val profile = PersonProfile(
            "ada", person.name, person.role, null, null, null, null, null, "Acting",
            listOf(local, external), listOf(local), emptyList(), listOf("Partial filmography"),
        )
        CatalogServer { request ->
            when (request.url.encodedPath) {
                "/api/v1/media/101" -> response(movieDetail().copy(cast = listOf(person)))
                "/api/v1/media/101/cast/ada" -> response(profile)
                else -> null
            }
        }.use { fixture ->
            val opened = mutableListOf<MediaSummary>()
            compose.setContent { LumaTheme { fixture.Details(onOpenMedia = { opened.add(it) }) } }
            compose.waitFor(action("AT"))
            val remote = InstrumentationRegistry.getInstrumentation()
            remote.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_DOWN)
            val cast = compose.onNode(action("AT"))
            cast.performSemanticsAction(SemanticsActions.RequestFocus)
                .assertIsFocused().performKeyInput { pressKey(Key.DirectionCenter) }
            compose.waitFor(action(external.title))

            compose.onNodeWithText("Appearances").assertIsDisplayed()
            compose.onAllNodes(action(local.title)).assertCountEquals(1)
            val firstCredit = compose.onNode(action(local.title))
            firstCredit.assertIsFocused().performKeyInput { pressKey(Key.DirectionLeft) }
            firstCredit.assertIsFocused()

            remote.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
            compose.onNodeWithText("Appearances").assertDoesNotExist()
            cast.assertIsFocused().performKeyInput { pressKey(Key.DirectionCenter) }
            compose.waitFor(action(local.title) and isFocused())
            firstCredit.performKeyInput { pressKey(Key.DirectionRight) }
            compose.onNode(action(external.title)).assertIsFocused()
                .performKeyInput { pressKey(Key.DirectionCenter) }
            compose.runOnIdle { assertEquals(listOf(external), opened) }
            compose.onNodeWithText("Appearances").assertDoesNotExist()
        }
    }
}
