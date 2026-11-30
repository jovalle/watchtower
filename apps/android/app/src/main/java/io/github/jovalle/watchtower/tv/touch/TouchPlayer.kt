package io.github.jovalle.watchtower.tv.touch

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.graphics.Color as AndroidColor
import android.net.Uri
import android.os.SystemClock
import android.view.accessibility.AccessibilityManager
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.activity.ComponentActivity
import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.PlayerView
import io.github.jovalle.watchtower.tv.AppGraph
import io.github.jovalle.watchtower.tv.R
import io.github.jovalle.watchtower.tv.cast.CastRouteButton
import io.github.jovalle.watchtower.tv.navigation.PlayerRoute
import io.github.jovalle.watchtower.tv.playback.PLAYBACK_SPEEDS
import io.github.jovalle.watchtower.tv.playback.PlaybackController
import io.github.jovalle.watchtower.tv.playback.PlaybackIntent
import io.github.jovalle.watchtower.tv.playback.PlaybackUiState
import io.github.jovalle.watchtower.tv.playback.SleepTimerOption
import io.github.jovalle.watchtower.tv.playback.formatTime
import io.github.jovalle.watchtower.tv.rooms.RoomChatDock
import io.github.jovalle.watchtower.tv.rooms.RoomConnectionStatus
import io.github.jovalle.watchtower.tv.rooms.RoomUiState
import io.github.jovalle.watchtower.tv.rooms.canResyncPlayback
import io.github.jovalle.watchtower.tv.rooms.playbackStatus
import io.github.jovalle.watchtower.tv.settings.VideoDisplayMode
import kotlinx.coroutines.delay
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

internal fun touchControlsCanHide(playing: Boolean, interacting: Boolean, needsAttention: Boolean): Boolean =
    playing && !interacting && !needsAttention

private enum class PlaybackSection(val title: String) {
    SETTINGS("Playback Settings"),
    AUDIO("Audio"),
    SUBTITLES("Subtitles"),
    QUALITY("Quality"),
    DISPLAY("Display Mode"),
    SPEED("Playback Speed"),
    SLEEP("Sleep Timer"),
}

private fun VideoDisplayMode.touchLabel() = when (this) {
    VideoDisplayMode.LETTERBOX -> "Fit"
    VideoDisplayMode.STRETCH -> "Stretch"
    VideoDisplayMode.ZOOM -> "Zoom"
}

private fun SleepTimerOption.touchLabel() = when (this) {
    SleepTimerOption.OFF -> "Off"
    SleepTimerOption.FIFTEEN_MINUTES -> "15 Minutes"
    SleepTimerOption.THIRTY_MINUTES -> "30 Minutes"
    SleepTimerOption.ONE_HOUR -> "1 Hour"
    SleepTimerOption.TWO_HOURS -> "2 Hours"
    SleepTimerOption.AFTER_THIS_ITEM -> "After This Title"
}

