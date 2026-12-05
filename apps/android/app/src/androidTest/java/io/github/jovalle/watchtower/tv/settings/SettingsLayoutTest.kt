package io.github.jovalle.watchtower.tv.settings

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.FontScale
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.getUnclippedBoundsInRoot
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
import androidx.compose.ui.text.TextLayoutResult
import androidx.test.platform.app.InstrumentationRegistry
import io.github.jovalle.watchtower.tv.api.Preferences
import io.github.jovalle.watchtower.tv.api.WatchtowerJson
import io.github.jovalle.watchtower.tv.fixtures.TvServer
import io.github.jovalle.watchtower.tv.fixtures.fixtureUnavailable
import io.github.jovalle.watchtower.tv.fixtures.jsonResponse
import io.github.jovalle.watchtower.tv.luma.screens.LumaSettingsScreen
import io.github.jovalle.watchtower.tv.luma.theme.LumaTheme
import io.github.jovalle.watchtower.tv.remote.supportsShieldShortcuts
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class SettingsLayoutTest {
    @get:Rule val compose = createComposeRule()

    @Test fun categoriesStayVisibleBesideTheSelectedSettings() {
        TvServer().use { fixture ->
            showSettings(fixture)
            val categories = listOf("My Account", "General Experience", "Player Experience", "Video & Audio", "Subtitles", "About")
            categories.forEach { action(it).performScrollTo().assertIsDisplayed() }
            action("Plex Home").assertDoesNotExist()
            action("Privacy").assertDoesNotExist()
            action("Video & Audio").performClick()
            val quality = action("Local Quality").assertIsDisplayed().getBoundsInRoot()
            val category = action("Video & Audio").getBoundsInRoot()
            assertTrue(category.right < quality.left)
            action("Show Continue Watching").assertDoesNotExist()
        }
    }

    @Test fun qualityCyclesThroughReadableChoicesAtLargeText() {
        val updates = mutableListOf<ProfilePlaybackPrefs>()
        TvServer().use { fixture ->
            showSettings(fixture, fontScale = 1.3f, onUpdate = { updates += it })
            action("Video & Audio").performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
            val quality = action("Local Quality").assertIsDisplayed()
            quality.performSemanticsAction(SemanticsActions.RequestFocus).assertIsFocused()
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            val bounds = quality.getBoundsInRoot()
            assertEquals(bounds, quality.getUnclippedBoundsInRoot())
            QUALITY_OPTIONS.forEach { option ->
                val labels = mutableListOf<TextLayoutResult>()
                val label = context.getString(option.label)
                compose.onNodeWithText(label, useUnmergedTree = true).assertIsDisplayed()
                    .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(labels) }
                assertFalse("Quality option must fit at large text: $label", labels.single().hasVisualOverflow)
                assertEquals(bounds, quality.getBoundsInRoot())
                quality.performKeyInput { pressKey(Key.DirectionCenter) }
            }
            compose.runOnIdle {
                val cycle = QUALITY_OPTIONS.drop(1).map { it.value } + QUALITY_OPTIONS.first().value
                assertEquals(cycle, updates.map { it.defaultQuality })
            }
        }
    }

    @Test fun serverTogglesSendOnlyTheChangedPreference() {
        val preference = AtomicReference(Preferences(false, true, true, true, true, true, false))
        val changes = mutableListOf<String>()
        TvServer(respond = { request ->
            if (request.url.encodedPath != "/api/v1/preferences") {
                null
            } else {
                if (request.method == "PATCH") {
                    val change = requireNotNull(request.body).utf8()
                    synchronized(changes) { changes += change }
                    preference.updateAndGet {
                        when (change) {
                            """{"showContinueWatching":false}""" -> it.copy(showContinueWatching = false)
                            """{"autoSkipIntro":true}""" -> it.copy(autoSkipIntro = true)
                            else -> it
                        }
                    }
                }
                jsonResponse(WatchtowerJson.encodeToString(preference.get()))
            }
        }).use { fixture ->
            showSettings(fixture)
            val continueWatching = action("Show Continue Watching")
            awaitAction("Show Continue Watching")
            continueWatching.performScrollTo().assertIsOn().performClick()
            compose.waitUntil(5_000) { !preference.get().showContinueWatching }
            action("Player Experience").performClick()
            action("Auto Skip Intro").assertIsOff().performClick()
            compose.waitUntil(5_000) { preference.get().autoSkipIntro }
            synchronized(changes) {
                assertEquals(listOf("""{"showContinueWatching":false}""", """{"autoSkipIntro":true}"""), changes)
            }
        }
    }

    @Test fun failedServerPreferenceShowsFeedbackAndKeepsTheSavedValue() {
        val toast = AtomicReference<String>()
        TvServer(respond = { request ->
            if (request.url.encodedPath == "/api/v1/preferences" && request.method == "PATCH") fixtureUnavailable() else null
        }).use { fixture ->
            showSettings(fixture, onToast = toast::set)
            awaitAction("Show Continue Watching")
            val control = action("Show Continue Watching").performScrollTo().assertIsOn()
            control.performClick()
            compose.waitUntil(5_000) { toast.get() != null }
            assertEquals("Couldn't save preference", toast.get())
            control.assertIsOn()
            action("Show Trending").performScrollTo().assertIsOn()
        }
    }

    @Test fun accountKeepsProfileServerAndSignOutActions() {
        val callbacks = mutableListOf<String>()
        TvServer().use { fixture ->
            showSettings(fixture, onSwitch = { callbacks += "profile" },
                onChangeServer = { callbacks += "server" }, onSignOut = { callbacks += "sign out" })
            action("My Account").performClick()
            compose.onNodeWithText("Fixture Profile").assertIsDisplayed()
            action("Switch Plex Home Profile").performScrollTo().performClick()
            action("Change Server").performScrollTo().performClick()
            action("Sign Out").performScrollTo().performClick()
            compose.runOnIdle { assertEquals(listOf("profile", "server", "sign out"), callbacks) }
        }
    }

    @Test fun focusedCategoryOpensTheSidebarWithDpadLeftWithoutWritingPreferences() {
        var opens = 0
        var writes = 0
        TvServer().use { fixture ->
            showSettings(fixture, onSidebar = { opens++ }, onUpdate = { writes++ })
            val category = action("Video & Audio")
            category.performSemanticsAction(SemanticsActions.OnClick)
            category.performSemanticsAction(SemanticsActions.RequestFocus).assertIsFocused()
                .performKeyInput { pressKey(Key.DirectionLeft) }
            compose.runOnIdle {
                assertEquals(1, opens)
                assertEquals(0, writes)
            }
            action("Local Quality").assertIsDisplayed()
        }
    }

    @Test fun dpadEntersAndReturnsFromEverySettingsPane() {
        TvServer().use { fixture ->
            showSettings(fixture)
            val routes = mapOf(
                "My Account" to "Change Server",
                "General Experience" to "AMOLED Black Canvas",
                "Player Experience" to "Display Mode",
                "Video & Audio" to "Local Quality",
                "Subtitles" to "Subtitle Mode",
                "About" to "Refresh Live Latency",
            ) + if (supportsShieldShortcuts(InstrumentationRegistry.getInstrumentation().targetContext)) {
                mapOf("Remote Shortcuts" to "Open Accessibility Settings")
            } else {
                emptyMap()
            }
            routes.forEach { (category, entry) ->
                val categoryRow = action(category).performScrollTo()
                categoryRow.performSemanticsAction(SemanticsActions.RequestFocus).assertIsFocused()
                categoryRow.performKeyInput { pressKey(Key.DirectionRight) }
                val control = action(entry).assertIsFocused().assertIsDisplayed()
                control.performKeyInput { pressKey(Key.DirectionLeft) }
                categoryRow.assertIsFocused().assertIsDisplayed()
            }
        }
    }

    @Test fun aboutRetainsFocusWhenRefreshingWithTheRemote() {
        val checks = AtomicInteger()
        TvServer(respond = { request ->
            if (request.url.encodedPath == "/api/v1/instance") checks.incrementAndGet()
            null
        }).use { fixture ->
            showSettings(fixture, fontScale = 1.3f)
            val about = action("About").performScrollTo()
            about.performSemanticsAction(SemanticsActions.RequestFocus)
            about.performKeyInput { pressKey(Key.DirectionCenter) }
            val refresh = action("Refresh Live Latency").assertIsFocused().assertIsDisplayed()
            compose.waitUntil(5_000) { checks.get() == 1 }
            refresh.performKeyInput { pressKey(Key.DirectionCenter) }
            compose.waitUntil(5_000) { checks.get() == 2 }
            refresh.assertIsFocused().assertIsDisplayed()
            refresh.performKeyInput { pressKey(Key.DirectionLeft) }
            about.assertIsFocused().assertIsDisplayed()
        }
    }

    @Test fun dismissingTheSidebarRestoresTheSelectedCategory() {
        val sidebarOpen = mutableStateOf(false)
        TvServer().use { fixture ->
            showSettings(fixture, onSidebar = { sidebarOpen.value = true }, blocked = { sidebarOpen.value })
            val about = action("About").performScrollTo()
            about.performSemanticsAction(SemanticsActions.RequestFocus).assertIsFocused()
            about.performKeyInput { pressKey(Key.DirectionLeft) }
            compose.runOnIdle { assertTrue(sidebarOpen.value) }
            about.assertIsNotFocused()
            compose.runOnIdle { sidebarOpen.value = false }
            about.assertIsFocused()
            about.performKeyInput { pressKey(Key.DirectionRight) }
            action("Refresh Live Latency").assertIsFocused()
        }
    }

    private fun showSettings(
        fixture: TvServer,
        fontScale: Float = 1f,
        onUpdate: (ProfilePlaybackPrefs) -> Unit = {},
        onSwitch: (() -> Unit)? = null,
        onChangeServer: () -> Unit = {},
        onSignOut: () -> Unit = {},
        onToast: (String) -> Unit = {},
        onSidebar: () -> Unit = {},
        blocked: () -> Boolean = { false },
    ) {
        compose.setContent {
            var local by remember { mutableStateOf(ProfilePlaybackPrefs()) }
            val navigationBlocked = blocked()
            val focusManager = LocalFocusManager.current
            LaunchedEffect(navigationBlocked) {
                if (navigationBlocked) focusManager.clearFocus(force = true)
            }
            DeviceConfigurationOverride(DeviceConfigurationOverride.FontScale(fontScale)) {
                LumaTheme {
                    LumaSettingsScreen(
                        me = fixture.me, session = fixture.session, api = fixture.graph.api,
                        localPrefs = local, imageLoader = null,
                        onUpdateLocalPrefs = {
                            local = it
                            onUpdate(it)
                        },
                        onSwitchProfile = onSwitch, onChangeServer = onChangeServer, onSignOut = onSignOut,
                        onToast = onToast, onOpenSidebar = onSidebar, navigationBlocked = navigationBlocked,
                    )
                }
            }
        }
        compose.waitUntil(5_000) {
            compose.onAllNodes(hasText("General Experience") and isFocused()).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun action(label: String) = compose.onNode(hasText(label) and hasClickAction())

    private fun awaitAction(label: String) {
        compose.waitUntil(5_000) { compose.onAllNodes(hasText(label) and hasClickAction()).fetchSemanticsNodes().isNotEmpty() }
    }
}
