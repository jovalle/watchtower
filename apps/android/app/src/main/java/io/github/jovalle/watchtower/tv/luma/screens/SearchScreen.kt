package io.github.jovalle.watchtower.tv.luma.screens

import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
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
import androidx.compose.ui.input.key.utf16CodePoint
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.ImageLoader
import io.github.jovalle.watchtower.tv.R
import io.github.jovalle.watchtower.tv.api.MediaSummary
import io.github.jovalle.watchtower.tv.api.SearchResponse
import io.github.jovalle.watchtower.tv.api.SessionSnapshot
import io.github.jovalle.watchtower.tv.api.WatchtowerApi
import io.github.jovalle.watchtower.tv.catalog.RecentSearches
import io.github.jovalle.watchtower.tv.luma.components.LumaCircleAction
import io.github.jovalle.watchtower.tv.luma.components.LumaClockPill
import io.github.jovalle.watchtower.tv.luma.components.LumaMediaPoster
import io.github.jovalle.watchtower.tv.luma.components.LumaPillButton
import io.github.jovalle.watchtower.tv.luma.components.LumaPosterCard
import io.github.jovalle.watchtower.tv.luma.components.LumaSheetRow
import io.github.jovalle.watchtower.tv.luma.components.LumaSpinner
import io.github.jovalle.watchtower.tv.luma.theme.LumaAmbientCanvas
import io.github.jovalle.watchtower.tv.luma.theme.LumaColors
import io.github.jovalle.watchtower.tv.luma.theme.LumaDimens
import io.github.jovalle.watchtower.tv.luma.theme.LumaType
import io.github.jovalle.watchtower.tv.platform.VoiceSearch
import kotlinx.coroutines.delay

private val PLEX_KEYBOARD_ROWS = listOf(
    listOf("a", "b", "c", "d", "e", "f"),
    listOf("g", "h", "i", "j", "k", "l"),
    listOf("m", "n", "o", "p", "q", "r"),
    listOf("s", "t", "u", "v", "w", "x"),
    listOf("y", "z", "1", "2", "3", "4"),
    listOf("5", "6", "7", "8", "9", "0"),
)

/**
 * Exact Plex 2026.23.0 TV Search Screen (`search.png` parity):
 * - Left column (`w = 216dp`): Query header + circular Voice Mic + compact 6-column lowercase alpha-numeric grid + recent searches.
 * - Right column: Instant live poster shelves across Watchtower Library & Discover/TMDB.
 */
