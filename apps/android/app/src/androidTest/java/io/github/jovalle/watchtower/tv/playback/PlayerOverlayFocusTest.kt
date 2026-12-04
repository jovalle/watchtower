package io.github.jovalle.watchtower.tv.playback

import android.view.KeyEvent
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.pressKey
import androidx.media3.common.util.UnstableApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@androidx.annotation.OptIn(UnstableApi::class)
class PlayerOverlayFocusTest : PlayerScreenTest() {
    private val playNow = hasText("Play Now", substring = true) and hasClickAction()

    @Test fun dpadReopensControlsAfterTheyTimeOutDuringPlayback() {
        launchPlayer(pause = false)
        val pause = controlMatcher("Pause")
        awaitFocus(pause)
        compose.waitUntil(8_000) { compose.onAllNodes(pause).fetchSemanticsNodes().isEmpty() }

        pressRemoteKey(KeyEvent.KEYCODE_DPAD_CENTER)

        awaitFocus(pause)
        control("Pause").assertIsDisplayed()
        assertFalse(exited.get())
    }

    @Test fun dpadEntersALongQueueAtThePlayingEpisode() {
        launchPlayer { descriptor ->
            val episodes = (1..18).map { number ->
                descriptor.item.copy(
                    ratingKey = if (number == 14) "101" else "episode-$number",
                    title = "Episode $number",
                    type = "episode",
                    seasonNumber = 1,
                    episodeNumber = number,
                )
            }
            descriptor.copy(item = episodes[13], queue = episodes)
        }
        control("Playback Position").performSemanticsAction(SemanticsActions.RequestFocus)
        awaitFocus(controlMatcher("Playback Position"))

        pressRemoteKey(KeyEvent.KEYCODE_DPAD_DOWN)

        awaitFocus(controlMatcher("Episode 14"))
        control("Episode 14").assertIsSelected().assertIsDisplayed()
        control("Episode 15").assertIsDisplayed()
    }

    @Test fun upNextTakesFocusAndBackDismissesItWithoutLeavingPlayback() {
        launchPlayer(pause = false) { descriptor -> descriptor.withNextEpisode(autoPlay = true) }
        awaitFocus(playNow)
        compose.onNodeWithText("Next Episode").assertIsDisplayed()
        compose.onNode(playNow).performKeyInput { pressKey(Key.DirectionRight) }
        awaitFocus(rowMatcher("Watch Credits"))

        hardwareBack()
        compose.onNode(playNow).assertDoesNotExist()
        awaitFocus(controlMatcher("Pause"))
        assertFalse(exited.get())
        assertTrue(openedItems.isEmpty())
    }

    @Test fun playNowOpensTheEpisodeFromTheDescriptor() {
        launchPlayer(pause = false) { descriptor -> descriptor.withNextEpisode(autoPlay = true) }
        awaitFocus(playNow)
        compose.onNode(playNow).performKeyInput { pressKey(Key.DirectionCenter) }
        compose.waitUntil(5_000) { openedItems.isNotEmpty() }

        assertEquals(listOf("102"), openedItems.map { it.ratingKey })
    }

    @Test fun episodeActionsFollowDpadOrderAndSkipUnavailablePreviousEpisode() {
        launchPlayer { descriptor -> descriptor.withNextEpisode(autoPlay = false) }
        control("Previous").assertDoesNotExist()
        control("Next").performSemanticsAction(SemanticsActions.RequestFocus)
            .performKeyInput { pressKey(Key.DirectionRight) }
        awaitFocus(controlMatcher("Subtitles"))
        control("Subtitles").performKeyInput { pressKey(Key.DirectionRight) }
        awaitFocus(controlMatcher("Audio"))
        control("Audio").performKeyInput { pressKey(Key.DirectionRight) }
        awaitFocus(controlMatcher("Playback Settings"))
        control("Playback Settings").performKeyInput { pressKey(Key.DirectionCenter) }
        row("Quality").assertIsDisplayed()
    }

    @Test fun timelinePreviewsBothDirectionsAndSeeksOnlyWhenTheKeyIsReleased() {
        launchPlayer(startPositionMs = 20_000)
        val timeline = control("Playback Position")
        timeline.performSemanticsAction(SemanticsActions.RequestFocus)
        awaitFocus(controlMatcher("Playback Position"))
        val start = compose.runOnIdle { playerPositionMs() }

        timeline.performKeyInput { keyDown(Key.DirectionLeft) }
        assertTimelinePosition(start - 10_000)
        assertEquals(start, compose.runOnIdle { playerPositionMs() })
        timeline.performKeyInput { keyUp(Key.DirectionLeft) }
        awaitPlayerPosition(start - 10_000)

        timeline.performKeyInput { keyDown(Key.DirectionRight) }
        assertTimelinePosition(start + 20_000)
        assertEquals(start - 10_000, compose.runOnIdle { playerPositionMs() })
        timeline.performKeyInput { keyUp(Key.DirectionRight) }
        awaitPlayerPosition(start + 20_000)
    }

    private fun assertTimelinePosition(positionMs: Long) {
        val seconds = positionMs / 1_000
        val readouts = compose.onAllNodesWithText("%d:%02d".format(seconds / 60, seconds % 60))
        // Both the elapsed position and the focused scrub preview display this time.
        readouts.assertCountEquals(2)
        readouts[0].assertIsDisplayed()
        readouts[1].assertIsDisplayed()
    }
}
