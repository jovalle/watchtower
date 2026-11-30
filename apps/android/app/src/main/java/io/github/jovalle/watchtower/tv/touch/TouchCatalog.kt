package io.github.jovalle.watchtower.tv.touch

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import coil3.ImageLoader
import coil3.compose.AsyncImage
import io.github.jovalle.watchtower.tv.R
import io.github.jovalle.watchtower.tv.api.AddListItemBody
import io.github.jovalle.watchtower.tv.api.HomeRow
import io.github.jovalle.watchtower.tv.api.DiscoverItem
import io.github.jovalle.watchtower.tv.api.DiscoverResponse
import io.github.jovalle.watchtower.tv.api.HomeResponse
import io.github.jovalle.watchtower.tv.api.MediaDetail
import io.github.jovalle.watchtower.tv.api.MediaSummary
import io.github.jovalle.watchtower.tv.api.Page
import io.github.jovalle.watchtower.tv.api.Person
import io.github.jovalle.watchtower.tv.api.SessionSnapshot
import io.github.jovalle.watchtower.tv.api.WatchtowerApi
import io.github.jovalle.watchtower.tv.api.WatchlistMutationRequest
import io.github.jovalle.watchtower.tv.catalog.orderSeasons
import io.github.jovalle.watchtower.tv.offline.OfflineSeason
import io.github.jovalle.watchtower.tv.luma.screens.formatDurationShort
import io.github.jovalle.watchtower.tv.navigation.PlayerRoute
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private const val ContinueWatchingKind = "continue_watching"
internal val TouchLandscapePosterWidth = 104.dp

private val MediaSummary.hasPlaybackProgress: Boolean
    get() {
        val offset = viewOffsetMs ?: 0L
        return offset > 0 && (durationMs == null || durationMs <= 0 || offset < durationMs)
    }

internal fun touchContinueWatching(rows: List<HomeRow>): List<MediaSummary> = rows
    .filter { it.kind == ContinueWatchingKind }
    .flatMap { it.items }
    .filter { media ->
        media.ratingKey != null && when (media.type) {
            "movie" -> media.hasPlaybackProgress
            "episode" -> media.hasPlaybackProgress || (media.viewCount == 0 && (media.viewOffsetMs ?: 0) == 0L)
            else -> false
        }
    }
    .distinctBy { it.ratingKey }

internal fun touchNextEpisode(items: List<MediaSummary>): MediaSummary? {
    val episodes = items.filter { it.type == "episode" && it.ratingKey != null }
        .sortedBy { it.episodeNumber ?: Int.MAX_VALUE }
    return episodes.firstOrNull { it.hasPlaybackProgress }
        ?: episodes.firstOrNull { it.viewCount <= 0 }
        ?: episodes.firstOrNull()
}

