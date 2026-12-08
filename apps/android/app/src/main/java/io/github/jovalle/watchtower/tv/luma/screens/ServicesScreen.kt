package io.github.jovalle.watchtower.tv.luma.screens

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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil3.ImageLoader
import io.github.jovalle.watchtower.tv.R
import io.github.jovalle.watchtower.tv.api.ExternalId
import io.github.jovalle.watchtower.tv.api.IssueDetail
import io.github.jovalle.watchtower.tv.api.IssueSummary
import io.github.jovalle.watchtower.tv.api.MediaSummary
import io.github.jovalle.watchtower.tv.api.NotificationItem
import io.github.jovalle.watchtower.tv.api.RequestSummary
import io.github.jovalle.watchtower.tv.api.SessionSnapshot
import io.github.jovalle.watchtower.tv.api.UpdateIssueBody
import io.github.jovalle.watchtower.tv.api.WatchtowerApi
import io.github.jovalle.watchtower.tv.luma.components.LumaClockPill
import io.github.jovalle.watchtower.tv.luma.components.LumaFilterPill
import io.github.jovalle.watchtower.tv.luma.components.LumaFloatingSheet
import io.github.jovalle.watchtower.tv.luma.components.LumaPosterCard
import io.github.jovalle.watchtower.tv.luma.components.LumaSheetRow
import io.github.jovalle.watchtower.tv.luma.components.LumaTopTabs
import io.github.jovalle.watchtower.tv.luma.components.LumaSpinner
import io.github.jovalle.watchtower.tv.luma.components.LumaDivider
import io.github.jovalle.watchtower.tv.luma.theme.LumaAmbientCanvas
import io.github.jovalle.watchtower.tv.luma.theme.LumaColors
import io.github.jovalle.watchtower.tv.luma.theme.LumaDimens
import io.github.jovalle.watchtower.tv.luma.theme.LumaType
import kotlinx.coroutines.launch

/**
 * Requests Inbox using exact Plex 6-column poster item cards + floating pure-black detail sheet.
 */
@Composable
fun LumaRequestsScreen(
    session: SessionSnapshot,
    api: WatchtowerApi,
    imageLoader: ImageLoader?,
    onOpenMedia: (MediaSummary) -> Unit,
    onToast: (String) -> Unit,
    onOpenSidebar: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val filters = remember {
        listOf(
            "all" to "All",
            "pending" to "Pending",
            "processing" to "Processing",
            "available" to "Available",
            "failed" to "Failed",
        )
    }
    var filterIdx by remember { mutableIntStateOf(0) }
    var items by remember { mutableStateOf<List<RequestSummary>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var selectedRequest by remember { mutableStateOf<RequestSummary?>(null) }

    LaunchedEffect(filterIdx) {
        loading = true
        runCatching { api.requestInbox(session, page = 1, filter = filters[filterIdx].first) }
            .onSuccess { items = it.items }
        loading = false
    }

    LumaAmbientCanvas(colors = null) {
        Column(modifier = Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(LumaDimens.TopBarHeight)
                    .padding(start = LumaDimens.SafeStart, end = LumaDimens.SafeEnd),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Requests", style = LumaType.ScreenTitle)
                    LumaTopTabs(
                        tabs = filters.map { it.second },
                        selectedIndex = filterIdx,
                        onSelect = { filterIdx = it },
                        onLeftEdge = onOpenSidebar,
                    )
                }
                LumaClockPill()
            }

            when {
                loading && items.isEmpty() -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        LumaSpinner(color = LumaColors.Gold, strokeWidth = 2.5.dp)
                    }
                }
                items.isEmpty() -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("No requests here", style = LumaType.ShelfTitle)
                    }
                }
                else -> {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(6),
                        modifier = Modifier.fillMaxSize().focusProperties { canFocus = false },
                        contentPadding = PaddingValues(
                            start = LumaDimens.SafeStart,
                            end = LumaDimens.SafeEnd,
                            top = 10.dp,
                            bottom = 36.dp,
                        ),
                        horizontalArrangement = Arrangement.spacedBy(LumaDimens.CardGap),
                        verticalArrangement = Arrangement.spacedBy(18.dp),
                    ) {
                        itemsIndexed(items, key = { _, req -> req.id }) { idx, req ->
                            val (statusLabel, statusColor) = requestStatusStyle(req.status, req.is4k)
                            LumaPosterCard(
                                title = req.title,
                                subtitle = if (req.is4k) "4K UHD" else if (req.type.equals("tv", ignoreCase = true)) "TV" else "Movie",
                                posterUrl = req.posterUrl,
                                imageLoader = imageLoader,
                                statusPill = statusLabel,
                                statusColor = statusColor,
                                onClick = { selectedRequest = req },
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

        selectedRequest?.let { req ->
            val (statusLabel, statusColor) = requestStatusStyle(req.status, req.is4k)
            LumaFloatingSheet(
                title = req.title,
                subtitle = if (req.type.equals("tv", ignoreCase = true)) "TV Series" else "Movie",
                badges = buildList {
                    add(statusLabel to statusColor)
                    if (req.is4k) add("4K UHD" to LumaColors.Gold)
                },
                onDismiss = { selectedRequest = null },
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    LumaSheetRow(
                        label = if (req.ratingKey != null) "Open in Library" else "View Title Details",
                        iconRes = R.drawable.symbol_play,
                        onClick = {
                            selectedRequest = null
                            onOpenMedia(
                                MediaSummary(
                                    ratingKey = req.ratingKey,
                                    type = if (req.type == "movie") "movie" else "show",
                                    title = req.title,
                                    year = null,
                                    posterUrl = req.posterUrl,
                                    backdropUrl = null,
                                    thumbUrl = req.posterUrl,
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
                                    external = ExternalId("tmdb", req.tmdbId.toString(), req.type),
                                ),
                            )
                        },
                    )
                    if (req.status.lowercase() in setOf("pending", "approved", "processing")) {
                        LumaSheetRow(
                            label = "Cancel Request",
                            iconRes = R.drawable.symbol_close,
                            onClick = {
                                scope.launch {
                                    runCatching { api.cancelRequest(session, req.id) }
                                        .onSuccess {
                                            items = items.filterNot { it.id == req.id }
                                            selectedRequest = null
                                            onToast("Request cancelled")
                                        }
                                        .onFailure { onToast("Couldn't cancel request") }
                                }
                            },
                        )
                    }
                }
            }
        }
    }
}

