package io.github.jovalle.watchtower.tv.touch

import io.github.jovalle.watchtower.tv.api.HomeRow
import io.github.jovalle.watchtower.tv.api.DiscoverItem
import io.github.jovalle.watchtower.tv.api.DiscoverRow
import io.github.jovalle.watchtower.tv.api.ExternalId
import io.github.jovalle.watchtower.tv.api.HomeResponse
import io.github.jovalle.watchtower.tv.api.MediaSummary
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
