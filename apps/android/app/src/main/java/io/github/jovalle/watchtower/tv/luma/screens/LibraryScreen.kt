package io.github.jovalle.watchtower.tv.luma.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.tv.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.ImageLoader
import io.github.jovalle.watchtower.tv.R
import io.github.jovalle.watchtower.tv.api.CollectionSummary
import io.github.jovalle.watchtower.tv.api.HomeRow
import io.github.jovalle.watchtower.tv.api.LibraryFiltersResponse
import io.github.jovalle.watchtower.tv.api.LibraryLetter
import io.github.jovalle.watchtower.tv.api.MediaSummary
import io.github.jovalle.watchtower.tv.api.PlaylistSummary
import io.github.jovalle.watchtower.tv.api.SessionSnapshot
import io.github.jovalle.watchtower.tv.api.WatchtowerApi
import io.github.jovalle.watchtower.tv.luma.components.LumaAlphaIndex
import io.github.jovalle.watchtower.tv.luma.components.LumaClockPill
import io.github.jovalle.watchtower.tv.luma.components.LumaFilterPill
import io.github.jovalle.watchtower.tv.luma.components.LumaHeroBackdrop
import io.github.jovalle.watchtower.tv.luma.components.LumaMediaPoster
import io.github.jovalle.watchtower.tv.luma.components.LumaMetaChip
import io.github.jovalle.watchtower.tv.luma.components.LumaPillButton
import io.github.jovalle.watchtower.tv.luma.components.LumaPosterCard
import io.github.jovalle.watchtower.tv.luma.components.LumaTopTabs
import io.github.jovalle.watchtower.tv.luma.components.LumaSpinner
import io.github.jovalle.watchtower.tv.luma.components.LumaMinimalBringIntoViewSpec
import io.github.jovalle.watchtower.tv.luma.theme.LumaAmbientCanvas
import io.github.jovalle.watchtower.tv.luma.theme.LumaColors
import io.github.jovalle.watchtower.tv.luma.theme.LumaDimens
import io.github.jovalle.watchtower.tv.luma.theme.LumaType
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private data class LibrarySortOption(val id: String, val label: String)

private val SORT_OPTIONS = listOf(
    LibrarySortOption("titleSort:asc", "Title"),
    LibrarySortOption("addedAt:desc", "Date Added"),
    LibrarySortOption("originallyAvailableAt:desc", "Release Date"),
    LibrarySortOption("rating:desc", "Rating"),
)

private val FILTER_OPTIONS = listOf(
    "all" to "All",
    "unwatched" to "Unwatched",
)