/**
 * Issues Inbox using exact Plex 6-column poster item cards + floating Issue Detail sheet with comments & Resolve/Reopen.
 */
@Composable
fun LumaIssuesScreen(
    session: SessionSnapshot,
    api: WatchtowerApi,
    imageLoader: ImageLoader?,
    onOpenMedia: (MediaSummary) -> Unit,
    onToast: (String) -> Unit,
    onOpenSidebar: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val filters = remember { listOf("all" to "All", "open" to "Open", "resolved" to "Resolved") }
    var filterIdx by remember { mutableIntStateOf(0) }
    var items by remember { mutableStateOf<List<IssueSummary>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var selectedSummary by remember { mutableStateOf<IssueSummary?>(null) }
    var detail by remember { mutableStateOf<IssueDetail?>(null) }

    LaunchedEffect(filterIdx) {
        loading = true
        runCatching { api.issues(session, page = 1, filter = filters[filterIdx].first) }
            .onSuccess { items = it.items }
        loading = false
    }

    LaunchedEffect(selectedSummary?.id) {
        val id = selectedSummary?.id ?: return@LaunchedEffect
        detail = null
        runCatching { api.issueDetail(session, id) }.onSuccess { detail = it }
    }

    LumaAmbientCanvas(colors = null) {
        Column(modifier = Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(LumaDimens.TopBarHeight)
                    .padding(start = LumaDimens.SafeStart, end = LumaDimens.SafeEnd),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Issues", style = LumaType.ScreenTitle)
                    LumaTopTabs(
                        tabs = filters.map { it.second },
                        selectedIndex = filterIdx,
                        onSelect = { filterIdx = it },
                        onLeftEdge = onOpenSidebar,
                    )
                }
                LumaClockPill()
            }

            when {
                loading && items.isEmpty() -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        LumaSpinner(color = LumaColors.Gold, strokeWidth = 2.5.dp)
                    }
                }
                items.isEmpty() -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("No issues reported", style = LumaType.ShelfTitle)
                    }
                }
                else -> {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(6),
                        modifier = Modifier.fillMaxSize().focusProperties { canFocus = false },
                        contentPadding = PaddingValues(
                            start = LumaDimens.SafeStart,
                            end = LumaDimens.SafeEnd,
                            top = 10.dp,
                            bottom = 36.dp,
                        ),
                        horizontalArrangement = Arrangement.spacedBy(LumaDimens.CardGap),
                        verticalArrangement = Arrangement.spacedBy(18.dp),
                    ) {
                        itemsIndexed(items, key = { _, issue -> issue.id }) { idx, issue ->
                            val isResolved = issue.status.equals("resolved", ignoreCase = true)
                            LumaPosterCard(
                                title = issue.title,
                                subtitle = issueTypeLabel(issue.issueType),
                                posterUrl = issue.posterUrl,
                                imageLoader = imageLoader,
                                statusPill = if (isResolved) "Resolved" else "Open",
                                statusColor = if (isResolved) LumaColors.Positive else LumaColors.Danger,
                                onClick = { selectedSummary = issue },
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

        selectedSummary?.let { summary ->
            val current = detail
            val isResolved = (current?.status ?: summary.status).equals("resolved", ignoreCase = true)
            LumaFloatingSheet(
                title = summary.title,
                subtitle = issueTypeLabel(summary.issueType),
                badges = listOf((if (isResolved) "Resolved" else "Open") to (if (isResolved) LumaColors.Positive else LumaColors.Danger)),
                width = 360.dp,
                onDismiss = { selectedSummary = null },
            ) {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = current?.message ?: summary.message,
                        style = LumaType.Body,
                    )
                    if (!current?.comments.isNullOrEmpty()) {
                        LumaDivider(color = LumaColors.BorderHairline)
                        Text("Comments", style = LumaType.NavLabel.copy(fontWeight = FontWeight.Bold))
                        current!!.comments.forEach { c ->
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(c.author ?: "Member", style = LumaType.Micro.copy(color = LumaColors.Gold))
                                Text(c.message, style = LumaType.Meta.copy(color = LumaColors.TextPrimary))
                            }
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    if (summary.ratingKey != null) {
                        LumaSheetRow(
                            label = "Open Title",
                            iconRes = R.drawable.symbol_play,
                            onClick = {
                                selectedSummary = null
                                onOpenMedia(
                                    MediaSummary(
                                        ratingKey = summary.ratingKey,
                                        type = if (summary.type == "movie") "movie" else "show",
                                        title = summary.title,
                                        year = null,
                                        posterUrl = summary.posterUrl,
                                        backdropUrl = null,
                                        thumbUrl = summary.posterUrl,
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
                                        external = ExternalId("tmdb", summary.tmdbId.toString(), summary.type),
                                    ),
                                )
                            },
                        )
                    }
                    LumaSheetRow(
                        label = if (isResolved) "Reopen Issue" else "Resolve Issue",
                        iconRes = R.drawable.symbol_check,
                        onClick = {
                            scope.launch {
                                val action = if (isResolved) "reopen" else "resolve"
                                runCatching { api.updateIssue(session, summary.id, UpdateIssueBody(action = action)) }
                                    .onSuccess { updated ->
                                        detail = updated
                                        items = items.map { if (it.id == summary.id) it.copy(status = updated.status) else it }
                                        onToast(if (isResolved) "Issue Reopened" else "Issue Resolved")
                                    }
                                    .onFailure { onToast("Couldn't update issue") }
                            }
                        },
                    )
                    LumaSheetRow(
                        label = "Post Quick Comment: Still Happening",
                        iconRes = R.drawable.symbol_send,
                        onClick = {
                            scope.launch {
                                runCatching {
                                    api.updateIssue(session, summary.id, UpdateIssueBody(action = "comment", message = "Still experiencing this playback issue on TV."))
                                }.onSuccess { updated ->
                                    detail = updated
                                    onToast("Comment added")
                                }
                            }
                        },
                    )
                }
            }
        }
    }
}

