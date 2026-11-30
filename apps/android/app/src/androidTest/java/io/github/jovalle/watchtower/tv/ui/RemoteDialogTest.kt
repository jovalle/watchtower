package io.github.jovalle.watchtower.tv.ui

import android.view.KeyEvent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import io.github.jovalle.watchtower.tv.luma.components.LumaFloatingSheet
import io.github.jovalle.watchtower.tv.luma.components.LumaPillButton
import io.github.jovalle.watchtower.tv.luma.components.LumaSheetRow
import io.github.jovalle.watchtower.tv.luma.theme.LumaTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class RemoteDialogTest {
    @get:Rule val compose = createComposeRule()

    @Test fun dpadMovesBetweenSheetActionsAndBackClosesTheSheet() {
        var open by mutableStateOf(false)
        var selections = 0
        var dismissals = 0
        compose.setContent {
            LumaTheme {
                LumaPillButton("Open Options", onClick = { open = true })
                if (open) {
                    LumaFloatingSheet(
                        title = "Options",
                        onDismiss = {
                            open = false
                            dismissals++
                        },
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            LumaSheetRow("First Action", onClick = { selections++ })
                            LumaSheetRow("Second Action", onClick = { selections++ })
                        }
                    }
                }
            }
        }

        compose.onNodeWithText("Open Options").performClick()
        compose.waitUntil(5_000) {
            compose.onAllNodes(hasText("First Action") and isFocused()).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("First Action").assertIsFocused().performKeyInput { pressKey(Key.DirectionDown) }
        compose.onNodeWithText("Second Action").assertIsFocused()
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        compose.onNodeWithText("Second Action").assertDoesNotExist()
        compose.onNodeWithText("Open Options").assertIsDisplayed()
        compose.runOnIdle {
            assertEquals(0, selections)
            assertEquals(1, dismissals)
        }
    }
}
