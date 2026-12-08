package io.github.jovalle.watchtower.tv.services

import android.view.KeyEvent
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.pressKey
import androidx.test.platform.app.InstrumentationRegistry
import io.github.jovalle.watchtower.tv.api.IssueComment
import io.github.jovalle.watchtower.tv.api.IssueDetail
import io.github.jovalle.watchtower.tv.api.IssueSummary
import io.github.jovalle.watchtower.tv.api.RequestSummary
import io.github.jovalle.watchtower.tv.api.ServicePage
import io.github.jovalle.watchtower.tv.api.WatchtowerJson
import io.github.jovalle.watchtower.tv.fixtures.TvServer
import io.github.jovalle.watchtower.tv.fixtures.fixtureUnavailable
import io.github.jovalle.watchtower.tv.fixtures.jsonResponse
import io.github.jovalle.watchtower.tv.luma.LumaApp
import io.github.jovalle.watchtower.tv.luma.screens.LumaIssuesScreen
import io.github.jovalle.watchtower.tv.luma.screens.LumaRequestsScreen
import io.github.jovalle.watchtower.tv.luma.theme.LumaTheme
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class SeerrInboxScreenTest {
    @get:Rule val compose = createComposeRule()

    @Test fun emptyInboxKeepsFiltersAvailableToTheRemote() {
        TvServer(respond = { request ->
            if (request.url.encodedPath == "/api/v1/requests") requests() else null
        }).use { fixture ->
            showRequests(fixture)
            awaitText("No requests here")
            val all = tab("All")
            all.assertIsDisplayed().performSemanticsAction(SemanticsActions.RequestFocus)
                .performKeyInput { pressKey(Key.DirectionRight) }
            tab("Pending").assertIsFocused().performKeyInput { pressKey(Key.DirectionCenter) }
            compose.onNodeWithText("No requests here").assertIsDisplayed()
            assertEquals("all", fixture.server.takeRequest(5, TimeUnit.SECONDS)?.url?.queryParameter("filter"))
            assertEquals("pending", fixture.server.takeRequest(5, TimeUnit.SECONDS)?.url?.queryParameter("filter"))
        }
    }

    @Test fun failedFilterLeavesTheVisibleCardsAndAnotherFilterCanLoadNewItems() {
        val filters = CopyOnWriteArrayList<String>()
        TvServer(respond = { request ->
            if (request.url.encodedPath != "/api/v1/requests") {
                null
            } else {
                val filter = requireNotNull(request.url.queryParameter("filter"))
                filters += filter
                when (filter) {
                    "pending" -> fixtureUnavailable()
                    "processing" -> requests(request(2, "Processing Title"))
                    else -> requests(request(1, "Existing Title"))
                }
            }
        }).use { fixture ->
            showRequests(fixture)
            awaitAction("Existing Title")
            val existing = action("Existing Title")
            existing.performSemanticsAction(SemanticsActions.RequestFocus).assertIsFocused()
            tab("Pending").performSemanticsAction(SemanticsActions.OnClick)
            compose.waitUntil(5_000) { "pending" in filters }
            existing.assertIsDisplayed().assertIsFocused()
            tab("Processing").performSemanticsAction(SemanticsActions.OnClick)
            awaitAction("Processing Title")
            action("Processing Title").assertIsDisplayed()
            existing.assertDoesNotExist()
            assertEquals(listOf("all", "pending", "processing"), filters)
        }
    }

    @Test fun insertingACardBeforeTheFocusedRequestKeepsItsIdentity() {
        val existing = request(2, "Existing Title")
        TvServer(respond = { request ->
            if (request.url.encodedPath != "/api/v1/requests") {
                null
            } else if (request.url.queryParameter("filter") == "pending") {
                requests(request(1, "Inserted Title"), existing)
            } else {
                requests(existing)
            }
        }).use { fixture ->
            showRequests(fixture)
            awaitAction(existing.title)
            val card = action(existing.title)
            card.performSemanticsAction(SemanticsActions.RequestFocus).assertIsFocused()
            tab("Pending").performSemanticsAction(SemanticsActions.OnClick)
            awaitAction("Inserted Title")
            card.assertIsDisplayed().assertIsFocused()
        }
    }

    @Test fun issueDetailDisplaysCommentsBelowALongReport() {
        val description = "A report that extends beyond the visible screen. ".repeat(50)
        val summary = IssueSummary(1, "movie", 1, "A Long Report", null, "101", "open", 1, description, "2026-11-04")
        val detail = IssueDetail(1, "movie", 1, summary.title, null, "101", "open", 1, description,
            "2026-11-04", List(12) {
                IssueComment(it, if (it == 11) "Final Conversation Entry" else "Comment $it", "2026-11-04", "Viewer")
            })
        TvServer(respond = { request ->
            when (request.url.encodedPath) {
                "/api/v1/issues" -> jsonResponse(WatchtowerJson.encodeToString(ServicePage(listOf(summary), 1, 1, 1)))
                "/api/v1/issues/1" -> jsonResponse(WatchtowerJson.encodeToString(detail))
                else -> null
            }
        }).use { fixture ->
            compose.setContent {
                LumaTheme { LumaIssuesScreen(fixture.session, fixture.graph.api, null, {}, {}, {}) }
            }
            awaitAction(summary.title)
            action(summary.title).performClick()
            awaitText("Final Conversation Entry")
            compose.onNodeWithText("Final Conversation Entry").performScrollTo().assertIsDisplayed()
            InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
            compose.onNodeWithText("Final Conversation Entry").assertDoesNotExist()
            action(summary.title).assertIsDisplayed()
        }
    }

    @Test fun availableRequestOpensItsLibraryTitleFromTheDetailSheet() {
        val selected = AtomicReference<String>()
        TvServer(respond = { request ->
            if (request.url.encodedPath == "/api/v1/requests") {
                requests(request(1, "A Requested Movie").copy(status = "available", ratingKey = "101"))
            } else {
                null
            }
        }).use { fixture ->
            showRequests(fixture) { selected.set(it) }
            awaitAction("A Requested Movie")
            action("A Requested Movie").performSemanticsAction(SemanticsActions.RequestFocus)
                .performKeyInput { pressKey(Key.DirectionCenter) }
            compose.waitUntil(5_000) {
                compose.onAllNodes(hasText("Open in Library") and isFocused()).fetchSemanticsNodes().isNotEmpty()
            }
            action("Open in Library").assertIsFocused().performKeyInput { pressKey(Key.DirectionCenter) }
            assertEquals("101", selected.get())
            action("Open in Library").assertDoesNotExist()
        }
    }

    @Test fun unconfiguredIntegrationHidesItsDestinationsAndKeepsSettingsAvailable() {
        TvServer().use { fixture ->
            compose.setContent { LumaApp(fixture.graph) }
            awaitText("Your library is ready")
            action("Open Menu").performClick()
            action("Requests").assertDoesNotExist()
            action("Issues").assertDoesNotExist()
            action("Settings").performScrollTo().assertIsDisplayed()
        }
    }

    private fun showRequests(fixture: TvServer, open: (String?) -> Unit = {}) {
        compose.setContent {
            LumaTheme { LumaRequestsScreen(fixture.session, fixture.graph.api, null, { open(it.ratingKey) }, {}, {}) }
        }
    }

    private fun request(id: Int, title: String) =
        RequestSummary(id, "movie", id, title, null, null, "pending", false, "2026-11-04")

    private fun requests(vararg items: RequestSummary) =
        jsonResponse(WatchtowerJson.encodeToString(ServicePage(items.toList(), 1, 1, items.size)))

    private fun tab(text: String) =
        compose.onNode(hasText(text) and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab))

    private fun action(text: String) = compose.onNode(hasText(text) and hasClickAction())

    private fun awaitAction(text: String) {
        compose.waitUntil(5_000) { compose.onAllNodes(hasText(text) and hasClickAction()).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun awaitText(text: String) {
        compose.waitUntil(5_000) { compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty() }
    }
}
