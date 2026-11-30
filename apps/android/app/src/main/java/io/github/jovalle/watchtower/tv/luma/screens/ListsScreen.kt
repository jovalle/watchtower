package io.github.jovalle.watchtower.tv.luma.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.tv.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.dp
import coil3.ImageLoader
import io.github.jovalle.watchtower.tv.R
import io.github.jovalle.watchtower.tv.api.CollectionSummary
import io.github.jovalle.watchtower.tv.api.CreateListBody
import io.github.jovalle.watchtower.tv.api.MediaSummary
import io.github.jovalle.watchtower.tv.api.PlaylistItem
import io.github.jovalle.watchtower.tv.api.PlaylistSummary
import io.github.jovalle.watchtower.tv.api.SessionSnapshot
import io.github.jovalle.watchtower.tv.api.WatchlistItem
import io.github.jovalle.watchtower.tv.api.WatchlistResponse
import io.github.jovalle.watchtower.tv.api.WatchtowerApi
import io.github.jovalle.watchtower.tv.api.WatchtowerListDetail
import io.github.jovalle.watchtower.tv.api.WatchtowerListSummary
import io.github.jovalle.watchtower.tv.luma.components.LumaClockPill
import io.github.jovalle.watchtower.tv.luma.components.LumaFilterPill
import io.github.jovalle.watchtower.tv.luma.components.LumaFloatingSheet
import io.github.jovalle.watchtower.tv.luma.components.LumaMediaPoster
import io.github.jovalle.watchtower.tv.luma.components.LumaPillButton
import io.github.jovalle.watchtower.tv.luma.components.LumaPosterCard
import io.github.jovalle.watchtower.tv.luma.components.LumaSheetRow
import io.github.jovalle.watchtower.tv.luma.components.LumaTopTabs
import io.github.jovalle.watchtower.tv.luma.components.LumaSpinner
import io.github.jovalle.watchtower.tv.luma.theme.LumaAmbientCanvas
import io.github.jovalle.watchtower.tv.luma.theme.LumaColors
import io.github.jovalle.watchtower.tv.luma.theme.LumaDimens
import io.github.jovalle.watchtower.tv.luma.theme.LumaType
import io.github.jovalle.watchtower.tv.navigation.PlayerRoute
import kotlinx.coroutines.launch

/**
 * Exact Plex 2026.23.0 My Lists Screen (`my-lists.png` parity):
 * Top sub-tabs: Watchlist | Lists | Playlists
 */