/**
 * Notifications Center rendered as clean 6-column poster cards (`Mark All Read` pill + 1-click open title).
 */
@Composable
fun LumaNotificationsScreen(
    items: List<NotificationItem>,
    loading: Boolean,
    imageLoader: ImageLoader?,
    onMarkAllRead: () -> Unit,
    onOpenNotification: (NotificationItem) -> Unit,
    onOpenSidebar: () -> Unit,
) {
    // Deduplicate client-side too, showing only the latest state per media title.
    val latestItems = remember(items) {
        val seen = HashSet<String>()
        items.sortedByDescending { it.createdAtMs }.filter { n ->
            val key = n.ratingKey?.let { "rk:$it" }
                ?: if (n.type != null && n.tmdbId != null) "tmdb:${n.type}:${n.tmdbId}" else "t:${n.title.trim().lowercase()}"
            seen.add(key)
        }
    }

    LumaAmbientCanvas(colors = null) {
        Column(modifier = Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(LumaDimens.TopBarHeight)
                    .padding(start = LumaDimens.SafeStart, end = LumaDimens.SafeEnd),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Notifications", style = LumaType.ScreenTitle)
                    if (latestItems.any { !it.read }) {
                        LumaFilterPill(
                            label = "Mark All Read",
                            iconRes = R.drawable.symbol_check,
                            modifier = Modifier.onPreviewKeyEvent { ev ->
                                if (ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionLeft) {
                                    onOpenSidebar()
                                    true
                                } else {
                                    false
                                }
                            },
                            onClick = onMarkAllRead,
                        )
                    }
                }
                LumaClockPill()
            }

            when {
                loading && latestItems.isEmpty() -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        LumaSpinner(color = LumaColors.Gold, strokeWidth = 2.5.dp)
                    }
                }
                latestItems.isEmpty() -> {
                    Column(
                        modifier = Modifier.fillMaxSize(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Text("No notifications yet", style = LumaType.ShelfTitle)
                        Spacer(Modifier.height(6.dp))
                        Text("Updates when requested movies and shows arrive appear here.", style = LumaType.Meta)
                    }
                }
                else -> {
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
                        itemsIndexed(latestItems, key = { _, n -> n.id }) { idx, notif ->
                            val stateLower = notif.state.lowercase()
                            val (symbolRes, symbolColor, subtitleLabel) = when {
                                "available" in stateLower && "partial" !in stateLower -> Triple(R.drawable.symbol_check, LumaColors.Positive, "Ready")
                                "partial" in stateLower -> Triple(R.drawable.symbol_refresh, LumaColors.Gold, "Partially available")
                                "process" in stateLower || "approv" in stateLower -> Triple(R.drawable.symbol_refresh, LumaColors.Info, "Processing")
                                "declin" in stateLower || "fail" in stateLower || "block" in stateLower -> Triple(R.drawable.symbol_close, LumaColors.Danger, notif.state.replaceFirstChar { it.uppercase() })
                                else -> Triple(R.drawable.symbol_requests, LumaColors.Warning, notif.state.replaceFirstChar { it.uppercase() })
                            }
                            LumaPosterCard(
                                title = notif.title,
                                subtitle = subtitleLabel,
                                posterUrl = notif.posterUrl,
                                imageLoader = imageLoader,
                                symbolBadgeRes = symbolRes,
                                symbolBadgeColor = symbolColor,
                                onClick = { onOpenNotification(notif) },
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
}

private fun requestStatusStyle(status: String, is4k: Boolean): Pair<String, Color> {
    val suffix = if (is4k) " 4K" else ""
    val s = status.lowercase()
    return when {
        "available" in s && "partial" !in s && "pending" !in s -> "Available$suffix" to LumaColors.Positive
        "partial" in s -> "Partial$suffix" to LumaColors.Gold
        "process" in s || "completed" in s -> "Processing$suffix" to LumaColors.Info
        "approv" in s && "awaiting" !in s -> "Approved$suffix" to LumaColors.Gold
        "declin" in s || "block" in s -> "Declined" to LumaColors.Danger
        "fail" in s -> "Failed" to LumaColors.Danger
        "pending" in s || "awaiting" in s -> "Pending$suffix" to LumaColors.Warning
        else -> status.replaceFirstChar { it.uppercase() } to LumaColors.TextSecondary
    }
}

private fun issueTypeLabel(type: Int): String = when (type) {
    1 -> "Video Issue"
    2 -> "Audio Issue"
    3 -> "Subtitle Issue"
    else -> "Other Issue"
}