private fun Float.touchSpeedLabel() = if (this == 1f) "Normal" else "${this}×"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TouchPlayer(
    graph: AppGraph,
    route: PlayerRoute,
    onExit: () -> Unit,
    onOpenItem: (PlayerRoute) -> Unit,
    onReturnToLobby: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val roomOptionsScope = rememberCoroutineScope()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val controller = remember(route) { PlaybackController(context, graph, route, onExit, onOpenItem) }
    DisposableEffect(controller, lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> controller.onStart()
                Lifecycle.Event.ON_STOP -> controller.onStop()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            controller.dispose()
        }
    }

    val state by controller.state.collectAsState()
    val caster = graph.caster
    val casting by caster.state.collectAsState()
    val readyToTransfer = !route.offline && route.roomId == null &&
        state.descriptor != null && !state.loading && state.error == null && !state.postPlayMovie
    LaunchedEffect(casting.isConnected, readyToTransfer) {
        if (casting.isConnected && readyToTransfer) {
            val descriptor = state.descriptor ?: return@LaunchedEffect
            val handoff = castHandoffRoute(route, descriptor, state.positionMs)
            val autoplay = state.playWhenReady
            controller.submit(PlaybackIntent.Pause)
            var handedOff = false
            try {
                handedOff = caster.play(handoff, autoplay)
                if (handedOff) controller.exit()
            } finally {
                if (!handedOff && autoplay) controller.resumeAfterCastAttempt()
            }
        }
    }
    val room = state.room
    val roomSnapshot = room?.snapshot
    val lastAction = roomSnapshot?.lastAction
    var roomActionMessage by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(lastAction) {
        roomActionMessage = lastAction?.takeIf { action ->
            action.actorName.isNotBlank() && ((roomSnapshot?.serverNowMs ?: 0L) - action.atMs) <= 4_000
        }?.let { action ->
            when (action.type) {
                "play" -> "${action.actorName} resumed playback"
                "pause" -> "${action.actorName} paused"
                "seek" -> action.positionMs?.let { "${action.actorName} jumped to ${formatTime(it)}" }
                else -> null
            }
        }
        if (roomActionMessage != null) {
            delay(4_000)
            roomActionMessage = null
        }
    }
    var settings by rememberSaveable { mutableStateOf<PlaybackSection?>(null) }
    var roomOptions by rememberSaveable { mutableStateOf(false) }
    var confirmEnd by rememberSaveable { mutableStateOf(false) }
    var dragPosition by remember { mutableStateOf<Float?>(null) }
    var controlsVisible by remember { mutableStateOf(true) }
    var controlInteraction by remember { mutableIntStateOf(0) }
    val activeRoom = room?.takeIf { it.isActive }
    val chatOpen = activeRoom?.chatOpen == true
    val hostDecision = room?.isHost == true && room.snapshot?.sync?.stage == "decision"
    val exploreByTouch = context.getSystemService(AccessibilityManager::class.java)?.isTouchExplorationEnabled == true
    var pipError by remember { mutableStateOf(false) }
    val pip = touchPictureInPicture(
        context.activity() as? ComponentActivity,
        controller.surfacePlayer,
        eligible = route.allowsPictureInPicture(casting.isConnected) && !state.loading && state.error == null && !state.postPlayMovie,
        autoEnter = state.isPlaying && settings == null && dragPosition == null,
        fit = state.videoDisplayMode == VideoDisplayMode.LETTERBOX,
    )
    val keepControls = !touchControlsCanHide(
        playing = state.isPlaying,
        interacting = dragPosition != null || settings != null || roomOptions || confirmEnd || state.confirmLeave,
        needsAttention = exploreByTouch || state.loading || state.buffering || state.error != null ||
            state.terminalRoom || state.nextDeadlineMs != null || room?.status == RoomConnectionStatus.RECONNECTING ||
            hostDecision || pipError || (casting.error != null && route.roomId == null && !route.offline),
    )

    LaunchedEffect(keepControls, controlInteraction, controlsVisible) {
        if (keepControls) controlsVisible = true
        else if (controlsVisible) {
            delay(4_000)
            controlsVisible = false
        }
    }
    fun interact() {
        controlsVisible = true
        controlInteraction++
    }
    fun goBack() {
        if (chatOpen) {
            graph.rooms.setChatOpen(false)
            interact()
        } else if (onReturnToLobby != null && route.roomId != null && !state.terminalRoom) {
            controller.dispose()
            onReturnToLobby()
        } else {
            controller.exit()
        }
    }
    BackHandler {
        when {
            settings != null -> settings = if (settings == PlaybackSection.SETTINGS) null else PlaybackSection.SETTINGS
            dragPosition != null -> dragPosition = null
            else -> goBack()
        }
    }
    ImmersivePlaybackWindow(pinned = pip.active)

    RoomChatDock(
        open = chatOpen,
        modifier = Modifier.background(Color.Black).imePadding(),
        chat = { sidePane ->
            if (activeRoom != null) {
                val horizontalInsets = if (sidePane) WindowInsetsSides.End else WindowInsetsSides.Horizontal
                Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Vertical + horizontalInsets))) {
                    TouchChat(graph, activeRoom, onClose = { graph.rooms.setChatOpen(false); interact() })
                }
            }
        },
    ) {
        val showControls = controlsVisible || keepControls
        Box(Modifier.fillMaxSize()) {
            TouchVideoSurface(controller, state, pip.anchor)
            if (pip.active) return@Box
            Box(
                Modifier.matchParentSize().clickable(
                    interactionSource = null,
                    indication = null,
                    onClickLabel = if (showControls && !keepControls) "Hide Playback Controls" else "Show Playback Controls",
                    role = Role.Button,
                ) {
                    if (showControls && !keepControls) controlsVisible = false else interact()
                },
            )
            if ((state.loading || state.buffering) && state.error == null) {
                CircularProgressIndicator(
                    modifier = Modifier.align(Alignment.Center).size(38.dp),
                    color = Color.White,
                    strokeWidth = 3.dp,
                )
            }
            PlaybackChrome(showControls) {
                val label = when {
                    chatOpen -> "Close Room Chat"
                    route.roomId != null && onReturnToLobby != null && !state.terminalRoom -> "Return to Lobby"
                    else -> "Back"
                }
                Box(Modifier.fillMaxSize()) {
                    PlaybackHeader(
                        title = state.title.ifBlank { "Now Playing" },
                        subtitle = state.subtitle,
                        backLabel = label,
                        onBack = ::goBack,
                        trailing = {
                            if (!route.offline && route.roomId == null && (casting.isAvailable || casting.isConnected)) {
                                CastRouteButton(caster, tint = Color.White)
                            }
                            if (activeRoom != null) {
                                IconButton(onClick = { interact(); roomOptions = true }) {
                                    Icon(painterResource(R.drawable.symbol_more), "Room Options")
                                }
                                IconButton(onClick = {
                                    interact()
                                    graph.rooms.setChatOpen(!chatOpen)
                                }) {
                                    BadgedBox(badge = {
                                        if (activeRoom.unreadChatCount > 0 && !chatOpen) Badge {
                                            Text(activeRoom.unreadChatCount.coerceAtMost(99).toString())
                                        }
                                    }) {
                                        val count = activeRoom.unreadChatCount
                                        val chatLabel = when {
                                            chatOpen -> "Hide Room Chat"
                                            count == 1 -> "Open Room Chat, 1 Unread Message"
                                            count > 1 -> "Open Room Chat, $count Unread Messages"
                                            else -> "Open Room Chat"
                                        }
                                        Icon(painterResource(R.drawable.symbol_list), chatLabel)
                                    }
                                }
                            }
                            IconButton(enabled = (state.descriptor != null || route.offline && !state.loading && state.error == null) &&
                                !state.terminalRoom, onClick = {
                                interact()
                                settings = PlaybackSection.SETTINGS
                            }) { Icon(painterResource(R.drawable.symbol_settings), "Playback Settings") }
                        },
                    )
                    val mayControl = !state.loading && !state.terminalRoom && state.error == null &&
                        (room == null || room.status == RoomConnectionStatus.CONNECTED &&
                            (room.isHost || room.snapshot?.policy?.controlMode == "everyone"))
                    val status = when {
                        state.terminalRoom -> state.roomMessage ?: "This room has ended."
                        state.error != null -> state.error
                        room?.status == RoomConnectionStatus.RECONNECTING -> "Reconnecting to Room…"
                        activeRoom?.isHost == false && activeRoom.snapshot?.policy?.controlMode == "host_only" ->
                            "The host controls playback."
                        else -> state.roomMessage
                    }
                    if (!state.loading && !state.buffering && !state.terminalRoom && state.error == null) {
                        if (state.postPlayMovie) {
                            Button(onClick = controller::watchAgainFromPostPlay, modifier = Modifier.align(Alignment.Center)) {
                                Text("Watch Again")
                            }
                        } else {
                            PlaybackTransport(
                                state = state,
                                mayControl = mayControl,
                                modifier = Modifier.align(Alignment.Center),
                                onIntent = { intent -> interact(); controller.submit(intent) },
                            )
                        }
                    }
                    Column(
                        Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                            .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = .90f))))
                            .safeDrawingPadding().padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        if (status != null) {
                            Text(
                                status,
                                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                                style = MaterialTheme.typography.bodyMedium,
                                color = Color.White,
                            )
                        }
                        if (state.error != null) TextButton(onClick = controller::retry) { Text("Retry") }
                        if (pipError) {
                            Text("Picture-in-picture is unavailable. Check Android settings.", color = Color.White)
                            TextButton(onClick = { pipError = false }) { Text("Dismiss") }
                        }
                        casting.error?.takeIf { route.roomId == null && !route.offline }?.let { message ->
                            Text(message, color = Color.White)
                            TextButton(onClick = caster::clearError) { Text("Dismiss Cast Error") }
                        }
                        if (activeRoom?.canResyncPlayback == true || hostDecision) {
                            TextButton(onClick = { roomOptions = true }) { Text("Sync Options") }
                        }
                        state.nextDeadlineMs?.let { deadline ->
                            NextEpisodeCountdown(
                                title = state.descriptor?.nextItem?.title,
                                deadlineMs = deadline,
                                canCancel = room == null || room.isHost,
                                onPlay = controller::playNextNow,
                                onCancel = controller::cancelNextCountdown,
                            )
                        }
                        if (state.activeSkipCue != null && mayControl && state.nextDeadlineMs == null) {
                            TextButton(onClick = { interact(); controller.skipIntro() }, modifier = Modifier.align(Alignment.End)) {
                                Text(if (state.activeSkipCue?.type == "credits") "Skip Credits" else "Skip Intro")
                            }
                        }
                        if (!state.terminalRoom && state.error == null) {
                            PlaybackScrubber(
                                state = state,
                                dragPosition = dragPosition,
                                enabled = mayControl,
                                onDrag = { dragPosition = it },
                                onCommit = {
                                    dragPosition?.let { controller.submit(PlaybackIntent.SeekTo((it * state.durationMs).toLong())) }
                                    dragPosition = null
                                    interact()
                                },
                            )
                        }
                    }
                }
            }
            roomActionMessage?.let { message ->
                Surface(
                    modifier = Modifier.align(Alignment.TopCenter).safeDrawingPadding().padding(top = 64.dp, start = 12.dp, end = 12.dp),
                    shape = MaterialTheme.shapes.large,
                    color = Color.Black.copy(alpha = .78f),
                    contentColor = Color.White,
                ) {
                    Text(message, Modifier.padding(horizontal = 14.dp, vertical = 8.dp).semantics { liveRegion = LiveRegionMode.Polite })
                }
            }
        }
    }
    if (pip.active) return
    settings?.let { section ->
        PlaybackSettingsSheet(
            state, controller, section, { settings = it },
            offline = route.offline,
            onPictureInPicture = pip.launch?.let { launch ->
                {
                    settings = null
                    pipError = !launch()
                    interact()
                }
            },
            onDismiss = { settings = null; interact() },
        )
    }
    if (roomOptions && room?.isActive == true) {
        RoomOptionsSheet(
            room = room,
            scope = roomOptionsScope,
            onDismiss = { roomOptions = false; interact() },
            onPolicy = graph.rooms::sendPolicy,
            onResync = controller::resyncRoom,
            onContinue = controller::continueRoomWithoutMissingViewers,
            onUsePosition = controller::useLastConfirmedRoomPosition,
            onTransfer = controller::transferRoomHost,
            onLeave = { roomOptions = false; controller.requestLeave() },
            onEnd = { roomOptions = false; confirmEnd = true },
        )
    }
    if (confirmEnd && room?.isHost == true && room.isActive) {
        AlertDialog(
            onDismissRequest = { confirmEnd = false },
            title = { Text("End Watch Together?") },
            text = { Text("This ends playback for everyone in the room.") },
            dismissButton = { TextButton(onClick = { confirmEnd = false }) { Text("Keep Room Open") } },
            confirmButton = { TextButton(onClick = { confirmEnd = false; controller.endRoom() }) { Text("End Room") } },
        )
    }
    if (state.confirmLeave) {
        AlertDialog(
            onDismissRequest = controller::cancelLeave,
            title = { Text("Leave Watch Together?") },
            confirmButton = { TextButton(onClick = controller::confirmLeave) { Text("Leave Room") } },
            dismissButton = { TextButton(onClick = controller::cancelLeave) { Text("Keep Watching") } },
        )
    }
}