@Composable
fun LumaListsScreen(
    initialTab: Int = 0,
    session: SessionSnapshot,
    api: WatchtowerApi,
    imageLoader: ImageLoader?,
    onOpenMedia: (MediaSummary) -> Unit,
    onPlay: (PlayerRoute) -> Unit,
    onToast: (String) -> Unit,
    onOpenSidebar: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val tabs = remember { listOf("Watchlist", "Lists", "Playlists") }
    var selectedTab by remember(initialTab) { mutableIntStateOf(initialTab) }

    // Watchlist state
    val watchlistSources = remember { listOf("all" to "All", "plex" to "Plex", "trakt" to "Trakt", "imdb" to "IMDb") }
    var sourceIdx by remember { mutableIntStateOf(0) }
    var watchlist by remember { mutableStateOf<WatchlistResponse?>(null) }
    var loading by remember { mutableStateOf(true) }

    // Watchtower Lists state
    var lists by remember { mutableStateOf<List<WatchtowerListSummary>>(emptyList()) }
    var openedList by remember { mutableStateOf<WatchtowerListDetail?>(null) }
    var showCreateListSheet by remember { mutableStateOf(false) }

    // Playlists state
    var playlists by remember { mutableStateOf<List<PlaylistSummary>>(emptyList()) }
    var openedPlaylist by remember { mutableStateOf<PlaylistSummary?>(null) }
    var playlistItems by remember { mutableStateOf<List<PlaylistItem>>(emptyList()) }

    LaunchedEffect(selectedTab, sourceIdx) {
        loading = true
        when (selectedTab) {
            0 -> runCatching { api.watchlist(session, watchlistSources[sourceIdx].first) }.onSuccess { watchlist = it }
            1 -> runCatching { api.lists(session) }.onSuccess { lists = it.items }
            2 -> runCatching { api.playlists(session) }.onSuccess { playlists = it.items }
        }
        loading = false
    }

    BackHandler(enabled = openedList != null || openedPlaylist != null) {
        openedList = null
        openedPlaylist = null
    }

    LumaAmbientCanvas(colors = null, defaultTint = Color(0xFF280C0E)) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Top bar with Plex sub-tabs + clock
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(LumaDimens.TopBarHeight)
                    .padding(start = LumaDimens.SafeStart, end = LumaDimens.SafeEnd),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                if (openedList != null) {
                    Text(openedList!!.title, style = LumaType.ScreenTitle)
                } else if (openedPlaylist != null) {
                    Text(openedPlaylist!!.title, style = LumaType.ScreenTitle)
                } else {
                    LumaTopTabs(
                        tabs = tabs,
                        selectedIndex = selectedTab,
                        onSelect = { selectedTab = it },
                        onLeftEdge = onOpenSidebar,
                    )
                }
                LumaClockPill()
            }

            // Drill-down: Opened Watchtower List Detail
            if (openedList != null) {
                val detail = openedList!!
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = LumaDimens.SafeStart, end = LumaDimens.SafeEnd, bottom = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    LumaFilterPill(label = "${detail.items.size} Items")
                    LumaFilterPill(label = detail.visibility.replaceFirstChar { it.uppercase() })
                    val playableKeys = detail.items.mapNotNull { it.ratingKey }
                    if (playableKeys.isNotEmpty()) {
                        LumaFilterPill(
                            label = "Shuffle Play",
                            iconRes = R.drawable.symbol_play,
                            onClick = { onPlay(PlayerRoute(ratingKey = playableKeys.random())) },
                        )
                    }
                    if (detail.canEdit) {
                        LumaFilterPill(
                            label = "Delete List",
                            iconRes = R.drawable.symbol_close,
                            onClick = {
                                scope.launch {
                                    runCatching { api.deleteList(session, detail.listId) }
                                        .onSuccess {
                                            openedList = null
                                            lists = lists.filterNot { it.listId == detail.listId }
                                            onToast("List Deleted")
                                        }
                                }
                            },
                        )
                    }
                }
                if (detail.items.isEmpty()) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("This List Is Empty. Add Titles from Any Details Page.", style = LumaType.Meta)
                    }
                } else {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(6),
                        modifier = Modifier.fillMaxSize().focusProperties { canFocus = false },
                        contentPadding = PaddingValues(start = LumaDimens.SafeStart, end = LumaDimens.SafeEnd, top = 12.dp, bottom = 36.dp),
                        horizontalArrangement = Arrangement.spacedBy(LumaDimens.CardGap),
                        verticalArrangement = Arrangement.spacedBy(18.dp),
                    ) {
                        itemsIndexed(detail.items, key = { _, it -> it.itemId }) { idx, item ->
                            LumaPosterCard(
                                title = item.title,
                                subtitle = item.year?.toString(),
                                posterUrl = item.posterUrl,
                                imageLoader = imageLoader,
                                onClick = {
                                    onOpenMedia(
                                        MediaSummary(
                                            ratingKey = item.ratingKey,
                                            type = item.type,
                                            title = item.title,
                                            year = item.year,
                                            posterUrl = item.posterUrl,
                                            backdropUrl = null,
                                            thumbUrl = item.posterUrl,
                                            durationMs = null,
                                            viewOffsetMs = null,
                                            viewCount = 0,
                                            leafCount = null,
                                            viewedLeafCount = null,
                                            contentRating = null,
                                            showTitle = null,
                                            seasonNumber = null,
                                            episodeNumber = null,
                                            parentRatingKey = null,
                                            grandparentRatingKey = null,
                                            external = item.external,
                                        ),
                                    )
                                },
                                modifier = Modifier.onPreviewKeyEvent { ev ->
                                    if (idx % 6 == 0 && ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionLeft) {
                                        onOpenSidebar()
                                        true
                                    } else {
                                        false
                                    }
                                },
                            )
                        }
                    }
                }
                return@Column
            }

            // Drill-down: Opened Playlist Detail
            if (openedPlaylist != null) {
                val pl = openedPlaylist!!
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = LumaDimens.SafeStart, end = LumaDimens.SafeEnd, bottom = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    LumaFilterPill(label = "${playlistItems.size} Items")
                    playlistItems.firstOrNull()?.ratingKey?.let { firstKey ->
                        LumaFilterPill(
                            label = "Play All",
                            iconRes = R.drawable.symbol_play,
                            onClick = { onPlay(PlayerRoute(ratingKey = firstKey)) },
                        )
                        LumaFilterPill(
                            label = "Shuffle",
                            iconRes = R.drawable.symbol_refresh,
                            onClick = {
                                val pick = playlistItems.mapNotNull { it.ratingKey }.randomOrNull()
                                if (pick != null) onPlay(PlayerRoute(ratingKey = pick))
                            },
                        )
                    }
                }
                LazyVerticalGrid(
                    columns = GridCells.Fixed(6),
                    modifier = Modifier.fillMaxSize().focusProperties { canFocus = false },
                    contentPadding = PaddingValues(start = LumaDimens.SafeStart, end = LumaDimens.SafeEnd, bottom = 36.dp),
                    horizontalArrangement = Arrangement.spacedBy(LumaDimens.CardGap),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                ) {
                    itemsIndexed(playlistItems, key = { idx, item -> "${item.playlistItemId}-$idx" }) { idx, item ->
                        val summary = MediaSummary(
                            ratingKey = item.ratingKey,
                            type = item.type,
                            title = item.title,
                            year = item.year,
                            posterUrl = item.posterUrl,
                            backdropUrl = item.backdropUrl,
                            thumbUrl = item.thumbUrl,
                            durationMs = item.durationMs,
                            viewOffsetMs = item.viewOffsetMs,
                            viewCount = item.viewCount,
                            leafCount = item.leafCount,
                            viewedLeafCount = item.viewedLeafCount,
                            contentRating = item.contentRating,
                            showTitle = item.showTitle,
                            seasonNumber = item.seasonNumber,
                            episodeNumber = item.episodeNumber,
                            parentRatingKey = item.parentRatingKey,
                            grandparentRatingKey = item.grandparentRatingKey,
                            external = item.external,
                        )
                        LumaMediaPoster(
                            item = summary,
                            imageLoader = imageLoader,
                            onClick = { onOpenMedia(summary) },
                            modifier = Modifier.onPreviewKeyEvent { ev ->
                                if (idx % 6 == 0 && ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionLeft) {
                                    onOpenSidebar()
                                    true
                                } else {
                                    false
                                }
                            },
                        )
                    }
                }
                return@Column
            }

            // Tab Contents
            when (selectedTab) {
                // 0: Watchlist (`my-lists.png` parity!)
                0 -> {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = LumaDimens.SafeStart, end = LumaDimens.SafeEnd, bottom = 14.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        watchlistSources.forEachIndexed { idx, (_, label) ->
                            LumaFilterPill(
                                label = label,
                                selected = idx == sourceIdx,
                                modifier = Modifier.onPreviewKeyEvent { ev ->
                                    if (idx == 0 && ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionLeft) {
                                        onOpenSidebar()
                                        true
                                    } else {
                                        false
                                    }
                                },
                                onClick = { sourceIdx = idx },
                            )
                        }
                        watchlist?.items?.size?.let { count ->
                            LumaFilterPill(label = "$count Items")
                        }
                    }

                    if (loading && watchlist == null) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            LumaSpinner(color = LumaColors.Gold, strokeWidth = 2.5.dp)
                        }
                    } else if (watchlist?.items.isNullOrEmpty()) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text("Your Watchlist Is Empty", style = LumaType.ShelfTitle)
                        }
                    } else {
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(6),
                            modifier = Modifier.fillMaxSize().focusProperties { canFocus = false },
                            contentPadding = PaddingValues(start = LumaDimens.SafeStart, end = LumaDimens.SafeEnd, top = 12.dp, bottom = 36.dp),
                            horizontalArrangement = Arrangement.spacedBy(LumaDimens.CardGap),
                            verticalArrangement = Arrangement.spacedBy(18.dp),
                        ) {
                            itemsIndexed(watchlist!!.items, key = { idx, item -> "${item.id}-$idx" }) { idx, item ->
                                LumaPosterCard(
                                    title = item.title,
                                    subtitle = item.year?.toString(),
                                    posterUrl = item.posterUrl,
                                    imageLoader = imageLoader,
                                    onClick = { onOpenMedia(item.toMediaSummary()) },
                                    modifier = Modifier.onPreviewKeyEvent { ev ->
                                        if (idx % 6 == 0 && ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionLeft) {
                                            onOpenSidebar()
                                            true
                                        } else {
                                            false
                                        }
                                    },
                                )
                            }
                        }
                    }
                }

                // 1: Watchtower Lists (Private / Shared / Collaborative)
                1 -> {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = LumaDimens.SafeStart, end = LumaDimens.SafeEnd, bottom = 14.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        LumaFilterPill(
                            label = "New List",
                            iconRes = R.drawable.symbol_plus,
                            onClick = { showCreateListSheet = true },
                        )
                        LumaFilterPill(label = "${lists.size} Lists")
                    }

                    if (lists.isEmpty() && !loading) {
                        Column(
                            modifier = Modifier.fillMaxSize(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            Text("No Watchtower Lists Yet", style = LumaType.ShelfTitle)
                            Spacer(Modifier.height(10.dp))
                            LumaPillButton("Create List", iconRes = R.drawable.symbol_plus, primary = true, onClick = { showCreateListSheet = true })
                        }
                    } else {
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(6),
                            modifier = Modifier.fillMaxSize().focusProperties { canFocus = false },
                            contentPadding = PaddingValues(start = LumaDimens.SafeStart, end = LumaDimens.SafeEnd, top = 12.dp, bottom = 36.dp),
                            horizontalArrangement = Arrangement.spacedBy(LumaDimens.CardGap),
                            verticalArrangement = Arrangement.spacedBy(18.dp),
                        ) {
                            itemsIndexed(lists, key = { _, l -> l.listId }) { idx, list ->
                                LumaPosterCard(
                                    title = list.title,
                                    subtitle = "${list.itemCount} ${if (list.itemCount == 1) "Item" else "Items"}",
                                    posterUrl = list.thumbUrls.firstOrNull(),
                                    imageLoader = imageLoader,
                                    statusPill = list.visibility.replaceFirstChar { it.uppercase() },
                                    statusColor = if (list.visibility.equals("public", ignoreCase = true)) LumaColors.Info else LumaColors.TextSecondary,
                                    onClick = {
                                        scope.launch {
                                            runCatching { api.listDetail(session, list.listId) }
                                                .onSuccess { openedList = it }
                                        }
                                    },
                                    modifier = Modifier.onPreviewKeyEvent { ev ->
                                        if (idx % 6 == 0 && ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionLeft) {
                                            onOpenSidebar()
                                            true
                                        } else {
                                            false
                                        }
                                    },
                                )
                            }
                        }
                    }
                }

                // 2: Plex Playlists
                2 -> {
                    if (playlists.isEmpty() && !loading) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text("No Playlists Yet", style = LumaType.ShelfTitle)
                        }
                    } else {
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(6),
                            modifier = Modifier.fillMaxSize().focusProperties { canFocus = false },
                            contentPadding = PaddingValues(start = LumaDimens.SafeStart, end = LumaDimens.SafeEnd, top = 8.dp, bottom = 36.dp),
                            horizontalArrangement = Arrangement.spacedBy(LumaDimens.CardGap),
                            verticalArrangement = Arrangement.spacedBy(18.dp),
                        ) {
                            itemsIndexed(playlists, key = { _, pl -> pl.playlistId }) { idx, pl ->
                                LumaPosterCard(
                                    title = pl.title,
                                    subtitle = "${pl.itemCount} Items",
                                    posterUrl = pl.thumbUrl,
                                    imageLoader = imageLoader,
                                    onClick = {
                                        openedPlaylist = pl
                                        scope.launch {
                                            runCatching { api.playlistItems(session, pl.playlistId, limit = 100) }
                                                .onSuccess { playlistItems = it.items }
                                        }
                                    },
                                    modifier = Modifier.onPreviewKeyEvent { ev ->
                                        if (idx % 6 == 0 && ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionLeft) {
                                            onOpenSidebar()
                                            true
                                        } else {
                                            false
                                        }
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }

        if (showCreateListSheet) {
            val presets = listOf(
                Triple("Movie Night Picks", "shared", "Shared with everyone on the server"),
                Triple("Weekend Queue", "private", "Only visible to you"),
                Triple("4K Showcase", "shared", "Shared with everyone on the server"),
                Triple("Group Watchlist", "collaborative", "Anyone on the server can add titles"),
            )
            LumaFloatingSheet(
                title = "Create Watchtower List",
                subtitle = "Choose a preset or visibility to start a new list right away.",
                onDismiss = { showCreateListSheet = false },
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    presets.forEach { (title, visibility, desc) ->
                        LumaSheetRow(
                            label = title,
                            subtitle = desc,
                            iconRes = R.drawable.symbol_plus,
                            onClick = {
                                scope.launch {
                                    runCatching { api.createList(session, CreateListBody(title = title, visibility = visibility)) }
                                        .onSuccess { created ->
                                            showCreateListSheet = false
                                            openedList = created
                                            runCatching { api.lists(session) }.onSuccess { lists = it.items }
                                            onToast("Created \"$title\"")
                                        }
                                        .onFailure { onToast("Couldn't create list") }
                                }
                            },
                        )
                    }
                }
            }
        }
    }
}

