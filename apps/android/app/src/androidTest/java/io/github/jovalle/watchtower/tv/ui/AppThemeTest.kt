package io.github.jovalle.watchtower.tv.ui

import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import io.github.jovalle.watchtower.tv.auth.PairingState
import io.github.jovalle.watchtower.tv.luma.screens.LumaPairingPanel
import io.github.jovalle.watchtower.tv.luma.theme.LumaTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class AppThemeTest {
    @get:Rule val compose = createComposeRule()

    @Test fun pairingHeadingHasReadableTextOnTheDarkBackground() {
        compose.setContent {
            LumaTheme {
                LumaPairingPanel(PairingState.Expired, "watchtower.test", null, onRetry = {}, onChangeServer = {})
            }
        }
        val heading = compose.onNodeWithText("Sign In with Plex").assertIsDisplayed()
        val pixels = heading.captureToImage().toPixelMap()
        var brightPixels = 0
        var darkPixels = 0
        for (y in 0 until pixels.height) for (x in 0 until pixels.width) {
            val color = pixels[x, y]
            if (color.red > 0.8f && color.green > 0.8f && color.blue > 0.8f) brightPixels++
            if (color.red < 0.2f && color.green < 0.2f && color.blue < 0.2f) darkPixels++
        }
        assertTrue("Pairing heading must render light text on its dark background", brightPixels > 20 && darkPixels > 20)
    }
}
