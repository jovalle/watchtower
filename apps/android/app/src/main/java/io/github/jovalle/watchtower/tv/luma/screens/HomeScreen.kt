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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.ImageLoader
import coil3.compose.AsyncImage
import io.github.jovalle.watchtower.tv.R
import io.github.jovalle.watchtower.tv.api.HomeResponse
import io.github.jovalle.watchtower.tv.api.HomeRow
import io.github.jovalle.watchtower.tv.api.MediaSummary
import io.github.jovalle.watchtower.tv.luma.components.LumaClockPill
import io.github.jovalle.watchtower.tv.luma.components.LumaHeroBackdrop
import io.github.jovalle.watchtower.tv.luma.components.LumaHeroLogoOrTitle
import io.github.jovalle.watchtower.tv.luma.components.LumaMediaPoster
import io.github.jovalle.watchtower.tv.luma.components.LumaMetaChip
import io.github.jovalle.watchtower.tv.luma.components.LumaMinimalBringIntoViewSpec
import io.github.jovalle.watchtower.tv.luma.components.LumaPillButton
import io.github.jovalle.watchtower.tv.luma.components.LumaRatingBadge
import io.github.jovalle.watchtower.tv.luma.components.LumaSpinner
import io.github.jovalle.watchtower.tv.luma.theme.LumaAmbientCanvas
import io.github.jovalle.watchtower.tv.luma.theme.LumaColors
import io.github.jovalle.watchtower.tv.luma.theme.LumaDimens
import io.github.jovalle.watchtower.tv.luma.theme.LumaType
import io.github.jovalle.watchtower.tv.rooms.ActiveRoomSummary
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Exact Plex 2026.23.0 Home screen (`home.png` parity):
 * - Dynamic full-bleed hero driven by whichever poster card currently has focus.
 * - Optional Watch Together active/invited rooms strip at the top when sessions are live.
 * - Continue Watching + Library rows using exact 120x180dp posters with 6 full + 7th peeking.
 * - Back key smoothly scrolls to top from deep rows, or opens the sidebar from the top row.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LumaHomeScreen(
    home: HomeResponse?,
    loading: Boolean,
    error: String?,
    serverName: String,
    activeRooms: List<ActiveRoomSummary>,
    imageLoader: ImageLoader?,
    onRetry: () -> Unit,
    onOpenMedia: (MediaSummary) -> Unit,
    onLongPressMedia: (MediaSummary) -> Unit,
    onJoinRoom: (ActiveRoomSummary) -> Unit,
    onOpenSidebar: () -> Unit,
) {
    val rows = remember(home) { home?.rows?.filter { it.items.isNotEmpty() }.orEmpty() }
    var focusedItem by remember {
        mutableStateOf(rows.firstOrNull()?.items?.firstOrNull() ?: home?.hero?.firstOrNull())
    }
    var debouncedBackdropItem by remember { mutableStateOf(focusedItem) }
    val listState = rememberLazyListState()
    val firstRowFocus = remember { FocusRequester() }
    val firstRoomFocus = remember { FocusRequester() }
    val scope = rememberCoroutineScope()

    LaunchedEffect(home) {
        val currentId = focusedItem?.ratingKey ?: focusedItem?.external?.id
        val matched = currentId?.let { id ->
            rows.asSequence().flatMap { it.items.asSequence() }
                .firstOrNull { (it.ratingKey ?: it.external?.id) == id }
        }
        val next = matched ?: focusedItem ?: rows.firstOrNull()?.items?.firstOrNull() ?: home?.hero?.firstOrNull()
        focusedItem = next
        if (debouncedBackdropItem == null) debouncedBackdropItem = next
    }

    LaunchedEffect(focusedItem) {
        if (debouncedBackdropItem == null) {
            debouncedBackdropItem = focusedItem
        } else {
            delay(150L)
            debouncedBackdropItem = focusedItem
        }
    }

    BackHandler(enabled = listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0) {
        scope.launch {
            listState.animateScrollToItem(0)
            delay(40L)
            val target = if (activeRooms.isNotEmpty()) firstRoomFocus else firstRowFocus
            runCatching { target.requestFocus() }
        }
    }

    LumaAmbientCanvas(colors = debouncedBackdropItem?.artworkColors) {
        // Full-bleed dynamic hero backdrop behind top shelves
        LumaHeroBackdrop(
            backdropUrl = debouncedBackdropItem?.backdropUrl ?: debouncedBackdropItem?.thumbUrl,
            imageLoader = imageLoader,
        )

        when {
            loading && home == null -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    LumaSpinner(color = LumaColors.Gold, strokeWidth = 2.5.dp)
                }
            }
            error != null && home == null -> {
                Column(
                    modifier = Modifier.align(Alignment.Center).padding(horizontal = LumaDimens.SafeStart),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text("Unable to Load Home", style = LumaType.ScreenTitle)
                    Text(error, style = LumaType.Body.copy(color = LumaColors.TextSecondary))
                    LumaPillButton("Try Again", onClick = onRetry, primary = true)
                }
            }
            rows.isEmpty() && activeRooms.isEmpty() -> {
                Column(
                    modifier = Modifier.align(Alignment.Center),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text("Your Library Is Ready", style = LumaType.ScreenTitle)
                    Text("Browse Movies, Series, or Discover from the sidebar.", style = LumaType.Meta)
                    LumaPillButton("Open Menu", onClick = onOpenSidebar, primary = true)
                }
            }
            else -> {
                Column(modifier = Modifier.fillMaxSize()) {
                    // Static Plex-exact Dynamic Hero Block (always visible, never clipped when scrolling!)
                    LumaHomeHeroCopy(
                        item = focusedItem,
                        imageLoader = imageLoader,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(
                                start = LumaDimens.SafeStart,
                                end = LumaDimens.SafeEnd,
                                top = 38.dp,
                                bottom = 6.dp,
                            ),
                    )

                    val rowIds = remember(rows) { rows.map { it.id } }
                    val rowStates = remember(rowIds) { List(rows.size) { LazyListState() } }
                    val rowRequesters = remember(rowIds) { List(rows.size) { idx -> if (idx == 0) firstRowFocus else FocusRequester() } }
                    val roomsOffset = if (activeRooms.isNotEmpty()) 1 else 0

                    fun focusShelfHead(targetRowIdx: Int) {
                        if (targetRowIdx !in rows.indices) return
                        scope.launch {
                            rowStates[targetRowIdx].scrollToItem(0)
                            listState.animateScrollToItem(targetRowIdx + roomsOffset)
                            delay(40L)
                            runCatching { rowRequesters[targetRowIdx].requestFocus() }
                        }
                    }

                    CompositionLocalProvider(LocalBringIntoViewSpec provides LumaMinimalBringIntoViewSpec) {
                        LazyColumn(
                            state = listState,
                            modifier = Modifier.weight(1f).fillMaxWidth().focusProperties { canFocus = false },
                            contentPadding = PaddingValues(top = 10.dp, bottom = 56.dp),
                            verticalArrangement = Arrangement.spacedBy(18.dp),
                        ) {
                        // Active Watch Together Invites / Rooms strip (only shown when live)
                        if (activeRooms.isNotEmpty()) {
                            item(key = "watch_together_live") {
                                LumaActiveRoomsShelf(
                                    rooms = activeRooms,
                                    imageLoader = imageLoader,
                                    firstRoomRequester = firstRoomFocus,
                                    onJoin = onJoinRoom,
                                    onOpenSidebar = onOpenSidebar,
                                    onMoveDown = if (rows.isNotEmpty()) ({ focusShelfHead(0) }) else null,
                                )
                            }
                        }

                        // Catalog Shelves (Continue Watching first, then server rows; vertical moves always enter at head!)
                        itemsIndexed(rows, key = { _, row -> row.id }) { rowIndex, row ->
                            LumaMediaShelf(
                                row = row,
                                rowState = rowStates[rowIndex],
                                serverSuffix = if (row.kind != "continue_watching") serverName else null,
                                showCaptions = row.kind != "continue_watching" && rowIndex > 0,
                                imageLoader = imageLoader,
                                firstCardRequester = rowRequesters[rowIndex],
                                onFocusItem = { focusedItem = it },
                                onOpenItem = onOpenMedia,
                                onLongPressItem = onLongPressMedia,
                                onLeftEdge = onOpenSidebar,
                                onMoveUp = when {
                                    rowIndex > 0 -> ({ focusShelfHead(rowIndex - 1) })
                                    activeRooms.isNotEmpty() -> ({
                                        scope.launch {
                                            listState.animateScrollToItem(0)
                                            delay(40L)
                                            runCatching { firstRoomFocus.requestFocus() }
                                        }
                                    })
                                    else -> null
                                },
                                onMoveDown = if (rowIndex < rows.lastIndex) ({ focusShelfHead(rowIndex + 1) }) else null,
                            )
                        }
                        }
                    }
                }

                LaunchedEffect(rows.isNotEmpty(), activeRooms.isNotEmpty()) {
                    delay(40L)
                    when {
                        activeRooms.isNotEmpty() -> runCatching { firstRoomFocus.requestFocus() }
                        rows.isNotEmpty() -> runCatching { firstRowFocus.requestFocus() }
                    }
                }
            }
        }

        // Top-right Plex ambient clock pill
        LumaClockPill(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = 20.dp, end = LumaDimens.SafeEnd),
        )
    }
}

