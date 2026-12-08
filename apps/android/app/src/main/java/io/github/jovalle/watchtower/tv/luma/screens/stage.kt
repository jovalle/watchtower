package io.github.jovalle.watchtower.tv.luma.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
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
import androidx.tv.material3.Text
import coil3.ImageLoader
import io.github.jovalle.watchtower.tv.R
import io.github.jovalle.watchtower.tv.api.MediaDetail
import io.github.jovalle.watchtower.tv.luma.components.LumaAvatar
import io.github.jovalle.watchtower.tv.luma.components.LumaBrandWordmark
import io.github.jovalle.watchtower.tv.luma.components.LumaDivider
import io.github.jovalle.watchtower.tv.luma.components.LumaHeroBackdrop
import io.github.jovalle.watchtower.tv.luma.components.LumaPillButton
import io.github.jovalle.watchtower.tv.luma.components.LumaQrCode
import io.github.jovalle.watchtower.tv.luma.theme.LumaColors
import io.github.jovalle.watchtower.tv.luma.theme.LumaDimens
import io.github.jovalle.watchtower.tv.luma.theme.LumaType
import io.github.jovalle.watchtower.tv.rooms.RoomConnectionStatus
import io.github.jovalle.watchtower.tv.rooms.RoomProtocol
import io.github.jovalle.watchtower.tv.rooms.RoomSnapshot
import io.github.jovalle.watchtower.tv.rooms.RoomUiState
import io.github.jovalle.watchtower.tv.rooms.lobbyActionLabel
import io.github.jovalle.watchtower.tv.rooms.lobbyStatusLabel

