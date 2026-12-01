package io.github.jovalle.watchtower.tv.touch

import androidx.annotation.DrawableRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import coil3.ImageLoader
import io.github.jovalle.watchtower.tv.R
import io.github.jovalle.watchtower.tv.api.ActiveStream
import io.github.jovalle.watchtower.tv.api.ApiException
import io.github.jovalle.watchtower.tv.api.DiscoverItem
import io.github.jovalle.watchtower.tv.api.NotificationsResponse
import io.github.jovalle.watchtower.tv.api.RequestSummary
import io.github.jovalle.watchtower.tv.api.ServicePage
import io.github.jovalle.watchtower.tv.api.SessionSnapshot
import io.github.jovalle.watchtower.tv.api.WatchtowerApi
import io.github.jovalle.watchtower.tv.rooms.ActiveRoomSummary
import io.github.jovalle.watchtower.tv.rooms.RoomSnapshot
import java.text.DateFormat
import java.text.NumberFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal fun formatActivityStatus(raw: String): String = when (raw.trim().lowercase(Locale.ROOT)) {
    "available" -> "Available"
    "partially_available", "partially available" -> "Partially Available"
    "pending" -> "Pending"
    "processing" -> "Processing"
    "approved" -> "Approved"
    "declined" -> "Declined"
    "failed" -> "Failed"
    "completed" -> "Completed"
    "ready" -> "Ready"
    "added" -> "Added"
    else -> raw.trim().replace('_', ' ').replace('-', ' ')
        .split(Regex("\\s+"))
        .filter(String::isNotBlank)
        .joinToString(" ") { word ->
            word.lowercase(Locale.ROOT).replaceFirstChar { it.titlecase(Locale.ROOT) }
        }
        .ifBlank { "Update" }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TouchActivity(
    api: WatchtowerApi,
    session: SessionSnapshot,
    imageLoader: ImageLoader,
    roomsEnabled: Boolean,
    currentRoom: RoomSnapshot?,
    rooms: Result<List<ActiveRoomSummary>>?,
    roomBusy: Boolean,
    roomError: String?,
    requestsEnabled: Boolean,
    onRooms: () -> Unit,
    onJoinByCode: () -> Unit,
    onRoomsRetry: () -> Unit,
    onJoin: (String, String?) -> Unit,
    onIssues: () -> Unit,
    onOpen: (String) -> Unit,
    onExternal: (DiscoverItem) -> Unit,
    onUnreadCountChanged: (Int) -> Unit = {},
    compact: Boolean = false,
) {
    val scope = rememberCoroutineScope()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var canViewAllStreams by remember(session) { mutableStateOf(false) }
    var showAllStreams by remember(session) { mutableStateOf(false) }
    var streams by remember(session, showAllStreams) { mutableStateOf<List<ActiveStream>?>(null) }
    var streamRefreshFailed by remember(session, showAllStreams) { mutableStateOf(false) }
    var streamRefresh by remember { mutableIntStateOf(0) }
    var notifications by remember(session) { mutableStateOf<Result<NotificationsResponse>?>(null) }
    var notificationRefresh by remember { mutableIntStateOf(0) }
    var markingRead by remember { mutableStateOf(false) }
    var markReadError by remember { mutableStateOf(false) }
    var showAllNotifications by rememberSaveable { mutableStateOf(false) }
    val notificationLock = remember(session) { Mutex() }
    var requestPage by remember(session) { mutableStateOf<ServicePage<RequestSummary>?>(null) }
    var requestedPage by remember { mutableIntStateOf(1) }
    var loadingRequests by remember { mutableStateOf(false) }
    var requestFailure by remember { mutableStateOf<Throwable?>(null) }
    var requestRefresh by remember { mutableIntStateOf(0) }
    var expandedStream by rememberSaveable { mutableStateOf<String?>(null) }
    var isRefreshing by remember { mutableStateOf(false) }

    LaunchedEffect(lifecycle, session, streamRefresh, showAllStreams) {
        val all = showAllStreams
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                val result = touchResult { api.activeStreams(session, all) }
                val response = result.getOrNull()
                val denied = (result.exceptionOrNull() as? ApiException)?.status == 403
                if (response != null) canViewAllStreams = response.canViewAll
                if (all && (denied || response?.canViewAll == false)) {
                    canViewAllStreams = false
                    showAllStreams = false
                    expandedStream = null
                    return@repeatOnLifecycle
                }
                if (response != null) streams = response.items
                streamRefreshFailed = result.isFailure
                delay(5_000)
            }
        }
    }
    LaunchedEffect(lifecycle, session, notificationRefresh) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            notificationLock.withLock { notifications = touchResult { api.notifications(session) } }
        }
    }
    LaunchedEffect(lifecycle, session, requestsEnabled, requestRefresh, requestedPage) {
        if (requestsEnabled) lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            loadingRequests = true
            requestFailure = null
            try {
                touchResult { api.requestInbox(session, page = requestedPage) }
                    .onSuccess { next ->
                        requestPage = if (next.page == 1) next else next.copy(
                            items = (requestPage?.items.orEmpty() + next.items).distinctBy { it.id },
                        )
                    }
                    .onFailure { requestFailure = it }
            } finally {
                loadingRequests = false
            }
        }
    }

    val listed = rooms?.getOrNull().orEmpty().filter { it.roomId != currentRoom?.roomId }
    val roomPreview = listed.sortedByDescending { it.invited }.take(3)
    val streamRows = streams.orEmpty()
    val inbox = notifications?.getOrNull()
    val requestRows = requestPage?.items.orEmpty()
    val dates = remember { DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT) }

    LaunchedEffect(inbox?.unreadCount) {
        inbox?.unreadCount?.let(onUnreadCountChanged)
    }

    fun refreshAll() {
        if (isRefreshing) return
        isRefreshing = true
        onRoomsRetry()
        streamRefresh++
        notificationRefresh++
        if (requestsEnabled) {
            requestedPage = 1
            requestRefresh++
        }
        scope.launch {
            delay(550)
            isRefreshing = false
        }
    }

    fun openMedia(ratingKey: String?, type: String?, tmdbId: Int?, title: String, poster: String?) {
        if (ratingKey != null) onOpen(ratingKey)
        else if (type != null && tmdbId != null) {
            onExternal(DiscoverItem(tmdbId, if (type == "tv") "show" else type, title, posterUrl = poster))
        }
    }

    fun markNoticeRead(id: String) {
        scope.launch {
            notificationLock.withLock {
                touchResult { api.markNotificationsRead(session, id) }
                    .onSuccess { notifications = Result.success(it) }
            }
        }
    }

    val live: LazyListScope.() -> Unit = {
        if (roomsEnabled) {
            item("rooms-card") {
                ActivitySectionCard(
                    title = "Watch Together",
                    icon = R.drawable.symbol_group,
                    action = { TextButton(onClick = onRooms) { Text("See All Rooms") } },
                ) {
                    if (rooms == null && currentRoom == null) ActivityLoading()
                    if (rooms?.isSuccess == true && listed.isEmpty() && currentRoom == null) {
                        ActivityMessage("No invites or open rooms right now.")
                    }
                    if (rooms?.isFailure == true) ActivityMessage("Unable to load invites and open rooms.", onRoomsRetry)
                    roomError?.let { ActivityMessage(it) }
                    if (currentRoom != null) {
                        val title by produceState<String?>(null, session, currentRoom.media.ratingKey) {
                            value = touchResult { api.media(session, currentRoom.media.ratingKey).title }.getOrNull()
                        }
                        ListItem(
                            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                            headlineContent = { Text(title ?: "Current Room", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            supportingContent = { Text("You’re in this room") },
                            trailingContent = { OutlinedButton(onClick = onRooms) { Text("Return to Room") } },
                        )
                    }
                    roomPreview.forEachIndexed { index, room ->
                        if (index > 0 || currentRoom != null) {
                            HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                        }
                        ListItem(
                            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                            headlineContent = { Text(room.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            supportingContent = {
                                if (room.invited) Text("Invite from ${room.hostName}", color = MaterialTheme.colorScheme.primary)
                                else Text("Open Room · ${room.hostName}")
                            },
                            trailingContent = {
                                OutlinedButton(onClick = { onJoin(room.joinSecret, room.roomId) }, enabled = !roomBusy) { Text("Join") }
                            },
                        )
                    }
                    Box(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                        OutlinedButton(onClick = onJoinByCode) { Text("Join by Code") }
                    }
                }
            }
        }
        item("streams-card") {
            ActivitySectionCard(
                title = "Live Streams",
                icon = R.drawable.symbol_play_filled,
            ) {
                if (canViewAllStreams) {
                    FlowRow(
                        Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        listOf(false to "My Streams", true to "All Streams").forEach { (all, label) ->
                            FilterChip(
                                selected = showAllStreams == all,
                                onClick = {
                                    if (showAllStreams != all) {
                                        showAllStreams = all
                                        expandedStream = null
                                    }
                                },
                                label = { Text(label) },
                            )
                        }
                    }
                }
                when {
                    streamRefreshFailed -> ActivityMessage(
                        if (streamRows.isEmpty()) "Unable to load live streams."
                        else "Unable to refresh live streams. Showing the last update.",
                        { streamRefresh++ },
                    )
                    streams == null -> ActivityLoading()
                    streamRows.isEmpty() -> ActivityMessage(
                        if (showAllStreams) "There are no active streams on this server." else "You don’t have any active streams.",
                    )
                }
                streamRows.forEachIndexed { index, stream ->
                    if (index > 0) {
                        HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                    }
                    val expanded = expandedStream == stream.id
                    StreamRow(stream, expanded) { expandedStream = if (expanded) null else stream.id }
                }
            }
        }
    }

    val updates: LazyListScope.() -> Unit = {
        if (requestsEnabled) {
            item("issues-link") {
                Surface(
                    onClick = onIssues,
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                ) {
                    ListItem(
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        headlineContent = { Text("Issues", style = MaterialTheme.typography.titleMedium) },
                        leadingContent = {
                            Icon(
                                painterResource(R.drawable.symbol_issues),
                                contentDescription = null,
                                modifier = Modifier.size(20.dp),
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        },
                        trailingContent = { Icon(painterResource(R.drawable.symbol_chevron), contentDescription = null) },
                    )
                }
            }
        }
        item("notifications-card") {
            ActivitySectionCard(
                title = "Notifications",
                icon = R.drawable.symbol_bell,
                action = {
                    if ((inbox?.unreadCount ?: 0) > 0) {
                        TextButton(enabled = !markingRead, onClick = {
                            markingRead = true
                            markReadError = false
                            scope.launch {
                                try {
                                    notificationLock.withLock {
                                        touchResult { api.markNotificationsRead(session, "all") }
                                            .onSuccess { notifications = Result.success(it) }
                                            .onFailure { markReadError = true }
                                    }
                                } finally {
                                    markingRead = false
                                }
                            }
                        }) { Text("Mark All Read") }
                    } else if (inbox != null && inbox.error == null) {
                        TextButton(onClick = { notificationRefresh++ }) { Text("Refresh") }
                    }
                },
            ) {
                when {
                    notifications == null -> ActivityLoading()
                    notifications?.isFailure == true -> ActivityMessage("Unable to load notifications.", { notificationRefresh++ })
                    inbox?.error != null -> ActivityMessage(inbox.error, { notificationRefresh++ })
                    inbox?.items.isNullOrEmpty() -> ActivityMessage("You don’t have any notifications.")
                }
                if (markReadError) ActivityMessage("Unable to mark notifications as read. Try again.")
                val notices = inbox?.items.orEmpty()
                val visible = if (showAllNotifications) notices else notices.take(4)
                visible.forEachIndexed { index, notice ->
                    if (index > 0) {
                        HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                    }
                    val canOpen = notice.ratingKey != null || (notice.type != null && notice.tmdbId != null)
                    val clickable = canOpen || !notice.read
                    ListItem(
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        headlineContent = {
                            Text(notice.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        },
                        supportingContent = {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.padding(top = 4.dp),
                            ) {
                                ActivityStatusPill(notice.state)
                                Text(
                                    dates.format(Date(notice.createdAtMs)),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        },
                        leadingContent = {
                            TouchArtwork(notice.posterUrl, imageLoader, Modifier.size(38.dp, 54.dp).clip(RoundedCornerShape(6.dp)))
                        },
                        trailingContent = if (!notice.read) ({
                            Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primaryContainer) {
                                Text(
                                    "New",
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }) else null,
                        modifier = if (clickable) Modifier.clickable(role = Role.Button) {
                            if (!notice.read) markNoticeRead(notice.id)
                            if (canOpen) openMedia(notice.ratingKey, notice.type, notice.tmdbId, notice.title, notice.posterUrl)
                        } else Modifier,
                    )
                }
                if (notices.size > 4) {
                    Box(Modifier.padding(horizontal = 8.dp, vertical = 4.dp)) {
                        TextButton(onClick = { showAllNotifications = !showAllNotifications }) {
                            Text(if (showAllNotifications) "Show Fewer Notifications" else "See All Notifications (${notices.size})")
                        }
                    }
                }
            }
        }
        if (requestsEnabled) {
            item("requests-card") {
                ActivitySectionCard(
                    title = "Request Updates",
                    icon = R.drawable.symbol_requests,
                    action = {
                        TextButton(enabled = !loadingRequests, onClick = {
                            requestedPage = 1
                            requestRefresh++
                        }) { Text("Refresh") }
                    },
                ) {
                    val failure = requestFailure
                    when {
                        failure is ApiException && failure.code == "requests_not_linked" ->
                            ActivityMessage("This profile isn’t linked to Seerr.")
                        failure != null && requestedPage == 1 -> ActivityMessage("Unable to load request updates.")
                        requestPage == null -> ActivityLoading()
                        requestRows.isEmpty() && !loadingRequests -> ActivityMessage("You don’t have any requests.")
                    }
                    requestRows.forEachIndexed { index, request ->
                        if (index > 0) {
                            HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                        }
                        ListItem(
                            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                            headlineContent = { Text(request.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            supportingContent = {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier.padding(top = 4.dp),
                                ) {
                                    ActivityStatusPill(request.status)
                                    if (request.is4k) {
                                        Surface(shape = CircleShape, color = MaterialTheme.colorScheme.surfaceContainerHighest) {
                                            Text(
                                                "4K",
                                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                                style = MaterialTheme.typography.labelSmall,
                                            )
                                        }
                                    }
                                }
                            },
                            leadingContent = {
                                TouchArtwork(request.posterUrl, imageLoader, Modifier.size(38.dp, 54.dp).clip(RoundedCornerShape(6.dp)))
                            },
                            modifier = Modifier.clickable(role = Role.Button) {
                                openMedia(request.ratingKey, request.type, request.tmdbId, request.title, request.posterUrl)
                            },
                        )
                    }
                    val page = requestPage
                    if (page != null && page.page < page.pages) {
                        if (requestedPage > 1 && requestFailure != null) ActivityMessage("Unable to load more request updates.")
                        Box(Modifier.padding(horizontal = 8.dp, vertical = 4.dp)) {
                            TextButton(
                                enabled = !loadingRequests,
                                onClick = {
                                    requestedPage = page.page + 1
                                    requestRefresh++
                                },
                            ) { Text(if (loadingRequests && requestedPage > 1) "Loading…" else "Load More") }
                        }
                    }
                }
            }
        }
    }

    val stackedScroll = rememberLazyListState()
    val padding = PaddingValues(horizontal = 16.dp, vertical = 14.dp)
    PullToRefreshBox(
        isRefreshing = isRefreshing,
        onRefresh = ::refreshAll,
        modifier = Modifier.fillMaxSize(),
    ) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            if (compact && maxWidth >= 660.dp) {
                Row(Modifier.fillMaxSize()) {
                    LazyColumn(
                        Modifier.weight(1f).fillMaxHeight(),
                        contentPadding = padding,
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                        content = live,
                    )
                    VerticalDivider(Modifier.padding(vertical = 12.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                    LazyColumn(
                        Modifier.weight(1f).fillMaxHeight(),
                        contentPadding = padding,
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                        content = updates,
                    )
                }
            } else {
                LazyColumn(
                    Modifier.fillMaxSize(),
                    state = stackedScroll,
                    contentPadding = padding,
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    live()
                    updates()
                }
            }
        }
    }
}

@Composable
private fun ActivitySectionCard(
    title: String,
    @DrawableRes icon: Int,
    action: @Composable () -> Unit = {},
    content: @Composable () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
            Row(
                Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    painterResource(icon),
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                    tint = MaterialTheme.colorScheme.primary,
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    title,
                    Modifier.weight(1f).semantics { heading() },
                    style = MaterialTheme.typography.titleMedium,
                )
                action()
            }
            content()
        }
    }
}

@Composable
internal fun ActivityStatusPill(raw: String) {
    val label = formatActivityStatus(raw)
    val normalized = raw.trim().lowercase(Locale.ROOT)
    val container = when (normalized) {
        "available", "completed", "ready", "added", "resolved" -> Color(0xFF143524)
        "declined", "failed" -> MaterialTheme.colorScheme.errorContainer
        "pending", "processing", "approved", "partially_available", "open" -> MaterialTheme.colorScheme.primaryContainer
        else -> MaterialTheme.colorScheme.surfaceContainerHighest
    }
    val content = when (normalized) {
        "available", "completed", "ready", "added", "resolved" -> Color(0xFF6EE7B7)
        "declined", "failed" -> MaterialTheme.colorScheme.onErrorContainer
        "pending", "processing", "approved", "partially_available", "open" -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Surface(shape = CircleShape, color = container) {
        Text(
            label,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
            style = MaterialTheme.typography.labelSmall,
            color = content,
        )
    }
}

@Composable
private fun ActivityMessage(message: String, onRetry: (() -> Unit)? = null) {
    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text(message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (onRetry != null) TextButton(onClick = onRetry) { Text("Try Again") }
    }
}

@Composable
private fun ActivityLoading() {
    CircularProgressIndicator(Modifier.padding(horizontal = 16.dp, vertical = 10.dp).size(20.dp), strokeWidth = 2.dp)
}

@Composable
private fun StreamRow(stream: ActiveStream, expanded: Boolean, onToggle: () -> Unit) {
    val state = stream.state?.replaceFirstChar { it.titlecase() } ?: "Active"
    val decisions = listOfNotNull(stream.decision, stream.videoDecision, stream.audioDecision, stream.subtitleDecision)
    val method = when {
        decisions.any { it == "transcode" || it == "burn" } -> "Transcoding"
        decisions.any { it == "copy" || it == "directstream" } -> "Direct Stream"
        "directplay" in decisions -> "Direct Play"
        else -> null
    }
    ListItem(
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        headlineContent = { Text(stream.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        supportingContent = {
            Text(listOfNotNull(stream.viewer, state, stream.player, method, stream.height?.let { "${it}p" }).joinToString(" · "))
        },
        trailingContent = { Icon(painterResource(R.drawable.symbol_chevron), null, Modifier.size(18.dp).rotate(if (expanded) 90f else 0f)) },
        modifier = Modifier.clickable(role = Role.Button, onClick = onToggle)
            .semantics { stateDescription = if (expanded) "Expanded" else "Collapsed" },
    )
    if (!expanded) return
    val numbers = remember { NumberFormat.getNumberInstance().apply { maximumFractionDigits = 2 } }
    Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val duration = stream.durationMs
        val position = stream.positionMs
        if (position != null && duration != null && duration > 0) {
            LinearProgressIndicator(
                progress = { (position.toDouble() / duration).coerceIn(0.0, 1.0).toFloat() },
                modifier = Modifier.fillMaxWidth().height(4.dp).clip(CircleShape),
                color = MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                gapSize = 0.dp,
                drawStopIndicator = {},
            )
            StreamDetail("Playback Position", "${playbackTime(position)} / ${playbackTime(duration)}")
        }
        StreamDetail("Player", stream.product?.takeUnless { it == stream.player })
        StreamDetail("Connection", listOfNotNull(
            if (stream.relayed == true) "Relay" else when (stream.location) { "lan" -> "Local Network"; "wan" -> "Remote"; else -> null },
            stream.secure?.let { if (it) "Secure" else "Unencrypted" },
        ).joinToString(" · "))
        StreamDetail("Bandwidth", stream.bandwidthKbps?.let {
            if (it < 1_000) "${numbers.format(it)} kbps" else "${numbers.format(it / 1_000.0)} Mbps"
        })
        StreamDetail("Video", listOfNotNull(
            formatCodec(stream.sourceVideoCodec, stream.videoCodec),
            when {
                stream.sourceHeight != null && stream.height != null && stream.sourceHeight != stream.height ->
                    "${stream.sourceHeight}p → ${stream.height}p"
                else -> stream.height?.let { "${it}p" }
            },
            decisionLabel(stream.videoDecision),
        ).joinToString(" · "))
        StreamDetail("Audio", listOfNotNull(
            formatCodec(stream.sourceAudioCodec, stream.audioCodec),
            stream.audioChannels?.let { if (it == 1) "1 channel" else "$it channels" },
            decisionLabel(stream.audioDecision),
        ).joinToString(" · "))
        StreamDetail("Subtitles", decisionLabel(stream.subtitleDecision))
        StreamDetail("Delivery", listOfNotNull(stream.protocol, stream.container).joinToString(" · ") { it.uppercase(Locale.ROOT) })
        StreamDetail("Transcoder", listOfNotNull(
            stream.hardwareTranscode?.let { if (it) "Hardware Pipeline" else "Software or Mixed Pipeline" },
            stream.transcodeSpeed?.let { "${numbers.format(it)}× speed" },
            "Throttled".takeIf { stream.transcodeThrottled == true },
        ).joinToString(" · "))
    }
}

@Composable
private fun StreamDetail(label: String, value: String?) {
    if (value.isNullOrBlank()) return
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(label, Modifier.weight(0.4f), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, Modifier.weight(0.6f), style = MaterialTheme.typography.bodyMedium)
    }
}

private fun formatCodec(source: String?, output: String?): String? = when {
    source != null && output != null && !source.equals(output, ignoreCase = true) -> "$source → $output"
    else -> output ?: source
}?.uppercase(Locale.ROOT)

private fun decisionLabel(decision: String?): String? = when (decision) {
    "transcode" -> "Transcoding"
    "copy", "directstream" -> "Direct Stream"
    "directplay" -> "Direct Play"
    "burn" -> "Burned In"
    else -> null
}

private fun playbackTime(milliseconds: Long): String {
    val seconds = (milliseconds / 1_000).coerceAtLeast(0)
    return if (seconds >= 3_600) String.format(Locale.ROOT, "%d:%02d:%02d", seconds / 3_600, seconds / 60 % 60, seconds % 60)
    else String.format(Locale.ROOT, "%d:%02d", seconds / 60, seconds % 60)
}
