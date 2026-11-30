package io.github.jovalle.watchtower.tv.recovery

import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.platform.app.InstrumentationRegistry
import androidx.tv.material3.Text
import io.github.jovalle.watchtower.tv.api.MeFeatures
import io.github.jovalle.watchtower.tv.api.WatchtowerJson
import io.github.jovalle.watchtower.tv.fixtures.TvServer
import io.github.jovalle.watchtower.tv.fixtures.fixtureMovie
import io.github.jovalle.watchtower.tv.fixtures.fixtureMovieJson
import io.github.jovalle.watchtower.tv.fixtures.fixtureUnavailable
import io.github.jovalle.watchtower.tv.fixtures.jsonResponse
import io.github.jovalle.watchtower.tv.luma.LumaApp
import io.github.jovalle.watchtower.tv.luma.components.LumaPillButton
import io.github.jovalle.watchtower.tv.luma.screens.LumaPlayerScreen
import io.github.jovalle.watchtower.tv.luma.screens.LumaProfilePickerOverlay
import io.github.jovalle.watchtower.tv.luma.screens.LumaSearchScreen
import io.github.jovalle.watchtower.tv.luma.screens.LumaSettingsScreen
import io.github.jovalle.watchtower.tv.luma.theme.LumaTheme
import io.github.jovalle.watchtower.tv.navigation.PlayerRoute
import io.github.jovalle.watchtower.tv.playback.PlaybackController
import io.github.jovalle.watchtower.tv.settings.ProfilePlaybackPrefs
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class UxRecoveryScreenTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private var fixture: TvServer? = null

    @After fun tearDown() {
        try {
            compose.activityRule.scenario.close()
        } finally {
            fixture?.close()
        }
    }

    @Test fun failedHomeOffersAWorkingRetry() {
        val unavailable = AtomicBoolean(true)
        val fixture = fixture { req ->
            if (req.path == "/home") {
                if (unavailable.get()) fixtureUnavailable() else home()
            } else null
        }
        showApp(fixture)
        waitForText("Fixture temporarily unavailable")
        unavailable.set(false)
        clickText("Try Again")
        waitForText("Continue Watching")
    }

    @Test fun profileMenuShowsAccountOptionsWithoutOfferingAnUnsupportedSwitch() {
        val fixture = fixture { req -> if (req.path == "/home") home() else null }
        showApp(fixture)
        openSidebar()
        clickText("Fixture Profile")
        waitForText("Account Info")
        waitForText("Notifications")
        compose.onNodeWithText("Switch Profile").assertDoesNotExist()
        back()
        compose.onNodeWithText("Account Info").assertDoesNotExist()
    }

    @Test fun reopeningTheProfilePickerRecoversFromAnUnavailableProfileList() {
        val calls = AtomicInteger()
        val fixture = fixture(profiles = true) { req ->
            if (req.path == "/profiles") {
                if (calls.incrementAndGet() == 1) fixtureUnavailable() else profiles()
            } else null
        }
        compose.setContent {
            LumaTheme {
                var open by remember { mutableStateOf(true) }
                if (open) {
                    LumaProfilePickerOverlay(fixture.session, fixture.graph.api, fixture.graph.session,
                        onDismiss = { open = false }, onSwitched = { open = false })
                } else {
                    LumaPillButton("Open Profiles", onClick = { open = true })
                }
            }
        }
        compose.waitUntil(5_000) { calls.get() == 1 }
        clickText("Cancel")
        clickText("Open Profiles")
        waitForText("Fixture Profile")
        clickText("Fixture Profile")
        waitForText("Open Profiles")
        assertEquals(2, calls.get())
    }

    @Test fun canceledProfileSwitchKeepsTheAccountSettingsOpen() {
        val fixture = fixture(profiles = true) { req ->
            when (req.path) {
                "/home" -> home()
                "/profiles" -> profiles()
                else -> null
            }
        }
        showApp(fixture)
        goTo("Settings")
        clickText("My Account")
        clickText("Switch Plex Home Profile")
        waitForText("Fixture Profile")
        clickText("Cancel")
        waitForText("Change Server")
        assertEquals(fixture.session, fixture.graph.session.current())
    }

    @Test fun returningHomeReloadsProgressForTheSameSession() {
        val loads = AtomicInteger()
        val fixture = fixture { req ->
            if (req.path == "/home") home(if (loads.incrementAndGet() == 1) 0 else 20_000L)
            else null
        }
        showApp(fixture)
        waitForText("Continue Watching")
        openMovieActions()
        waitForText("Play Now")
        back()
        goTo("Settings")
        clickText("Video & Audio")
        waitForText("Local Quality")
        goTo("Home")
        waitForText("Continue Watching")
        compose.waitUntil(5_000) { loads.get() >= 2 }
        openMovieActions()
        waitForText("Resume Playback")
        assertEquals(fixture.session, fixture.graph.session.current())
    }

    @Test fun aFailedSearchCanRecoverWhenTheQueryIsEdited() {
        val queries = mutableListOf<String>()
        val fixture = fixture { req ->
            if (req.path != "/search") return@fixture null
            val query = req.url.queryParameter("q").orEmpty()
            synchronized(queries) { queries += query }
            if (query == "ab") fixtureUnavailable() else jsonResponse("""{"library":[$fixtureMovieJson],"external":[]}""")
        }
        compose.setContent {
            LumaTheme {
                LumaSearchScreen("Fixture Server", "recovery-search", "fixture-profile",
                    fixture.session, fixture.graph.api, null, {}, {}, {})
            }
        }
        clickText("a")
        clickText("b")
        compose.waitUntil(5_000) { synchronized(queries) { "ab" in queries } }
        clickText("c")
        waitForText("Fixture Movie")
        assertTrue(synchronized(queries) { "abc" in queries })
    }

    @Test fun returningToRequestsRefreshesStatus() {
        val loads = AtomicInteger()
        val fixture = fixture(requests = true) { req ->
            when (req.path) {
                "/home" -> home()
                "/requests" -> {
                    val status = if (loads.incrementAndGet() == 1) "pending" else "available"
                    jsonResponse("""{"items":[{"id":1,"type":"movie","tmdbId":1,"title":"Fixture Request",
                        "posterUrl":null,"ratingKey":"101","status":"$status","is4k":false,"createdAt":"2026-11-05"}],
                        "page":1,"pages":1,"totalResults":1}""")
                }
                else -> null
            }
        }
        showApp(fixture)
        goTo("Requests")
        waitForText("Fixture Request")
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Pending").fetchSemanticsNodes().size >= 2 }
        goTo("Home")
        waitForText("Continue Watching")
        goTo("Requests")
        waitForText("Fixture Request")
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Available").fetchSemanticsNodes().size >= 2 }
    }

    @Test fun returningToIssuesRefreshesTheirStatus() {
        val loads = AtomicInteger()
        val fixture = fixture(requests = true) { req ->
            when (req.path) {
                "/home" -> home()
                "/issues" -> {
                    val status = if (loads.incrementAndGet() == 1) "open" else "resolved"
                    jsonResponse("""{"items":[{"id":1,"type":"movie","tmdbId":1,"title":"Fixture Issue",
                        "posterUrl":null,"ratingKey":"101","status":"$status","issueType":1,
                        "message":"Synthetic report","createdAt":"2026-11-05"}],
                        "page":1,"pages":1,"totalResults":1}""")
                }
                else -> null
            }
        }
        showApp(fixture)
        goTo("Issues")
        waitForText("Fixture Issue")
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Open").fetchSemanticsNodes().size >= 2 }
        goTo("Home")
        waitForText("Continue Watching")
        goTo("Issues")
        waitForText("Fixture Issue")
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Resolved").fetchSemanticsNodes().size >= 2 }
    }

    @Test fun returningToPlaylistsRefreshesTheirCounts() {
        val loads = AtomicInteger()
        val fixture = fixture { req ->
            when (req.path) {
                "/home" -> home()
                "/playlists" -> jsonResponse("""{"items":[{"playlistId":"fixture-playlist","title":"Fixture Playlist",
                    "itemCount":${loads.incrementAndGet()},"durationMs":null,"smart":false,"thumbUrl":null}]}""")
                else -> null
            }
        }
        showApp(fixture)
        goTo("Playlists")
        waitForText("1 Items")
        goTo("Home")
        waitForText("Continue Watching")
        goTo("Playlists")
        waitForText("2 Items")
    }

    @Test fun failedServerPreferenceWriteDoesNotResetLocalSettings() {
        val saveAttempts = AtomicInteger()
        val fixture = fixture { req ->
            if (req.path == "/preferences" && req.method != "GET") {
                saveAttempts.incrementAndGet()
                fixtureUnavailable()
            } else null
        }
        val saved = ProfilePlaybackPrefs(preferredAudioLanguage = "ja", preferredSubtitleLanguage = "es", playbackSpeed = 1.25f)
        val latest = AtomicReference(saved)
        showSettings(fixture, saved, latest)
        clickText("Show Continue Watching")
        waitForText("Couldn't save preference")
        assertEquals(1, saveAttempts.get())
        assertEquals(saved, latest.get())

        clickText("Video & Audio")
        clickText("Local Quality")
        assertEquals(saved.copy(defaultQuality = "1080p-20"), latest.get())
    }

    @Test fun unavailableServerPreferencesLeaveLocalControlsReachable() {
        val fixture = fixture { req -> if (req.path == "/preferences") fixtureUnavailable() else null }
        val saved = ProfilePlaybackPrefs(amoledBlack = false)
        val latest = AtomicReference(saved)
        showSettings(fixture, saved, latest)
        clickText("AMOLED Black Canvas")
        assertTrue(latest.get().amoledBlack)
        clickText("Video & Audio")
        waitForText("Local Quality")
    }

    @Test fun initialMediaFailureRetriesInitialization() = retryInitialPlayback("/media/101")

    @Test fun initialPlaybackPostFailureRetriesInitialization() = retryInitialPlayback("/playback")

    @Test fun thePlayerErrorOffersRetryWithoutShowingPlaybackSettings() {
        val unavailable = AtomicBoolean(true)
        val fixture = fixture { req ->
            if (req.path == "/media/101" && unavailable.get()) fixtureUnavailable() else null
        }
        runBlocking { fixture.graph.session.start() }
        compose.setContent {
            LumaTheme { LumaPlayerScreen(fixture.graph, PlayerRoute("101"), null, {}, {}) }
        }
        waitForText("Fixture temporarily unavailable")
        compose.onNodeWithContentDescription("Playback Settings").assertDoesNotExist()
        unavailable.set(false)
        clickText("Retry")
        waitForDescription("Pause")
    }

    @Test fun changingAutoplayFromThePlayerSendsTheServerPreference() {
        val requestBody = AtomicReference<String>()
        val fixture = fixture { req ->
            if (req.path == "/preferences" && req.method != "GET") {
                requestBody.set(req.body?.utf8())
                jsonResponse("""{"autoSkipIntro":false,"autoPlayNextEpisode":true,
                    "showContinueWatching":true,"showRecentlyAdded":true,"showTrending":true,
                    "showCollections":true,"discoveryDisabled":false}""")
            } else null
        }
        runBlocking { fixture.graph.session.start() }
        compose.setContent {
            LumaTheme { LumaPlayerScreen(fixture.graph, PlayerRoute("101"), null, {}, {}) }
        }
        waitForDescription("Pause")
        compose.onNodeWithContentDescription("Pause").performClick()
        waitForDescription("Play")
        compose.onNodeWithContentDescription("Playback Settings").performClick()
        clickText("Auto Play")
        compose.waitUntil(5_000) { requestBody.get() != null }
        assertEquals("""{"autoPlayNextEpisode":true}""", requestBody.get())
    }

    private fun retryInitialPlayback(failingPath: String) {
        val unavailable = AtomicBoolean(true)
        val starts = AtomicInteger()
        val fixture = fixture { req ->
            when {
                req.path == failingPath && unavailable.get() -> fixtureUnavailable()
                req.path == "/playback" -> { starts.incrementAndGet(); null }
                else -> null
            }
        }
        runBlocking { fixture.graph.session.start() }
        lateinit var playback: PlaybackController
        instrumentation.runOnMainSync {
            playback = PlaybackController(instrumentation.targetContext, fixture.graph, PlayerRoute("101"), {}, {})
        }
        try {
            compose.waitUntil(5_000) { playback.state.value.error != null }
            unavailable.set(false)
            instrumentation.runOnMainSync { playback.retry(); playback.retry() }
            compose.waitUntil(5_000) { playback.state.value.descriptor != null }
            assertNull(playback.state.value.error)
            assertFalse(playback.state.value.loading)
            assertEquals("101", playback.state.value.descriptor?.media?.ratingKey)
            assertEquals("retry creates one successful session", 1, starts.get())
        } finally {
            instrumentation.runOnMainSync { playback.dispose() }
        }
    }

    private fun showSettings(fixture: TvServer, saved: ProfilePlaybackPrefs, latest: AtomicReference<ProfilePlaybackPrefs>) {
        compose.setContent {
            LumaTheme {
                var prefs by remember { mutableStateOf(saved) }
                var toast by remember { mutableStateOf("") }
                Box {
                    LumaSettingsScreen(fixture.me, fixture.session, fixture.graph.api, prefs, null,
                        { prefs = it; latest.set(it) }, null, {}, {}, { toast = it })
                    if (toast.isNotBlank()) Text(toast)
                }
            }
        }
    }

    private fun fixture(
        profiles: Boolean = false,
        requests: Boolean = false,
        response: (RecordedRequest) -> MockResponse? = { null },
    ) = TvServer(MeFeatures(profiles, requests, discovery = false, rooms = false), response).also { fixture = it }

    private fun showApp(fixture: TvServer) {
        compose.setContent { LumaApp(fixture.graph) }
        waitForDescription("Home")
    }

    private fun goTo(label: String) {
        openSidebar()
        clickText(label)
    }

    private fun openSidebar() {
        val myLists = hasClickAction() and hasText("My Lists")
        repeat(3) {
            if (compose.onAllNodes(myLists).fetchSemanticsNodes().isNotEmpty()) return
            back()
        }
        compose.onNode(myLists).assertIsDisplayed()
    }

    private fun openMovieActions() {
        val card = hasText("Fixture Movie") and SemanticsMatcher.keyIsDefined(SemanticsActions.OnLongClick)
        compose.waitUntil(5_000) { compose.onAllNodes(card).fetchSemanticsNodes().size == 1 }
        compose.onNode(card).performSemanticsAction(SemanticsActions.OnLongClick)
    }

    private fun clickText(text: String) {
        val action = hasText(text) and hasClickAction()
        compose.waitUntil(5_000) { compose.onAllNodes(action).fetchSemanticsNodes().size == 1 }
        compose.onNode(action).performClick()
    }

    private fun waitForText(text: String) {
        compose.waitUntil(5_000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun waitForDescription(text: String) {
        compose.waitUntil(8_000) { compose.onAllNodesWithContentDescription(text).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun back() = instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)

    private fun home(offset: Long = 0) = jsonResponse("""{"hero":[],"rows":[{"id":"continue","kind":"continue_watching",
        "title":"Continue Watching","items":[${WatchtowerJson.encodeToString(
            fixtureMovie.copy(viewOffsetMs = offset),
        )}]}],"errors":[]}""")

    private fun profiles() = jsonResponse("""{"items":[{"profileId":"fixture","title":"Fixture Profile",
        "restricted":false,"protected":false,"admin":true,"current":true}]}""")

    private val RecordedRequest.path: String
        get() = url.encodedPath.removePrefix("/api/v1")
}
