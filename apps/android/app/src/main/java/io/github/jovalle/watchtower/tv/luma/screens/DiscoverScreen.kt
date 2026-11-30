package io.github.jovalle.watchtower.tv.luma.screens

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.tv.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.ImageLoader
import io.github.jovalle.watchtower.tv.api.DiscoverItem
import io.github.jovalle.watchtower.tv.api.DiscoverResponse
import io.github.jovalle.watchtower.tv.api.ExternalId
import io.github.jovalle.watchtower.tv.api.MediaSummary
import io.github.jovalle.watchtower.tv.api.SessionSnapshot
import io.github.jovalle.watchtower.tv.api.WatchtowerApi
import io.github.jovalle.watchtower.tv.luma.components.LumaClockPill
import io.github.jovalle.watchtower.tv.luma.components.LumaHeroBackdrop
import io.github.jovalle.watchtower.tv.luma.components.LumaPillButton
import io.github.jovalle.watchtower.tv.luma.components.LumaPosterCard
import io.github.jovalle.watchtower.tv.luma.components.LumaRatingBadge
import io.github.jovalle.watchtower.tv.luma.components.LumaTopTabs
import io.github.jovalle.watchtower.tv.luma.components.LumaMinimalBringIntoViewSpec
import io.github.jovalle.watchtower.tv.luma.components.LumaSpinner
import io.github.jovalle.watchtower.tv.luma.components.LumaTopAnchorBringIntoViewSpec
import io.github.jovalle.watchtower.tv.luma.theme.LumaAmbientCanvas
import io.github.jovalle.watchtower.tv.luma.theme.LumaColors
import io.github.jovalle.watchtower.tv.luma.theme.LumaDimens
import io.github.jovalle.watchtower.tv.luma.theme.LumaType
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Unified Seerr/TMDB Discover Screen wearing Plex Luma's exact sub-tab + dynamic hero + poster shelf system.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LumaDiscoverScreen(
    session: SessionSnapshot,
    api: WatchtowerApi,
    imageLoader: ImageLoader?,
    onOpenDiscoverItem: (MediaSummary) -> Unit,
    onOpenSidebar: () -> Unit,
) {
    val tabs = remember { listOf("All", "Movies", "Series", "Upcoming") }
    var selectedTab by remember { mutableIntStateOf(0) }
    var response by remember { mutableStateOf<DiscoverResponse?>(null) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var reloadKey by remember { mutableIntStateOf(0) }
    var focusedItem by remember { mutableStateOf<DiscoverItem?>(null) }

    LaunchedEffect(reloadKey) {
        loading = true
        error = null
        runCatching { api.discover(session) }
            .onSuccess { resp ->
                response = resp
                focusedItem = resp.rows.firstOrNull()?.items?.firstOrNull()
            }
            .onFailure { err -> error = err.message ?: "Unable to load Discover." }
        loading = false
    }

    val filteredRows = remember(response, selectedTab) {
        val allRows = response?.rows.orEmpty()
        when (selectedTab) {
            1 -> allRows.map { r -> r.copy(items = r.items.filter { it.type == "movie" }) }.filter { it.items.isNotEmpty() }
            2 -> allRows.map { r -> r.copy(items = r.items.filter { it.type != "movie" }) }.filter { it.items.isNotEmpty() }
            3 -> allRows.filter { it.id.contains("upcoming", ignoreCase = true) || it.title.contains("Upcoming", ignoreCase = true) }
                .ifEmpty { allRows }
            else -> allRows.filter { it.items.isNotEmpty() }
        }
    }

    LumaAmbientCanvas(colors = null, defaultTint = Color(0xFF151A24)) {
        LumaHeroBackdrop(
            backdropUrl = focusedItem?.backdropUrl ?: focusedItem?.posterUrl,
            imageLoader = imageLoader,
        )

        Column(modifier = Modifier.fillMaxSize()) {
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
                    onSelect = { selectedTab = it },
                    onLeftEdge = onOpenSidebar,
                )
                LumaClockPill()
            }

            when {
                loading && response == null -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        LumaSpinner(color = LumaColors.Gold, strokeWidth = 2.5.dp)
                    }
                }
                error != null && response == null -> {
                    Column(
                        modifier = Modifier.fillMaxSize(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Text("Unable to Load Discover", style = LumaType.ScreenTitle)
                        Spacer(Modifier.height(8.dp))
                        Text(error.orEmpty(), style = LumaType.Meta)
                        Spacer(Modifier.height(14.dp))
                        LumaPillButton("Try Again", onClick = { reloadKey++ }, primary = true)
                    }
                }
                filteredRows.isEmpty() -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("Nothing in Discover Yet", style = LumaType.Meta)
                    }
                }
                else -> {
                    Column(modifier = Modifier.fillMaxSize()) {
                        // Static Dynamic Discover Hero (never clips or vanishes on scroll!)
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(142.dp)
                                .padding(start = LumaDimens.SafeStart, end = LumaDimens.SafeEnd, bottom = 6.dp),
                            verticalArrangement = Arrangement.Bottom,
                        ) {
                            val hero = focusedItem ?: filteredRows.firstOrNull()?.items?.firstOrNull()
                            if (hero != null) {
                                Text(
                                    text = hero.title,
                                    style = LumaType.Display,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.widthIn(max = 520.dp),
                                )
                                Spacer(Modifier.height(5.dp))
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    hero.year?.let { Text(it.toString(), style = LumaType.Meta) }
                                    Text(if (hero.type == "movie") "Movie" else "Series", style = LumaType.Meta)
                                    val (badgeLabel, _) = discoverStatusBadge(hero.status, hero.ratingKey != null)
                                    if (badgeLabel != null) LumaRatingBadge(badgeLabel)
                                }
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    text = hero.summary.orEmpty(),
                                    style = LumaType.Body.copy(color = LumaColors.TextPrimary.copy(alpha = 0.88f)),
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.widthIn(max = 460.dp).height(34.dp),
                                )
                            }
                        }

                        // Discover Poster Shelves (vertical moves enter at the head of each distinct list!)
                        val discScope = rememberCoroutineScope()
                        val discListState = rememberLazyListState()
                        val discRowIds = remember(filteredRows) { filteredRows.map { it.id } }
                        val discRowStates = remember(discRowIds) { List(filteredRows.size) { LazyListState() } }
                        val discRowRequesters = remember(discRowIds) { List(filteredRows.size) { FocusRequester() } }

                        fun focusDiscoverShelfHead(targetIdx: Int) {
                            if (targetIdx !in filteredRows.indices) return
                            discScope.launch {
                                discRowStates[targetIdx].scrollToItem(0)
                                discListState.animateScrollToItem(targetIdx)
                                delay(40L)
                                runCatching { discRowRequesters[targetIdx].requestFocus() }
                            }
                        }

                        CompositionLocalProvider(LocalBringIntoViewSpec provides LumaTopAnchorBringIntoViewSpec) {
                            LazyColumn(
                                state = discListState,
                                modifier = Modifier.weight(1f).fillMaxWidth().focusProperties { canFocus = false },
                                contentPadding = PaddingValues(top = 10.dp, bottom = 52.dp),
                                verticalArrangement = Arrangement.spacedBy(18.dp),
                            ) {
                                itemsIndexed(filteredRows, key = { _, row -> row.id }) { rowIdx, row ->
                                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Text(
                                            text = row.title,
                                            style = LumaType.ShelfTitle,
                                            modifier = Modifier.padding(start = LumaDimens.SafeStart),
                                        )
                                        CompositionLocalProvider(LocalBringIntoViewSpec provides LumaMinimalBringIntoViewSpec) {
                                            LazyRow(
                                                state = discRowStates[rowIdx],
                                                modifier = Modifier
                                                    .focusProperties { canFocus = false }
                                                    .onPreviewKeyEvent { ev ->
                                                        if (ev.type == KeyEventType.KeyDown) {
                                                            when (ev.key) {
                                                                Key.DirectionDown -> if (rowIdx < filteredRows.lastIndex) {
                                                                    focusDiscoverShelfHead(rowIdx + 1)
                                                                    true
                                                                } else false
                                                                Key.DirectionUp -> if (rowIdx > 0) {
                                                                    focusDiscoverShelfHead(rowIdx - 1)
                                                                    true
                                                                } else false
                                                                else -> false
                                                            }
                                                        } else false
                                                    },
                                                contentPadding = PaddingValues(start = LumaDimens.SafeStart, end = LumaDimens.SafeEnd, top = 6.dp, bottom = 6.dp),
                                                horizontalArrangement = Arrangement.spacedBy(LumaDimens.CardGap),
                                            ) {
                                                itemsIndexed(row.items, key = { idx, item -> "${row.id}-${item.tmdbId}-$idx" }) { idx, item ->
                                                    val (pill, pillColor) = discoverStatusBadge(item.status, item.ratingKey != null)
                                                    LumaPosterCard(
                                                        title = item.title,
                                                        subtitle = item.year?.toString(),
                                                        posterUrl = item.posterUrl,
                                                        imageLoader = imageLoader,
                                                        statusPill = pill,
                                                        statusColor = pillColor,
                                                        onFocused = { focusedItem = item },
                                                        onClick = { onOpenDiscoverItem(item.toMediaSummary()) },
                                                        modifier = Modifier
                                                            .then(if (idx == 0) Modifier.focusRequester(discRowRequesters[rowIdx]) else Modifier)
                                                            .onPreviewKeyEvent { ev ->
                                                                if (idx == 0 && ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionLeft) {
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
                        }
                    }
                }
            }
        }
    }
}

private fun discoverStatusBadge(status: String, inLibrary: Boolean): Pair<String?, Color> = when {
    inLibrary || status == "available" -> "In Library" to LumaColors.Positive
    status == "partial" -> "Partial" to LumaColors.Gold
    status == "processing" -> "Processing" to LumaColors.Info
    status == "pending" -> "Requested" to LumaColors.Warning
    else -> null to LumaColors.TextSecondary
}

private fun DiscoverItem.toMediaSummary(): MediaSummary = MediaSummary(
    ratingKey = ratingKey,
    type = if (type == "movie") "movie" else "show",
    title = title,
    year = year,
    posterUrl = posterUrl,
    backdropUrl = backdropUrl,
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
    external = ExternalId(provider = "tmdb", id = tmdbId.toString(), type = if (type == "movie") "movie" else "tv"),
    summary = summary,
)
