package io.github.jovalle.watchtower.tv.touch

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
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
import io.github.jovalle.watchtower.tv.rooms.CreateMedia
import io.github.jovalle.watchtower.tv.rooms.RoomChatDock
import io.github.jovalle.watchtower.tv.rooms.ActiveRoomSummary
import io.github.jovalle.watchtower.tv.rooms.RoomConnectionStatus
import io.github.jovalle.watchtower.tv.rooms.RoomProtocol
import io.github.jovalle.watchtower.tv.rooms.RoomSession
import io.github.jovalle.watchtower.tv.rooms.RoomSnapshot
import io.github.jovalle.watchtower.tv.rooms.RoomUiState
import io.github.jovalle.watchtower.tv.rooms.lobbyActionLabel
import io.github.jovalle.watchtower.tv.rooms.lobbyStatusLabel
import io.github.jovalle.watchtower.tv.rooms.playbackStatus
import io.github.jovalle.watchtower.tv.rooms.roomInvitationUrl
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
) {
    val snapshot = room.snapshot?.takeIf { room.isActive }
    val context = LocalContext.current
    var showOptions by rememberSaveable(snapshot?.roomId) { mutableStateOf(false) }
    var browseRooms by rememberSaveable(snapshot?.roomId) { mutableStateOf(false) }
    var confirmEnd by rememberSaveable(snapshot?.roomId) { mutableStateOf(false) }
    var code by rememberSaveable { mutableStateOf("") }
    val roomsScroll = rememberLazyListState()
    val media by produceState<MediaDetail?>(null, session.identityVersion, snapshot?.media?.ratingKey) {
        value = null
        val ratingKey = snapshot?.media?.ratingKey ?: return@produceState
        value = touchResult { graph.api.media(session, ratingKey) }.getOrNull()
    }
    LaunchedEffect(openJoinByCode, snapshot?.roomId, browseRooms) {
        if (openJoinByCode || snapshot != null) roomsScroll.scrollToItem(0)
    }
    val joinForm: @Composable () -> Unit = {
        val valid = RoomProtocol.isRoomCode(code)
        fun submit() { if (!busy && valid) onJoin(code, null) }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Join by Code", style = MaterialTheme.typography.titleLarge)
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
            Button(onClick = ::submit, enabled = !busy && valid) { Text(if (busy) "Joining…" else "Join Room") }
            RoomFeedback(room, error)
        }
    }

    BackHandler(snapshot != null && (showOptions || browseRooms)) {
        if (showOptions) showOptions = false else browseRooms = false
    }

    RoomChatDock(
        open = snapshot != null && room.chatOpen && !browseRooms,
        modifier = Modifier.imePadding(),
        chat = { TouchChat(graph, room, onClose = { graph.rooms.setChatOpen(false) }) },
    ) {
        val compactHeight = maxHeight < 430.dp
        val showStage = snapshot != null && !browseRooms
        if (snapshot != null && showOptions) {
            LazyColumn(
                Modifier.fillMaxSize().background(Color.Black),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
            ) {
                item {
                    TextButton(onClick = { showOptions = false }) { Text("Back to Lobby") }
                    Text("Room Options", style = MaterialTheme.typography.titleLarge)
                }
                if (room.isHost) item {
                    val mode = snapshot.policy.controlMode ?: "everyone"
                    RoomOption("Host Only", "Only the host can play, pause, or seek.", mode == "host_only", !busy) {
                        onPolicy(null, if (it) "host_only" else "everyone", null)
                    }
                    RoomOption("Open to Server", "Eligible users can find the room without an invite.", snapshot.openToServer, !busy) {
                        onPolicy(null, null, it)
                    }
                    RoomOption("Auto-Advance Episodes", "Start the next episode for everyone.", snapshot.policy.autoAdvance, !busy) {
                        onPolicy(it, null, null)
                    }
                }
                item {
                    RoomFeedback(room, error)
                    HorizontalDivider()
                    TextButton(onClick = {
                        showOptions = false
                        browseRooms = true
                    }) { Text("Browse Other Rooms") }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = onLeave, enabled = !busy) { Text("Leave Room") }
                        if (room.isHost) TextButton(onClick = { confirmEnd = true }, enabled = !busy) {
                            Text("End Room for Everyone")
                        }
                    }
                }
            }
        } else {
            Column(Modifier.fillMaxSize().then(if (snapshot != null) Modifier.background(Color.Black) else Modifier)) {
                LazyColumn(
                    state = roomsScroll,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentPadding = PaddingValues(vertical = if (snapshot != null) 0.dp else 16.dp),
                ) {
                    if (browseRooms) item(key = "back-to-lobby") {
                        TextButton(onClick = { browseRooms = false }, modifier = Modifier.padding(horizontal = 12.dp)) { Text("Back to Lobby") }
                    }
                    if (!showStage && openJoinByCode) item(key = "join") {
                        Box(Modifier.padding(horizontal = 20.dp)) { joinForm() }
                    }
                    if (showStage) {
                        item(key = "stage") {
                            TouchRoomHero(media, imageLoader, compactHeight)
                        }
                        item(key = "participants") {
                            Column(Modifier.padding(horizontal = 20.dp)) { TouchParticipants(snapshot, imageLoader) }
                        }
                        item(key = "room-tools") {
                            Column(Modifier.padding(horizontal = 20.dp, vertical = 10.dp)) {
                                val invite = room.invitation
                                invite?.shortCode?.let { shortCode ->
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text("Room Code", style = MaterialTheme.typography.labelLarge)
                                        Text(RoomProtocol.formatRoomCode(shortCode), color = MaterialTheme.colorScheme.primary)
                                    }
                                }
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    TextButton(onClick = { graph.rooms.setChatOpen(!room.chatOpen) }) {
                                        Text(when {
                                            room.chatOpen -> "Hide Room Chat"
                                            room.unreadChatCount > 0 -> "Room Chat (${room.unreadChatCount})"
                                            else -> "Room Chat"
                                        })
                                    }
                                    if (invite != null) TextButton(onClick = {
                                        val link = invite.shortCode?.let { session.resolve("/join/$it").toString() }
                                            ?: roomInvitationUrl(session.baseUrl, invite.secret)
                                        val intent = Intent(Intent.ACTION_SEND).apply {
                                            type = "text/plain"
                                            putExtra(Intent.EXTRA_TEXT, link)
                                        }
                                        context.startActivity(Intent.createChooser(intent, "Share Invite"))
                                    }) { Text("Share Invite") }
                                    TextButton(onClick = { showOptions = true }) { Text("Room Options") }
                                }
                                RoomFeedback(room, error)
                            }
                        }
                    }
                    if (!showStage) item(key = "available-rooms") {
                        Box(Modifier.padding(horizontal = 20.dp)) {
                            TouchLoaded(availableRooms, onRetry = onRoomsRetry) { listed ->
                                val available = listed.filter { it.roomId != snapshot?.roomId }
                                Column {
                                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                                        Text("Available Rooms", style = MaterialTheme.typography.titleLarge)
                                        TextButton(onClick = onRoomsRetry) { Text("Refresh") }
                                    }
                                    if (available.isEmpty()) Text("No invites or open rooms. Open a title to start a room.")
                                    listOf("Invites" to true, "Open Rooms" to false).forEach { (label, invited) ->
                                        val rooms = available.filter { it.invited == invited }
                                        if (rooms.isNotEmpty()) {
                                            Text(label, style = MaterialTheme.typography.titleMedium)
                                            rooms.forEach { active ->
                                                ListItem(
                                                    headlineContent = { Text(active.title) },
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
                    if (!showStage && !openJoinByCode) item(key = "join") {
                        Box(Modifier.padding(horizontal = 20.dp, vertical = 12.dp)) { joinForm() }
                    }
                }

                if (showStage) {
                    HorizontalDivider(color = Color.White.copy(alpha = 0.14f))
                    Column(
                        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Button(
                            onClick = { onEnter(PlayerRoute(snapshot.media.ratingKey, snapshot.media.mediaId, roomId = snapshot.roomId)) },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(5.dp),
                            enabled = !busy && room.status == RoomConnectionStatus.CONNECTED,
                        ) { Text(room.lobbyActionLabel) }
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
        headlineContent = { Text(title) },
        supportingContent = { Text(description) },
        trailingContent = { Switch(checked, onChange, enabled = enabled, modifier = Modifier.semantics { contentDescription = title }) },
    )
}

@Composable
private fun TouchRoomHero(media: MediaDetail?, imageLoader: ImageLoader, compact: Boolean) {
    Box(Modifier.fillMaxWidth().height(if (compact) 170.dp else 246.dp)) {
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
                0.25f to Color.Black.copy(alpha = 0.12f),
                0.64f to Color.Black.copy(alpha = 0.68f),
                1f to Color.Black,
            )))
        }
        Column(
            Modifier.align(Alignment.BottomStart).padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            Text(
                media?.title ?: "Watch Together Session",
                style = (if (compact) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.displaySmall)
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
                metadata.joinToString("  ·  "),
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
    snapshot.participants.forEach { participant ->
        HorizontalDivider(color = Color.White.copy(alpha = 0.14f))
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
    HorizontalDivider(color = Color.White.copy(alpha = 0.14f))
}

@Composable
private fun RoomFeedback(room: RoomUiState, message: String? = null) {
    val status = when (room.status) {
        RoomConnectionStatus.CONNECTING -> "Connecting to Room…"
        RoomConnectionStatus.RECONNECTING -> "Reconnecting to Room…"
        else -> null
    }
    status?.let { Text(it) }
    room.playbackStatus(LocalContext.current).forEach { Text(it) }
    (message ?: room.message)?.let {
        val color = if (message == null && room.endedReason == "left") MaterialTheme.colorScheme.onSurface
        else MaterialTheme.colorScheme.error
        Text(it, color = color)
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
        Modifier.fillMaxSize().background(Color.Black)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Room Chat", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
            IconButton(onClick = onClose) { Icon(painterResource(R.drawable.symbol_close), "Close Room Chat") }
        }
        room.snapshot?.let {
            Text("${it.participants.count { person -> person.connected }} Connected", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = messages, reverseLayout = true, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(room.chatMessages.asReversed(), key = { it.id }) { message ->
                Column {
                    Text(message.sender.displayName, style = MaterialTheme.typography.labelLarge)
                    Text(if (message.deleted) "Message deleted" else message.body)
                }
            }
            if (room.chatMessages.isEmpty()) item { Text("No messages yet.") }
        }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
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