@Composable
internal fun LumaHomeHeroCopy(
    item: MediaSummary?,
    imageLoader: ImageLoader?,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.height(176.dp),
        verticalArrangement = Arrangement.Bottom,
    ) {
        if (item == null) return@Column
        val primaryTitle = if (item.type == "episode" && !item.showTitle.isNullOrBlank()) item.showTitle else item.title
        Box(
            modifier = Modifier.height(54.dp),
            contentAlignment = Alignment.BottomStart,
        ) {
            LumaHeroLogoOrTitle(
                title = primaryTitle,
                clearLogoUrl = item.clearLogoUrl,
                imageLoader = imageLoader,
                maxHeight = 52.dp,
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = if (item.type == "episode") item.title else "",
            style = LumaType.HeroSubtitle,
            minLines = 1,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.height(18.dp),
        )
        Spacer(Modifier.height(4.dp))
        Row(
            modifier = Modifier.height(18.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (item.type == "episode" && item.seasonNumber != null && item.episodeNumber != null) {
                Text("S${item.seasonNumber} E${item.episodeNumber}", style = LumaType.Meta)
            }
            item.year?.let { Text(it.toString(), style = LumaType.Meta) }
            item.durationMs?.takeIf { it > 0 }?.let { Text(formatDurationShort(it), style = LumaType.Meta) }
            if (item.genres.isNotEmpty()) {
                Text(item.genres.take(2).joinToString(", "), style = LumaType.Meta)
            }
            item.contentRating?.takeIf { it.isNotBlank() }?.let { LumaRatingBadge(it) }
        }
        Spacer(Modifier.height(7.dp))
        Box(
            modifier = Modifier.widthIn(max = 430.dp).height(38.dp),
            contentAlignment = Alignment.TopStart,
        ) {
            Text(
                text = item.summary.orEmpty(),
                style = LumaType.Body.copy(color = LumaColors.TextPrimary.copy(alpha = 0.88f)),
                minLines = 2,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun LumaMediaShelf(
    row: HomeRow,
    serverSuffix: String?,
    showCaptions: Boolean,
    imageLoader: ImageLoader?,
    firstCardRequester: FocusRequester?,
    onFocusItem: (MediaSummary) -> Unit,
    onOpenItem: (MediaSummary) -> Unit,
    onLongPressItem: (MediaSummary) -> Unit,
    onLeftEdge: () -> Unit,
    rowState: LazyListState = rememberLazyListState(),
    onMoveUp: (() -> Unit)? = null,
    onMoveDown: (() -> Unit)? = null,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier.padding(start = LumaDimens.SafeStart, end = LumaDimens.SafeEnd),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(text = row.title, style = LumaType.ShelfTitle)
            if (!serverSuffix.isNullOrBlank()) {
                Text(serverSuffix, style = LumaType.Meta.copy(color = LumaColors.TextMuted))
            }
        }
        CompositionLocalProvider(LocalBringIntoViewSpec provides LumaMinimalBringIntoViewSpec) {
            LazyRow(
                state = rowState,
                modifier = Modifier
                    .focusProperties { canFocus = false }
                    .onPreviewKeyEvent { ev ->
                        if (ev.type == KeyEventType.KeyDown) {
                            when (ev.key) {
                                Key.DirectionDown -> if (onMoveDown != null) { onMoveDown(); true } else false
                                Key.DirectionUp -> if (onMoveUp != null) { onMoveUp(); true } else false
                                else -> false
                            }
                        } else {
                            false
                        }
                    },
                contentPadding = PaddingValues(start = LumaDimens.SafeStart, end = LumaDimens.SafeEnd, top = 6.dp, bottom = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(LumaDimens.CardGap),
            ) {
                itemsIndexed(
                    items = row.items,
                    key = { idx, item -> "${row.id}-${item.ratingKey ?: item.external?.id ?: item.title}-$idx" },
                ) { idx, item ->
                    LumaMediaPoster(
                        item = item,
                        imageLoader = imageLoader,
                        showCaption = showCaptions,
                        onClick = { onOpenItem(item) },
                        onFocused = { onFocusItem(item) },
                        onLongPress = { onLongPressItem(item) },
                        modifier = Modifier
                            .then(if (idx == 0 && firstCardRequester != null) Modifier.focusRequester(firstCardRequester) else Modifier)
                            .onPreviewKeyEvent { ev ->
                                if (idx == 0 && ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionLeft) {
                                    onLeftEdge()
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

@Composable
private fun LumaActiveRoomsShelf(
    rooms: List<ActiveRoomSummary>,
    imageLoader: ImageLoader?,
    firstRoomRequester: FocusRequester,
    onJoin: (ActiveRoomSummary) -> Unit,
    onOpenSidebar: () -> Unit,
    onMoveDown: (() -> Unit)? = null,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier.padding(start = LumaDimens.SafeStart),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(LumaColors.Gold))
            Text("Watch Together Live", style = LumaType.ShelfTitle)
        }
        LazyRow(
            contentPadding = PaddingValues(start = LumaDimens.SafeStart, end = LumaDimens.SafeEnd, top = 4.dp, bottom = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            itemsIndexed(rooms, key = { _, room -> room.roomId }) { idx, room ->
                val interaction = remember { MutableInteractionSource() }
                val focused by interaction.collectIsFocusedAsState()
                Row(
                    modifier = Modifier
                        .then(if (idx == 0) Modifier.focusRequester(firstRoomRequester) else Modifier)
                        .width(300.dp)
                        .height(84.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (focused) LumaColors.White else Color(0xCC121318))
                        .border(
                            width = if (focused) 2.dp else 1.dp,
                            color = if (focused) LumaColors.White else LumaColors.Gold.copy(alpha = 0.45f),
                            shape = RoundedCornerShape(12.dp),
                        )
                        .onPreviewKeyEvent { ev ->
                            if (ev.type == KeyEventType.KeyDown) {
                                when {
                                    idx == 0 && ev.key == Key.DirectionLeft -> {
                                        onOpenSidebar()
                                        true
                                    }
                                    ev.key == Key.DirectionDown && onMoveDown != null -> {
                                        onMoveDown()
                                        true
                                    }
                                    else -> false
                                }
                            } else {
                                false
                            }
                        }
                        .clickable(interactionSource = interaction, indication = null, onClick = { onJoin(room) })
                        .padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    val art = room.posterUrl ?: room.backdropUrl
                    Box(
                        modifier = Modifier
                            .size(44.dp, 64.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(Color(0xFF20222A)),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (!art.isNullOrBlank() && imageLoader != null) {
                            AsyncImage(
                                model = art,
                                imageLoader = imageLoader,
                                contentDescription = room.title,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                        } else {
                            Icon(
                                painter = painterResource(R.drawable.symbol_play),
                                contentDescription = null,
                                tint = LumaColors.Gold,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(
                            text = if (room.invited) "Invited by ${room.hostName}" else "Hosted by ${room.hostName}",
                            style = LumaType.Micro.copy(
                                color = if (focused) Color(0xB8000000) else LumaColors.Gold,
                            ),
                            maxLines = 1,
                        )
                        Text(
                            text = room.title.ifBlank { "Watch Together Room" },
                            style = LumaType.NavLabel.copy(
                                color = if (focused) LumaColors.InkOnWhite else LumaColors.White,
                                fontWeight = FontWeight.Bold,
                            ),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "${room.memberCount} watching",
                                style = LumaType.CardSubtitle.copy(
                                    color = if (focused) Color(0xA6000000) else LumaColors.TextSecondary,
                                ),
                                maxLines = 1,
                            )
                            LumaMetaChip(
                                label = room.shortCode ?: "Join",
                                tint = if (focused) LumaColors.InkOnWhite else LumaColors.Gold,
                                fill = if (focused) Color(0x18000000) else LumaColors.Gold.copy(alpha = 0.14f),
                                border = if (focused) Color(0x38000000) else LumaColors.Gold.copy(alpha = 0.34f),
                            )
                        }
                    }
                }
            }
        }
    }
}

internal fun formatDurationShort(durationMs: Long): String {
    val totalMin = (durationMs / 60_000L).coerceAtLeast(1L)
    val h = totalMin / 60L
    val m = totalMin % 60L
    return if (h > 0) "${h}h ${m}m" else "${m}m"
}
