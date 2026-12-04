package io.github.jovalle.watchtower.tv.pairing

import android.os.SystemClock
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ComposeUiTestConfig
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.FontScale
import androidx.compose.ui.test.ForcedSize
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import io.github.jovalle.watchtower.tv.auth.AuthState
import io.github.jovalle.watchtower.tv.auth.PairingState
import io.github.jovalle.watchtower.tv.fixtures.TvServer
import io.github.jovalle.watchtower.tv.luma.screens.LumaPairingPanel
import io.github.jovalle.watchtower.tv.luma.screens.LumaProfilePickerOverlay
import io.github.jovalle.watchtower.tv.luma.screens.LumaServerSetupScreen
import io.github.jovalle.watchtower.tv.luma.theme.LumaTheme
import mockwebserver3.MockResponse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class PairingScreenTest {
    @get:Rule val compose = createComposeRule(config = ComposeUiTestConfig(inputMode = InputMode.Keyboard))

    @Test fun pairingFitsAtLargeTextWithTheChangeServerButtonFocused() {
        compose.setContent {
            DeviceConfigurationOverride(DeviceConfigurationOverride.ForcedSize(DpSize(854.dp, 480.dp))) {
                DeviceConfigurationOverride(DeviceConfigurationOverride.FontScale(1.3f)) {
                    LumaTheme {
                        LumaPairingPanel(
                            state = PairingState.Waiting(
                                userCode = "BCDF-GHJK",
                                verificationUri = "https://watchtower.test/link",
                                verificationUriComplete = "https://watchtower.test/link?code=BCDFGHJK",
                                expiresAtElapsedMs = SystemClock.elapsedRealtime() + 120_000,
                            ),
                            serverHost = "watchtower.test",
                            message = null,
                            onRetry = {},
                            onChangeServer = {},
                        )
                    }
                }
            }
        }

        val title = compose.onNodeWithText("Sign In with Plex")
        val code = compose.onNodeWithText("BCDF-GHJK")
        val address = compose.onNodeWithText("https://watchtower.test/link")
        val qr = compose.onNodeWithContentDescription("QR code for the Watchtower pairing page")
        val changeServer = compose.onNodeWithText("Use Another Watchtower")
        changeServer.performSemanticsAction(SemanticsActions.RequestFocus).assertIsFocused()
        listOf(title, code, address, qr, changeServer).forEach {
            it.assertIsDisplayed()
            assertEquals(it.getUnclippedBoundsInRoot(), it.getBoundsInRoot())
        }
        assertTrue(qr.getBoundsInRoot().left > address.getBoundsInRoot().right)
        assertTrue(changeServer.getBoundsInRoot().top >= qr.getBoundsInRoot().bottom)
    }

    @Test fun expiredStateOffersANewCodeAndServerChange() {
        var retries = 0
        var changes = 0
        compose.setContent {
            LumaTheme {
                LumaPairingPanel(PairingState.Expired, "watchtower.test", null, { retries++ }, { changes++ })
            }
        }
        compose.onNodeWithText("Link code expired.").assertIsDisplayed()
        compose.onNodeWithText("Get New Code").performClick()
        compose.onNodeWithText("Use Another Watchtower").performClick()
        compose.runOnIdle {
            assertEquals(1, retries)
            assertEquals(1, changes)
        }
    }

    @Test fun serverSetupValidatesTheAddressAndAcceptsTheFixtureOrigin() {
        TvServer().use { fixture ->
            compose.setContent {
                LumaTheme {
                    LumaServerSetupScreen("https://watchtower.test/link", null, fixture.graph.session)
                }
            }
            val address = compose.onNode(hasSetTextAction())
            val continueButton = compose.onNodeWithText("Continue")
            continueButton.performClick()
            compose.waitUntil(5_000) {
                compose.onAllNodes(hasText("Enter only the server address, without a path."))
                    .fetchSemanticsNodes().isNotEmpty()
            }
            address.performSemanticsAction(SemanticsActions.RequestFocus).assertIsFocused()
                .performTextReplacement(fixture.session.baseUrl.toString())
            continueButton.performSemanticsAction(SemanticsActions.OnClick)
            compose.waitUntil(5_000) { fixture.graph.session.state.value is AuthState.ReadyToPair }
            assertEquals(fixture.session.baseUrl, (fixture.graph.session.state.value as AuthState.ReadyToPair).baseUrl)
        }
    }

    @Test fun remoteCanSelectAProtectedProfileAndOpenThePinPad() {
        val profiles = """{"items":[
            {"profileId":"viewer","title":"Viewer","restricted":false,"protected":false,"admin":true,"current":true},
            {"profileId":"guest","title":"Guest","restricted":false,"protected":true,"admin":false,"current":false}
        ]}"""
        TvServer(respond = { request ->
            if (request.url.encodedPath == "/api/v1/profiles") MockResponse.Builder().body(profiles).build() else null
        }).use { fixture ->
            compose.setContent {
                LumaTheme {
                    LumaProfilePickerOverlay(fixture.session, fixture.graph.api, fixture.graph.session, {}, {})
                }
            }
            val current = compose.onNodeWithText("Viewer")
            compose.waitUntil(5_000) { compose.onAllNodes(hasText("Viewer") and isFocused()).fetchSemanticsNodes().isNotEmpty() }
            current.performKeyInput { pressKey(Key.DirectionDown) }
            compose.onNodeWithText("Guest").assertIsFocused().performKeyInput { pressKey(Key.DirectionCenter) }
            compose.onNodeWithText("Enter PIN for Guest").assertIsDisplayed()
            compose.onNodeWithText("OK").assertIsDisplayed()
        }
    }
}
