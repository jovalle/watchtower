package io.github.jovalle.watchtower.tv.luma.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusProperties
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
import io.github.jovalle.watchtower.tv.api.MediaDetail
import io.github.jovalle.watchtower.tv.api.SessionSnapshot
import io.github.jovalle.watchtower.tv.api.WatchtowerApi
import io.github.jovalle.watchtower.tv.luma.components.LumaAvatar
import io.github.jovalle.watchtower.tv.luma.components.LumaClockPill
import io.github.jovalle.watchtower.tv.luma.components.LumaFloatingSheet
import io.github.jovalle.watchtower.tv.luma.components.LumaMetaChip
import io.github.jovalle.watchtower.tv.luma.components.LumaPillButton
import io.github.jovalle.watchtower.tv.luma.components.LumaRoomChat
import io.github.jovalle.watchtower.tv.luma.components.LumaSheetRow
import io.github.jovalle.watchtower.tv.luma.components.LumaSwitchRow
import io.github.jovalle.watchtower.tv.luma.components.LumaSpinner
import io.github.jovalle.watchtower.tv.luma.components.attachSheetFirstFocus
import io.github.jovalle.watchtower.tv.luma.components.LumaDivider
import io.github.jovalle.watchtower.tv.luma.theme.LumaColors
import io.github.jovalle.watchtower.tv.luma.theme.LumaDimens
import io.github.jovalle.watchtower.tv.luma.theme.LumaType
import io.github.jovalle.watchtower.tv.navigation.PlayerRoute
import io.github.jovalle.watchtower.tv.rooms.ActiveRoomSummary
import io.github.jovalle.watchtower.tv.rooms.CreateMedia
import io.github.jovalle.watchtower.tv.rooms.RoomChatDock
import io.github.jovalle.watchtower.tv.rooms.RoomFriend
import io.github.jovalle.watchtower.tv.rooms.RoomManager
import io.github.jovalle.watchtower.tv.rooms.RoomProtocol
import io.github.jovalle.watchtower.tv.rooms.roomChatUrl
import io.github.jovalle.watchtower.tv.rooms.roomInvitationUrl
import kotlinx.coroutines.launch

private val ROOM_CODE_KEYS = listOf(
    listOf("A", "B", "C", "D", "E", "F", "G"),
    listOf("H", "J", "K", "M", "N", "P", "Q"),
    listOf("R", "S", "T", "U", "V", "W", "X"),
    listOf("Y", "Z", "2", "3", "4", "5", "6"),
    listOf("7", "8", "9"),
)

