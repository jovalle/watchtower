package io.github.jovalle.watchtower.tv.pairing

import android.os.SystemClock
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.ForcedSize
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import io.github.jovalle.watchtower.tv.auth.PairingState
import io.github.jovalle.watchtower.tv.luma.screens.LumaPairingPanel
import io.github.jovalle.watchtower.tv.luma.theme.LumaBrand
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class MobilePairingTest {
    @get:Rule val compose = createComposeRule()

    @Test fun mobilePortraitKeepsLargeTextCodeOnOneLineAboveTheQrCode() {
        showLumaPairing(DpSize(320.dp, 700.dp), fontScale = 2f)

        val code = assertLumaPairingCodeFits()
        val qr = compose.onNodeWithContentDescription("QR code for the Watchtower pairing page")
        qr.assertIsDisplayed()
        assertTrue(qr.getBoundsInRoot().top >= code.getBoundsInRoot().bottom)
        assertProminentWordmark()
    }

    @Test fun mobileLandscapePlacesTheQrCodeBesideThePairingCode() {
        showLumaPairing(DpSize(680.dp, 340.dp), fontScale = 1.3f)

        val code = assertLumaPairingCodeFits()
        val qr = compose.onNodeWithContentDescription("QR code for the Watchtower pairing page")
        qr.assertIsDisplayed()
        assertTrue(qr.getBoundsInRoot().left >= code.getBoundsInRoot().right)
        compose.onNodeWithText("Use Another Watchtower").assertIsDisplayed()
        assertProminentWordmark()
    }

    private fun assertProminentWordmark() {
        val logo = compose.onNodeWithContentDescription(LumaBrand.appName).assertIsDisplayed().getBoundsInRoot()
        val heading = compose.onNodeWithText("Sign In with Plex").getBoundsInRoot()
        assertTrue(
            "The full-size wordmark must sit above the heading",
            logo.bottom - logo.top >= 46.dp && logo.bottom < heading.top,
        )
    }

    private fun showLumaPairing(size: DpSize, fontScale: Float) {
        compose.setContent {
            DeviceConfigurationOverride(DeviceConfigurationOverride.ForcedSize(size)) {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                    LumaPairingPanel(
                        state = PairingState.Waiting(
                            userCode = "WWWW-WWWW",
                            verificationUri = "https://watchtower.test/link",
                            verificationUriComplete = "https://watchtower.test/link?code=WWWWWWWW",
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

    private fun assertLumaPairingCodeFits() =
        compose.onNodeWithText("WWWW-WWWW").assertIsDisplayed().also { code ->
            val layouts = mutableListOf<TextLayoutResult>()
            code.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
            assertEquals(1, layouts.single().lineCount)
            assertTrue("The complete pairing code must fit", !layouts.single().hasVisualOverflow)
        }
}
