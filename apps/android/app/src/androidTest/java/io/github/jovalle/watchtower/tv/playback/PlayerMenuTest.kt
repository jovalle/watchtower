package io.github.jovalle.watchtower.tv.playback

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.pressKey
import androidx.media3.common.C
import androidx.media3.ui.AspectRatioFrameLayout
import io.github.jovalle.watchtower.tv.api.AudioTrack
import io.github.jovalle.watchtower.tv.api.SubtitleTrack
import io.github.jovalle.watchtower.tv.settings.ProfilePlaybackPrefs
import io.github.jovalle.watchtower.tv.settings.VideoDisplayMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class PlayerMenuTest : PlayerScreenTest() {
    @OptIn(ExperimentalTestApi::class)
    @Test fun pointerCanOpenTimerAndHardwareBackLeavesPlaybackPaused() {
        launchPlayer()
        control("Playback Settings").performMouseInput { click() }
        row("Sleep Timer").performMouseInput { click() }
        row("Off").assertIsDisplayed()

        hardwareBack()
        row("Sleep Timer").assertIsDisplayed()
        row("After this item").assertDoesNotExist()
        hardwareBack()
        awaitFocus(controlMatcher("Playback Settings"))
        compose.runOnIdle { assertFalse(player().playWhenReady) }
        assertEquals(listOf("start"), playbackRequests.map { it.reason })
    }

    @Test fun emptyAudioAndQualitySheetsRemainDismissible() {
        launchPlayer { descriptor ->
            descriptor.copy(
                tracks = descriptor.tracks.copy(audio = emptyList(), selectedAudioStreamId = null),
                quality = descriptor.quality.copy(options = emptyList()),
            )
        }
        control("Audio").performClick()
        compose.onNodeWithText("Audio Stream").assertIsDisplayed()
        compose.onNodeWithText("AAC Stereo").assertDoesNotExist()
        hardwareBack()
        compose.onNodeWithText("Audio Stream").assertDoesNotExist()
        awaitFocus(controlMatcher("Audio"))

        settings("Quality")
        compose.onNode(hasText("Quality") and !hasClickAction()).assertIsDisplayed()
        row("Original").assertDoesNotExist()
        hardwareBack()
        row("Quality").assertIsDisplayed()
    }

    @Test fun audioRowShowsCodecDetailsAndRemoteSelectionSurvivesQualityChange() {
        val commentary = AudioTrack(
            "commentary", "Commentary", null, "en", "flac", 2, false, false, false,
            description = "Commentary by a film historian",
        )
        launchPlayer { descriptor ->
            descriptor.copy(tracks = descriptor.tracks.copy(audio = listOf(commentary)))
        }
        control("Audio").performClick()
        awaitFocus(rowMatcher("Commentary"))
        compose.onNodeWithText("FLAC Stereo").assertIsDisplayed()
        row("Commentary").performKeyInput { pressKey(Key.DirectionCenter) }
        compose.onNodeWithText("Audio Stream").assertDoesNotExist()
        awaitFocus(controlMatcher("Audio"))

        settings("Quality")
        row("1080p").performClick()
        compose.waitUntil(5_000) { playbackRequests.any { it.reason == "quality_change" } }
        assertEquals("commentary", playbackRequests.last().audioStreamId)
    }

    @Test fun subtitleRowsSelectTracksAndNoneOffDisablesText() {
        val subtitle = SubtitleTrack("subtitle", "English", "English", "en", "srt", "text",
            external = false, forced = true, hearingImpaired = true, default = false, selected = false)
        launchPlayer { descriptor ->
            descriptor.copy(tracks = descriptor.tracks.copy(subtitles = listOf(subtitle)))
        }
        control("Subtitles").performClick()
        awaitFocus(rowMatcher("None (Off)"))
        row("None (Off)").performKeyInput { pressKey(Key.DirectionCenter) }
        compose.runOnIdle { assertTrue(C.TRACK_TYPE_TEXT in player().trackSelectionParameters.disabledTrackTypes) }

        control("Subtitles").performClick()
        compose.onNodeWithText("SRT").assertIsDisplayed()
        compose.onNodeWithText("Forced").assertIsDisplayed()
        compose.onNodeWithText("SDH").assertIsDisplayed()
        row("English").performClick()
        compose.runOnIdle { assertFalse(C.TRACK_TYPE_TEXT in player().trackSelectionParameters.disabledTrackTypes) }
    }

    @Test fun qualitySheetShowsBitratesAndReplacesTheCurrentPlayback() {
        launchPlayer()
        settings("Quality")
        awaitFocus(rowMatcher("Original"))
        compose.onNodeWithText("20 Mbps").assertIsDisplayed()
        compose.onNodeWithText("1.5 Mbps").assertIsDisplayed()
        row("480p").performClick()

        compose.waitUntil(5_000) { playbackRequests.any { it.reason == "quality_change" } }
        val replacement = playbackRequests.last()
        assertEquals("480p-1.5", replacement.quality)
        assertEquals(playbackId, replacement.replacesPlaybackId)
    }

    @Test fun hardwareBackClosesQualityBeforeSettingsAndRestoresTheGear() {
        launchPlayer()
        settings("Quality")
        awaitFocus(rowMatcher("Original"))
        hardwareBack()
        awaitFocus(rowMatcher("Quality"))
        hardwareBack()
        awaitFocus(controlMatcher("Playback Settings"))
    }

    @Test fun hardwareBackRestoresTheDirectSubtitleButton() {
        launchPlayer()
        control("Subtitles").performClick()
        awaitFocus(rowMatcher("None (Off)"))
        hardwareBack()
        row("None (Off)").assertDoesNotExist()
        awaitFocus(controlMatcher("Subtitles"))
    }

    @Test fun settingsShowsAvailablePlaybackChoices() {
        launchPlayer()
        settings()
        listOf("Quality", "Playback Speed", "Display Mode", "Subtitle Offset", "Sleep Timer",
            "Playback Info (Stats)", "Auto Play").forEach { row(it).assertIsDisplayed() }
        row("Report Playback Issue").assertDoesNotExist()
    }

    @Test fun statisticsToggleShowsAndHidesLivePlaybackInformation() {
        launchPlayer()
        settings("Playback Info (Stats)")
        compose.onNodeWithText("Playback Info").assertIsDisplayed()
        compose.onNodeWithText("Delivery: direct_play (file)").assertIsDisplayed()
        compose.onNodeWithText("Decoder:", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Buffer:", substring = true).assertIsDisplayed()
        settings("Playback Info (Stats)")
        compose.onNodeWithText("Playback Info").assertDoesNotExist()
    }

    @Test fun playbackSpeedStartsAtNormalAndUpdatesThePlayerAndProfile() {
        launchPlayer()
        settings("Playback Speed")
        awaitFocus(rowMatcher("0.5x"))
        row("Normal (1.0x)").assertIsDisplayed()
        compose.runOnIdle { assertEquals(1f, player().playbackParameters.speed) }
        row("1.5x").performClick()

        row("Playback Speed").assertIsDisplayed()
        compose.onNodeWithText("1.5x").assertIsDisplayed()
        compose.runOnIdle { assertEquals(1.5f, player().playbackParameters.speed) }
        assertEquals(1.5f, profilePrefs().playbackSpeed)
    }

    @Test fun displayModeZoomChangesTheVideoSurfaceAndPersists() {
        launchPlayer()
        settings("Display Mode")
        awaitFocus(rowMatcher("Letterbox"))
        compose.runOnIdle { assertEquals(AspectRatioFrameLayout.RESIZE_MODE_FIT, playerView().resizeMode) }
        row("Zoom").performClick()

        row("Display Mode").assertIsDisplayed()
        compose.onNodeWithText("Zoom").assertIsDisplayed()
        compose.runOnIdle { assertEquals(AspectRatioFrameLayout.RESIZE_MODE_ZOOM, playerView().resizeMode) }
        assertEquals(VideoDisplayMode.ZOOM, profilePrefs().videoDisplayMode)
    }

    @Test fun subtitleOffsetUpdatesTheSettingsSummaryAndCanBeReset() {
        launchPlayer()
        settings("Subtitle Offset")
        row("Later (+100ms)").performClick()
        compose.onNodeWithText("Current offset: 100ms").assertIsDisplayed()
        row("Reset (0ms)").performClick()
        compose.onNodeWithText("Current offset: 0ms").assertIsDisplayed()
    }

    @Test fun sleepTimerStopsAfterTheItemWithoutOpeningTheNextEpisode() {
        launchPlayer(startPositionMs = 50_000) { descriptor -> descriptor.withNextEpisode(autoPlay = false) }
        settings("Sleep Timer")
        awaitFocus(rowMatcher("Off"))
        row("After this item").performClick()
        row("Sleep Timer").assertIsDisplayed()
        compose.onNodeWithText("On").assertIsDisplayed()
        hardwareBack()
        control("Play").performClick()
        control("Forward 15s").performClick()
        compose.waitUntil(10_000) { exited.get() }

        assertTrue(openedItems.isEmpty())
    }

    @Test fun reopeningAScrolledAudioSheetReturnsFocusToTheFirstTrack() {
        val audio = (1..30).map { index ->
            AudioTrack("audio-$index", "Track $index", null, "en", "aac", 2, false, false, false)
        }
        launchPlayer { descriptor -> descriptor.copy(tracks = descriptor.tracks.copy(audio = audio)) }
        control("Audio").performClick()
        awaitFocus(rowMatcher("Track 1"))
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("Track 30"))
        row("Track 30").assertIsDisplayed()
        hardwareBack()
        awaitFocus(controlMatcher("Audio"))
        control("Audio").performClick()
        awaitFocus(rowMatcher("Track 1"))
        row("Track 1").assertIsDisplayed()
    }

    @Test fun playerChoicesPersistOnlyForTheirProfile() {
        launchPlayer()
        settings("Playback Speed")
        row("1.5x").performClick()
        row("Display Mode").performClick()
        row("Zoom").performClick()

        assertEquals(1.5f, profilePrefs().playbackSpeed)
        assertEquals(VideoDisplayMode.ZOOM, profilePrefs().videoDisplayMode)
        assertEquals(ProfilePlaybackPrefs(), profilePrefs("another-profile"))
    }

    private fun settings(destination: String? = null) {
        control("Playback Settings").performClick()
        if (destination != null) row(destination).performClick()
    }
}
