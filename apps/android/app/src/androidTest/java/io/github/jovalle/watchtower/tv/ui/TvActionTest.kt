package io.github.jovalle.watchtower.tv.ui

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.FontScale
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import io.github.jovalle.watchtower.tv.R
import io.github.jovalle.watchtower.tv.luma.components.LumaCircleAction
import io.github.jovalle.watchtower.tv.luma.components.LumaPillButton
import io.github.jovalle.watchtower.tv.luma.theme.LumaTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test

class TvActionTest {
    @get:Rule val compose = createComposeRule()

    @Test fun focusedActionsKeepTheirSizeAndLabelsAtLargeText() {
        var clicks = 0
        compose.setContent {
            DeviceConfigurationOverride(DeviceConfigurationOverride.FontScale(1.3f)) {
                LumaTheme {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        LumaPillButton("Start Over", onClick = {}, primary = true, iconRes = R.drawable.symbol_restart)
                        LumaCircleAction(R.drawable.symbol_bookmark, "Add to Watchlist", onClick = { clicks++ })
                        LumaCircleAction(R.drawable.symbol_more, "More", onClick = {})
                    }
                }
            }
        }
        val actions = listOf(
            compose.onNodeWithText("Start Over"),
            compose.onNodeWithContentDescription("Add to Watchlist"),
            compose.onNodeWithContentDescription("More"),
        )
        val bounds = actions.map { it.assertIsDisplayed().getBoundsInRoot() }
        assertEquals(34.dp, bounds[0].bottom - bounds[0].top)
        assertEquals(36.dp, bounds[1].bottom - bounds[1].top)
        assertEquals(36.dp, bounds[1].right - bounds[1].left)
        actions.forEach { action ->
            action.assertHasClickAction().performSemanticsAction(SemanticsActions.RequestFocus).assertIsFocused()
            assertEquals(bounds, actions.map { it.getBoundsInRoot() })
        }
        val text = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText("Start Over", useUnmergedTree = true)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(text) }
        assertFalse(text.single().hasVisualOverflow)
        actions[1].performSemanticsAction(SemanticsActions.RequestFocus)
            .performKeyInput { pressKey(Key.DirectionCenter) }
        compose.runOnIdle { assertEquals(1, clicks) }
    }

    @Test fun touchActivatesAnEnabledActionOnceAndDoesNotActivateADisabledPill() {
        var clicks = 0
        compose.setContent {
            LumaTheme {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    LumaCircleAction(R.drawable.symbol_play, "Play", onClick = { clicks++ })
                    LumaPillButton("Unavailable", onClick = { clicks++ }, enabled = false)
                }
            }
        }
        compose.onNodeWithContentDescription("Play").performTouchInput { click() }
        compose.onNodeWithText("Unavailable").assertIsNotEnabled().performTouchInput { click() }
        compose.runOnIdle { assertEquals(1, clicks) }
    }
}