@Composable
fun LumaWatchTogetherScreen(
    serverName: String,
    session: SessionSnapshot,
    api: WatchtowerApi,
    rooms: RoomManager,
    activeRooms: List<ActiveRoomSummary>,
    imageLoader: ImageLoader?,
    onRefreshRooms: () -> Unit,
    onEnterPlayer: (PlayerRoute, Boolean) -> Unit,
    onJoinRoom: (String, String?) -> Unit,
    roomBusy: Boolean,
    onToast: (String) -> Unit,
    onOpenSidebar: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val roomState by rooms.state.collectAsState()
    val snapshot = roomState.snapshot?.takeIf { roomState.isActive }
    var joinCode by remember { mutableStateOf("") }
    var inviteMoreOpen by rememberSaveable(snapshot?.roomId) { mutableStateOf(false) }
    var roomOptionsOpen by rememberSaveable(snapshot?.roomId) { mutableStateOf(false) }
    var confirmEnd by remember(snapshot?.roomId) { mutableStateOf(false) }
    var friends by remember(snapshot?.roomId) { mutableStateOf<List<RoomFriend>>(emptyList()) }
    var lobbyMedia by remember(session.identityVersion, snapshot?.media?.ratingKey) { mutableStateOf<MediaDetail?>(null) }

    LaunchedEffect(session.identityVersion, snapshot?.media?.ratingKey) {
        val key = snapshot?.media?.ratingKey ?: return@LaunchedEffect
        runCatching { api.media(session, key) }.onSuccess { lobbyMedia = it }
    }

    LaunchedEffect(Unit) {
        onRefreshRooms()
    }

    LaunchedEffect(roomState.endedReason) {
        if (roomState.endedReason in setOf("server_restarted", "room_unavailable")) {
            roomState.message?.let(onToast)
            onRefreshRooms()
        }
    }

    val sheetOpen = roomOptionsOpen || inviteMoreOpen || confirmEnd
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().focusProperties { canFocus = !sheetOpen }) {
        if (snapshot != null) {
            val lobbyQrUrl = roomState.invitation?.let { invite ->
                invite.shortCode?.let { roomChatUrl(session.baseUrl, it) }
                    ?: roomInvitationUrl(session.baseUrl, invite.secret)
            }
            RoomChatDock(
                open = roomState.chatOpen,
                chat = {
                    LumaRoomChat(roomState, lobbyQrUrl, rooms::markChatRead, onClose = { rooms.setChatOpen(false) })
                },
            ) {
                LumaRoomStage(
                    room = roomState,
                    snapshot = snapshot,
                    media = lobbyMedia,
                    qrUrl = lobbyQrUrl,
                    imageLoader = imageLoader,
                    busy = roomBusy,
                    controlsAvailable = !inviteMoreOpen && !roomOptionsOpen && !confirmEnd,
                    onEnter = {
                        onEnterPlayer(
                            PlayerRoute(snapshot.media.ratingKey, snapshot.media.mediaId, roomId = snapshot.roomId),
                            roomState.isHost && snapshot.phase == "lobby",
                        )
                    },
                    onChat = { rooms.setChatOpen(!roomState.chatOpen) },
                    onInvite = { inviteMoreOpen = true },
                    onOptions = { roomOptionsOpen = true },
                    onOpenSidebar = onOpenSidebar,
                )
            }
        } else {
            Column(Modifier.fillMaxSize().background(LumaColors.Black)) {
                Row(
                    modifier = Modifier.fillMaxWidth().height(LumaDimens.TopBarHeight)
                        .padding(start = LumaDimens.SafeStart, end = LumaDimens.SafeEnd),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("Watch Together", style = LumaType.ScreenTitle)
                    LumaClockPill()
                }
                // --- WATCH TOGETHER HUB (Invites & Active Rooms + 6-Char Join Code) ---
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(start = LumaDimens.SafeStart, end = LumaDimens.SafeEnd, top = 8.dp, bottom = 28.dp),
                    horizontalArrangement = Arrangement.spacedBy(24.dp),
                ) {
                    // Left: Pending Invites & Active Rooms on Watchtower
                    Column(
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text("Invites & Active Rooms on $serverName", style = LumaType.ShelfTitle)
                            LumaPillButton(
                                label = "Refresh",
                                iconRes = R.drawable.symbol_refresh,
                                modifier = Modifier.onPreviewKeyEvent { ev ->
                                    if (ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionLeft) {
                                        onOpenSidebar()
                                        true
                                    } else {
                                        false
                                    }
                                },
                                onClick = onRefreshRooms,
                            )
                        }

                        if (activeRooms.isEmpty()) {
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth()
                                    .padding(24.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Text("No Active Rooms Right Now", style = LumaType.ShelfTitle)
                                    Text(
                                        text = "Open any movie or episode and select Watch Together to invite friends on $serverName.",
                                        style = LumaType.Meta,
                                    )
                                }
                            }
                        } else {
                            LazyColumn(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                items(activeRooms, key = { it.roomId }) { room ->
                                    val interaction = remember { MutableInteractionSource() }
                                    val focused by interaction.collectIsFocusedAsState()
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(if (focused) LumaColors.White else Color(0x16FFFFFF))
                                            .border(
                                                width = if (focused) 2.dp else 1.dp,
                                                color = if (focused) LumaColors.White else LumaColors.BorderHairline,
                                                shape = RoundedCornerShape(12.dp),
                                            )
                                            .onPreviewKeyEvent { ev ->
                                                if (ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionLeft) {
                                                    onOpenSidebar()
                                                    true
                                                } else {
                                                    false
                                                }
                                            }
                                            .clickable(interactionSource = interaction, indication = null, enabled = !roomBusy) {
                                                onJoinRoom(room.joinSecret, room.roomId)
                                            }
                                            .padding(14.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(50.dp, 74.dp)
                                                .clip(RoundedCornerShape(6.dp))
                                                .background(Color(0xFF1F2128)),
                                        ) {
                                            val art = room.posterUrl ?: room.backdropUrl
                                            if (!art.isNullOrBlank() && imageLoader != null) {
                                                AsyncImage(
                                                    model = art,
                                                    imageLoader = imageLoader,
                                                    contentDescription = room.title,
                                                    contentScale = ContentScale.Crop,
                                                    modifier = Modifier.fillMaxSize(),
                                                )
                                            }
                                        }
                                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                            Row(
                                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                if (room.invited) {
                                                    LumaMetaChip(
                                                        label = "Invited",
                                                        tint = if (focused) LumaColors.InkOnWhite else LumaColors.Gold,
                                                        fill = if (focused) Color(0x18000000) else LumaColors.Gold.copy(alpha = 0.14f),
                                                        border = if (focused) Color(0x38000000) else LumaColors.Gold.copy(alpha = 0.34f),
                                                    )
                                                }
                                                Text(
                                                    text = "Hosted by ${room.hostName}",
                                                    style = LumaType.Micro.copy(color = if (focused) Color(0xB8000000) else LumaColors.TextSecondary),
                                                )
                                            }
                                            Text(
                                                text = room.title,
                                                style = LumaType.ShelfTitle.copy(color = if (focused) LumaColors.InkOnWhite else LumaColors.White),
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            Row(
                                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                Text(
                                                    text = "${room.memberCount} watching",
                                                    style = LumaType.Meta.copy(color = if (focused) Color(0xA6000000) else LumaColors.TextSecondary),
                                                )
                                                room.shortCode?.let { code ->
                                                    LumaMetaChip(
                                                        label = code,
                                                        tint = if (focused) LumaColors.InkOnWhite else LumaColors.Gold,
                                                        fill = if (focused) Color(0x18000000) else LumaColors.Gold.copy(alpha = 0.14f),
                                                        border = if (focused) Color(0x38000000) else LumaColors.Gold.copy(alpha = 0.34f),
                                                    )
                                                }
                                            }
                                        }
                                        Text(
                                            text = if (room.invited) "Accept & Join" else "Join",
                                            style = LumaType.NavLabel.copy(
                                                color = if (focused) LumaColors.InkOnWhite else LumaColors.Gold,
                                                fontWeight = FontWeight.Bold,
                                            ),
                                        )
                                    }
                                }
                            }
                        }
                    }

                    Box(Modifier.width(1.dp).fillMaxHeight().background(LumaColors.BorderHairline))
                    Column(
                        modifier = Modifier.width(264.dp).fillMaxHeight(),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text("Join by 6-Character Code", style = LumaType.ShelfTitle)
                        val formatted = when {
                            joinCode.length > 3 -> "${joinCode.take(3)}-${joinCode.drop(3)}"
                            else -> joinCode
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(46.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color(0x12FFFFFF))
                                .border(1.dp, LumaColors.BorderHairline, RoundedCornerShape(10.dp)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = formatted.ifBlank { "K7M-4NP" },
                                style = LumaType.ScreenTitle.copy(
                                    color = if (joinCode.isBlank()) LumaColors.TextMuted.copy(alpha = 0.55f) else LumaColors.Gold,
                                    letterSpacing = 3.sp,
                                ),
                            )
                        }

                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            ROOM_CODE_KEYS.forEachIndexed { rowIdx, row ->
                                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    row.forEach { ch ->
                                        RoomCodeKey(label = ch) {
                                            if (joinCode.length < 6) joinCode += ch
                                        }
                                    }
                                    if (rowIdx == ROOM_CODE_KEYS.lastIndex) {
                                        RoomCodeIconKey(
                                            iconRes = R.drawable.symbol_backspace,
                                            contentDescription = "Backspace",
                                            onClick = { if (joinCode.isNotEmpty()) joinCode = joinCode.dropLast(1) },
                                        )
                                    }
                                }
                            }
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            LumaPillButton(
                                label = "Clear",
                                onClick = { joinCode = "" },
                            )
                            LumaPillButton(
                                label = if (roomBusy) "Joining…" else "Join Room",
                                primary = true,
                                enabled = !roomBusy && RoomProtocol.isRoomCode(joinCode),
                                onClick = { onJoinRoom(joinCode, null) },
                            )
                        }
                    }
                }
            }
        }
        }

        if (roomOptionsOpen && snapshot != null) {
            val mode = snapshot.policy.controlMode ?: "everyone"
            fun changePolicy(autoAdvance: Boolean? = null, controlMode: String? = null, openToServer: Boolean? = null) {
                scope.launch {
                    if (!rooms.sendPolicy(autoAdvance, controlMode, openToServer)) {
                        onToast(rooms.state.value.message ?: "Unable to update room options. Try again.")
                    }
                }
            }
            LumaFloatingSheet(
                title = "Room Options",
                onDismiss = { roomOptionsOpen = false },
            ) {
                if (roomState.isHost) {
                    LumaSwitchRow(
                        label = "Host-Only Controls",
                        subtitle = "Only the host can play, pause, or seek.",
                        checked = mode == "host_only",
                        onToggle = { changePolicy(controlMode = if (mode == "host_only") "everyone" else "host_only") },
                    )
                    LumaSwitchRow(
                        label = "Autoplay Next Episode",
                        checked = snapshot.policy.autoAdvance,
                        onToggle = { changePolicy(autoAdvance = !snapshot.policy.autoAdvance) },
                    )
                    LumaSwitchRow(
                        label = "Open to Everyone on $serverName",
                        subtitle = "Visible in Active Rooms on Home.",
                        checked = snapshot.openToServer,
                        onToggle = { changePolicy(openToServer = !snapshot.openToServer) },
                    )
                }
                LumaSheetRow(label = "Leave Room", onClick = {
                    roomOptionsOpen = false
                    scope.launch {
                        runCatching { rooms.leave() }
                            .onSuccess { onRefreshRooms(); onToast("Left Watch Together") }
                            .onFailure { onToast(it.message ?: "Unable to leave Watch Together.") }
                    }
                })
                if (roomState.isHost) {
                    LumaSheetRow(label = "End Room", onClick = { roomOptionsOpen = false; confirmEnd = true })
                }
            }
        }
        if (confirmEnd && roomState.isHost && roomState.isActive) {
            LumaFloatingSheet(
                title = "End Watch Together?",
                subtitle = "This ends playback for everyone in the room.",
                onDismiss = { confirmEnd = false },
                alignment = Alignment.Center,
            ) {
                LumaPillButton("Keep Room Open", onClick = { confirmEnd = false })
                LumaPillButton("End Room", primary = true, onClick = {
                    confirmEnd = false
                    scope.launch {
                        if (rooms.endRoom()) {
                            onRefreshRooms()
                            onToast("Watch Together Ended")
                        } else onToast("Unable to end Watch Together.")
                    }
                })
            }
        }

        if (inviteMoreOpen && snapshot != null) {
            LaunchedEffect(snapshot.roomId) {
                runCatching { rooms.listFriends() }.onSuccess { friends = it }
            }
            LumaFloatingSheet(
                title = "Invite Friends",
                subtitle = "Selected friends see your Watch Together invite right on Home.",
                onDismiss = { inviteMoreOpen = false },
            ) {
                if (friends.isEmpty()) {
                    Text("No other accounts found on $serverName.", style = LumaType.Meta)
                } else {
                    Column(
                        modifier = Modifier.verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        friends.forEach { friend ->
                            val alreadyInvited = friend.userId in snapshot.invitedUserIds
                            LumaSheetRow(
                                label = friend.title,
                                checked = alreadyInvited,
                                iconRes = R.drawable.symbol_profile,
                                onClick = {
                                    scope.launch {
                                        runCatching { rooms.inviteUsers(snapshot.roomId, listOf(friend.userId)) }
                                            .onSuccess { onToast("Invited ${friend.title}") }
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

/**
 * Classic Plex Friend Picker Modal — opens directly from Movie/Episode Details -> "Watch Together".
 */
@Composable
fun LumaWatchTogetherFriendPicker(
    ratingKey: String,
    title: String,
    serverName: String,
    session: SessionSnapshot,
    api: WatchtowerApi,
    rooms: RoomManager,
    imageLoader: ImageLoader?,
    onDismiss: () -> Unit,
    onRoomCreated: (roomId: String, ratingKey: String, mediaId: String) -> Unit,
    onToast: (String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var friends by remember { mutableStateOf<List<RoomFriend>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var selectedFriendIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var anyoneCanControl by remember { mutableStateOf(true) }
    var openToServer by remember { mutableStateOf(false) }
    var creating by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        loading = true
        runCatching { rooms.listFriends() }.onSuccess { friends = it }
        loading = false
    }

    LumaFloatingSheet(
        title = "Watch Together",
        subtitle = "Invite friends on $serverName to watch \"$title\".",
        width = 370.dp,
        onDismiss = onDismiss,
    ) {
        Column(
            modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (loading) {
                Box(Modifier.fillMaxWidth().padding(vertical = 20.dp), contentAlignment = Alignment.Center) {
                    LumaSpinner(color = LumaColors.Gold, strokeWidth = 2.dp, modifier = Modifier.size(24.dp))
                }
            } else if (friends.isEmpty()) {
                Text(
                    text = "No other server friends discovered yet. You can still start a lobby and share the 6-character code or QR.",
                    style = LumaType.Meta,
                    modifier = Modifier.padding(vertical = 8.dp),
                )
            } else {
                Text("Select Friends", style = LumaType.Micro.copy(color = LumaColors.TextMuted), modifier = Modifier.padding(start = 10.dp))
                friends.forEach { friend ->
                    val checked = friend.userId in selectedFriendIds
                    val interaction = remember { MutableInteractionSource() }
                    val focused by interaction.collectIsFocusedAsState()
                    Row(
                        modifier = Modifier
                            .attachSheetFirstFocus()
                            .fillMaxWidth()
                            .height(42.dp)
                            .clip(CircleShape)
                            .background(if (focused) LumaColors.White else Color.Transparent)
                            .clickable(interactionSource = interaction, indication = null) {
                                selectedFriendIds = if (checked) selectedFriendIds - friend.userId else selectedFriendIds + friend.userId
                            }
                            .padding(horizontal = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        LumaAvatar(thumbUrl = friend.thumbUrl, title = friend.title, imageLoader = imageLoader, size = 28.dp)
                        Text(
                            text = friend.title,
                            style = LumaType.NavLabel.copy(
                                color = if (focused) LumaColors.InkOnWhite else LumaColors.TextPrimary,
                                fontWeight = if (checked || focused) FontWeight.SemiBold else FontWeight.Medium,
                            ),
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                        )
                        if (checked) {
                            Icon(
                                painter = painterResource(R.drawable.symbol_check),
                                contentDescription = null,
                                tint = if (focused) LumaColors.InkOnWhite else LumaColors.Gold,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                }
            }

            LumaDivider(color = LumaColors.BorderHairline, modifier = Modifier.padding(vertical = 6.dp))
            LumaSwitchRow(
                label = "Everyone Can Control Playback",
                subtitle = "Turn off to limit controls to the host.",
                checked = anyoneCanControl,
                onToggle = { anyoneCanControl = !anyoneCanControl },
            )
            LumaSwitchRow(
                label = "Open to Everyone on $serverName",
                subtitle = "Visible in Active Rooms on Home.",
                checked = openToServer,
                onToggle = { openToServer = !openToServer },
            )
        }

        Spacer(Modifier.height(10.dp))
        LumaPillButton(
            label = if (creating) "Starting Lobby…" else if (selectedFriendIds.isEmpty()) "Start Lobby" else "Invite ${selectedFriendIds.size} & Start Lobby",
            iconRes = R.drawable.symbol_play,
            primary = true,
            enabled = !creating,
            onClick = {
                scope.launch {
                    creating = true
                    runCatching {
                        val media = api.media(session, ratingKey)
                        val version = media.versions.firstOrNull() ?: error("No playable stream found")
                        val part = version.parts.firstOrNull() ?: error("No media part found")
                        rooms.create(
                            media = CreateMedia(ratingKey = ratingKey, mediaId = version.mediaId, partId = part.partId),
                            startPositionMs = media.viewOffsetMs ?: 0L,
                            autoAdvance = false,
                            invitedUserIds = selectedFriendIds.toList(),
                            openToServer = openToServer,
                            controlMode = if (anyoneCanControl) "everyone" else "host_only",
                        ) to version.mediaId
                    }.onSuccess { (createdSession, mediaId) ->
                        onRoomCreated(createdSession.roomId, ratingKey, mediaId)
                    }.onFailure { err ->
                        onToast(err.message ?: "Couldn't create Watch Together room")
                    }
                    creating = false
                }
            },
        )
    }
}

@Composable
private fun RoomCodeKey(label: String, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    Box(
        modifier = Modifier
            .size(34.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(if (focused) LumaColors.White else Color(0x1EFFFFFF))
            .clickable(interactionSource = interaction, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = LumaType.NavLabel.copy(
                color = if (focused) LumaColors.InkOnWhite else LumaColors.White,
                fontWeight = FontWeight.Bold,
            ),
        )
    }
}

@Composable
private fun RoomCodeIconKey(
    @androidx.annotation.DrawableRes iconRes: Int,
    contentDescription: String,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    Box(
        modifier = Modifier
            .size(width = 72.dp, height = 34.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(if (focused) LumaColors.White else Color(0x28FFFFFF))
            .clickable(interactionSource = interaction, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = painterResource(iconRes),
            contentDescription = contentDescription,
            tint = if (focused) LumaColors.InkOnWhite else LumaColors.White,
            modifier = Modifier.size(16.dp),
        )
    }
}
