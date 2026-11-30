package io.github.jovalle.watchtower.tv.catalog

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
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

    @Test fun appearancesDeduplicateLocalCreditsAndOpenTheExactExternalTitle() {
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
            compose.onNode(action("AT")).performScrollTo().performClick()
            compose.waitFor(action(external.title))

            compose.onNodeWithText("Appearances").assertIsDisplayed()
            compose.onAllNodes(action(local.title)).assertCountEquals(1)
            compose.onNode(action(external.title)).performClick()
            compose.runOnIdle { assertEquals(listOf(external), opened) }
            compose.onNodeWithText("Appearances").assertDoesNotExist()
        }
    }
}