@Composable
fun LumaSearchScreen(
    serverName: String,
    serverMachineId: String,
    profileUserId: String,
    session: SessionSnapshot,
    api: WatchtowerApi,
    imageLoader: ImageLoader?,
    onOpenMedia: (MediaSummary) -> Unit,
    onLongPressMedia: (MediaSummary) -> Unit,
    onOpenSidebar: () -> Unit,
) {
    val context = LocalContext.current
    val recentStore = remember(context) { RecentSearches(context) }
    var query by rememberSaveable { mutableStateOf("") }
    var recents by remember(serverMachineId, profileUserId) {
        mutableStateOf(recentStore.get(serverMachineId, profileUserId))
    }
    var results by remember { mutableStateOf<SearchResponse?>(null) }
    var loading by remember { mutableStateOf(false) }
    var searchError by remember { mutableStateOf<String?>(null) }
    var searchReloadTick by remember { mutableIntStateOf(0) }
    var focusedResult by remember { mutableStateOf<MediaSummary?>(null) }

    val voiceAvailable = remember(context) { VoiceSearch.isAvailable(context) }
    val voiceActivityLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        if (res.resultCode == Activity.RESULT_OK) {
            val spoken = VoiceSearch.firstResult(res.data)
            if (!spoken.isNullOrBlank()) {
                query = spoken
                recentStore.remember(serverMachineId, profileUserId, spoken)
                recents = recentStore.get(serverMachineId, profileUserId)
            }
        }
    }
    val voiceLauncher: (() -> Unit)? = if (voiceAvailable) {
        { runCatching { voiceActivityLauncher.launch(VoiceSearch.intent()) } }
    } else {
        null
    }
    val firstKeyFocus = remember { FocusRequester() }

    LaunchedEffect(query, searchReloadTick) {
        val trimmed = query.trim()
        if (trimmed.length < 2) {
            results = null
            searchError = null
            loading = false
            return@LaunchedEffect
        }
        loading = true
        searchError = null
        delay(240L)
        runCatching { api.search(session, trimmed, limit = 30) }
            .onSuccess { resp ->
                results = resp
                focusedResult = resp.library.firstOrNull() ?: resp.external.firstOrNull()
            }
            .onFailure { err ->
                results = null
                searchError = err.message ?: "Unable to search $serverName."
            }
        loading = false
    }

    LaunchedEffect(Unit) {
        runCatching { firstKeyFocus.requestFocus() }
    }

    LumaAmbientCanvas(colors = focusedResult?.artworkColors) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .onPreviewKeyEvent { ev ->
                    if (ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    when (ev.key) {
                        Key.Backspace -> {
                            if (query.isNotEmpty()) query = query.dropLast(1)
                            true
                        }
                        Key.Spacebar -> {
                            if (query.isNotEmpty() && !query.endsWith(" ")) query += " "
                            true
                        }
                        else -> {
                            val cp = ev.utf16CodePoint
                            if (cp != 0 && !Character.isISOControl(cp)) {
                                val ch = cp.toChar()
                                if (ch.isLetterOrDigit() || ch in setOf('-', '\'', '&', ':', '.')) {
                                    query += ch
                                    true
                                } else {
                                    false
                                }
                            } else {
                                false
                            }
                        }
                    }
                }
                .padding(start = LumaDimens.SafeStart, end = LumaDimens.SafeEnd, top = 26.dp, bottom = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(28.dp),
        ) {
            // Left Column: Exact Plex Search Input + Voice + 6-Col Compact Keyboard + Recents
            Column(
                modifier = Modifier
                    .width(238.dp)
                    .fillMaxHeight(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = query.ifBlank { "Search" },
                        style = LumaType.ShelfTitle.copy(
                            color = if (query.isBlank()) LumaColors.TextSecondary else LumaColors.White,
                            fontSize = 17.sp,
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (voiceLauncher != null) {
                        LumaCircleAction(
                            iconRes = R.drawable.symbol_microphone,
                            contentDescription = "Voice Search",
                            size = 34.dp,
                            onClick = voiceLauncher,
                        )
                    }
                }

                // 6-column lowercase Plex key grid
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    PLEX_KEYBOARD_ROWS.forEachIndexed { rIdx, rowKeys ->
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            rowKeys.forEachIndexed { cIdx, ch ->
                                SearchKeyTile(
                                    label = ch,
                                    modifier = Modifier
                                        .size(36.dp)
                                        .then(if (rIdx == 0 && cIdx == 0) Modifier.focusRequester(firstKeyFocus) else Modifier)
                                        .onPreviewKeyEvent { ev ->
                                            if (cIdx == 0 && ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionLeft) {
                                                onOpenSidebar()
                                                true
                                            } else {
                                                false
                                            }
                                        },
                                    onClick = { query += ch },
                                )
                            }
                        }
                    }

                    // Bottom action keys: Space | Backspace | Clear
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        SearchKeyIconTile(
                            iconRes = R.drawable.symbol_space,
                            contentDescription = "Space",
                            modifier = Modifier
                                .weight(1f)
                                .height(36.dp)
                                .onPreviewKeyEvent { ev ->
                                    if (ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionLeft) {
                                        onOpenSidebar()
                                        true
                                    } else {
                                        false
                                    }
                                },
                            onClick = { if (query.isNotEmpty() && !query.endsWith(" ")) query += " " },
                        )
                        SearchKeyIconTile(
                            iconRes = R.drawable.symbol_backspace,
                            contentDescription = "Backspace",
                            modifier = Modifier.weight(1f).height(36.dp),
                            onClick = { if (query.isNotEmpty()) query = query.dropLast(1) },
                        )
                        SearchKeyIconTile(
                            iconRes = R.drawable.symbol_close,
                            contentDescription = "Clear",
                            modifier = Modifier.weight(1f).height(36.dp),
                            onClick = { query = "" },
                        )
                    }
                }

                // Recent Searches (exact Plex history list below keyboard)
                if (recents.isNotEmpty()) {
                    Spacer(Modifier.height(4.dp))
                    LazyColumn(
                        modifier = Modifier.weight(1f).focusProperties { canFocus = false },
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        itemsIndexed(recents.take(6), key = { _, term -> term }) { _, term ->
                            LumaSheetRow(
                                label = term,
                                iconRes = R.drawable.symbol_search_history,
                                modifier = Modifier.onPreviewKeyEvent { ev ->
                                    if (ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionLeft) {
                                        onOpenSidebar()
                                        true
                                    } else {
                                        false
                                    }
                                },
                                onClick = { query = term },
                            )
                        }
                        item(key = "clear_recents") {
                            LumaSheetRow(
                                label = "Clear Search History",
                                iconRes = R.drawable.symbol_close,
                                modifier = Modifier.onPreviewKeyEvent { ev ->
                                    if (ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionLeft) {
                                        onOpenSidebar()
                                        true
                                    } else {
                                        false
                                    }
                                },
                                onClick = {
                                    recentStore.clear(serverMachineId, profileUserId)
                                    recents = emptyList()
                                },
                            )
                        }
                    }
                }
            }

            // Right Column: Live Categorized Poster Results
            Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                when {
                    loading -> {
                        LumaSpinner(
                            color = LumaColors.Gold,
                            strokeWidth = 2.5.dp,
                            modifier = Modifier.align(Alignment.Center),
                        )
                    }
                    searchError != null -> {
                        Column(
                            modifier = Modifier.align(Alignment.Center),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text("Search Failed", style = LumaType.ShelfTitle)
                            Text(searchError.orEmpty(), style = LumaType.Meta)
                            LumaPillButton("Retry", primary = true, onClick = { searchReloadTick++ })
                        }
                    }
                    query.trim().length < 2 -> {
                        Column(
                            modifier = Modifier.align(Alignment.Center),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text("Search $serverName & Discover", style = LumaType.ShelfTitle)
                            Text("Type or use voice search to find movies, shows, and requestable titles.", style = LumaType.Meta)
                        }
                    }
                    results != null && results!!.library.isEmpty() && results!!.external.isEmpty() -> {
                        Column(
                            modifier = Modifier.align(Alignment.Center),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text("No Results for \"$query\"", style = LumaType.ShelfTitle)
                            Text("Try another title or check the spelling.", style = LumaType.Meta)
                        }
                    }
                    results != null -> {
                        val libItems = results!!.library
                        val extItems = results!!.external
                        LazyColumn(
                            modifier = Modifier.fillMaxSize().focusProperties { canFocus = false },
                            contentPadding = PaddingValues(top = 34.dp, bottom = 24.dp),
                            verticalArrangement = Arrangement.spacedBy(22.dp),
                        ) {
                            if (libItems.isNotEmpty()) {
                                item(key = "res_lib") {
                                    SearchResultRow(
                                        title = "On $serverName",
                                        items = libItems,
                                        imageLoader = imageLoader,
                                        isExternal = false,
                                        onFocused = { focusedResult = it },
                                        onOpen = { item ->
                                            recentStore.remember(serverMachineId, profileUserId, query.trim())
                                            recents = recentStore.get(serverMachineId, profileUserId)
                                            onOpenMedia(item)
                                        },
                                        onLongPress = onLongPressMedia,
                                    )
                                }
                            }
                            if (extItems.isNotEmpty()) {
                                item(key = "res_ext") {
                                    SearchResultRow(
                                        title = "More to Request & Discover",
                                        items = extItems,
                                        imageLoader = imageLoader,
                                        isExternal = true,
                                        onFocused = { focusedResult = it },
                                        onOpen = { item ->
                                            recentStore.remember(serverMachineId, profileUserId, query.trim())
                                            recents = recentStore.get(serverMachineId, profileUserId)
                                            onOpenMedia(item)
                                        },
                                        onLongPress = onLongPressMedia,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        LumaClockPill(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = 20.dp, end = LumaDimens.SafeEnd),
        )
    }
}

@Composable
private fun SearchResultRow(
    title: String,
    items: List<MediaSummary>,
    imageLoader: ImageLoader?,
    isExternal: Boolean,
    onFocused: (MediaSummary) -> Unit,
    onOpen: (MediaSummary) -> Unit,
    onLongPress: (MediaSummary) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(text = title, style = LumaType.ShelfTitle)
        LazyRow(
            modifier = Modifier.focusProperties { canFocus = false },
            contentPadding = PaddingValues(top = 6.dp, bottom = 6.dp, start = 4.dp, end = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(LumaDimens.CardGap),
        ) {
            itemsIndexed(items, key = { idx, item -> "sr-${item.ratingKey ?: item.external?.id ?: item.title}-$idx" }) { _, item ->
                if (isExternal) {
                    val available = item.ratingKey != null
                    LumaPosterCard(
                        title = item.title,
                        subtitle = item.year?.toString(),
                        posterUrl = item.posterUrl ?: item.thumbUrl,
                        imageLoader = imageLoader,
                        showCaption = true,
                        statusPill = if (available) "Available" else "Request",
                        statusColor = if (available) LumaColors.Positive else LumaColors.Gold,
                        onClick = { onOpen(item) },
                        onFocused = { onFocused(item) },
                        onLongPress = { onLongPress(item) },
                    )
                } else {
                    LumaMediaPoster(
                        item = item,
                        imageLoader = imageLoader,
                        showCaption = true,
                        onClick = { onOpen(item) },
                        onFocused = { onFocused(item) },
                        onLongPress = { onLongPress(item) },
                    )
                }
            }
        }
    }
}

@Composable
private fun SearchKeyTile(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(if (focused) LumaColors.White else Color(0x1EFFFFFF))
            .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = LumaType.NavLabel.copy(
                color = if (focused) LumaColors.InkOnWhite else LumaColors.White,
                fontWeight = if (focused) FontWeight.Bold else FontWeight.Medium,
                fontSize = 13.sp,
            ),
        )
    }
}

@Composable
private fun SearchKeyIconTile(
    iconRes: Int,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(if (focused) LumaColors.White else Color(0x1EFFFFFF))
            .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = painterResource(iconRes),
            contentDescription = contentDescription,
            tint = if (focused) LumaColors.InkOnWhite else LumaColors.White,
            modifier = Modifier.size(15.dp),
        )
    }
}
