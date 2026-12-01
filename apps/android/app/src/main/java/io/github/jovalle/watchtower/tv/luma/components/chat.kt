package io.github.jovalle.watchtower.tv.luma.components

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import io.github.jovalle.watchtower.tv.luma.theme.LumaColors
import io.github.jovalle.watchtower.tv.luma.theme.LumaDimens
import io.github.jovalle.watchtower.tv.luma.theme.LumaType
import io.github.jovalle.watchtower.tv.rooms.RoomProtocol
import io.github.jovalle.watchtower.tv.rooms.RoomUiState
import io.github.jovalle.watchtower.tv.rooms.lobbyStatusLabel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
internal fun LumaRoomChat(room: RoomUiState, qrUrl: String?, onMarkRead: () -> Unit, onClose: () -> Unit) {
    val snapshot = room.snapshot ?: return
    val feed = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val closeFocus = remember { FocusRequester() }
    val messages = remember(room.chatMessages) { room.chatMessages.filterNot { it.deleted } }
    val latest = messages.lastOrNull()?.id
    var previousLatest by remember { mutableStateOf<String?>(null) }

    BackHandler(onBack = onClose)
    LaunchedEffect(Unit) {
        delay(50L)
        runCatching { closeFocus.requestFocus() }
    }
    LaunchedEffect(room.unreadChatCount) { if (room.unreadChatCount > 0) onMarkRead() }
    LaunchedEffect(latest) {
        if (latest != null && (previousLatest == null || feed.layoutInfo.visibleItemsInfo.any { it.key == "message:$previousLatest" })) {
            feed.scrollToItem(snapshot.participants.size + messages.size + if (qrUrl != null) 2 else 1)
        }
        previousLatest = latest
    }
    val panelShape = RoundedCornerShape(topStart = LumaDimens.PanelRadius, bottomStart = LumaDimens.PanelRadius)
    Column(
        Modifier
            .fillMaxSize()
            .clip(panelShape)
            .background(LumaColors.PanelBlack)
            .border(1.dp, LumaColors.BorderHairline, panelShape)
            .padding(horizontal = 16.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        Text("Room Chat", style = LumaType.ShelfTitle)
        LumaPillButton("Close Chat", onClick = onClose, modifier = Modifier.focusRequester(closeFocus))
        LumaDivider(color = LumaColors.BorderHairline)
        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth().onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                val distance = when {
                    event.key == Key.DirectionDown && feed.canScrollForward -> 96f
                    event.key == Key.DirectionUp && feed.canScrollBackward -> -96f
                    else -> return@onPreviewKeyEvent false
                }
                scope.launch { feed.animateScrollBy(distance) }
                true
            }.focusable(),
            state = feed,
            verticalArrangement = Arrangement.spacedBy(9.dp),
            contentPadding = PaddingValues(vertical = 6.dp),
        ) {
            if (qrUrl != null) item(key = "invite") {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    LumaQrCode(value = qrUrl, contentDescription = "Scan to Chat on Phone", size = 64.dp)
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Scan to Chat & Join", style = LumaType.NavLabel)
                        room.invitation?.shortCode?.let { code ->
                            Text(RoomProtocol.formatRoomCode(code), style = LumaType.ShelfTitle.copy(color = LumaColors.Gold))
                        }
                    }
                }
            }
            item(key = "participants") { Text("Participants", style = LumaType.ShelfTitle) }
            items(snapshot.participants, key = { "member:${it.participantId}" }) { participant ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        if (participant.participantId == snapshot.hostParticipantId) "${participant.displayName} · Host" else participant.displayName,
                        modifier = Modifier.weight(1f),
                        style = LumaType.NavLabel,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(participant.lobbyStatusLabel, style = LumaType.Meta)
                }
            }
            item(key = "divider") { LumaDivider(color = LumaColors.BorderHairline) }
            if (messages.isEmpty()) item(key = "empty") { Text("No messages yet.", style = LumaType.Meta) }
            items(messages, key = { "message:${it.id}" }) { message ->
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    if (message.kind != "system") Text(message.sender.displayName, style = LumaType.NavLabel.copy(color = LumaColors.Gold))
                    Text(message.body, style = LumaType.Body)
                }
            }
        }
    }
}