@Composable
internal fun TouchHome(
    api: WatchtowerApi,
    session: SessionSnapshot,
    imageLoader: ImageLoader,
    onOpen: (String) -> Unit,
    homeResult: Result<HomeResponse>?,
    onHomeRetry: () -> Unit,
    onPlay: (PlayerRoute) -> Unit = {},
    onTrailer: (String, String) -> Unit = { _, _ -> },
    discovery: Result<DiscoverResponse>? = null,
    onDiscoveryRetry: () -> Unit = {},
    onExternal: (DiscoverItem) -> Unit = {},
    compact: Boolean = false,
) = BoxWithConstraints(Modifier.fillMaxSize()) {
    val scroll = rememberLazyListState()
    val heroVisible by remember(scroll) {
        derivedStateOf { scroll.firstVisibleItemIndex == 0 && !scroll.isScrollInProgress }
    }
    TouchLoaded(homeResult, onHomeRetry) { home ->
        val resumable = remember(home) { touchContinueWatching(home.rows) }
        val shelves = remember(home) {
            home.rows.filter { it.kind != ContinueWatchingKind && it.kind != "trending" && it.items.any { title -> title.ratingKey != null } }
        }
        val featured = remember(home) {
            val candidates = home.hero.filter { it.ratingKey != null }.ifEmpty {
                shelves.flatMap { it.items }.filter { it.ratingKey != null && it.type in setOf("movie", "show") }
            }
            candidates.distinctBy { it.ratingKey }.let { titles ->
                titles.filter { it.backdropUrl != null }.takeIf { it.isNotEmpty() } ?: titles
            }.take(10)
        }
        val discoverRows = remember(home, discovery) { touchBrowseRows(home, discovery?.getOrNull()?.rows.orEmpty()) }
        val showResumeBesideHero = compact && maxWidth >= 720.dp && featured.isNotEmpty() && resumable.isNotEmpty()
        LazyColumn(
            state = scroll,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(if (compact) 16.dp else 28.dp),
        ) {
            if (featured.isNotEmpty()) item("feature") {
                Row {
                    Box(Modifier.weight(1f)) {
                        TouchHero(featured, api, session, imageLoader, heroVisible, onOpen, onTrailer, compact)
                    }
                    if (showResumeBesideHero) {
                        ContinueWatchingShelf(
                            resumable, imageLoader, onOpen, onPlay, compact,
                            modifier = Modifier.width(220.dp), besideHero = true,
                        )
                    }
                }
            }
            if (resumable.isNotEmpty() && !showResumeBesideHero) item("continue") {
                ContinueWatchingShelf(resumable, imageLoader, onOpen, onPlay, compact)
            }
            if (featured.isEmpty() && resumable.isEmpty() && shelves.isEmpty() && discoverRows.isEmpty()) {
                item("empty") { Text("There are no titles to show yet.", Modifier.padding(20.dp)) }
            }
            items(shelves, key = { "row:${it.id}" }) { row -> TouchShelf(row.title, row.items, imageLoader, onOpen, compact) }
            items(discoverRows, key = { "discover:${it.id}" }) { row ->
                TouchDiscoveryShelf(row, imageLoader, onOpen, onExternal, compact)
            }
            if (discovery?.isFailure == true || discovery?.getOrNull()?.errors?.isNotEmpty() == true) item("discovery-error") {
                Column(Modifier.padding(horizontal = 20.dp)) {
                    Text(
                        discovery?.getOrNull()?.errors?.firstOrNull() ?: "Discovery is temporarily unavailable.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    TextButton(onClick = onDiscoveryRetry) { Text("Retry Discovery") }
                }
            }
            items(home.errors) { Text(it, Modifier.padding(horizontal = 20.dp), color = MaterialTheme.colorScheme.error) }
        }
    }
}

@Composable
private fun TouchHero(
    titles: List<MediaSummary>,
    api: WatchtowerApi,
    session: SessionSnapshot,
    imageLoader: ImageLoader,
    visible: Boolean,
    onOpen: (String) -> Unit,
    onTrailer: (String, String) -> Unit,
    compact: Boolean,
) {
    val pager = rememberPagerState { titles.size }
    val dragged by pager.interactionSource.collectIsDraggedAsState()
    var paused by rememberSaveable { mutableStateOf(false) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle, pager, titles, visible, paused, pager.settledPage, dragged) {
        if (!visible || paused || dragged || titles.size < 2) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            delay(7_000)
            val next = (pager.settledPage + 1) % titles.size
            if (next == 0) pager.scrollToPage(next) else pager.animateScrollToPage(next)
        }
    }
    Box(Modifier.fillMaxWidth().then(if (compact) Modifier.padding(horizontal = 20.dp).clipToBounds() else Modifier)) {
        Column {
            HorizontalPager(
                state = pager,
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = if (compact) 0.dp else 20.dp),
                pageSpacing = 12.dp,
                verticalAlignment = Alignment.Top,
                key = { requireNotNull(titles[it].ratingKey) },
            ) { page ->
                val title = titles[page]
                val id = requireNotNull(title.ratingKey)
                val trailer = if (pager.settledPage == page) rememberTouchTrailer(api, session, id) else null
                TouchTitleBanner(
                    title = title.title,
                    metadata = listOfNotNull(title.year?.toString(), if (title.type == "show") "Series" else "Movie").joinToString(" · "),
                    artwork = title.backdropUrl ?: title.posterUrl,
                    imageLoader = imageLoader,
                    featured = true,
                    compact = compact,
                    modifier = Modifier.clip(RoundedCornerShape(16.dp)),
                ) {
                    TouchPrimaryButton("View Details", onClick = { onOpen(id) }, playIcon = false)
                    trailer?.let { trailerId ->
                        TouchOutlineButton("Watch Trailer", onClick = { onTrailer(title.title, trailerId) })
                    }
                }
            }
            if (!compact && titles.size > 1) {
                Row(
                    Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("${pager.currentPage + 1} / ${titles.size}", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    TouchSlideshowToggle(paused) { paused = !paused }
                }
            }
        }
        if (compact && titles.size > 1) {
            Row(
                Modifier.align(Alignment.BottomEnd).padding(8.dp)
                    .background(Color.Black.copy(alpha = 0.76f), MaterialTheme.shapes.extraLarge)
                    .padding(start = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("${pager.currentPage + 1} / ${titles.size}", color = Color.White, style = MaterialTheme.typography.labelMedium)
                TouchSlideshowToggle(paused, tint = Color.White) { paused = !paused }
            }
        }
    }
}

@Composable
private fun TouchSlideshowToggle(paused: Boolean, tint: Color = Color.Unspecified, onClick: () -> Unit) {
    IconButton(onClick = onClick) {
        Icon(
            painterResource(if (paused) R.drawable.symbol_play else R.drawable.symbol_pause),
            if (paused) "Play Slideshow" else "Pause Slideshow",
            Modifier.size(20.dp),
            tint = if (tint == Color.Unspecified) LocalContentColor.current else tint,
        )
    }
}

@Composable
private fun ContinueWatchingShelf(
    items: List<MediaSummary>,
    imageLoader: ImageLoader,
    onOpen: (String) -> Unit,
    onPlay: (PlayerRoute) -> Unit,
    compact: Boolean,
    modifier: Modifier = Modifier,
    besideHero: Boolean = false,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(if (besideHero) 4.dp else 10.dp)) {
        if (besideHero) {
            Text("Continue Watching", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        } else ShelfHeading("Continue Watching")
        LazyRow(
            contentPadding = PaddingValues(start = if (besideHero) 0.dp else 20.dp, end = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            items(items, key = { requireNotNull(it.ratingKey) }) { media ->
                val id = requireNotNull(media.ratingKey)
                var menu by remember { mutableStateOf(false) }
                val artwork = media.thumbUrl ?: media.backdropUrl
                val resumable = media.hasPlaybackProgress
                val cardWidth = when {
                    besideHero && items.size == 1 -> 200.dp
                    compact -> 176.dp
                    else -> 204.dp
                }
                Column(Modifier.width(cardWidth)) {
                    Box(
                        Modifier.fillMaxWidth().aspectRatio(if (besideHero) 2.15f else 16f / 9f)
                            .clip(RoundedCornerShape(12.dp))
                            .semantics { contentDescription = media.showTitle ?: media.title }
                            .clickable(role = Role.Button, onClickLabel = if (resumable) "Resume" else "Play Next Episode") { onPlay(PlayerRoute(id)) },
                    ) {
                        TouchArtwork(artwork ?: media.posterUrl, imageLoader, Modifier.fillMaxSize())
                        Icon(
                            painterResource(R.drawable.symbol_play),
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.align(Alignment.BottomStart).padding(10.dp)
                                .background(Color.Black.copy(alpha = 0.7f), RoundedCornerShape(10.dp))
                                .padding(8.dp).size(18.dp),
                        )
                        val duration = media.durationMs?.takeIf { it > 0 }
                        if (resumable && duration != null) {
                            val progress = ((media.viewOffsetMs ?: 0L).toDouble() / duration).toFloat().coerceIn(0f, 1f)
                            LinearProgressIndicator(
                                progress = { progress },
                                modifier = Modifier.fillMaxWidth().align(Alignment.BottomCenter),
                                trackColor = Color.Black.copy(alpha = 0.55f),
                            )
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f).padding(vertical = 5.dp)) {
                            Text(media.showTitle ?: media.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (media.type == "episode") Text(
                                listOfNotNull(episodeNumber(media), media.title).joinToString(" · "),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Box {
                            IconButton(onClick = { menu = true }) {
                                Icon(painterResource(R.drawable.symbol_more), contentDescription = "More Options for ${media.title}")
                            }
                            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                DropdownMenuItem(text = { Text("View Details") }, onClick = {
                                    menu = false
                                    onOpen(id)
                                })
                                if (resumable) DropdownMenuItem(text = { Text("Start Over") }, onClick = {
                                    menu = false
                                    onPlay(PlayerRoute(id, startPositionMs = 0))
                                })
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun TouchWatchlist(
    api: WatchtowerApi,
    session: SessionSnapshot,
    imageLoader: ImageLoader,
    onOpen: (String) -> Unit,
    onExternal: (DiscoverItem) -> Unit,
) {
    TouchLoad(session, load = { api.watchlist(session) }) { watchlist ->
        LazyVerticalGrid(
            columns = GridCells.Adaptive(126.dp),
            contentPadding = PaddingValues(20.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            watchlist.errors.forEach { message ->
                item(span = { GridItemSpan(maxLineSpan) }) { Text(message) }
            }
            if (watchlist.items.isEmpty() && watchlist.errors.isEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Text("Your Watchlist Is Empty", style = MaterialTheme.typography.titleMedium)
                }
            }
            items(watchlist.items, key = { it.id }) { item ->
                val local = item.ratingKey
                val external = item.external?.takeIf { it.provider == "tmdb" }?.id?.toIntOrNull()?.takeIf { it > 0 }
                val open: (() -> Unit)? = when {
                    local != null -> ({ onOpen(local) })
                    external != null -> ({ onExternal(DiscoverItem(external, item.type, item.title, item.year, item.posterUrl)) })
                    else -> null
                }
                TouchPoster(item.title, item.posterUrl, imageLoader, open, note = if (local == null) "Outside Plex Library" else null)
            }
        }
    }
}

@Composable
internal fun ShelfHeading(title: String) {
    Text(title, Modifier.padding(horizontal = 20.dp), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
}

@Composable
internal fun TouchShelf(title: String, items: List<MediaSummary>, imageLoader: ImageLoader, onOpen: (String) -> Unit, compact: Boolean = false) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        ShelfHeading(title)
        LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(items.filter { it.ratingKey != null }.distinctBy { it.ratingKey }, key = { requireNotNull(it.ratingKey) }) { media ->
                TouchPoster(media, imageLoader, onOpen, Modifier.width(if (compact) TouchLandscapePosterWidth else 126.dp))
            }
        }
    }
}

@Composable
internal fun TouchLibrary(
    api: WatchtowerApi,
    session: SessionSnapshot,
    imageLoader: ImageLoader,
    selection: String?,
    onOpen: (String) -> Unit,
    wide: Boolean,
    compact: Boolean,
    reloadKey: Int,
    details: @Composable () -> Unit,
) {
    var sectionId by rememberSaveable { mutableStateOf<String?>(null) }
    val sectionState = rememberSaveableStateHolder()
    TouchLoad(session, load = { api.libraries(session).items }) { sections ->
        val selected = sections.firstOrNull { it.sectionId == sectionId } ?: sections.firstOrNull()
        if (selected == null) {
            Text("There are no libraries available.", Modifier.padding(20.dp))
        } else {
            sectionState.SaveableStateProvider(selected.sectionId) {
                var filter by rememberSaveable { mutableStateOf("all") }
                var genre by rememberSaveable { mutableStateOf<String?>(null) }
                var sort by rememberSaveable { mutableStateOf("titleSort:asc") }
                val filterInfo by produceState<List<String>>(emptyList(), session, selected.sectionId) {
                    value = touchResult { api.libraryFilters(session, selected.sectionId).genres }.getOrDefault(emptyList())
                }
                val grid = rememberLazyGridState()
                var retry by remember { mutableStateOf(0) }
                val watchingRevision = if (filter == "all") 0 else reloadKey
                val scope = key(session, filter, genre, sort, retry, watchingRevision) { rememberCoroutineScope() }
                val result by key(session, filter, genre, sort, retry, watchingRevision) {
                    produceState<Result<Page<MediaSummary>>?>(null) {
                        value = touchResult {
                            api.libraryItems(session, selected.sectionId, sort = sort, filter = filter, genre = genre, limit = 100)
                        }
                    }
                }
                val page = result?.getOrNull()
                var titles by remember(page) { mutableStateOf(page?.items.orEmpty()) }
                var cursor by remember(page) { mutableStateOf(page?.nextCursor) }
                var error by remember(page) { mutableStateOf<String?>(null) }
                var loading by remember(page) { mutableStateOf(false) }
                val seen = remember(page) { mutableSetOf<String>() }
                val nearEnd by remember(grid) {
                    derivedStateOf {
                        val layout = grid.layoutInfo
                        val last = layout.visibleItemsInfo.lastOrNull()?.index
                        last != null && last >= layout.totalItemsCount - 9
                    }
                }
                fun loadNext() {
                    val next = cursor ?: return
                    if (loading) return
                    loading = true
                    error = null
                    scope.launch {
                        try {
                            touchResult {
                                api.libraryItems(session, selected.sectionId, sort = sort, filter = filter, genre = genre, limit = 100, cursor = next)
                            }.onSuccess {
                                titles = titles + it.items
                                seen.add(next)
                                cursor = it.nextCursor?.takeUnless(seen::contains)
                            }.onFailure {
                                error = "Unable to load more titles."
                            }
                        } finally {
                            loading = false
                        }
                    }
                }
                val browsing = wide || selection == null
                LaunchedEffect(cursor, nearEnd, loading, error, browsing) {
                    if (nearEnd && !loading && error == null && browsing) loadNext()
                }
                Row(Modifier.fillMaxSize()) {
                    val split = wide && selection != null
                    Box(Modifier.weight(if (split) 0.85f else 1f).fillMaxHeight()) {
                        if (!browsing) details()
                        else Column {
                            if (!compact) {
                                LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    items(sections, key = { it.sectionId }) { section ->
                                        FilterChip(
                                            selected = selected == section,
                                            onClick = { sectionId = section.sectionId },
                                            label = { Text(section.title) },
                                        )
                                    }
                                }
                            }
                            LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (compact) item {
                                    TouchChoice(
                                        label = selected.title,
                                        options = sections.map { it.sectionId to it.title },
                                        onSelect = { sectionId = it },
                                        active = true,
                                        icon = R.drawable.symbol_grid,
                                    )
                                }
                                item {
                                    val filters = listOf("all" to "All Titles", "unwatched" to "Unwatched", "in_progress" to "In Progress")
                                    TouchChoice(
                                        label = filters.first { it.first == filter }.second,
                                        options = filters,
                                        active = filter != "all",
                                        onSelect = { value -> filter = value; grid.requestScrollToItem(0) },
                                    )
                                }
                                if (filterInfo.isNotEmpty()) item {
                                    TouchChoice(
                                        label = genre ?: "Genre",
                                        options = listOf(null to "All Genres") + filterInfo.map { it to it },
                                        active = genre != null,
                                        icon = R.drawable.symbol_filter,
                                        onSelect = { value -> genre = value; grid.requestScrollToItem(0) },
                                    )
                                }
                                item {
                                    val sorts = listOf("titleSort:asc" to "Title", "addedAt:desc" to "Date Added", "originallyAvailableAt:desc" to "Release Date")
                                    TouchChoice(
                                        label = sorts.first { it.first == sort }.second,
                                        options = sorts,
                                        icon = R.drawable.symbol_sort,
                                        onSelect = { value -> sort = value; grid.requestScrollToItem(0) },
                                    )
                                }
                            }
                            Box(Modifier.weight(1f).fillMaxWidth()) {
                                TouchLoaded(result, onRetry = { retry++ }) {
                                    val visibleTitles = remember(titles) { titles.filter { it.ratingKey != null }.distinctBy { it.ratingKey } }
                                    LazyVerticalGrid(
                                        state = grid,
                                        columns = if (split) GridCells.Fixed(1) else GridCells.Adaptive(if (compact) TouchLandscapePosterWidth else 126.dp),
                                        contentPadding = PaddingValues(horizontal = 20.dp, vertical = if (compact) 12.dp else 20.dp),
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                        verticalArrangement = Arrangement.spacedBy(if (split) 4.dp else 16.dp),
                                    ) {
                                        items(visibleTitles, key = { requireNotNull(it.ratingKey) }) { media ->
                                            if (split) TouchLibraryItem(media, imageLoader, selection, onOpen)
                                            else TouchPoster(media, imageLoader, onOpen)
                                        }
                                        if (visibleTitles.isEmpty() && cursor == null) item(span = { GridItemSpan(maxLineSpan) }) {
                                            Text("No titles match these filters.")
                                        }
                                        if (cursor != null) item(span = { GridItemSpan(maxLineSpan) }, key = "paging") {
                                            val message = error
                                            if (message == null) Text("Loading More Titles…")
                                            else Column {
                                                Text(message, color = MaterialTheme.colorScheme.error)
                                                TextButton(onClick = ::loadNext) { Text("Try Again") }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    if (split) {
                        Box(Modifier.fillMaxHeight().width(1.dp).background(MaterialTheme.colorScheme.outlineVariant))
                        Box(Modifier.weight(1.15f).fillMaxHeight()) { details() }
                    }
                }
            }
        }
    }
}

@Composable
internal fun <T> TouchChoice(
    label: String,
    options: List<Pair<T, String>>,
    onSelect: (T) -> Unit,
    active: Boolean = false,
    icon: Int = R.drawable.symbol_chevron,
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        FilterChip(
            selected = active,
            onClick = { expanded = true },
            label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            leadingIcon = { Icon(painterResource(icon), null, Modifier.size(16.dp)) },
        )
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }, modifier = Modifier.heightIn(max = 340.dp)) {
            options.forEach { (value, title) ->
                DropdownMenuItem(text = { Text(title) }, onClick = { expanded = false; onSelect(value) })
            }
        }
    }
}

@Composable
private fun TouchLibraryItem(media: MediaSummary, imageLoader: ImageLoader, selection: String?, onOpen: (String) -> Unit) {
    val key = media.ratingKey ?: return
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
            .background(if (selection == key) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
            .clickable(role = Role.Button) { onOpen(key) }.padding(8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TouchArtwork(media.posterUrl ?: media.thumbUrl, imageLoader, Modifier.size(42.dp, 60.dp).clip(RoundedCornerShape(5.dp)))
        Column {
            Text(media.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            media.year?.let { Text(it.toString(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
}

@Composable
internal fun TouchSearch(
    api: WatchtowerApi,
    session: SessionSnapshot,
    imageLoader: ImageLoader,
    home: Result<HomeResponse>?,
    discovery: Result<DiscoverResponse>?,
    onBrowseRetry: () -> Unit,
    onOpen: (String) -> Unit,
    onExternal: (DiscoverItem) -> Unit,
    toolbarAction: (@Composable () -> Unit)? = null,
) {
    var query by rememberSaveable { mutableStateOf("") }
    val grid = rememberLazyGridState()
    val keyboard = LocalSoftwareKeyboardController.current
    val compact = toolbarAction != null
    Column(Modifier.fillMaxSize().imePadding()) {
        Row(
            Modifier.fillMaxWidth().padding(start = 20.dp, end = if (compact) 4.dp else 20.dp, top = if (compact) 4.dp else 0.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedTextField(
                value = query,
                onValueChange = {
                    query = it
                    grid.requestScrollToItem(0)
                },
                modifier = Modifier.weight(1f),
                label = { Text("Search Movies and Series") },
                leadingIcon = { Icon(painterResource(R.drawable.symbol_search), null, Modifier.size(20.dp)) },
                trailingIcon = if (query.isNotEmpty()) ({
                    IconButton(onClick = {
                        query = ""
                        grid.requestScrollToItem(0)
                    }) { Icon(painterResource(R.drawable.symbol_close), "Clear Search") }
                }) else null,
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }),
            )
            toolbarAction?.invoke()
        }
        val term = query.trim()
        if (term.length >= 2) {
            TouchLoad(session, term, load = { delay(250); api.search(session, term) }) { results ->
                val titles = results.library
                val movies = titles.filter { it.type == "movie" && it.ratingKey != null }.distinctBy { it.ratingKey }
                val shows = titles.filter { it.type in listOf("show", "season", "episode") && it.ratingKey != null }.distinctBy { it.ratingKey }
                val external = results.external.mapNotNull(MediaSummary::toTouchDiscovery).distinctBy { it.type to it.tmdbId }
                if (movies.isEmpty() && shows.isEmpty() && external.isEmpty()) {
                    Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("No Results", style = MaterialTheme.typography.titleMedium)
                        Text("No titles match “$term”.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                else LazyVerticalGrid(
                    state = grid,
                    columns = GridCells.Adaptive(if (compact) TouchLandscapePosterWidth else 126.dp),
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = if (compact) 12.dp else 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    listOf("Movies" to movies, "Shows" to shows).forEach { (label, entries) ->
                        if (entries.isNotEmpty()) {
                            item(label, span = { GridItemSpan(maxLineSpan) }) { Text(label, style = MaterialTheme.typography.titleLarge) }
                            items(entries, key = { "$label:${it.ratingKey}" }) { media -> TouchPoster(media, imageLoader, onOpen) }
                        }
                    }
                    if (external.isNotEmpty()) {
                        item("discover", span = { GridItemSpan(maxLineSpan) }) { Text("Outside Your Library", style = MaterialTheme.typography.titleLarge) }
                        items(external, key = { "discover:${it.type}:${it.tmdbId}" }) { media ->
                            val note = listOfNotNull(media.year?.toString(), if (media.type == "show") "Series" else "Movie")
                                .joinToString(" · ")
                            TouchPoster(media.title, media.posterUrl, imageLoader, { onExternal(media) }, note = note)
                        }
                    }
                }
            }
        } else {
            TouchSearchBrowse(home, discovery, imageLoader, onBrowseRetry, onOpen, onExternal, compact)
        }
    }
}

@Composable
private fun TouchPoster(media: MediaSummary, imageLoader: ImageLoader, onOpen: (String) -> Unit, modifier: Modifier = Modifier) {
    val key = media.ratingKey ?: return
    val note = if (media.type == "episode") {
        listOfNotNull(media.showTitle, episodeNumber(media)).joinToString(" · ").ifBlank { null }
    } else media.year?.toString()
    TouchPoster(media.title, media.posterUrl ?: media.thumbUrl, imageLoader, { onOpen(key) }, modifier, note)
}

@Composable
internal fun TouchPoster(
    title: String,
    url: String?,
    imageLoader: ImageLoader,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    note: String? = null,
) {
    val click = if (onClick == null) Modifier else Modifier.clickable(role = Role.Button, onClick = onClick)
    Column(modifier.clip(RoundedCornerShape(12.dp)).then(click)) {
        TouchArtwork(url, imageLoader, Modifier.fillMaxWidth().aspectRatio(2f / 3f).clip(RoundedCornerShape(12.dp)))
        Text(title, Modifier.padding(top = 7.dp), style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
        note?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
internal fun TouchArtwork(model: Any?, imageLoader: ImageLoader, modifier: Modifier) {
    var failed by remember(model) { mutableStateOf(false) }
    Box(modifier.background(MaterialTheme.colorScheme.surfaceContainer), contentAlignment = Alignment.Center) {
        if (model == null || failed) {
            Icon(painterResource(R.drawable.symbol_movies), null, Modifier.size(28.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            AsyncImage(model = model, imageLoader = imageLoader, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize(), onError = { failed = true })
        }
    }
}

@Composable
private fun TouchPrimaryButton(label: String, onClick: () -> Unit, playIcon: Boolean = true, modifier: Modifier = Modifier) {
    Button(
        onClick = onClick,
        modifier = modifier,
        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFF3F1ED), contentColor = Color(0xFF161412)),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
    ) {
        if (playIcon) {
            Icon(painterResource(R.drawable.symbol_play), null, Modifier.size(16.dp))
            Spacer(Modifier.width(7.dp))
        }
        Text(label)
    }
}

@Composable
private fun TouchOutlineButton(label: String, onClick: () -> Unit, enabled: Boolean = true) {
    OutlinedButton(onClick = onClick, enabled = enabled, contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)) {
        Text(label)
    }
}

@Composable
private fun TouchTitleBanner(
    title: String,
    metadata: String?,
    artwork: String?,
    imageLoader: ImageLoader,
    featured: Boolean = false,
    compact: Boolean = false,
    titleClearance: Dp = 0.dp,
    modifier: Modifier = Modifier,
    actions: @Composable () -> Unit,
) {
    var artworkFailed by remember(artwork) { mutableStateOf(false) }
    val hasArtwork = artwork != null && !artworkFailed
    val surface = MaterialTheme.colorScheme.surface
    val shortWindow = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() < 500.dp }
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val landscape = compact || (shortWindow && maxWidth >= 500.dp)
        val artworkSpace = (maxWidth * if (featured) 0.38f else 0.42f).coerceIn(132.dp, if (featured) 234.dp else 260.dp)
        if (hasArtwork) {
            Box(Modifier.matchParentSize(), contentAlignment = Alignment.CenterEnd) {
                AsyncImage(
                    model = artwork,
                    imageLoader = imageLoader,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    alignment = if (landscape && !compact) Alignment.Center else Alignment.TopCenter,
                    modifier = Modifier.fillMaxHeight().fillMaxWidth(if (compact) 0.60f else if (landscape) 0.68f else 1f),
                    onError = { artworkFailed = true },
                )
            }
            val gradient = if (landscape) Brush.horizontalGradient(
                0f to surface,
                (if (compact) 0.40f else 0.36f) to surface,
                (if (compact) 0.49f else 0.52f) to surface.copy(alpha = 0.8f),
                0.85f to surface.copy(alpha = 0.12f),
                1f to Color.Transparent,
            ) else Brush.verticalGradient(
                0f to Color.Black.copy(alpha = 0.08f),
                0.36f to surface.copy(alpha = 0.12f),
                0.65f to surface.copy(alpha = 0.92f),
                1f to surface,
            )
            Box(Modifier.matchParentSize().background(gradient))
        }
        val top = maxOf(titleClearance, if (hasArtwork && !landscape) artworkSpace else if (compact) 8.dp else 16.dp)
        Column(
            Modifier.fillMaxWidth(if (compact || (landscape && hasArtwork)) 0.64f else 1f)
                .heightIn(min = if (compact) 146.dp else if (landscape && hasArtwork) 166.dp else 0.dp)
                .padding(start = if (compact && featured) 0.dp else 20.dp, end = 20.dp, top = top, bottom = 8.dp),
            verticalArrangement = if (compact) Arrangement.spacedBy(4.dp, Alignment.CenterVertically) else Arrangement.spacedBy(7.dp),
        ) {
            Text(title, style = if (compact) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.SemiBold,
                maxLines = if (featured) 2 else Int.MAX_VALUE, overflow = TextOverflow.Ellipsis)
            metadata?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium) }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) { actions() }
        }
    }
}

@Composable
private fun rememberTouchTrailer(api: WatchtowerApi, session: SessionSnapshot, ratingKey: String?): String? {
    return key(session, ratingKey) {
        val trailer by produceState<String?>(null) {
            value = ratingKey?.let { selected ->
                val region = Locale.getDefault().country.takeIf { it.length == 2 } ?: "US"
                touchResult { api.mediaExtras(session, selected, region).trailerId }.getOrNull()
            }
        }
        trailer
    }
}

internal fun touchSeasonDownloadEpisodes(episodes: List<MediaSummary>): List<MediaSummary> = episodes
    .filter { it.type == "episode" && !it.ratingKey.isNullOrBlank() }
    .distinctBy { it.ratingKey }
    .sortedBy { it.episodeNumber ?: Int.MAX_VALUE }

private fun episodeNumber(media: MediaSummary): String? {
    val season = media.seasonNumber ?: return null
    val episode = media.episodeNumber ?: return null
    return "S$season E$episode"
}

@Composable
internal fun TouchDetails(
    api: WatchtowerApi,
    session: SessionSnapshot,
    imageLoader: ImageLoader,
    ratingKey: String,
    roomsEnabled: Boolean,
    roomBusy: Boolean,
    roomError: String?,
    onOpen: (String) -> Unit,
    onPlay: (PlayerRoute) -> Unit,
    onCreateRoom: (MediaDetail) -> Unit,
    onTrailer: (String, String) -> Unit = { _, _ -> },
    reloadKey: Int = 0,
    titleClearance: Dp = 0.dp,
    compact: Boolean = false,
    onWatchedChanged: () -> Unit = {},
    home: HomeResponse? = null,
    downloadAction: @Composable (MediaDetail) -> Unit = {},
    seasonDownloadAction: @Composable (OfflineSeason, List<MediaSummary>) -> Unit = { _, _ -> },
) {
    val scroll = rememberLazyListState()
    var selectedSeason by rememberSaveable(ratingKey) { mutableStateOf<String?>(null) }
    TouchLoad(session, ratingKey, reloadKey, load = { api.media(session, ratingKey) }) { media ->
        if (media.type in listOf("show", "season", "episode")) {
            val showKey = when (media.type) {
                "season" -> media.parentRatingKey
                "episode" -> media.grandparentRatingKey
                else -> media.ratingKey
            }
            var seriesRetry by remember { mutableStateOf(0) }
            val seriesResult by key(session, showKey, reloadKey, seriesRetry) {
                produceState<Result<List<MediaSummary>>?>(null) {
                    value = touchResult { showKey?.let { orderSeasons(api.allChildren(session, it)) }.orEmpty() }
                }
            }
            val seasons = seriesResult?.getOrNull().orEmpty()
            val onDeck = remember(home, showKey, media.type) {
                if (media.type == "show" && showKey != null) {
                    touchContinueWatching(home?.rows.orEmpty()).firstOrNull { it.grandparentRatingKey == showKey }
                } else null
            }
            val defaultSeason = when (media.type) {
                "season" -> media.ratingKey
                "episode" -> media.parentRatingKey
                else -> onDeck?.parentRatingKey ?: seasons.firstOrNull {
                    it.seasonNumber != 0 && (it.leafCount ?: 1) > (it.viewedLeafCount ?: 0)
                }?.ratingKey ?: seasons.firstOrNull()?.ratingKey
            }
            val season = selectedSeason ?: defaultSeason
            var retry by remember(season) { mutableStateOf(0) }
            val episodes by key(session, season, reloadKey, retry) {
                produceState<Result<List<MediaSummary>>?>(null) {
                    if (season != null) value = touchResult {
                        touchSeasonDownloadEpisodes(api.allChildren(session, season))
                    }
                }
            }
            val currentEpisodes = episodes?.getOrNull().orEmpty()
            val showTitle = media.title.takeIf { media.type == "show" } ?: media.showTitle
                ?: currentEpisodes.firstNotNullOfOrNull { it.showTitle }
            val seasonTitle = seasons.firstOrNull { it.ratingKey == season }?.title
                ?: media.title.takeIf { media.type == "season" && media.ratingKey == season }
                ?: touchSeasonDownloadName(currentEpisodes.firstOrNull()?.seasonNumber)
            val currentEpisode = when {
                media.type == "episode" && selectedSeason == null -> media.toSummary()
                onDeck != null && onDeck.parentRatingKey == season ->
                    currentEpisodes.firstOrNull { it.ratingKey == onDeck.ratingKey } ?: onDeck
                else -> touchNextEpisode(currentEpisodes)
            }
            TouchDetailsContent(
                api, session, imageLoader, media, currentEpisode, roomsEnabled, roomBusy, roomError,
                onOpen, onPlay, onCreateRoom, onTrailer, scroll,
                seasons, season, { selectedSeason = it }, currentEpisodes,
                loadingEpisodes = seriesResult == null || (episodes == null && season != null),
                episodesError = seriesResult?.exceptionOrNull() ?: episodes?.exceptionOrNull(),
                onRetryEpisodes = { if (seriesResult?.isFailure == true) seriesRetry++ else retry++ },
                titleClearance = titleClearance,
                compact = compact,
                onWatchedChanged = onWatchedChanged,
                downloadAction = downloadAction,
                seasonDownloadAction = {
                    if (season != null && showTitle != null) {
                        seasonDownloadAction(OfflineSeason(season, showTitle, seasonTitle), currentEpisodes)
                    }
                },
            )
        } else TouchDetailsContent(
            api, session, imageLoader, media, null, roomsEnabled, roomBusy, roomError,
            onOpen, onPlay, onCreateRoom, onTrailer, scroll,
            titleClearance = titleClearance,
            compact = compact,
            onWatchedChanged = onWatchedChanged,
            downloadAction = downloadAction,
        )
    }
}

@Composable
private fun TouchDetailsContent(
    api: WatchtowerApi,
    session: SessionSnapshot,
    imageLoader: ImageLoader,
    media: MediaDetail,
    episode: MediaSummary?,
    roomsEnabled: Boolean,
    roomBusy: Boolean,
    roomError: String?,
    onOpen: (String) -> Unit,
    onPlay: (PlayerRoute) -> Unit,
    onCreateRoom: (MediaDetail) -> Unit,
    onTrailer: (String, String) -> Unit,
    scroll: androidx.compose.foundation.lazy.LazyListState,
    seasons: List<MediaSummary> = emptyList(),
    selectedSeason: String? = null,
    onSeason: (String) -> Unit = {},
    episodes: List<MediaSummary> = emptyList(),
    loadingEpisodes: Boolean = false,
    episodesError: Throwable? = null,
    onRetryEpisodes: () -> Unit = {},
    titleClearance: Dp = 0.dp,
    compact: Boolean = false,
    onWatchedChanged: () -> Unit = {},
    downloadAction: @Composable (MediaDetail) -> Unit = {},
    seasonDownloadAction: @Composable () -> Unit = {},
) {
    val scope = rememberCoroutineScope()
    val mediaKey = media.ratingKey
    val canWatchlist = mediaKey != null && media.type in setOf("movie", "show")
    var watchlist by remember(media) { mutableStateOf(media.onWatchlist) }
    var watchlistFailed by remember(media) { mutableStateOf(false) }
    var watchlistRetry by remember(media) { mutableStateOf(0) }
    LaunchedEffect(session, media, watchlistRetry) {
        if (canWatchlist && watchlist == null) {
            watchlistFailed = false
            touchResult { api.watchlistStatus(session, mediaKey) }
                .onSuccess { watchlist = it.onWatchlist }
                .onFailure { watchlistFailed = true }
        }
    }
    var watched by remember(media) { mutableStateOf(media.viewCount > 0) }
    var watchedChanged by remember(media) { mutableStateOf(false) }
    var rating by remember(media) { mutableStateOf(media.userRating) }
    var draftRating by remember(media) { mutableStateOf<Float?>(null) }
    var person by remember(media) { mutableStateOf<Person?>(null) }
    var chooseList by remember(media) { mutableStateOf(false) }
    var saving by remember(media) { mutableStateOf(false) }
    var feedback by remember(media) { mutableStateOf<String?>(null) }
    var failed by remember(media) { mutableStateOf(false) }
    fun update(error: String, mutate: suspend () -> String) {
        if (saving) return
        saving = true
        feedback = null
        scope.launch {
            try {
                touchResult(mutate).onSuccess {
                    failed = false
                    feedback = it
                }.onFailure {
                    failed = true
                    feedback = error
                }
            } finally {
                saving = false
            }
        }
    }

    val title = media.title
    val trailerKey = when (media.type) {
        "episode" -> media.grandparentRatingKey
        "season" -> media.parentRatingKey
        else -> media.ratingKey
    }
    val trailer = rememberTouchTrailer(api, session, trailerKey)
    val metadata = listOfNotNull(
        media.year?.toString(),
        media.showTitle?.takeIf { media.type == "episode" || media.type == "season" },
        episodeNumber(media.toSummary())?.takeIf { media.type == "episode" },
        media.durationMs?.takeIf { media.playable && it > 0 }?.let(::formatDurationShort),
        media.contentRating,
        media.genres.take(2).joinToString(", ").ifBlank { null },
    ).joinToString(" · ").ifBlank { null }
    val target = episode ?: media.toSummary().takeIf { media.playable }
    val targetKey = target?.ratingKey
    val resumable = target?.hasPlaybackProgress == true && !(watchedChanged && targetKey == mediaKey)
    val label = when {
        resumable -> "Resume"
        media.type == "episode" || episode == null -> "Play"
        episode.viewCount > 0 -> "Play Again"
        (episode.episodeNumber ?: 1) == 1 && (episode.seasonNumber ?: 1) == 1 -> "Play First Episode"
        else -> "Play Next Episode"
    }
    var episodeBusy by remember(targetKey) { mutableStateOf(false) }
    var episodeError by remember(targetKey) { mutableStateOf<String?>(null) }

    LazyColumn(
        state = scroll,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item("title") {
            TouchTitleBanner(title, metadata, media.backdropUrl ?: media.thumbUrl ?: media.posterUrl, imageLoader,
                titleClearance = titleClearance, compact = compact) {
                if (targetKey != null) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TouchPrimaryButton(label, onClick = { onPlay(PlayerRoute(targetKey)) }, modifier = Modifier.weight(1f))
                        if (resumable) TouchOutlineButton("Restart", onClick = {
                            onPlay(PlayerRoute(targetKey, startPositionMs = 0))
                        })
                    }
                }
            }
        }
        item("actions") {
            Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                    val inWatchlist = watchlist
                    if (inWatchlist != null) TouchOutlineButton(
                        if (inWatchlist) "Remove from Watchlist" else "Add to Watchlist",
                        enabled = !saving,
                        onClick = {
                            update("Unable to update your watchlist. Try again.") {
                                val request = WatchlistMutationRequest(ratingKey = mediaKey, plexGuid = null)
                                if (inWatchlist) api.removeFromWatchlist(session, request) else api.addToWatchlist(session, request)
                                watchlist = !inWatchlist
                                if (inWatchlist) "Removed from watchlist." else "Added to watchlist."
                            }
                        },
                    )
                    if (watchlistFailed) TextButton(onClick = { watchlistRetry++ }) { Text("Retry Watchlist") }
                    if (mediaKey != null && media.type != "season") TouchOutlineButton(
                        rating?.let { "Rated ${it / 2} of 5" } ?: "Rate",
                        enabled = !saving,
                        onClick = { draftRating = (rating?.div(2)?.toFloat() ?: 3f).coerceIn(0.5f, 5f) },
                    )
                    if (mediaKey != null && media.playable) TouchOutlineButton(
                        if (watched) "Mark as Unwatched" else "Mark as Watched",
                        enabled = !saving,
                        onClick = {
                            val next = !watched
                            update("Unable to update watched status. Try again.") {
                                api.setWatched(session, mediaKey, next)
                                watched = next
                                watchedChanged = true
                                onWatchedChanged()
                                if (next) "Marked as watched." else "Marked as unwatched."
                            }
                        },
                    )
                    if (media.playable && mediaKey != null && media.versions.size > 1) TouchChoice(
                        label = "Choose Version",
                        options = media.versions.map { it.mediaId to it.label },
                        onSelect = { onPlay(PlayerRoute(mediaKey, mediaId = it)) },
                        icon = R.drawable.symbol_play,
                    )
                    if (targetKey != null && roomsEnabled) TouchOutlineButton(
                        if (roomBusy || episodeBusy) "Creating Room…" else "Watch Together",
                        enabled = !roomBusy && !episodeBusy,
                        onClick = {
                            episodeError = null
                            if (targetKey == media.ratingKey && media.playable) onCreateRoom(media)
                            else {
                                episodeBusy = true
                                scope.launch {
                                    touchResult { api.media(session, targetKey) }
                                        .onSuccess { chosen ->
                                            if (chosen.playable) onCreateRoom(chosen)
                                            else episodeError = "This episode is unavailable for playback."
                                        }
                                        .onFailure { episodeError = it.message ?: "Unable to open the episode." }
                                    episodeBusy = false
                                }
                            }
                        },
                    )
                    trailer?.let { trailerId -> TextButton(onClick = { onTrailer(title, trailerId) }) { Text("Watch Trailer") } }
                    downloadAction(media)
                    if (mediaKey != null && media.type in setOf("movie", "show", "episode")) {
                        TextButton(onClick = { chooseList = true }, enabled = !saving) { Text("Add to List") }
                    }
                }
                feedback?.let {
                    Text(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        color = if (failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        val error = episodeError ?: roomError
        if (error != null) item("room-error") {
            Text(error, Modifier.padding(horizontal = 20.dp), color = MaterialTheme.colorScheme.error)
        }
        if (episode != null && episode.ratingKey != mediaKey) item("current-episode") {
            Text(
                listOfNotNull(episodeNumber(episode), episode.title).joinToString(" · "),
                Modifier.padding(horizontal = 20.dp),
                style = MaterialTheme.typography.titleMedium,
            )
        }
        media.summary?.takeIf(String::isNotBlank)?.let { summary ->
            item("synopsis") {
                var expanded by rememberSaveable(summary) { mutableStateOf(false) }
                var overflows by remember(summary) { mutableStateOf(false) }
                Column(Modifier.then(if (compact) Modifier.widthIn(max = 620.dp) else Modifier).padding(horizontal = 20.dp)) {
                    Text(
                        summary,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = if (expanded) Int.MAX_VALUE else 4,
                        overflow = TextOverflow.Ellipsis,
                        onTextLayout = { if (!expanded) overflows = it.hasVisualOverflow },
                    )
                    if (expanded || overflows) TextButton(onClick = { expanded = !expanded }) {
                        Text(if (expanded) "Show Less" else "Read More")
                    }
                }
            }
        }
        if (media.directors.isNotEmpty()) item("directors") {
            Text("Directed by ${media.directors.joinToString(", ")}", Modifier.padding(horizontal = 20.dp),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        media.versions.firstOrNull()?.let { version ->
            val selectedAudio = version.audioTracks.firstOrNull { it.selected } ?: version.audioTracks.firstOrNull()
            val selectedSubtitle = version.subtitleTracks.firstOrNull { it.selected }
            val tracks = listOfNotNull(
                version.label.takeIf(String::isNotBlank)?.let { "Video" to it },
                selectedAudio?.title?.let { "Audio" to it },
                selectedSubtitle?.title?.let { "Subtitles" to it },
            )
            if (tracks.isNotEmpty()) item("technical") {
                Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    tracks.forEach { (label, value) ->
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text(label, Modifier.width(72.dp), style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(value, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
        }
        if (seasons.isNotEmpty() || episodes.isNotEmpty() || loadingEpisodes || episodesError != null) {
            item("season") {
                Column(Modifier.padding(horizontal = 20.dp)) {
                    HorizontalDivider(Modifier.padding(bottom = 10.dp))
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        Text("Episodes", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                        if (seasons.isNotEmpty()) TouchChoice(
                            label = seasons.firstOrNull { it.ratingKey == selectedSeason }?.title ?: "Choose Season",
                            options = seasons.mapNotNull { season -> season.ratingKey?.let { it to season.title } },
                            onSelect = onSeason,
                        )
                    }
                    if (!loadingEpisodes && episodesError == null && episodes.isNotEmpty()) seasonDownloadAction()
                }
            }
            item("episodes") {
                if (loadingEpisodes) Text("Loading Episodes…", Modifier.padding(horizontal = 20.dp))
                else if (episodesError != null) Column(Modifier.padding(horizontal = 20.dp)) {
                    Text(episodesError.message ?: "Unable to load episodes.", color = MaterialTheme.colorScheme.error)
                    TextButton(onClick = onRetryEpisodes) { Text("Try Again") }
                } else if (episodes.isEmpty()) Text("This season has no episodes available.", Modifier.padding(horizontal = 20.dp))
                else LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(episodes, key = { requireNotNull(it.ratingKey) }) { entry ->
                        Column(Modifier.width(172.dp).clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button) {
                            entry.ratingKey?.let(onOpen)
                        }) {
                            TouchArtwork(entry.thumbUrl ?: entry.backdropUrl, imageLoader, Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(12.dp)))
                            Text(entry.title, Modifier.padding(top = 7.dp), style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            episodeNumber(entry)?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall) }
                        }
                    }
                }
            }
        }
        if (media.cast.isNotEmpty()) item("cast") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                ShelfHeading("Cast & Crew")
                LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(media.cast) { actor ->
                        Column(Modifier.width(108.dp).clip(RoundedCornerShape(12.dp)).then(
                            if (actor.id != null && mediaKey != null) Modifier.clickable(role = Role.Button) { person = actor }
                            else Modifier,
                        )) {
                            TouchArtwork(actor.thumbUrl, imageLoader, Modifier.size(88.dp).clip(CircleShape))
                            Text(actor.name, Modifier.padding(top = 7.dp), style = MaterialTheme.typography.titleSmall,
                                maxLines = 2, overflow = TextOverflow.Ellipsis)
                            actor.role?.let {
                                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        }
    }
    if (mediaKey != null) {
        if (chooseList) TouchListChooser(
            api, session, mediaKey,
            onDismiss = { chooseList = false },
            onSaved = { name ->
                chooseList = false
                failed = false
                feedback = "Added to $name."
            },
        )
        draftRating?.let { draft ->
            fun saveRating(value: Double?) {
                draftRating = null
                update("Unable to save your rating. Try again.") {
                    api.setRating(session, mediaKey, value)
                    rating = value
                    if (value == null) "Rating removed." else "Rating saved."
                }
            }
            AlertDialog(
                onDismissRequest = { draftRating = null },
                title = { Text("Rate $title") },
                text = {
                    Column {
                        Text("$draft of 5 stars")
                        Slider(
                            value = draft,
                            onValueChange = { draftRating = (it * 2).roundToInt() / 2f },
                            valueRange = 0.5f..5f,
                            steps = 8,
                            modifier = Modifier.semantics { contentDescription = "Rating in Stars" },
                        )
                        if (rating != null) TextButton(onClick = { saveRating(null) }) { Text("Remove Rating") }
                    }
                },
                confirmButton = { TextButton(onClick = { saveRating(draft * 2.0) }) { Text("Save Rating") } },
                dismissButton = { TextButton(onClick = { draftRating = null }) { Text("Cancel") } },
            )
        }
        person?.let { actor ->
            TouchPerson(actor, mediaKey, api, session, imageLoader, onDismiss = { person = null }, onOpen = {
                person = null
                onOpen(it)
            })
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TouchListChooser(
    api: WatchtowerApi,
    session: SessionSnapshot,
    mediaKey: String,
    onDismiss: () -> Unit,
    onSaved: (String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var pending by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val sheet = rememberModalBottomSheetState(confirmValueChange = { next -> !pending || next != SheetValue.Hidden })
    ModalBottomSheet(onDismissRequest = { if (!pending) onDismiss() }, sheetState = sheet) {
        Text("Add to List", Modifier.padding(horizontal = 20.dp, vertical = 8.dp), style = MaterialTheme.typography.headlineSmall)
        error?.let { Text(it, Modifier.padding(horizontal = 20.dp), color = MaterialTheme.colorScheme.error) }
        Box(Modifier.fillMaxWidth().heightIn(min = 120.dp, max = 440.dp)) {
            TouchLoad(session, load = { api.lists(session).items.filter { it.canContribute } }) { lists ->
                if (lists.isEmpty()) {
                    Text("Create a list from Library to save titles here.", Modifier.padding(20.dp))
                } else LazyColumn(contentPadding = PaddingValues(bottom = 20.dp)) {
                    items(lists, key = { it.listId }) { list ->
                        ListItem(
                            headlineContent = { Text(list.title) },
                            modifier = Modifier.clickable(enabled = !pending, role = Role.Button) {
                                if (pending) return@clickable
                                pending = true
                                error = null
                                scope.launch {
                                    try {
                                        touchResult { api.addListItem(session, list.listId, AddListItemBody(ratingKey = mediaKey)) }
                                            .onSuccess { onSaved(list.title) }
                                            .onFailure { error = it.message ?: "Unable to add this title. Try again." }
                                    } finally {
                                        pending = false
                                    }
                                }
                            },
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TouchPerson(
    actor: Person,
    mediaKey: String,
    api: WatchtowerApi,
    session: SessionSnapshot,
    imageLoader: ImageLoader,
    onDismiss: () -> Unit,
    onOpen: (String) -> Unit,
) {
    val id = actor.id ?: return
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Text(actor.name, Modifier.padding(horizontal = 20.dp, vertical = 8.dp), style = MaterialTheme.typography.headlineSmall)
        Box(Modifier.fillMaxWidth().heightIn(min = 160.dp, max = 520.dp)) {
            TouchLoad(session, mediaKey, id, load = { api.person(session, mediaKey, id) }) { profile ->
                LazyColumn(contentPadding = PaddingValues(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    val role = actor.role ?: profile.knownForDepartment
                    role?.let {
                        item("role") { Text(it, Modifier.padding(horizontal = 20.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    }
                    profile.biography?.takeIf(String::isNotBlank)?.let {
                        item("biography") { Text(it, Modifier.padding(horizontal = 20.dp)) }
                    }
                    val titles = profile.library.filter { it.ratingKey != null && it.ratingKey != mediaKey }
                    if (titles.isNotEmpty()) item("library") {
                        TouchShelf("In Your Library", titles, imageLoader, onOpen)
                    } else if (profile.biography.isNullOrBlank()) item("empty") {
                        Text("There’s no additional information available.", Modifier.padding(horizontal = 20.dp))
                    }
                }
            }
        }
    }
}
