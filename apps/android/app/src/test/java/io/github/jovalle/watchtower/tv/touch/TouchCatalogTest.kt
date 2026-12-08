package io.github.jovalle.watchtower.tv.touch

import io.github.jovalle.watchtower.tv.api.HomeRow
import io.github.jovalle.watchtower.tv.api.DiscoverItem
import io.github.jovalle.watchtower.tv.api.DiscoverRow
import io.github.jovalle.watchtower.tv.api.ExternalId
import io.github.jovalle.watchtower.tv.api.HomeResponse
import io.github.jovalle.watchtower.tv.api.MediaSummary
import io.github.jovalle.watchtower.tv.api.MediaVersion
import org.junit.Assert.assertEquals
import org.junit.Test

class TouchCatalogTest {
    @Test fun continueWatchingKeepsResumableTitlesAndPlexNextEpisodes() {
        val resume = title("resume", offset = 15)
        val next = title("next", type = "episode", offset = 0)
        val watched = title("watched", type = "episode", watched = true)
        val unstartedMovie = title("unstarted", offset = 0)
        val completed = title("finished", offset = 90)
        val otherShelf = title("other", offset = 15)
        val series = title("series", type = "show", offset = 15)

        val rows = listOf(
            HomeRow("recent", "recently_added", "Recently Added", listOf(otherShelf)),
            HomeRow("progress", "continue_watching", "Continue Watching", listOf(next, completed, resume, resume, series, watched, unstartedMovie)),
        )

        assertEquals(listOf(next, resume), touchContinueWatching(rows))
    }

    @Test fun episodeSelectionPrefersExactProgressThenNextUnwatchedInEpisodeOrder() {
        val first = title("one", type = "episode", episode = 1, watched = true)
        val second = title("two", type = "episode", episode = 2)
        val third = title("three", type = "episode", episode = 3, offset = 25)

        assertEquals(third, touchNextEpisode(listOf(second, third, first)))
        assertEquals(second, touchNextEpisode(listOf(second, first)))
        assertEquals(first, touchNextEpisode(listOf(first)))
        assertEquals(null, touchNextEpisode(emptyList()))
    }

    @Test fun seasonDownloadIncludesWatchedEpisodesOnceAndInEpisodeOrder() {
        val first = title("one", type = "episode", episode = 1, watched = true)
        val second = title("two", type = "episode", episode = 2)
        val special = title("unnumbered", type = "episode")

        val choices = touchSeasonDownloadEpisodes(
            listOf(second, special, first, second, title("movie"), first.copy(ratingKey = null)),
        )

        assertEquals(listOf(first, second, special), choices)
    }

    @Test fun browseSplitsTrendingByTypeAndPrefersThePlexMatch() {
        val local = title("local").copy(external = ExternalId("tmdb", "42", "movie"))
        val home = HomeResponse(emptyList(), listOf(HomeRow("trend", "trending", "Trending Now", listOf(local))), emptyList())
        val series = DiscoverItem(42, "show", "Series")
        val trending = DiscoverRow("trending", "Trending Now", listOf(DiscoverItem(42, "movie", "Movie"), series))
        val seasonal = DiscoverRow("season", "Series This Season", listOf(series))

        val rows = touchBrowseRows(home, listOf(trending, seasonal))
        assertEquals(listOf("Trending Movies", "Trending Series", "Series This Season"), rows.map { it.title })
        assertEquals("local", rows.first().items.single().ratingKey)
        assertEquals(series, rows[1].items.single())
    }

    @Test fun techBadgesFormatCleanCinemaChipsWithoutAudioDuplication() {
        val dv4k = MediaVersion(
            mediaId = "1",
            label = "4K DOLBY-VISION HEVC EAC3 6",
            container = "mkv",
            videoCodec = "hevc",
            videoProfile = "main 10",
            videoResolution = "4k",
            width = 3840,
            height = 2160,
            frameRate = 23.976,
            bitDepth = 10,
            hdr = "dolby-vision",
            bitrateKbps = 24000,
            audioCodec = "eac3",
            audioChannels = 6,
            durationMs = 7200_000,
            parts = emptyList(),
            audioTracks = emptyList(),
            subtitleTracks = emptyList(),
            dolbyVisionProfile = 5,
        )
        assertEquals(listOf("4K", "Dolby Vision", "HEVC", "DD+ 5.1"), formatTechBadges(dv4k))

        val cropped1080 = dv4k.copy(
            label = "816p HEVC DCA-MA 6",
            videoResolution = null,
            width = 1920,
            height = 816,
            hdr = null,
            dolbyVisionProfile = null,
            audioCodec = "dca-ma",
            audioChannels = 6,
        )
        assertEquals(listOf("1080p", "HEVC", "DTS-HD MA 5.1"), formatTechBadges(cropped1080))
    }

    @Test fun formatsStarRatingsRemainingTimeAndActivityStatuses() {
        assertEquals("4 / 5", formatStarRating(8.0))
        assertEquals("4.5 / 5", formatStarRating(9.0))
        assertEquals("18m left", formatRemainingShort(18 * 60_000L))
        assertEquals("1h 12m left", formatRemainingShort(72 * 60_000L))
        assertEquals("Partially available", formatActivityStatus("partially_available"))
        assertEquals("Available", formatActivityStatus("available"))
        assertEquals("Needs review again", formatActivityStatus("  NEEDS_review--again  "))
        assertEquals("Update", formatActivityStatus(" _- "))
    }

    private fun title(
        key: String,
        type: String = "movie",
        episode: Int? = null,
        offset: Long? = null,
        watched: Boolean = false,
    ) = MediaSummary(
        key, type, key, null, null, null, null, 90, offset, if (watched) 1 else 0,
        null, null, null, null, null, episode, null, null, null,
    )
}