@Composable
private fun BoxScope.PlaybackChrome(visible: Boolean, content: @Composable () -> Unit) {
    AnimatedVisibility(visible, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.matchParentSize()) { content() }
}

@androidx.annotation.OptIn(UnstableApi::class)
@Composable
private fun TouchVideoSurface(controller: PlaybackController, state: PlaybackUiState, modifier: Modifier = Modifier) {
    AndroidView(
        factory = { context ->
            PlayerView(context).apply {
                useController = false
                player = controller.surfacePlayer
                keepScreenOn = true
            }
        },
        update = { view ->
            if (view.player !== controller.surfacePlayer) view.player = controller.surfacePlayer
            view.resizeMode = when (state.videoDisplayMode) {
                VideoDisplayMode.LETTERBOX -> AspectRatioFrameLayout.RESIZE_MODE_FIT
                VideoDisplayMode.STRETCH -> AspectRatioFrameLayout.RESIZE_MODE_FILL
                VideoDisplayMode.ZOOM -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
            }
            view.subtitleView?.let { subtitles ->
                subtitles.setStyle(
                    CaptionStyleCompat(
                        AndroidColor.argb(state.subtitleBrightness.alpha, 255, 255, 255),
                        AndroidColor.argb(state.subtitleBackground.alpha, 0, 0, 0),
                        AndroidColor.TRANSPARENT,
                        CaptionStyleCompat.EDGE_TYPE_DROP_SHADOW,
                        AndroidColor.BLACK,
                        null,
                    ),
                )
                subtitles.setFractionalTextSize(state.subtitleSize.fraction)
            }
        },
        modifier = modifier.fillMaxSize(),
        onRelease = { it.player = null },
    )
}

