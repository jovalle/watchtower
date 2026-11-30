package io.github.jovalle.watchtower.tv.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.dp
import io.github.jovalle.watchtower.tv.R
import io.github.jovalle.watchtower.tv.luma.components.LumaCircleAction
import io.github.jovalle.watchtower.tv.luma.theme.LumaTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalTestApi::class)
class PointerRefinementTest {
    @get:Rule val compose = createComposeRule()

    @Test fun hoverLeavesFocusAndGeometryUnchangedAndClickActivatesOnce() {
        var clicks = 0
        compose.setContent {
            LumaTheme {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    LumaCircleAction(R.drawable.symbol_play, "Play", onClick = { clicks++ })
                    LumaCircleAction(R.drawable.symbol_info, "Details", onClick = { clicks++ })
                }
            }
        }
        val play = compose.onNodeWithContentDescription("Play")
        val details = compose.onNodeWithContentDescription("Details")
        play.performSemanticsAction(SemanticsActions.RequestFocus)
        val before = details.getBoundsInRoot()
        details.performMouseInput { moveTo(center) }
        play.assertIsFocused()
        assertEquals(before, details.getBoundsInRoot())
        compose.runOnIdle { assertEquals(0, clicks) }
        details.performMouseInput { click() }
        compose.runOnIdle { assertEquals(1, clicks) }
    }

    @Test fun draggingAwayCancelsMouseActivation() {
        var clicks = 0
        compose.setContent {
            LumaTheme {
                Box(Modifier.size(240.dp, 120.dp), contentAlignment = Alignment.Center) {
                    LumaCircleAction(R.drawable.symbol_info, "Details", onClick = { clicks++ })
                }
            }
        }
        compose.onNodeWithContentDescription("Details").performMouseInput {
            moveTo(center)
            press()
            moveTo(Offset(-80f, -80f))
            release()
        }
        compose.runOnIdle { assertEquals(0, clicks) }
    }
}