/** Collection drill-down grid screen. */
@Composable
fun LumaCollectionDetailScreen(
    collection: CollectionSummary,
    session: SessionSnapshot,
    api: WatchtowerApi,
    imageLoader: ImageLoader?,
    onOpenMedia: (MediaSummary) -> Unit,
    onPlay: (PlayerRoute) -> Unit,
    onBack: () -> Unit,
) {
    var items by remember(collection.collectionId) { mutableStateOf<List<MediaSummary>>(emptyList()) }
    var loading by remember(collection.collectionId) { mutableStateOf(true) }

    LaunchedEffect(collection.collectionId) {
        loading = true
        runCatching { api.collectionItems(session, collection.collectionId, limit = 100) }
            .onSuccess { items = it.items }
        loading = false
    }

    BackHandler(onBack = onBack)

    LumaAmbientCanvas(colors = items.firstOrNull()?.artworkColors) {
        Column(modifier = Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(LumaDimens.TopBarHeight)
                    .padding(start = LumaDimens.SafeStart, end = LumaDimens.SafeEnd),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(collection.title, style = LumaType.ScreenTitle)
                    LumaFilterPill(label = "${items.size} Items")
                    items.firstOrNull()?.ratingKey?.let { key ->
                        LumaFilterPill(
                            label = "Shuffle Play",
                            iconRes = R.drawable.symbol_play,
                            onClick = {
                                val pick = items.mapNotNull { it.ratingKey }.randomOrNull() ?: key
                                onPlay(PlayerRoute(ratingKey = pick))
                            },
                        )
                    }
                }
                LumaClockPill()
            }

            if (loading) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    LumaSpinner(color = LumaColors.Gold, strokeWidth = 2.5.dp)
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(6),
                    modifier = Modifier.fillMaxSize().focusProperties { canFocus = false },
                    contentPadding = PaddingValues(start = LumaDimens.SafeStart, end = LumaDimens.SafeEnd, bottom = 36.dp),
                    horizontalArrangement = Arrangement.spacedBy(LumaDimens.CardGap),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                ) {
                    itemsIndexed(items, key = { idx, item -> "${item.ratingKey ?: item.title}-$idx" }) { _, item ->
                        LumaMediaPoster(item = item, imageLoader = imageLoader, onClick = { onOpenMedia(item) })
                    }
                }
            }
        }
    }
}

private fun WatchlistItem.toMediaSummary(): MediaSummary = MediaSummary(
    ratingKey = ratingKey,
    type = if (type == "movie") "movie" else "show",
    title = title,
    year = year,
    posterUrl = posterUrl,
    backdropUrl = null,
    thumbUrl = posterUrl,
    durationMs = null,
    viewOffsetMs = null,
    viewCount = 0,
    leafCount = null,
    viewedLeafCount = null,
    contentRating = null,
    showTitle = null,
    seasonNumber = null,
    episodeNumber = null,
    parentRatingKey = null,
    grandparentRatingKey = null,
    external = external,
)