@Composable
private fun PlaybackHeader(
    title: String,
    subtitle: String?,
    backLabel: String,
    onBack: () -> Unit,
    trailing: @Composable () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth()
            .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = .92f), Color.Transparent)))
            .safeDrawingPadding().padding(horizontal = 4.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onBack) { Icon(painterResource(R.drawable.symbol_back), backLabel, tint = Color.White) }
        Column(Modifier.weight(1f).padding(horizontal = 4.dp)) {
            Text(title, color = Color.White, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (!subtitle.isNullOrBlank()) {
                Text(subtitle, color = Color.White.copy(alpha = .80f), style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        trailing()
    }
}

@Composable
private fun PlaybackTransport(
    state: PlaybackUiState,
    mayControl: Boolean,
    modifier: Modifier = Modifier,
    onIntent: (PlaybackIntent) -> Unit,
) {
    val room = state.room
    val pause = room?.snapshot?.playRequested ?: state.playWhenReady
    val centerLabel = when {
        pause -> "Pause"
        room?.snapshot?.phase == "lobby" && room.isHost -> "Start Watching"
        else -> "Play"
    }
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
        TransportButton(R.drawable.symbol_rewind, "Back 10 Seconds", mayControl) { onIntent(PlaybackIntent.SeekBy(-10_000)) }
        TransportButton(
            if (pause) R.drawable.symbol_pause else R.drawable.symbol_play,
            centerLabel,
            mayControl,
            primary = true,
        ) { onIntent(if (pause) PlaybackIntent.Pause else PlaybackIntent.Play) }
        TransportButton(R.drawable.symbol_forward, "Forward 10 Seconds", mayControl) { onIntent(PlaybackIntent.SeekBy(10_000)) }
    }
}

@Composable
private fun TransportButton(
    @DrawableRes symbol: Int,
    label: String,
    enabled: Boolean,
    primary: Boolean = false,
    onClick: () -> Unit,
) {
    IconButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.size(if (primary) 64.dp else 48.dp)
            .background(if (primary) Color.White.copy(alpha = .95f) else Color.Black.copy(alpha = .74f), CircleShape),
    ) {
        Icon(
            painterResource(symbol),
            contentDescription = label,
            tint = (if (primary) Color.Black else Color.White).copy(alpha = if (enabled) 1f else .36f),
            modifier = Modifier.size(if (primary) 30.dp else 24.dp),
        )
    }
}