@Composable
internal fun LumaRoomStage(
    room: RoomUiState,
    snapshot: RoomSnapshot,
    media: MediaDetail?,
    qrUrl: String?,
    imageLoader: ImageLoader?,
    busy: Boolean,
    controlsAvailable: Boolean,
    onEnter: () -> Unit,
    onChat: () -> Unit,
    onInvite: () -> Unit,
    onOptions: () -> Unit,
    onOpenSidebar: () -> Unit,
) {
    val primary = remember { FocusRequester() }
    val connected = room.status == RoomConnectionStatus.CONNECTED
    val canEnter = controlsAvailable && connected && !busy

    BoxWithConstraints(Modifier.fillMaxSize().background(LumaColors.Black)) {
        val compact = maxWidth < 830.dp
        LaunchedEffect(snapshot.roomId, canEnter, compact) {
            if (canEnter) runCatching { primary.requestFocus() }
        }
        val actions: @Composable () -> Unit = {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                LumaPillButton(
                    label = when {
                        room.chatOpen -> "Hide Room Chat"
                        room.unreadChatCount > 0 -> "Room Chat (${room.unreadChatCount})"
                        else -> "Room Chat"
                    },
                    iconRes = R.drawable.symbol_chat,
                    onClick = onChat,
                    enabled = controlsAvailable,
                    modifier = Modifier.onPreviewKeyEvent { event ->
                        if (event.type == KeyEventType.KeyDown && event.key == Key.DirectionLeft) {
                            onOpenSidebar()
                            true
                        } else false
                    },
                )
                if (room.isHost) {
                    LumaPillButton("Invite Friends", onInvite, iconRes = R.drawable.symbol_group, enabled = canEnter)
                }
                LumaPillButton("Room Options", onOptions, iconRes = R.drawable.symbol_settings, enabled = controlsAvailable)
                LumaPillButton(
                    label = room.lobbyActionLabel,
                    onClick = onEnter,
                    iconRes = R.drawable.symbol_play_filled,
                    primary = true,
                    enabled = canEnter,
                    modifier = Modifier.focusRequester(primary),
                )
            }
        }
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f).fillMaxWidth()) {
                LumaHeroBackdrop(media?.backdropUrl ?: media?.thumbUrl, imageLoader, fullBleed = true)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(LumaDimens.TopBarHeight)
                        .padding(start = LumaDimens.SafeStart, end = LumaDimens.SafeEnd),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    LumaBrandWordmark(height = 24.dp)
                    Text("Watch Together", style = LumaType.NavLabel)
                    Text(
                        if (connected) "Lobby" else "Reconnecting…",
                        modifier = Modifier.weight(1f),
                        textAlign = TextAlign.End,
                        style = LumaType.NavLabel.copy(color = LumaColors.Gold),
                    )
                }
                val showLobbyQr = !compact && !room.chatOpen && qrUrl != null
                Column(
                    Modifier.align(Alignment.BottomStart)
                        .padding(start = LumaDimens.SafeStart, bottom = 29.dp, end = if (showLobbyQr) 264.dp else LumaDimens.SafeEnd)
                        .fillMaxWidth(if (showLobbyQr) 1f else if (compact) 0.85f else 0.68f),
                    verticalArrangement = Arrangement.spacedBy(9.dp),
                ) {
                    Text(
                        media?.title ?: "Watch Together Session",
                        style = LumaType.Display.copy(fontSize = if (compact) 36.sp else 47.sp, lineHeight = if (compact) 39.sp else 50.sp),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val metadata = listOfNotNull(
                        media?.showTitle,
                        media?.year?.toString(),
                        media?.durationMs?.takeIf { it > 0 }?.let(::formatDurationShort),
                        media?.genres?.firstOrNull(),
                    )
                    if (metadata.isNotEmpty()) {
                        Text(metadata.joinToString("  ·  "), style = LumaType.Meta, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    room.message?.let { Text(it, style = LumaType.Meta.copy(color = LumaColors.Gold)) }
                }
                if (showLobbyQr) {
                    Column(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(end = LumaDimens.SafeEnd, bottom = 24.dp)
                            .clip(RoundedCornerShape(LumaDimens.PanelRadius))
                            .background(Color(0xD80B0C0F))
                            .border(1.dp, LumaColors.BorderHairline, RoundedCornerShape(LumaDimens.PanelRadius))
                            .padding(14.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        LumaQrCode(
                            value = qrUrl!!,
                            contentDescription = "Scan to join Watch Together",
                            size = 156.dp,
                        )
                        room.invitation?.shortCode?.let { code ->
                            Text(
                                text = RoomProtocol.formatRoomCode(code),
                                style = LumaType.ScreenTitle.copy(
                                    color = LumaColors.Gold,
                                    letterSpacing = 2.5.sp,
                                    fontWeight = FontWeight.Bold,
                                ),
                            )
                        }
                        Text(
                            text = "Scan to join & chat on phone",
                            style = LumaType.Micro.copy(color = LumaColors.TextSecondary),
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
            Column(
                Modifier.fillMaxWidth().padding(start = LumaDimens.SafeStart, end = LumaDimens.SafeEnd, bottom = 24.dp),
            ) {
                LumaDivider(color = LumaColors.BorderHairline)
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 15.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        Modifier.weight(1f),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        // The chat panel contains the full roster when it exceeds the rail.
                        snapshot.participants.take(2).forEach { participant ->
                            Row(
                                Modifier.widthIn(max = 154.dp).weight(1f, fill = false),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                LumaAvatar(null, participant.displayName, null, size = 30.dp)
                                Column {
                                    Text(participant.displayName, style = LumaType.NavLabel, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    val label = participant.lobbyStatusLabel
                                    val status = if (participant.participantId == snapshot.hostParticipantId) "Host · $label" else label
                                    Text(
                                        status,
                                        style = LumaType.Meta.copy(color = if (label == "Ready") LumaColors.Positive else LumaColors.TextSecondary),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                        if (snapshot.participants.size > 2) {
                            Text("+${snapshot.participants.size - 2}", style = LumaType.Meta)
                        }
                    }
                    if (!compact) actions()
                }
                if (compact) Box(Modifier.fillMaxWidth().padding(bottom = 9.dp), contentAlignment = Alignment.CenterEnd) { actions() }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    room.invitation?.shortCode?.let { code ->
                        Text("Room Code", style = LumaType.Meta)
                        Text(RoomProtocol.formatRoomCode(code), style = LumaType.NavLabel.copy(color = LumaColors.Gold, letterSpacing = 1.5.sp))
                    }
                    Text(
                        if (snapshot.policy.controlMode == "host_only") "Host-only controls" else "Everyone can control playback",
                        style = LumaType.Meta,
                    )
                }
            }
        }
    }
}
