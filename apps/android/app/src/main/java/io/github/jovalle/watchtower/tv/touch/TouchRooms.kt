package io.github.jovalle.watchtower.tv.touch

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.BoxWithConstraintsScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import coil3.ImageLoader
import coil3.compose.AsyncImage
import io.github.jovalle.watchtower.tv.AppGraph
import io.github.jovalle.watchtower.tv.R
import io.github.jovalle.watchtower.tv.api.MediaDetail
import io.github.jovalle.watchtower.tv.api.SessionSnapshot
import io.github.jovalle.watchtower.tv.luma.screens.formatDurationShort
import io.github.jovalle.watchtower.tv.luma.theme.LumaColors
import io.github.jovalle.watchtower.tv.navigation.PlayerRoute
import io.github.jovalle.watchtower.tv.rooms.ActiveRoomSummary
import io.github.jovalle.watchtower.tv.rooms.CreateMedia
import io.github.jovalle.watchtower.tv.rooms.RoomConnectionStatus
import io.github.jovalle.watchtower.tv.rooms.RoomProtocol
import io.github.jovalle.watchtower.tv.rooms.RoomSession
import io.github.jovalle.watchtower.tv.rooms.RoomSnapshot
import io.github.jovalle.watchtower.tv.rooms.RoomUiState
import io.github.jovalle.watchtower.tv.rooms.lobbyActionLabel
import io.github.jovalle.watchtower.tv.rooms.lobbyStatusLabel
import io.github.jovalle.watchtower.tv.rooms.playbackStatus
import io.github.jovalle.watchtower.tv.rooms.roomChatUsesSidePane
import io.github.jovalle.watchtower.tv.rooms.roomInvitationUrl
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal suspend fun createTouchRoom(graph: AppGraph, detail: MediaDetail): RoomSession {
    val version = detail.versions.firstOrNull()
    val part = version?.parts?.firstOrNull()
    require(detail.playable && detail.ratingKey != null && version != null && part != null) { "No playable stream was found." }
    return graph.rooms.create(
        media = CreateMedia(detail.ratingKey, version.mediaId, part.partId),
        startPositionMs = detail.viewOffsetMs ?: 0L,
        autoAdvance = false,
        openToServer = false,
        controlMode = "everyone",
    )
}

@Composable
internal fun TouchRoomChatDock(
    open: Boolean,
    chat: @Composable (sidePane: Boolean) -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable BoxWithConstraintsScope.() -> Unit,
) {
    BoxWithConstraints(modifier.fillMaxSize().clipToBounds()) {
        val side = roomChatUsesSidePane(maxWidth.value.toInt())
        val panelWidth = if (side) (maxWidth * .28f).coerceIn(220.dp, 290.dp) else maxWidth
        val panelHeight = if (side) maxHeight else minOf(maxHeight * .48f, 380.dp)
        val reserve by animateDpAsState(
            targetValue = if (!open) 0.dp else if (side) panelWidth else panelHeight,
            animationSpec = tween(200),
            label = "Touch Room Chat Space",
        )
        val endDirection = if (LocalLayoutDirection.current == LayoutDirection.Ltr) 1 else -1
        BoxWithConstraints(
            Modifier.fillMaxSize().padding(end = if (side) reserve else 0.dp, bottom = if (side) 0.dp else reserve),
            content = content,
        )
        AnimatedVisibility(
            visible = open,
            modifier = Modifier.align(Alignment.BottomEnd).size(panelWidth, panelHeight),
            enter = if (side) slideInHorizontally(tween(200)) { it * endDirection } else slideInVertically(tween(200)) { it },
            exit = if (side) slideOutHorizontally(tween(200)) { it * endDirection } else slideOutVertically(tween(200)) { it },
        ) {
            chat(side)
        }
    }
}