/**
 * Exact Plex 2026.23.0 Library Screen (`series.png` & `library-browse.png` parity):
 * Top sub-tabs: Recommended | Browse | Collections | Playlists | Categories
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LumaLibraryScreen(
    sectionId: String,
    sectionTitle: String,
    sectionType: String,
    serverName: String,
    session: SessionSnapshot,
    api: WatchtowerApi,
    imageLoader: ImageLoader?,
    onOpenMedia: (MediaSummary) -> Unit,
    onLongPressMedia: (MediaSummary) -> Unit,
    onOpenCollection: (CollectionSummary) -> Unit,
    onOpenPlaylist: (PlaylistSummary) -> Unit,
    onOpenSidebar: () -> Unit,
) {
    val tabs = remember { listOf("Recommended", "Browse", "Collections", "Playlists", "Categories") }
    var selectedTab by rememberSaveable(sectionId) { mutableIntStateOf(0) }

    // Recommended state
    var recRows by remember(sectionId) { mutableStateOf<List<HomeRow>>(emptyList()) }
    var recLoading by remember(sectionId) { mutableStateOf(true) }
    var focusedHero by remember(sectionId) { mutableStateOf<MediaSummary?>(null) }
    var debouncedHero by remember(sectionId) { mutableStateOf<MediaSummary?>(null) }

    // Browse state
    var sortIndex by rememberSaveable(sectionId) { mutableIntStateOf(0) }
    var filterIndex by rememberSaveable(sectionId) { mutableIntStateOf(0) }
    var activeGenre by rememberSaveable(sectionId) { mutableStateOf<String?>(null) }
    var browseItems by remember(sectionId) { mutableStateOf<List<MediaSummary>>(emptyList()) }
    var browseTotal by remember(sectionId) { mutableStateOf<Int?>(null) }
    var browseCursor by remember(sectionId) { mutableStateOf<String?>(null) }
    var browseLoading by remember(sectionId) { mutableStateOf(false) }
    var letters by remember(sectionId) { mutableStateOf<List<LibraryLetter>>(emptyList()) }
    var activeLetter by remember(sectionId) { mutableStateOf<String?>(null) }
    var focusedBrowse by remember(sectionId) { mutableStateOf<MediaSummary?>(null) }

    // Collections, Playlists, Categories state
    var collections by remember(sectionId) { mutableStateOf<List<CollectionSummary>>(emptyList()) }
    var collectionsLoading by remember(sectionId) { mutableStateOf(false) }
    var playlists by remember(sectionId) { mutableStateOf<List<PlaylistSummary>>(emptyList()) }
    var playlistsLoading by remember(sectionId) { mutableStateOf(false) }
    var filters by remember(sectionId) { mutableStateOf<LibraryFiltersResponse?>(null) }
    var filtersLoading by remember(sectionId) { mutableStateOf(false) }
    var filtersError by remember(sectionId) { mutableStateOf<String?>(null) }
    var filtersReloadTick by remember(sectionId) { mutableIntStateOf(0) }

    val scope = rememberCoroutineScope()
    val gridState = rememberLazyGridState()
    val browseFirstItemFocus = remember { FocusRequester() }
    val filterFirstFocus = remember { FocusRequester() }

    LaunchedEffect(focusedHero) {
        if (debouncedHero == null) {
            debouncedHero = focusedHero
        } else {
            delay(150L)
            debouncedHero = focusedHero
        }
    }

    // Load Recommended rows
    LaunchedEffect(sectionId) {
        recLoading = true
        runCatching { api.libraryRecommendations(session, sectionId) }
            .onSuccess { resp ->
                recRows = resp.rows.filter { it.items.isNotEmpty() }
                if (focusedHero == null) {
                    focusedHero = recRows.firstOrNull()?.items?.firstOrNull()
                    debouncedHero = focusedHero
                }
            }
        recLoading = false
    }

    // Load Browse when on Browse tab or filter/sort/genre changes
    LaunchedEffect(sectionId, selectedTab, sortIndex, filterIndex, activeGenre) {
        if (selectedTab != 1) return@LaunchedEffect
        activeLetter = null
        browseLoading = true
        val sort = SORT_OPTIONS[sortIndex].id
        val filter = FILTER_OPTIONS[filterIndex].first
        runCatching { api.libraryItems(session, sectionId, sort = sort, filter = filter, genre = activeGenre, limit = 60) }
            .onSuccess { page ->
                browseItems = page.items
                browseTotal = page.totalCount
                browseCursor = page.nextCursor
                focusedBrowse = page.items.firstOrNull()
            }
        if (sort == "titleSort:asc") {
            runCatching { api.libraryLetters(session, sectionId, sort = sort, filter = filter, genre = activeGenre) }
                .onSuccess { letters = it.letters }
        } else {
            letters = emptyList()
        }
        browseLoading = false
    }

    // Load Collections / Playlists / Categories lazily when selected
    LaunchedEffect(sectionId, selectedTab, filtersReloadTick) {
        when (selectedTab) {
            2 -> {
                collectionsLoading = true
                runCatching { api.libraryCollections(session, sectionId) }.onSuccess { collections = it.items }
                collectionsLoading = false
            }
            3 -> {
                playlistsLoading = true
                runCatching { api.playlists(session) }.onSuccess { playlists = it.items }
                playlistsLoading = false
            }
            4 -> {
                filtersLoading = true
                filtersError = null
                runCatching { api.libraryFilters(session, sectionId) }
                    .onSuccess { filters = it }
                    .onFailure { filtersError = it.message ?: "Unable to load categories." }
                filtersLoading = false
            }
        }
    }

    val ambientColors = when (selectedTab) {
        0 -> debouncedHero?.artworkColors
        1 -> focusedBrowse?.artworkColors
        else -> debouncedHero?.artworkColors
    }

    BackHandler(enabled = activeGenre != null) {
        activeGenre = null
    }

    LumaAmbientCanvas(colors = ambientColors) {
        if (selectedTab == 0) {
            LumaHeroBackdrop(
                backdropUrl = debouncedHero?.backdropUrl ?: debouncedHero?.thumbUrl,
                imageLoader = imageLoader,
            )
        }

        Column(modifier = Modifier.fillMaxSize()) {
            // Exact Plex 64dp Top Bar with Pill Sub-Tabs + Ambient Clock
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(LumaDimens.TopBarHeight)
                    .padding(start = LumaDimens.SafeStart, end = LumaDimens.SafeEnd),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                LumaTopTabs(
                    tabs = tabs,
                    selectedIndex = selectedTab,
                    onSelect = { idx ->
                        selectedTab = idx
                        if (idx != 1) activeGenre = null
                    },
                    onLeftEdge = onOpenSidebar,
                )
                LumaClockPill()
            }

            when (selectedTab) {
                // 0: Recommended (exact Plex `series.png` static hero + shelves below!)
                0 -> {
                    if (recLoading && recRows.isEmpty()) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            LumaSpinner(color = LumaColors.Gold, strokeWidth = 2.5.dp)
                        }
                    } else {
                        Column(modifier = Modifier.fillMaxSize()) {
                            LumaHomeHeroCopy(
                                item = focusedHero,
                                imageLoader = imageLoader,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = LumaDimens.SafeStart, end = LumaDimens.SafeEnd, bottom = 4.dp),
                            )
                            val recListState = rememberLazyListState()
                            val recRowIds = remember(recRows) { recRows.map { it.id } }
                            val recRowStates = remember(recRowIds) { List(recRows.size) { LazyListState() } }
                            val recRowRequesters = remember(recRowIds) { List(recRows.size) { FocusRequester() } }

                            fun focusRecShelfHead(targetIdx: Int) {
                                if (targetIdx !in recRows.indices) return
                                scope.launch {
                                    recRowStates[targetIdx].scrollToItem(0)
                                    recListState.animateScrollToItem(targetIdx)
                                    delay(40L)
                                    runCatching { recRowRequesters[targetIdx].requestFocus() }
                                }
                            }

                            CompositionLocalProvider(LocalBringIntoViewSpec provides LumaMinimalBringIntoViewSpec) {
                                LazyColumn(
                                    state = recListState,
                                    modifier = Modifier.weight(1f).fillMaxWidth().focusProperties { canFocus = false },
                                    contentPadding = PaddingValues(top = 10.dp, bottom = 52.dp),
                                    verticalArrangement = Arrangement.spacedBy(18.dp),
                                ) {
                                    itemsIndexed(recRows, key = { _, r -> r.id }) { idx, row ->
                                        LumaMediaShelf(
                                            row = row,
                                            rowState = recRowStates[idx],
                                            serverSuffix = if (idx > 0) serverName else null,
                                            showCaptions = idx > 0,
                                            imageLoader = imageLoader,
                                            firstCardRequester = recRowRequesters[idx],
                                            onFocusItem = { focusedHero = it },
                                            onOpenItem = onOpenMedia,
                                            onLongPressItem = onLongPressMedia,
                                            onLeftEdge = onOpenSidebar,
                                            onMoveUp = if (idx > 0) ({ focusRecShelfHead(idx - 1) }) else null,
                                            onMoveDown = if (idx < recRows.lastIndex) ({ focusRecShelfHead(idx + 1) }) else null,
                                        )
                                    }
                                }
                            }
                            LaunchedEffect(sectionId, recRows.isNotEmpty()) {
                                if (recRows.isNotEmpty()) {
                                    delay(40L)
                                    runCatching { recRowRequesters.firstOrNull()?.requestFocus() }
                                }
                            }
                        }
                    }
                }

                // 1: Browse (exact Plex `library-browse.png` 6-col poster grid + filter bar + A-Z index!)
                1 -> {
                    Column(modifier = Modifier.fillMaxSize()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = LumaDimens.SafeStart, end = LumaDimens.SafeEnd, bottom = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            LumaFilterPill(
                                label = FILTER_OPTIONS[filterIndex].second,
                                selected = filterIndex > 0,
                                modifier = Modifier
                                    .focusRequester(filterFirstFocus)
                                    .onPreviewKeyEvent { ev ->
                                        if (ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionLeft) {
                                            onOpenSidebar()
                                            true
                                        } else {
                                            false
                                        }
                                    },
                                onClick = { filterIndex = (filterIndex + 1) % FILTER_OPTIONS.size },
                            )
                            LumaFilterPill(
                                label = activeGenre ?: sectionTitle,
                                selected = activeGenre != null,
                                onClick = {
                                    if (activeGenre != null) activeGenre = null else selectedTab = 4
                                },
                            )
                            Text("by", style = LumaType.Meta.copy(color = LumaColors.TextMuted))
                            LumaFilterPill(
                                label = SORT_OPTIONS[sortIndex].label,
                                iconRes = R.drawable.symbol_sort,
                                onClick = { sortIndex = (sortIndex + 1) % SORT_OPTIONS.size },
                            )
                            browseTotal?.let { total ->
                                LumaMetaChip(label = "$total ${if (total == 1) "Item" else "Items"}")
                            }
                        }

                        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                            if (browseLoading && browseItems.isEmpty()) {
                                LumaSpinner(
                                    color = LumaColors.Gold,
                                    strokeWidth = 2.5.dp,
                                    modifier = Modifier.align(Alignment.Center),
                                )
                            } else {
                                LazyVerticalGrid(
                                    state = gridState,
                                    columns = GridCells.Fixed(6),
                                    modifier = Modifier.fillMaxSize().focusProperties { canFocus = false },
                                    contentPadding = PaddingValues(
                                        start = LumaDimens.SafeStart,
                                        end = if (letters.isNotEmpty()) LumaDimens.SafeEnd + 36.dp else LumaDimens.SafeEnd,
                                        top = 12.dp,
                                        bottom = 36.dp,
                                    ),
                                    horizontalArrangement = Arrangement.spacedBy(LumaDimens.CardGap),
                                    verticalArrangement = Arrangement.spacedBy(18.dp),
                                ) {
                                    itemsIndexed(
                                        items = browseItems,
                                        key = { idx, item -> "browse-${item.ratingKey ?: item.title}-$idx" },
                                    ) { idx, item ->
                                        // Trigger next page load near bottom
                                        if (idx >= browseItems.size - 12 && browseCursor != null && !browseLoading) {
                                            LaunchedEffect(browseCursor) {
                                                val cursor = browseCursor ?: return@LaunchedEffect
                                                browseLoading = true
                                                runCatching {
                                                    api.libraryItems(
                                                        session,
                                                        sectionId,
                                                        sort = SORT_OPTIONS[sortIndex].id,
                                                        filter = FILTER_OPTIONS[filterIndex].first,
                                                        genre = activeGenre,
                                                        limit = 60,
                                                        cursor = cursor,
                                                    )
                                                }.onSuccess { next ->
                                                    browseItems = browseItems + next.items
                                                    browseCursor = next.nextCursor
                                                }
                                                browseLoading = false
                                            }
                                        }
                                        LumaMediaPoster(
                                            item = item,
                                            imageLoader = imageLoader,
                                            showCaption = true,
                                            onClick = { onOpenMedia(item) },
                                            onFocused = { focusedBrowse = item },
                                            onLongPress = { onLongPressMedia(item) },
                                            modifier = Modifier
                                                .then(if (idx == 0) Modifier.focusRequester(browseFirstItemFocus) else Modifier)
                                                .onPreviewKeyEvent { ev ->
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

                            // Plex right-edge vertical A-Z jump index (2-column fit inside safe margins, never clips!)
                            if (letters.isNotEmpty()) {
                                LumaAlphaIndex(
                                    letters = letters.map { it.letter },
                                    activeLetter = activeLetter,
                                    onSelect = { letter ->
                                        activeLetter = letter
                                        val entry = letters.firstOrNull { it.letter == letter } ?: return@LumaAlphaIndex
                                        scope.launch {
                                            browseLoading = true
                                            runCatching {
                                                api.libraryItems(
                                                    session,
                                                    sectionId,
                                                    sort = SORT_OPTIONS[sortIndex].id,
                                                    filter = FILTER_OPTIONS[filterIndex].first,
                                                    genre = activeGenre,
                                                    limit = 60,
                                                    cursor = entry.cursor,
                                                )
                                            }.onSuccess { page ->
                                                browseItems = page.items
                                                browseCursor = page.nextCursor
                                                gridState.scrollToItem(0)
                                                delay(40L)
                                                runCatching { browseFirstItemFocus.requestFocus() }
                                            }
                                            browseLoading = false
                                        }
                                    },
                                    modifier = Modifier
                                        .align(Alignment.CenterEnd)
                                        .padding(end = 24.dp, top = 8.dp, bottom = 12.dp),
                                )
                            }
                        }
                    }
                }

                // 2: Collections (6-col poster grid)
                2 -> {
                    if (collectionsLoading && collections.isEmpty()) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            LumaSpinner(color = LumaColors.Gold, strokeWidth = 2.5.dp)
                        }
                    } else if (collections.isEmpty()) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text("No Collections in $sectionTitle", style = LumaType.Meta)
                        }
                    } else {
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(6),
                            modifier = Modifier.fillMaxSize().focusProperties { canFocus = false },
                            contentPadding = PaddingValues(
                                start = LumaDimens.SafeStart,
                                end = LumaDimens.SafeEnd,
                                top = 12.dp,
                                bottom = 36.dp,
                            ),
                            horizontalArrangement = Arrangement.spacedBy(LumaDimens.CardGap),
                            verticalArrangement = Arrangement.spacedBy(18.dp),
                        ) {
                            itemsIndexed(collections, key = { _, c -> c.collectionId }) { idx, col ->
                                LumaPosterCard(
                                    title = col.title,
                                    subtitle = "${col.itemCount} ${if (sectionType == "show") "Shows" else "Movies"}",
                                    posterUrl = col.thumbUrl,
                                    imageLoader = imageLoader,
                                    onClick = { onOpenCollection(col) },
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

                // 3: Playlists (6-col poster grid)
                3 -> {
                    if (playlistsLoading && playlists.isEmpty()) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            LumaSpinner(color = LumaColors.Gold, strokeWidth = 2.5.dp)
                        }
                    } else if (playlists.isEmpty()) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text("No Playlists Yet", style = LumaType.Meta)
                        }
                    } else {
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(6),
                            modifier = Modifier.fillMaxSize().focusProperties { canFocus = false },
                            contentPadding = PaddingValues(
                                start = LumaDimens.SafeStart,
                                end = LumaDimens.SafeEnd,
                                top = 12.dp,
                                bottom = 36.dp,
                            ),
                            horizontalArrangement = Arrangement.spacedBy(LumaDimens.CardGap),
                            verticalArrangement = Arrangement.spacedBy(18.dp),
                        ) {
                            itemsIndexed(playlists, key = { _, p -> p.playlistId }) { idx, pl ->
                                LumaPosterCard(
                                    title = pl.title,
                                    subtitle = "${pl.itemCount} ${if (pl.itemCount == 1) "Item" else "Items"}",
                                    posterUrl = pl.thumbUrl,
                                    imageLoader = imageLoader,
                                    onClick = { onOpenPlaylist(pl) },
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

                // 4: Categories (exact Plex `library-categories.png` jewel-toned colored genre cards!)
                4 -> {
                    val genres = filters?.genres.orEmpty()
                    if (filtersLoading && genres.isEmpty()) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            LumaSpinner(color = LumaColors.Gold, strokeWidth = 2.dp)
                        }
                    } else if (filtersError != null && genres.isEmpty()) {
                        Column(
                            modifier = Modifier.fillMaxSize(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            Text("Unable to Load Categories", style = LumaType.ShelfTitle)
                            Spacer(Modifier.height(6.dp))
                            Text(filtersError.orEmpty(), style = LumaType.Meta)
                            Spacer(Modifier.height(12.dp))
                            LumaPillButton("Try Again", primary = true, onClick = { filtersReloadTick++ })
                        }
                    } else if (genres.isEmpty()) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text("No Categories Available", style = LumaType.Meta)
                        }
                    } else {
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(4),
                            modifier = Modifier.fillMaxSize().focusProperties { canFocus = false },
                            contentPadding = PaddingValues(
                                start = LumaDimens.SafeStart,
                                end = LumaDimens.SafeEnd,
                                top = 12.dp,
                                bottom = 36.dp,
                            ),
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                            verticalArrangement = Arrangement.spacedBy(16.dp),
                        ) {
                            itemsIndexed(genres, key = { _, g -> g }) { idx, genre ->
                                val interaction = remember { MutableInteractionSource() }
                                val focused by interaction.collectIsFocusedAsState()
                                val (cStart, cEnd) = plexGenreColors(genre, idx)
                                Box(
                                    modifier = Modifier
                                        .height(98.dp)
                                        .border(
                                            width = 2.dp,
                                            color = if (focused) LumaColors.White else Color.Transparent,
                                            shape = RoundedCornerShape(10.dp),
                                        )
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(Brush.linearGradient(listOf(cStart, cEnd)))
                                        .onPreviewKeyEvent { ev ->
                                            if (idx % 4 == 0 && ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionLeft) {
                                                onOpenSidebar()
                                                true
                                            } else {
                                                false
                                            }
                                        }
                                        .clickable(interactionSource = interaction, indication = null) {
                                            activeGenre = genre
                                            selectedTab = 1
                                        }
                                        .padding(horizontal = 16.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = genre,
                                        style = LumaType.ShelfTitle.copy(
                                            color = LumaColors.White,
                                            fontSize = 15.5.sp,
                                            fontWeight = FontWeight.Bold,
                                        ),
                                        textAlign = TextAlign.Center,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private val PLEX_CATEGORY_PALETTE = listOf(
    Color(0xFF1F6E82) to Color(0xFF134857), // Teal (Action)
    Color(0xFF566626) to Color(0xFF394518), // Olive (Action & Adventure)
    Color(0xFF936219) to Color(0xFF63400E), // Amber (Adventure)
    Color(0xFF2E752E) to Color(0xFF1C4F1C), // Forest (Animation)
    Color(0xFF93243E) to Color(0xFF631528), // Crimson (Anime)
    Color(0xFF5A5D1F) to Color(0xFF3B3D12), // Moss (Biography)
    Color(0xFF5C2B66) to Color(0xFF3B1A42), // Plum (Comedy)
    Color(0xFF324F75) to Color(0xFF1E324D), // Steel Blue (Crime)
    Color(0xFF8A4B1D) to Color(0xFF5C2F10), // Rust (Documentary)
    Color(0xFF726142) to Color(0xFF4D402A), // Warm Bronze (Drama)
    Color(0xFF9E334F) to Color(0xFF6B1E33), // Berry (Family)
    Color(0xFF913983) to Color(0xFF612157), // Orchid (Fantasy)
    Color(0xFF7D1B27) to Color(0xFF4D0E16), // Blood Red (Horror)
    Color(0xFF283A6E) to Color(0xFF172347), // Indigo (Mystery)
    Color(0xFFA33964) to Color(0xFF6E2140), // Rose (Romance)
    Color(0xFF1A5E82) to Color(0xFF0E3C54), // Deep Cyan (Sci-Fi)
    Color(0xFF314459) to Color(0xFF1C2938), // Slate (Thriller)
)

private fun plexGenreColors(genre: String, fallbackIndex: Int): Pair<Color, Color> {
    val g = genre.lowercase()
    return when {
        "action & adventure" in g -> PLEX_CATEGORY_PALETTE[1]
        "action" in g -> PLEX_CATEGORY_PALETTE[0]
        "adventure" in g -> PLEX_CATEGORY_PALETTE[2]
        "animation" in g -> PLEX_CATEGORY_PALETTE[3]
        "anime" in g -> PLEX_CATEGORY_PALETTE[4]
        "biography" in g -> PLEX_CATEGORY_PALETTE[5]
        "comedy" in g -> PLEX_CATEGORY_PALETTE[6]
        "crime" in g -> PLEX_CATEGORY_PALETTE[7]
        "documentary" in g -> PLEX_CATEGORY_PALETTE[8]
        "drama" in g -> PLEX_CATEGORY_PALETTE[9]
        "family" in g -> PLEX_CATEGORY_PALETTE[10]
        "fantasy" in g -> PLEX_CATEGORY_PALETTE[11]
        "horror" in g -> PLEX_CATEGORY_PALETTE[12]
        "mystery" in g -> PLEX_CATEGORY_PALETTE[13]
        "romance" in g -> PLEX_CATEGORY_PALETTE[14]
        "sci" in g || "science" in g -> PLEX_CATEGORY_PALETTE[15]
        "thriller" in g -> PLEX_CATEGORY_PALETTE[16]
        else -> PLEX_CATEGORY_PALETTE[fallbackIndex % PLEX_CATEGORY_PALETTE.size]
    }
}
