package io.github.jovalle.watchtower.tv.catalog

import android.view.KeyEvent
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import io.github.jovalle.watchtower.tv.luma.theme.LumaTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class InteractionRefinementTest {
    @get:Rule val compose = createComposeRule()

    @Test fun firstBackDismissesTheDetailsSheetAndSecondBackLeavesDetails() {
        CatalogServer { request ->
            if (request.url.encodedPath == "/api/v1/media/101") response(movieDetail()) else null
        }.use { fixture ->
            var backCount = 0
            compose.setContent { LumaTheme { fixture.Details(onBack = { backCount++ }) } }
            compose.waitFor(hasContentDescription("Rate"))
            compose.onNodeWithContentDescription("Rate").performClick()
            compose.onNodeWithText("Rate Fixture Film").assertIsDisplayed()

            val instrumentation = InstrumentationRegistry.getInstrumentation()
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
            compose.onNodeWithText("Rate Fixture Film").assertDoesNotExist()
            compose.onNodeWithContentDescription("Resume").assertIsDisplayed()
            compose.runOnIdle { assertEquals(0, backCount) }

            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
            compose.runOnIdle { assertEquals(1, backCount) }
        }
    }
}