@Composable
internal fun TouchRooms(
    graph: AppGraph,
    session: SessionSnapshot,
    room: RoomUiState,
    imageLoader: ImageLoader,
    busy: Boolean,
    error: String?,
    availableRooms: Result<List<ActiveRoomSummary>>?,
    onRoomsRetry: () -> Unit,
    openJoinByCode: Boolean,
    onJoin: (String, String?) -> Unit,
    onEnter: (PlayerRoute) -> Unit,
    onLeave: () -> Unit,
    onEnd: () -> Unit,
    onPolicy: (Boolean?, String?, Boolean?) -> Unit,
    onMessage: (String) -> Unit = {},
) {
    val snapshot = room.snapshot?.takeIf { room.isActive }
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    var showOptions by rememberSaveable(snapshot?.roomId) { mutableStateOf(false) }
    var browseRooms by rememberSaveable(snapshot?.roomId) { mutableStateOf(false) }
    var confirmEnd by rememberSaveable(snapshot?.roomId) { mutableStateOf(false) }
    var code by rememberSaveable { mutableStateOf("") }
    var copiedCode by remember { mutableStateOf(false) }
    val roomsScroll = rememberLazyListState()
    val media by produceState<MediaDetail?>(null, session.identityVersion, snapshot?.media?.ratingKey) {
        value = null
        val ratingKey = snapshot?.media?.ratingKey ?: return@produceState
        value = touchResult { graph.api.media(session, ratingKey) }.getOrNull()
    }
    LaunchedEffect(openJoinByCode, snapshot?.roomId, browseRooms) {
        if (openJoinByCode || snapshot != null) roomsScroll.scrollToItem(0)
    }
    LaunchedEffect(copiedCode) {
        if (copiedCode) {
            delay(2_000)
            copiedCode = false
        }
    }
    val joinForm: @Composable () -> Unit = {
        val valid = RoomProtocol.isRoomCode(code)
        fun submit() { if (!busy && valid) onJoin(code, null) }
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Join by Code", style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
                OutlinedTextField(
                    value = code,
                    onValueChange = { code = RoomProtocol.normalizeRoomCode(it).take(6) },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Room Code") },
                    supportingText = { Text(if (code.length == 6 && !valid) "Check the code and try again." else "Enter the six-character code from your host.") },
                    isError = code.length == 6 && !valid,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, autoCorrectEnabled = false, imeAction = ImeAction.Go),
                    keyboardActions = KeyboardActions(onGo = { submit() }),
                )
                Button(
                    onClick = ::submit,
                    enabled = !busy && valid,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) { Text(if (busy) "Joining…" else "Join Room") }
                RoomFeedback(room, error)
            }
        }
    }

    BackHandler(snapshot != null && (showOptions || browseRooms)) {
        if (showOptions) showOptions = false else browseRooms = false
    }

    TouchRoomChatDock(
        open = snapshot != null && room.chatOpen && !browseRooms,
        modifier = Modifier.imePadding(),
        chat = { TouchChat(graph, room, onClose = { graph.rooms.setChatOpen(false) }) },
    ) {
        val compactHeight = maxHeight < 430.dp
        val showStage = snapshot != null && !browseRooms
        if (snapshot != null && showOptions) {
            LazyColumn(
                Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(onClick = { showOptions = false }, contentPadding = PaddingValues(horizontal = 4.dp)) {
                            Icon(painterResource(R.drawable.symbol_back), null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Back to Lobby")
                        }
                        Text("Room Options", style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
                    }
                }
                if (room.isHost) item {
                    Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainerLow) {
                        Column {
                            val mode = snapshot.policy.controlMode ?: "everyone"
                            RoomOption("Host Only", "Only the host can play, pause, or seek.", mode == "host_only", !busy) {
                                onPolicy(null, if (it) "host_only" else "everyone", null)
                            }
                            HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                            RoomOption("Open to Server", "Eligible users can find the room without an invite.", snapshot.openToServer, !busy) {
                                onPolicy(null, null, it)
                            }
                            HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                            RoomOption("Auto-Advance Episodes", "Start the next episode for everyone.", snapshot.policy.autoAdvance, !busy) {
                                onPolicy(it, null, null)
                            }
                        }
                    }
                }
                item {
                    Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainerLow) {
                        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            RoomFeedback(room, error)
                            OutlinedButton(
                                onClick = {
                                    showOptions = false
                                    browseRooms = true
                                },
                                modifier = Modifier.fillMaxWidth(),
                            ) { Text("Browse Other Rooms") }
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                TextButton(onClick = onLeave, enabled = !busy) { Text("Leave Room") }
                                if (room.isHost) TextButton(onClick = { confirmEnd = true }, enabled = !busy) {
                                    Text("End Room for Everyone", color = MaterialTheme.colorScheme.error)
                                }
                            }
                        }
                    }
                }
            }
        } else {
            Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                LazyColumn(
                    state = roomsScroll,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentPadding = PaddingValues(vertical = if (snapshot != null && !browseRooms) 0.dp else 14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (browseRooms) item(key = "back-to-lobby") {
                        TextButton(onClick = { browseRooms = false }, modifier = Modifier.padding(horizontal = 12.dp)) {
                            Icon(painterResource(R.drawable.symbol_back), null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Back to Lobby")
                        }
                    }
                    if (!showStage && openJoinByCode) item(key = "join") {
                        Box(Modifier.padding(horizontal = 16.dp)) { joinForm() }
                    }
                    if (showStage) {
                        item(key = "stage") {
                            TouchRoomHero(media, imageLoader, compactHeight)
                        }
                        item(key = "participants") {
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                            ) {
                                Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                                    TouchParticipants(snapshot, imageLoader)
                                }
                            }
                        }
                        item(key = "room-tools") {
                            Column(
                                Modifier.padding(horizontal = 16.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                val invite = room.invitation
                                invite?.shortCode?.let { shortCode ->
                                    val formatted = RoomProtocol.formatRoomCode(shortCode)
                                    Surface(
                                        shape = RoundedCornerShape(14.dp),
                                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(14.dp))
                                            .clickable(role = Role.Button, onClickLabel = "Copy Room Code") {
                                                val clipboard = context.getSystemService(ClipboardManager::class.java)
                                                clipboard?.setPrimaryClip(ClipData.newPlainText("Room Code", shortCode))
                                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                copiedCode = true
                                                onMessage("Room code copied.")
                                            },
                                    ) {
                                        Row(
                                            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Column {
                                                Text("Room Code", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                                Text(
                                                    formatted,
                                                    style = MaterialTheme.typography.headlineSmall,
                                                    color = MaterialTheme.colorScheme.primary,
                                                    fontWeight = FontWeight.SemiBold,
                                                )
                                            }
                                            Text(
                                                if (copiedCode) "Copied" else "Tap to Copy",
                                                style = MaterialTheme.typography.labelLarge,
                                                color = if (copiedCode) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    }
                                }
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedButton(onClick = { graph.rooms.setChatOpen(!room.chatOpen) }) {
                                        Icon(painterResource(R.drawable.symbol_chat), null, Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text(when {
                                            room.chatOpen -> "Hide Room Chat"
                                            room.unreadChatCount > 0 -> "Room Chat (${room.unreadChatCount})"
                                            else -> "Room Chat"
                                        })
                                    }
                                    if (invite != null) OutlinedButton(onClick = {
                                        val link = invite.shortCode?.let { session.resolve("/join/$it").toString() }
                                            ?: roomInvitationUrl(session.baseUrl, invite.secret)
                                        val intent = Intent(Intent.ACTION_SEND).apply {
                                            type = "text/plain"
                                            putExtra(Intent.EXTRA_TEXT, link)
                                        }
                                        context.startActivity(Intent.createChooser(intent, "Share Invite"))
                                    }) { Text("Share Invite") }
                                    OutlinedButton(onClick = { showOptions = true }) { Text("Room Options") }
                                }
                                RoomFeedback(room, error)
                            }
                        }
                    }
                    if (!showStage) item(key = "available-rooms") {
                        Box(Modifier.padding(horizontal = 16.dp)) {
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(Modifier.padding(bottom = 12.dp)) {
                                    Row(
                                        Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                    ) {
                                        Text("Available Rooms", style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
                                        TextButton(onClick = onRoomsRetry) { Text("Refresh") }
                                    }
                                    TouchLoaded(availableRooms, onRetry = onRoomsRetry) { listed ->
                                        val available = listed.filter { it.roomId != snapshot?.roomId }
                                        Column {
                                            if (available.isEmpty()) {
                                                Text(
                                                    "No invites or open rooms. Open a title to start a room.",
                                                    Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                            }
                                            listOf("Invites" to true, "Open Rooms" to false).forEach { (label, invited) ->
                                                val rooms = available.filter { it.invited == invited }
                                                if (rooms.isNotEmpty()) {
                                                    Text(
                                                        label,
                                                        Modifier.padding(start = 16.dp, top = 8.dp, bottom = 2.dp),
                                                        style = MaterialTheme.typography.labelLarge,
                                                        color = MaterialTheme.colorScheme.primary,
                                                    )
                                                    rooms.forEachIndexed { index, active ->
                                                        if (index > 0) {
                                                            HorizontalDivider(
                                                                Modifier.padding(horizontal = 16.dp),
                                                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
                                                            )
                                                        }
                                                        ListItem(
                                                            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                                                            headlineContent = { Text(active.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                                            supportingContent = { Text("Hosted by ${active.hostName}") },
                                                            trailingContent = {
                                                                OutlinedButton(onClick = { onJoin(active.joinSecret, active.roomId) }, enabled = !busy) { Text("Join") }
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
                    if (!showStage && !openJoinByCode) item(key = "join") {
                        Box(Modifier.padding(horizontal = 16.dp)) { joinForm() }
                    }
                }

                if (showStage) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                    Column(
                        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerLowest).padding(horizontal = 16.dp, vertical = 12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Button(
                            onClick = { onEnter(PlayerRoute(snapshot.media.ratingKey, snapshot.media.mediaId, roomId = snapshot.roomId)) },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                            enabled = !busy && room.status == RoomConnectionStatus.CONNECTED,
                        ) {
                            Icon(painterResource(R.drawable.symbol_play_filled), null, Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(room.lobbyActionLabel)
                        }
                        if (snapshot.phase == "lobby" && !room.isHost && !compactHeight) {
                            Text("The host will start playback.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }

    if (confirmEnd) AlertDialog(
        onDismissRequest = { confirmEnd = false },
        title = { Text("End Room for Everyone?") },
        text = { Text("Everyone will leave the room and shared playback will stop.") },
        confirmButton = { TextButton(onClick = { confirmEnd = false; onEnd() }) { Text("End Room for Everyone") } },
        dismissButton = { TextButton(onClick = { confirmEnd = false }) { Text("Keep Room") } },
    )
}

@Composable
private fun RoomOption(title: String, description: String, checked: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
    ListItem(
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.toggleable(checked, enabled = enabled, role = Role.Switch, onValueChange = onChange),
        headlineContent = { Text(title) },
        supportingContent = { Text(description) },
        trailingContent = { Switch(checked, onCheckedChange = null, enabled = enabled) },
    )
}

@Composable
private fun TouchRoomHero(media: MediaDetail?, imageLoader: ImageLoader, compact: Boolean) {
    val bg = MaterialTheme.colorScheme.background
    Box(Modifier.fillMaxWidth().height(if (compact) 170.dp else 236.dp)) {
        val artwork = media?.backdropUrl ?: media?.thumbUrl
        if (artwork != null) {
            AsyncImage(
                model = artwork,
                imageLoader = imageLoader,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            Box(Modifier.matchParentSize().background(Brush.verticalGradient(
                0.2f to Color.Black.copy(alpha = 0.14f),
                0.62f to bg.copy(alpha = 0.72f),
                1f to bg,
            )))
        }
        Column(
            Modifier.align(Alignment.BottomStart).padding(horizontal = 20.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                media?.title ?: "Watch Together Session",
                style = (if (compact) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.headlineLarge)
                    .copy(fontWeight = FontWeight.Bold),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            val metadata = listOfNotNull(
                media?.showTitle,
                media?.year?.toString(),
                media?.durationMs?.takeIf { it > 0 }?.let(::formatDurationShort),
            )
            if (metadata.isNotEmpty()) Text(
                metadata.joinToString(" · "),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun TouchParticipants(snapshot: RoomSnapshot, imageLoader: ImageLoader) {
    snapshot.participants.forEachIndexed { index, participant ->
        if (index > 0) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
        }
        Row(
            Modifier.fillMaxWidth().padding(vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TouchAvatar(participant.displayName, null, imageLoader, Modifier.size(34.dp))
            val name = if (participant.participantId == snapshot.hostParticipantId) "${participant.displayName} · Host" else participant.displayName
            val status = participant.lobbyStatusLabel
            Text(name, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                status,
                style = MaterialTheme.typography.bodySmall,
                color = if (status == "Ready") LumaColors.Positive else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun RoomFeedback(room: RoomUiState, message: String? = null) {
    val status = when (room.status) {
        RoomConnectionStatus.CONNECTING -> "Connecting to Room…"
        RoomConnectionStatus.RECONNECTING -> "Reconnecting to Room…"
        else -> null
    }
    status?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    room.playbackStatus(LocalContext.current).forEach {
        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    (message ?: room.message)?.let {
        val color = if (message == null && room.endedReason == "left") MaterialTheme.colorScheme.onSurface
        else MaterialTheme.colorScheme.error
        Text(it, style = MaterialTheme.typography.bodyMedium, color = color)
    }
}

@Composable
internal fun TouchChat(graph: AppGraph, room: RoomUiState, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    val messages = rememberLazyListState()
    var previousNewest by remember { mutableStateOf<String?>(null) }
    val newest = room.chatMessages.lastOrNull()?.id
    var text by rememberSaveable { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    fun send() {
        if (!room.isActive || busy || text.isBlank()) return
        val active = graph.rooms.activeSession(room.snapshot?.roomId) ?: return
        val outgoing = text.trim()
        busy = true
        error = null
        scope.launch {
            try {
                touchResult { active.sendChat(outgoing) }
                    .onSuccess { if (text.trim() == outgoing) text = "" }
                    .onFailure { error = it.message ?: "Unable to send message." }
            } finally {
                busy = false
            }
        }
    }
    LaunchedEffect(room.unreadChatCount) { graph.rooms.markChatRead() }
    LaunchedEffect(newest) {
        if (newest != null && (previousNewest == null || messages.layoutInfo.visibleItemsInfo.any { it.key == previousNewest })) {
            messages.scrollToItem(0)
        }
        previousNewest = newest
    }
    Column(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainerLow)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Room Chat", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            IconButton(onClick = onClose) { Icon(painterResource(R.drawable.symbol_close), "Close Room Chat") }
        }
        room.snapshot?.let {
            Text(
                "${it.participants.count { person -> person.connected }} Connected",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = messages, reverseLayout = true, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(room.chatMessages.asReversed(), key = { it.id }) { message ->
                Column {
                    Text(message.sender.displayName, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    Text(if (message.deleted) "Message deleted" else message.body, style = MaterialTheme.typography.bodyMedium)
                }
            }
            if (room.chatMessages.isEmpty()) item {
                Text("No messages yet.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedTextField(
                text, { text = it.take(500) }, Modifier.weight(1f), label = { Text("Message") },
                enabled = room.isActive, maxLines = 3,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { send() }),
            )
            IconButton(enabled = room.isActive && !busy && text.isNotBlank(), onClick = ::send) {
                Icon(painterResource(R.drawable.symbol_send), "Send Message")
            }
        }
    }
}
