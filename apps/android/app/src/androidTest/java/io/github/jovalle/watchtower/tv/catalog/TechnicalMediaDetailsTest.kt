package io.github.jovalle.watchtower.tv.catalog

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import io.github.jovalle.watchtower.tv.api.AudioTrack
import io.github.jovalle.watchtower.tv.api.MediaPart
import io.github.jovalle.watchtower.tv.api.MediaVersion
import io.github.jovalle.watchtower.tv.luma.theme.LumaTheme
import io.github.jovalle.watchtower.tv.navigation.PlayerRoute
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class TechnicalMediaDetailsTest {
    @get:Rule val compose = createComposeRule()

    @Test fun fileInfoShowsContainerPictureSoundAndMultipartSize() {
        val version = sampleVersion()
        CatalogServer { request ->
            if (request.url.encodedPath == "/api/v1/media/101") response(movieDetail().copy(versions = listOf(version)))
            else null
        }.use { fixture ->
            compose.setContent { LumaTheme { fixture.Details() } }
            compose.waitFor(hasContentDescription("More Actions"))
            compose.onNodeWithContentDescription("More Actions").performClick()
            compose.onNode(action("File Info")).performScrollTo().performClick()

            compose.onNodeWithText("Fixture File").assertIsDisplayed()
            for (label in listOf("MKV", "4K", "12000 kbps", "384 MB", "Video Streams", "Audio Streams",
                "✓ English (TRUEHD 8ch)", "French (AAC 2ch)")) {
                compose.onNodeWithText(label).performScrollTo().assertIsDisplayed()
            }
        }
    }

    @Test fun chosenAudioStreamAppliesToThePlaybackRouteWithoutStartingPlayback() {
        CatalogServer { request ->
            if (request.url.encodedPath == "/api/v1/media/101") response(movieDetail().copy(versions = listOf(sampleVersion())))
            else null
        }.use { fixture ->
            val played = mutableListOf<PlayerRoute>()
            compose.setContent { LumaTheme { fixture.Details(onPlay = { played.add(it) }) } }
            compose.waitFor(action("English (TRUEHD 7.1)"))
            compose.onNode(action("English (TRUEHD 7.1)")).performClick()
            compose.onNode(action("French")).performClick()
            compose.onNode(action("French (AAC Stereo)")).assertIsDisplayed()
            compose.runOnIdle { assertEquals(emptyList<PlayerRoute>(), played) }
            compose.onNodeWithContentDescription("Resume").performClick()
            compose.runOnIdle {
                assertEquals("fixture-video", played.single().mediaId)
                assertEquals("fr", played.single().audioStreamId)
            }
        }
    }

    @Test fun fileInfoIsOmittedFromMoreActionsWithoutMediaVersions() {
        CatalogServer { request ->
            if (request.url.encodedPath == "/api/v1/media/101") response(movieDetail()) else null
        }.use { fixture ->
            compose.setContent { LumaTheme { fixture.Details() } }
            compose.waitFor(hasContentDescription("More Actions"))
            compose.onNodeWithContentDescription("More Actions").performClick()
            compose.onNode(action("Add to Playlist")).assertIsDisplayed()
            compose.onNode(action("File Info")).assertDoesNotExist()
        }
    }

    private fun sampleVersion() = MediaVersion(
        mediaId = "fixture-video", label = "Fixture File", container = "mkv", videoCodec = "hevc",
        videoProfile = "main 10", videoResolution = "4k", width = 3840, height = 2160, frameRate = 24.0,
        bitDepth = 10, hdr = "hdr10", bitrateKbps = 12000, audioCodec = "truehd", audioChannels = 8,
        durationMs = 7_200_000,
        parts = listOf(MediaPart("v1", 0, 4_000_000, "mkv", 256L * 1024 * 1024),
            MediaPart("v2", 1, 3_200_000, "mkv", 128L * 1024 * 1024)),
        audioTracks = listOf(
            AudioTrack("en", "English", "English", "en", "truehd", 8, true, true, false),
            AudioTrack("fr", "French", "French", "fr", "aac", 2, false, false, false),
        ),
        subtitleTracks = emptyList(),
    )
}
