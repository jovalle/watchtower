package io.github.jovalle.watchtower.tv.touch

import io.github.jovalle.watchtower.tv.api.PlaybackDescriptor
import io.github.jovalle.watchtower.tv.api.WatchtowerJson
import io.github.jovalle.watchtower.tv.navigation.PlayerRoute
import io.github.jovalle.watchtower.tv.rooms.roomChatUsesSidePane
import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TouchPlaybackPolicyTest {
    @Test
    fun castHandoffUsesTheActiveVersionQualityAndTracks() {
        val initial = PlayerRoute("5001", mediaId = "old-version", subtitleStreamId = "old-subtitle", quality = "original")
        val fixture = File(System.getProperty("watchtower.contracts") ?: "../../../contracts", "native/v1/playback-descriptor-file.json")
        val descriptor = WatchtowerJson.decodeFromString<PlaybackDescriptor>(fixture.readText()).let {
            it.copy(quality = it.quality.copy(requested = "720p-4"),
                tracks = it.tracks.copy(selectedAudioStreamId = "12", selectedSubtitleStreamId = null))
        }

        val handoff = castHandoffRoute(initial, descriptor, positionMs = 42_000)

        assertEquals(PlayerRoute("5001", mediaId = descriptor.media.mediaId, startPositionMs = 42_000,
            audioStreamId = "12", subtitlesOff = true, quality = "720p-4"), handoff)
        val withSubtitle = descriptor.copy(tracks = descriptor.tracks.copy(selectedSubtitleStreamId = "22"))
        assertEquals("22", castHandoffRoute(initial, withSubtitle, positionMs = 42_000).subtitleStreamId)
        assertFalse(castHandoffRoute(initial, withSubtitle, positionMs = 42_000).subtitlesOff)
    }

    @Test
    fun pictureInPictureUsesAPlatformSupportedAspectRatio() {
        assertEquals(1920 to 1080, pictureInPictureRatio(1920, 1080))
        assertEquals(239 to 100, pictureInPictureRatio(3840, 1080))
        assertEquals(100 to 239, pictureInPictureRatio(300, 1920))
        assertEquals(16 to 9, pictureInPictureRatio(0, 0))
    }

    @Test
    fun pictureInPictureRemainsAvailableForDownloadsWithCastConnected() {
        assertTrue(PlayerRoute("5001", offline = true).allowsPictureInPicture(castConnected = true))
    }

    @Test
    fun pictureInPictureExcludesRoomPlaybackAndOnlineCastHandoff() {
        assertFalse(PlayerRoute("5001", roomId = "room").allowsPictureInPicture(castConnected = false))
        assertFalse(PlayerRoute("5001").allowsPictureInPicture(castConnected = true))
        assertTrue(PlayerRoute("5001").allowsPictureInPicture(castConnected = false))
    }

    @Test
    fun reservesSpaceBesideVideoOnlyInWideWindows() {
        assertFalse(roomChatUsesSidePane(widthDp = 412))
        assertFalse(roomChatUsesSidePane(widthDp = 599))
        assertTrue(roomChatUsesSidePane(widthDp = 600))
        assertTrue(roomChatUsesSidePane(widthDp = 880))
    }

    @Test
    fun onlyHidesControlsDuringUninterruptedPlayback() {
        assertTrue(touchControlsCanHide(playing = true, interacting = false, needsAttention = false))
        assertFalse(touchControlsCanHide(playing = false, interacting = false, needsAttention = false))
        assertFalse(touchControlsCanHide(playing = true, interacting = true, needsAttention = false))
        assertFalse(touchControlsCanHide(playing = true, interacting = false, needsAttention = true))
    }
}
