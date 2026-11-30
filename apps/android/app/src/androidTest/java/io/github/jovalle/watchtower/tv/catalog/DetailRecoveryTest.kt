package io.github.jovalle.watchtower.tv.catalog

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import io.github.jovalle.watchtower.tv.api.CreateIssueBody
import io.github.jovalle.watchtower.tv.api.Guids
import io.github.jovalle.watchtower.tv.api.Items
import io.github.jovalle.watchtower.tv.api.PlaylistSummary
import io.github.jovalle.watchtower.tv.api.RatingKeyBody
import io.github.jovalle.watchtower.tv.api.WatchtowerJson
import io.github.jovalle.watchtower.tv.luma.theme.LumaTheme
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import mockwebserver3.MockResponse
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class DetailRecoveryTest {
    @get:Rule val compose = createComposeRule()

    @Test fun playlistChooserOmitsSmartPlaylistsAndAddsToTheSelectedWritableList() {
        val playlists = listOf(
            PlaylistSummary("smart", "Smart List", 10, null, true, null),
            PlaylistSummary("manual", "Manual List", 2, null, false, null),
        )
        CatalogServer { request ->
            when (request.url.encodedPath) {
                "/api/v1/media/101" -> response(movieDetail())
                "/api/v1/playlists" -> response(Items(playlists))
                "/api/v1/playlists/manual/items" -> MockResponse.Builder().code(204).build()
                else -> null
            }
        }.use { fixture ->
            val toast = AtomicReference<String>()
            compose.setContent { LumaTheme { fixture.Details(onToast = toast::set) } }
            compose.waitFor(hasContentDescription("More Actions"))
            compose.onNodeWithContentDescription("More Actions").performClick()
            compose.onNode(action("Add to Playlist")).performScrollTo().performClick()
            compose.waitFor(action("Manual List"))
            compose.onNode(action("Smart List")).assertDoesNotExist()

            compose.onNode(action("Manual List")).performClick()
            compose.waitUntil(10_000) { toast.get() == "Added to Manual List" }
            val request = fixture.awaitRequest("playlists/manual/items")
            assertEquals("POST", request.method)
            assertEquals(RatingKeyBody("101"), WatchtowerJson.decodeFromString<RatingKeyBody>(request.body!!.utf8()))
            compose.onNodeWithText("Add to Playlist").assertDoesNotExist()
        }
    }

    @Test fun failedIssueSubmissionKeepsThePresetAvailableForRetry() {
        val attempts = AtomicInteger()
        CatalogServer { request ->
            when (request.url.encodedPath) {
                "/api/v1/media/101" -> response(movieDetail().copy(guids = Guids(null, "92", null, null)))
                "/api/v1/issues" -> MockResponse.Builder()
                    .code(if (attempts.getAndIncrement() == 0) 400 else 204).build()
                else -> null
            }
        }.use { fixture ->
            val toast = AtomicReference<String>()
            compose.setContent { LumaTheme { fixture.Details(requestsEnabled = true, onToast = toast::set) } }
            compose.waitFor(hasContentDescription("More Actions"))
            compose.onNodeWithContentDescription("More Actions").performClick()
            compose.onNode(action("Report Issue")).performScrollTo().performClick()
            compose.onNode(action("Audio Problem")).performClick()
            compose.waitUntil(10_000) { toast.get() == "Couldn't submit issue" }
            val failed = fixture.awaitRequest("issues")

            compose.onNode(action("Audio Problem")).assertIsDisplayed().performClick()
            compose.waitUntil(10_000) { toast.get() == "Issue Reported" }
            val retried = fixture.awaitRequest("issues")
            val issue = WatchtowerJson.decodeFromString<CreateIssueBody>(retried.body!!.utf8())
            assertEquals("POST", retried.method)
            assertEquals(failed.body!!.utf8(), retried.body!!.utf8())
            assertEquals("movie", issue.type)
            assertEquals(92, issue.tmdbId)
            assertEquals(2, issue.issueType)
            compose.onNodeWithText("Report Issue").assertDoesNotExist()
        }
    }
}