@Composable
private fun PlaybackScrubber(
    state: PlaybackUiState,
    dragPosition: Float?,
    enabled: Boolean,
    onDrag: (Float) -> Unit,
    onCommit: () -> Unit,
) {
    val duration = state.durationMs.coerceAtLeast(1L)
    val fraction = dragPosition ?: (state.positionMs.toDouble() / duration).coerceIn(0.0, 1.0).toFloat()
    val elapsed = formatTime(dragPosition?.let { (it * duration).toLong() } ?: state.positionMs)
    val total = formatTime(state.durationMs)
    Slider(
        value = fraction,
        onValueChange = onDrag,
        onValueChangeFinished = onCommit,
        enabled = enabled && duration > 1L,
        modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Playback Position" },
    )
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(elapsed, style = MaterialTheme.typography.labelMedium, color = Color.White)
        Text(total, style = MaterialTheme.typography.labelMedium, color = Color.White)
    }
}

@Composable
private fun NextEpisodeCountdown(
    title: String?,
    deadlineMs: Long,
    canCancel: Boolean,
    onPlay: () -> Unit,
    onCancel: () -> Unit,
) {
    var seconds by remember(deadlineMs) { mutableStateOf(0L) }
    LaunchedEffect(deadlineMs) {
        do {
            seconds = ((deadlineMs - SystemClock.elapsedRealtime() + 999) / 1_000).coerceAtLeast(0)
            if (seconds > 0) delay(225)
        } while (seconds > 0)
    }
    Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)) {
            Text("Next Episode in ${seconds}s", style = MaterialTheme.typography.titleSmall)
            title?.let { Text(it, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium) }
            if (canCancel) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = onCancel) { Text("Cancel Autoplay") }
                    Button(onClick = onPlay) { Text("Play Next") }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PlaybackSettingsSheet(
    state: PlaybackUiState,
    controller: PlaybackController,
    section: PlaybackSection,
    onSection: (PlaybackSection) -> Unit,
    offline: Boolean,
    onPictureInPicture: (() -> Unit)?,
    onDismiss: () -> Unit,
) {
    val descriptor = state.descriptor
    if (descriptor == null && !offline) return
    val tracks = descriptor?.tracks
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            if (section != PlaybackSection.SETTINGS) {
                IconButton(onClick = { onSection(PlaybackSection.SETTINGS) }) {
                    Icon(painterResource(R.drawable.symbol_back), "Back to Playback Settings")
                }
            }
            Text(section.title, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
            IconButton(onClick = onDismiss) { Icon(painterResource(R.drawable.symbol_close), "Close Playback Settings") }
        }
        val scroll = androidx.compose.runtime.key(section) { rememberScrollState() }
        Column(Modifier.fillMaxWidth().verticalScroll(scroll).padding(bottom = 16.dp)) {
            when (section) {
                PlaybackSection.SETTINGS -> {
                    if (descriptor != null && tracks != null) {
                        PlaybackSettingRow(
                            PlaybackSection.AUDIO,
                            tracks.audio.firstOrNull { it.streamId == tracks.selectedAudioStreamId }?.title,
                            { onSection(PlaybackSection.AUDIO) },
                        )
                        PlaybackSettingRow(
                            PlaybackSection.SUBTITLES,
                            tracks.subtitles.firstOrNull { it.streamId == tracks.selectedSubtitleStreamId }?.title ?: "Off",
                            { onSection(PlaybackSection.SUBTITLES) },
                        )
                        PlaybackSettingRow(
                            PlaybackSection.QUALITY,
                            descriptor.quality.options.firstOrNull { it.id == descriptor.quality.requested }?.label,
                            { onSection(PlaybackSection.QUALITY) },
                        )
                    }
                    if (offline && state.localAudio.isNotEmpty()) {
                        PlaybackSettingRow(PlaybackSection.AUDIO, state.localAudio.firstOrNull { it.selected }?.title) {
                            onSection(PlaybackSection.AUDIO)
                        }
                    }
                    if (offline && state.localSubtitles.isNotEmpty()) {
                        PlaybackSettingRow(PlaybackSection.SUBTITLES, state.localSubtitles.firstOrNull { it.selected }?.title ?: "Off") {
                            onSection(PlaybackSection.SUBTITLES)
                        }
                    }
                    PlaybackSettingRow(PlaybackSection.DISPLAY, state.videoDisplayMode.touchLabel()) { onSection(PlaybackSection.DISPLAY) }
                    if (state.room == null) {
                        onPictureInPicture?.let { launch ->
                            ListItem(headlineContent = { Text("Picture-in-Picture") }, modifier = Modifier.clickable(onClick = launch))
                        }
                        PlaybackSettingRow(PlaybackSection.SPEED, state.playbackSpeed.touchSpeedLabel()) { onSection(PlaybackSection.SPEED) }
                        PlaybackSettingRow(PlaybackSection.SLEEP, state.sleepTimer.option.touchLabel()) { onSection(PlaybackSection.SLEEP) }
                        if (!offline) {
                            PlaybackSwitch("Autoplay Next Episode", state.autoPlayNextEpisode, onToggle = controller::setAutoPlay)
                            state.autoPlayError?.let { Text(it, modifier = Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.error) }
                        }
                    }
                }
                PlaybackSection.AUDIO -> if (offline) {
                    state.localAudio.forEach { track ->
                        PlaybackChoice(track.title, track.selected) { controller.selectLocalTrack(C.TRACK_TYPE_AUDIO, track) }
                    }
                } else {
                    if (tracks?.audio.isNullOrEmpty()) Text("No audio tracks are available.", Modifier.padding(16.dp))
                    tracks?.audio.orEmpty().forEach { track ->
                        PlaybackChoice(track.title, track.streamId == tracks?.selectedAudioStreamId) { controller.selectAudio(track) }
                    }
                }
                PlaybackSection.SUBTITLES -> if (offline) {
                    PlaybackChoice("Off", state.localSubtitles.none { it.selected }) { controller.selectLocalTrack(C.TRACK_TYPE_TEXT, null) }
                    state.localSubtitles.forEach { track ->
                        PlaybackChoice(track.title, track.selected) { controller.selectLocalTrack(C.TRACK_TYPE_TEXT, track) }
                    }
                } else {
                    PlaybackChoice("Off", tracks?.selectedSubtitleStreamId == null) { controller.selectSubtitle(null) }
                    tracks?.subtitles.orEmpty().forEach { track ->
                        PlaybackChoice(track.title, track.streamId == tracks?.selectedSubtitleStreamId) { controller.selectSubtitle(track) }
                    }
                }
                PlaybackSection.QUALITY -> descriptor?.quality?.options.orEmpty().forEach { quality ->
                    PlaybackChoice(quality.label, descriptor?.quality?.requested == quality.id) { controller.selectQuality(quality.id) }
                }
                PlaybackSection.DISPLAY -> VideoDisplayMode.entries.forEach { mode ->
                    PlaybackChoice(mode.touchLabel(), state.videoDisplayMode == mode) { controller.selectDisplayMode(mode) }
                }
                PlaybackSection.SPEED -> PLAYBACK_SPEEDS.forEach { speed ->
                    PlaybackChoice(speed.touchSpeedLabel(), state.playbackSpeed == speed) { controller.selectSpeed(speed) }
                }
                PlaybackSection.SLEEP -> SleepTimerOption.entries.forEach { timer ->
                    PlaybackChoice(timer.touchLabel(), state.sleepTimer.option == timer) { controller.selectSleepTimer(timer) }
                }
            }
        }
    }
}

@Composable
private fun PlaybackSettingRow(section: PlaybackSection, current: String?, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(section.title) },
        supportingContent = current?.let { { Text(it) } },
        trailingContent = { Icon(painterResource(R.drawable.symbol_chevron), contentDescription = null) },
        modifier = Modifier.clickable(onClick = onClick),
    )
}

@Composable
private fun PlaybackChoice(title: String, selected: Boolean, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(title) },
        leadingContent = { RadioButton(selected, onClick = null) },
        modifier = Modifier.selectable(selected, role = Role.RadioButton, onClick = onClick),
    )
}

@Composable
private fun PlaybackSwitch(title: String, checked: Boolean, enabled: Boolean = true, onToggle: (Boolean) -> Unit) {
    ListItem(
        headlineContent = { Text(title) },
        trailingContent = { Switch(checked, onCheckedChange = null, enabled = enabled) },
        modifier = Modifier.toggleable(checked, enabled = enabled, role = Role.Switch, onValueChange = onToggle),
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RoomOptionsSheet(
    room: RoomUiState,
    scope: CoroutineScope,
    onDismiss: () -> Unit,
    onPolicy: suspend (Boolean?, String?, Boolean?) -> Boolean,
    onResync: () -> Unit,
    onContinue: () -> Unit,
    onUsePosition: () -> Unit,
    onTransfer: (String) -> Unit,
    onLeave: () -> Unit,
    onEnd: () -> Unit,
) {
    val snapshot = room.snapshot
    val context = LocalContext.current
    var updatingPolicy by remember { mutableStateOf(false) }
    var policyError by remember { mutableStateOf(false) }
    fun changePolicy(autoAdvance: Boolean? = null, mode: String? = null, openToServer: Boolean? = null) {
        updatingPolicy = true
        policyError = false
        scope.launch {
            try {
                policyError = !onPolicy(autoAdvance, mode, openToServer)
            } finally {
                updatingPolicy = false
            }
        }
    }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Text("Room Options", Modifier.padding(horizontal = 16.dp, vertical = 4.dp), style = MaterialTheme.typography.titleLarge)
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
            room.playbackStatus(context).forEach { Text(it, Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) }
            val policy = snapshot?.policy
            if (room.isHost && policy != null) {
                val enabled = room.status == RoomConnectionStatus.CONNECTED && !updatingPolicy
                PlaybackSwitch("Host Only Controls", policy.controlMode == "host_only", enabled) { hostOnly ->
                    changePolicy(mode = if (hostOnly) "host_only" else "everyone")
                }
                PlaybackSwitch("Autoplay Next Episode in Room", policy.autoAdvance, enabled) { autoPlay ->
                    changePolicy(autoAdvance = autoPlay)
                }
                PlaybackSwitch("Open to Server", snapshot.openToServer, enabled) { open ->
                    changePolicy(openToServer = open)
                }
                if (policyError) Text("Couldn’t update room controls. Try again.", Modifier.padding(16.dp), color = MaterialTheme.colorScheme.error)
            }
            if (room.canResyncPlayback) {
                TextButton(onClick = onResync, modifier = Modifier.padding(horizontal = 8.dp)) {
                    Text(stringResource(R.string.room_resync_playback))
                }
            }
            val sync = snapshot?.sync
            if (sync?.stage == "decision" && room.isHost && room.status == RoomConnectionStatus.CONNECTED) {
                if (sync.needsPosition && sync.lastConfirmedPositionMs != null) {
                    TextButton(onClick = onUsePosition, modifier = Modifier.padding(horizontal = 8.dp)) {
                        Text("${stringResource(R.string.room_use_last_confirmed_position)} (${formatTime(sync.lastConfirmedPositionMs)})")
                    }
                }
                if (sync.canContinue && room.participant?.ready == true) {
                    TextButton(onClick = onContinue, modifier = Modifier.padding(horizontal = 8.dp)) {
                        Text(stringResource(R.string.room_continue_without_waiting))
                    }
                }
                if (room.participant?.ready != true) room.readyHostCandidates.forEach { candidate ->
                    TextButton(onClick = { onTransfer(candidate.participantId) }, modifier = Modifier.padding(horizontal = 8.dp)) {
                        Text(stringResource(R.string.room_transfer_host_to, candidate.displayName))
                    }
                }
            }
            HorizontalDivider()
            TextButton(onClick = onLeave, modifier = Modifier.padding(horizontal = 8.dp)) { Text("Leave Room") }
            if (room.isHost && room.status == RoomConnectionStatus.CONNECTED) {
                TextButton(onClick = onEnd, modifier = Modifier.padding(horizontal = 8.dp)) {
                    Text("End Room", color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
}

@Composable
private fun ImmersivePlaybackWindow(pinned: Boolean = false) {
    val view = LocalView.current
    val window = view.context.activity()?.window ?: return
    val controller = remember(window, view) { WindowCompat.getInsetsController(window, view) }
    val imeVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    DisposableEffect(window, view) {
        val previousBehavior = controller.systemBarsBehavior
        val priorInsets = ViewCompat.getRootWindowInsets(view)
        onDispose {
            if (priorInsets == null || priorInsets.isVisible(WindowInsetsCompat.Type.statusBars())) {
                controller.show(WindowInsetsCompat.Type.statusBars())
            }
            if (priorInsets == null || priorInsets.isVisible(WindowInsetsCompat.Type.navigationBars())) {
                controller.show(WindowInsetsCompat.Type.navigationBars())
            }
            controller.systemBarsBehavior = previousBehavior
        }
    }
    LaunchedEffect(controller, pinned, imeVisible) {
        if (!pinned) {
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            if (!imeVisible) controller.hide(WindowInsetsCompat.Type.systemBars())
        }
    }
}

private tailrec fun Context.activity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.activity()
    else -> null
}

private val youTubeVideoId = Regex("[A-Za-z0-9_-]{11}")

@Composable
internal fun TouchTrailer(title: String, trailerId: String, onExit: () -> Unit) {
    BackHandler(onBack = onExit)
    ImmersivePlaybackWindow()
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val validId = trailerId.takeIf(youTubeVideoId::matches)
    Column(Modifier.fillMaxSize().background(Color.Black)) {
        PlaybackHeader(title, "Trailer", backLabel = "Back", onBack = onExit) {
            if (validId != null) TextButton(onClick = {
                runCatching {
                    val watchUrl = Uri.parse("https://www.youtube.com/watch?v=$validId")
                    context.startActivity(Intent(Intent.ACTION_VIEW, watchUrl))
                }
            }) { Text("Open in YouTube") }
        }
        if (validId != null) {
            var webView by remember(validId) { mutableStateOf<WebView?>(null) }
            DisposableEffect(webView, lifecycle) {
                val view = webView
                val observer = LifecycleEventObserver { _, event ->
                    when (event) {
                        Lifecycle.Event.ON_RESUME -> view?.onResume()
                        Lifecycle.Event.ON_PAUSE -> view?.onPause()
                        else -> Unit
                    }
                }
                lifecycle.addObserver(observer)
                onDispose { lifecycle.removeObserver(observer) }
            }
            androidx.compose.runtime.key(validId) {
                AndroidView(
                    factory = { ctx ->
                        WebView(ctx).apply {
                            setBackgroundColor(AndroidColor.BLACK)
                            keepScreenOn = true
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            settings.allowFileAccess = false
                            settings.allowContentAccess = false
                            settings.mediaPlaybackRequiresUserGesture = false
                            webViewClient = object : WebViewClient() {
                                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
                                    request.isForMainFrame &&
                                        (request.url.scheme != "https" || request.url.host != "www.youtube.com" ||
                                            request.url.path != "/embed/$validId")
                            }
                            // YouTube requires the embedding app's identity in the Referer header for WebView clients.
                            loadUrl(
                                "https://www.youtube.com/embed/$validId?autoplay=1&playsinline=1&fs=0",
                                mapOf("Referer" to "https://${context.packageName}/"),
                            )
                            webView = this
                        }
                    },
                    modifier = Modifier.weight(1f).fillMaxWidth().safeDrawingPadding(),
                    onRelease = {
                        it.stopLoading()
                        it.destroy()
                        if (webView === it) webView = null
                    },
                )
            }
        } else {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Text("This trailer is unavailable.", color = Color.White)
            }
        }
    }
}
