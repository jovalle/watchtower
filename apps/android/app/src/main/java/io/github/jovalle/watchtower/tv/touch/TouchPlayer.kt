package io.github.jovalle.watchtower.tv.touch

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.ActivityInfo
import android.graphics.Color as AndroidColor
import android.net.Uri
import android.os.SystemClock
import android.view.accessibility.AccessibilityManager
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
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
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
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
import io.github.jovalle.watchtower.tv.navigation.PlayerRoute
import io.github.jovalle.watchtower.tv.playback.PLAYBACK_SPEEDS
import io.github.jovalle.watchtower.tv.playback.PlaybackController
import io.github.jovalle.watchtower.tv.playback.PlaybackIntent
import io.github.jovalle.watchtower.tv.playback.PlaybackUiState
import io.github.jovalle.watchtower.tv.playback.SleepTimerOption
import io.github.jovalle.watchtower.tv.playback.formatTime
import io.github.jovalle.watchtower.tv.rooms.RoomConnectionStatus
import io.github.jovalle.watchtower.tv.rooms.RoomUiState
import io.github.jovalle.watchtower.tv.rooms.canResyncPlayback
import io.github.jovalle.watchtower.tv.rooms.playbackStatus
import io.github.jovalle.watchtower.tv.settings.VideoDisplayMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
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

private data class SeekFeedback(val deltaSeconds: Int, val generation: Int)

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
    val activity = remember(context) { context.activity() }
    val haptic = LocalHapticFeedback.current
    val roomOptionsScope = rememberCoroutineScope()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val controller = remember(route) { PlaybackController(context, graph, route, onExit, onOpenItem) }

    var landscapeLocked by rememberSaveable { mutableStateOf(false) }
    DisposableEffect(activity) {
        onDispose {
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }
    LaunchedEffect(activity, landscapeLocked) {
        activity?.requestedOrientation = if (landscapeLocked) {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        } else {
            ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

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
            action.actorName.isNotBlank() && ((roomSnapshot.serverNowMs) - action.atMs) <= 4_000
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
    var screenLocked by rememberSaveable { mutableStateOf(false) }
    var lockHintVisible by remember { mutableStateOf(false) }
    var lockHintPulse by remember { mutableIntStateOf(0) }
    var showRemainingTime by rememberSaveable { mutableStateOf(false) }
    var seekFeedback by remember { mutableStateOf<SeekFeedback?>(null) }
    var surfaceWidthPx by remember { mutableIntStateOf(0) }

    val activeRoom = room?.takeIf { it.isActive }
    val chatOpen = activeRoom?.chatOpen == true
    val hostDecision = room?.isHost == true && room.snapshot?.sync?.stage == "decision"
    val exploreByTouch = context.getSystemService(AccessibilityManager::class.java)?.isTouchExplorationEnabled == true
    var pipError by remember { mutableStateOf(false) }
    val pip = touchPictureInPicture(
        activity as? ComponentActivity,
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

    val mayControl = !state.loading && !state.terminalRoom && state.error == null &&
        (room == null || room.status == RoomConnectionStatus.CONNECTED &&
            (room.isHost || room.snapshot?.policy?.controlMode == "everyone"))
    val canOpenSettings = (state.descriptor != null || route.offline) && !state.terminalRoom

    LaunchedEffect(keepControls, controlInteraction, controlsVisible) {
        if (keepControls) controlsVisible = true
        else if (controlsVisible) {
            delay(4_000)
            controlsVisible = false
        }
    }
    LaunchedEffect(screenLocked, lockHintPulse) {
        if (screenLocked && lockHintVisible) {
            delay(3_000)
            lockHintVisible = false
        }
    }
    LaunchedEffect(seekFeedback) {
        if (seekFeedback != null) {
            delay(750)
            seekFeedback = null
        }
    }
    LaunchedEffect(state.error, state.terminalRoom, state.postPlayMovie) {
        if (state.error != null || state.terminalRoom || state.postPlayMovie) {
            screenLocked = false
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
            screenLocked -> {
                lockHintVisible = true
                lockHintPulse++
            }
            settings != null -> settings = if (settings == PlaybackSection.SETTINGS) null else PlaybackSection.SETTINGS
            dragPosition != null -> dragPosition = null
            else -> goBack()
        }
    }
    ImmersivePlaybackWindow(pinned = pip.active)

    TouchRoomChatDock(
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
        val showControls = !screenLocked && (controlsVisible || keepControls)
        val latestShowControls by rememberUpdatedState(showControls)
        val latestKeepControls by rememberUpdatedState(keepControls)
        val latestLocked by rememberUpdatedState(screenLocked)
        val latestMayControl by rememberUpdatedState(mayControl)

        Box(Modifier.fillMaxSize().onSizeChanged { surfaceWidthPx = it.width }) {
            TouchVideoSurface(controller, state, pip.anchor)
            if (pip.active) return@Box

            // Gesture layer: single tap toggles controls (or lock hint); double-tap left/right thirds seeks -10s/+10s.
            Box(
                Modifier.matchParentSize()
                    .pointerInput(controller) {
                        detectTapGestures(
                            onTap = {
                                if (latestLocked) {
                                    lockHintVisible = !lockHintVisible
                                    lockHintPulse++
                                } else if (latestShowControls && !latestKeepControls) {
                                    controlsVisible = false
                                } else {
                                    interact()
                                }
                            },
                            onDoubleTap = { offset ->
                                if (latestLocked || !latestMayControl) return@detectTapGestures
                                val width = surfaceWidthPx.toFloat().coerceAtLeast(1f)
                                val deltaSec = when {
                                    offset.x < width / 3f -> -10
                                    offset.x > width * 2f / 3f -> 10
                                    else -> 0
                                }
                                if (deltaSec != 0) {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    controller.submit(PlaybackIntent.SeekBy(deltaSec * 1_000L))
                                    val prior = seekFeedback
                                    val nextDelta = if (prior != null && (prior.deltaSeconds > 0) == (deltaSec > 0)) {
                                        prior.deltaSeconds + deltaSec
                                    } else deltaSec
                                    seekFeedback = SeekFeedback(nextDelta, (prior?.generation ?: 0) + 1)
                                }
                            },
                        )
                    },
            )

            // Double-tap seek visual feedback pills (left / right).
            val feedback = seekFeedback
            AnimatedVisibility(
                visible = feedback != null && feedback.deltaSeconds < 0,
                enter = fadeIn() + scaleIn(initialScale = 0.88f),
                exit = fadeOut() + scaleOut(targetScale = 0.92f),
                modifier = Modifier.align(Alignment.CenterStart).padding(start = 36.dp),
            ) {
                SeekFeedbackPill(
                    icon = R.drawable.symbol_rewind,
                    label = "${feedback?.deltaSeconds ?: -10}s",
                )
            }
            AnimatedVisibility(
                visible = feedback != null && feedback.deltaSeconds > 0,
                enter = fadeIn() + scaleIn(initialScale = 0.88f),
                exit = fadeOut() + scaleOut(targetScale = 0.92f),
                modifier = Modifier.align(Alignment.CenterEnd).padding(end = 36.dp),
            ) {
                SeekFeedbackPill(
                    icon = R.drawable.symbol_forward,
                    label = "+${feedback?.deltaSeconds ?: 10}s",
                )
            }

            if ((state.loading || state.buffering) && state.error == null) {
                CircularProgressIndicator(
                    modifier = Modifier.align(Alignment.Center).size(42.dp),
                    color = MaterialTheme.colorScheme.primary,
                    strokeWidth = 3.dp,
                )
            }

            // Elevated Playback Error card (always visible & actionable).
            if (state.error != null) {
                Surface(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(horizontal = 24.dp)
                        .widthIn(max = 420.dp),
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.96f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
                ) {
                    Column(
                        Modifier.padding(22.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(
                            "Playback Error",
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            state.error.orEmpty(),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        )
                        Button(
                            onClick = controller::retry,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        ) {
                            Text("Retry")
                        }
                        if (canOpenSettings) {
                            OutlinedButton(
                                onClick = {
                                    interact()
                                    settings = PlaybackSection.SETTINGS
                                },
                                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                            ) {
                                Text("Playback Settings")
                            }
                        }
                        TextButton(onClick = ::goBack) { Text("Go Back") }
                    }
                }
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
                                TouchCastButton(caster, tint = Color.White)
                            }
                            if (activeRoom != null) {
                                IconButton(onClick = { interact(); roomOptions = true }) {
                                    Icon(painterResource(R.drawable.symbol_more), "Room Options", tint = Color.White)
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
                                        Icon(painterResource(R.drawable.symbol_chat), chatLabel, tint = Color.White)
                                    }
                                }
                            }
                            IconButton(
                                enabled = canOpenSettings,
                                onClick = {
                                    interact()
                                    settings = PlaybackSection.SETTINGS
                                },
                            ) { Icon(painterResource(R.drawable.symbol_settings), "Playback Settings", tint = Color.White) }
                        },
                    )

                    val status = when {
                        state.terminalRoom -> state.roomMessage ?: "This room has ended."
                        room?.status == RoomConnectionStatus.RECONNECTING -> "Reconnecting to Room…"
                        activeRoom?.isHost == false && activeRoom.snapshot?.policy?.controlMode == "host_only" ->
                            "The host controls playback."
                        else -> state.roomMessage
                    }

                    if (!state.loading && !state.buffering && !state.terminalRoom && state.error == null) {
                        if (state.postPlayMovie) {
                            Surface(
                                modifier = Modifier.align(Alignment.Center).padding(horizontal = 24.dp).widthIn(max = 360.dp),
                                shape = RoundedCornerShape(20.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.94f),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
                            ) {
                                Column(
                                    Modifier.padding(20.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Text(
                                        state.title.ifBlank { "Finished Playing" },
                                        style = MaterialTheme.typography.titleLarge,
                                        textAlign = TextAlign.Center,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Button(
                                        onClick = controller::watchAgainFromPostPlay,
                                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                                    ) {
                                        Icon(painterResource(R.drawable.symbol_restart), null, Modifier.size(18.dp))
                                        Spacer(Modifier.width(8.dp))
                                        Text("Watch Again")
                                    }
                                    OutlinedButton(
                                        onClick = ::goBack,
                                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                                    ) {
                                        Text("Back to Details")
                                    }
                                }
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

                    if (state.error == null) {
                        Column(
                            Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = .92f))))
                                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            if (status != null) {
                                Text(
                                    status,
                                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = Color.White,
                                )
                            }
                            if (pipError) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(
                                        "Picture-in-picture is unavailable. Check Android settings.",
                                        modifier = Modifier.weight(1f),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = Color.White,
                                    )
                                    TextButton(onClick = { pipError = false }) { Text("Dismiss") }
                                }
                            }
                            casting.error?.takeIf { route.roomId == null && !route.offline }?.let { message ->
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(message, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = Color.White)
                                    TextButton(onClick = caster::clearError) { Text("Dismiss") }
                                }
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
                            if (!state.terminalRoom && !state.postPlayMovie) {
                                PlaybackScrubber(
                                    state = state,
                                    dragPosition = dragPosition,
                                    enabled = mayControl,
                                    showRemaining = showRemainingTime,
                                    onToggleRemaining = {
                                        interact()
                                        showRemainingTime = !showRemainingTime
                                    },
                                    onDrag = { dragPosition = it },
                                    onCommit = {
                                        dragPosition?.let { controller.submit(PlaybackIntent.SeekTo((it * state.durationMs).toLong())) }
                                        dragPosition = null
                                        interact()
                                    },
                                )
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    if (state.room == null) {
                                        PlayerQuickAction(
                                            icon = R.drawable.symbol_forward,
                                            label = if (state.playbackSpeed == 1f) "Speed" else state.playbackSpeed.touchSpeedLabel(),
                                            active = state.playbackSpeed != 1f,
                                            onClick = { interact(); settings = PlaybackSection.SPEED },
                                        )
                                    }
                                    PlayerQuickAction(
                                        icon = R.drawable.symbol_lock,
                                        label = "Lock",
                                        onClick = {
                                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                            screenLocked = true
                                            lockHintVisible = true
                                            lockHintPulse++
                                        },
                                    )
                                    if (canOpenSettings) {
                                        PlayerQuickAction(
                                            icon = R.drawable.symbol_subtitles,
                                            label = "Subtitles & Audio",
                                            onClick = { interact(); settings = PlaybackSection.SUBTITLES },
                                        )
                                        PlayerQuickAction(
                                            icon = R.drawable.symbol_grid,
                                            label = state.videoDisplayMode.touchLabel(),
                                            active = state.videoDisplayMode != VideoDisplayMode.LETTERBOX,
                                            onClick = { interact(); settings = PlaybackSection.DISPLAY },
                                        )
                                    }
                                    pip.launch?.let { launch ->
                                        PlayerQuickAction(
                                            icon = R.drawable.symbol_pip,
                                            label = "PiP",
                                            onClick = {
                                                pipError = !launch()
                                                interact()
                                            },
                                        )
                                    }
                                    PlayerQuickAction(
                                        icon = R.drawable.symbol_rotate,
                                        label = if (landscapeLocked) "Unlock Rotation" else "Rotate",
                                        active = landscapeLocked,
                                        onClick = {
                                            interact()
                                            landscapeLocked = !landscapeLocked
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Independent floating Skip Intro / Skip Credits pill (always visible even when controls are hidden!).
            val skipCue = state.activeSkipCue
            val showSkip = !screenLocked && skipCue != null && mayControl && state.nextDeadlineMs == null && !state.postPlayMovie
            val skipBottomPadding by animateDpAsState(if (showControls) 160.dp else 24.dp, label = "Skip Cue Offset")
            AnimatedVisibility(
                visible = showSkip,
                enter = fadeIn() + scaleIn(initialScale = 0.92f),
                exit = fadeOut() + scaleOut(targetScale = 0.92f),
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
                    .padding(end = 20.dp, bottom = skipBottomPadding),
            ) {
                Button(
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        controller.skipIntro()
                    },
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                    ),
                    contentPadding = PaddingValues(horizontal = 18.dp, vertical = 12.dp),
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(
                        if (skipCue?.type == "credits") "Skip Credits" else "Skip Intro",
                        fontWeight = FontWeight.SemiBold,
                    )
                    Spacer(Modifier.width(6.dp))
                    Icon(painterResource(R.drawable.symbol_next), null, Modifier.size(18.dp))
                }
            }

            // Screen Lock indicator & unlock pill.
            AnimatedVisibility(
                visible = screenLocked && lockHintVisible,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
                    .padding(bottom = 28.dp),
            ) {
                Surface(
                    shape = CircleShape,
                    color = Color.Black.copy(alpha = 0.82f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.7f)),
                    modifier = Modifier
                        .defaultMinSize(minHeight = 48.dp)
                        .clip(CircleShape)
                        .clickable(role = Role.Button, onClickLabel = "Unlock Screen") {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            screenLocked = false
                            lockHintVisible = false
                            interact()
                        },
                ) {
                    Row(
                        Modifier.padding(horizontal = 18.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            painterResource(R.drawable.symbol_lock),
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                            tint = MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            "Locked · Tap to Unlock",
                            style = MaterialTheme.typography.labelLarge,
                            color = Color.White,
                        )
                    }
                }
            }

            roomActionMessage?.let { message ->
                Surface(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                        .padding(top = 60.dp, start = 12.dp, end = 12.dp),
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
private fun SeekFeedbackPill(@DrawableRes icon: Int, label: String) {
    Surface(
        shape = CircleShape,
        color = Color.Black.copy(alpha = 0.72f),
    ) {
        Row(
            Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
            Text(label, style = MaterialTheme.typography.titleMedium, color = Color.White, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun PlayerQuickAction(
    @DrawableRes icon: Int,
    label: String,
    active: Boolean = false,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(
            painterResource(icon),
            contentDescription = null,
            modifier = Modifier.size(18.dp),
            tint = if (active) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.9f),
        )
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            color = if (active) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.9f),
            maxLines = 1,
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
            .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = .90f), Color.Transparent)))
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
            .padding(horizontal = 4.dp, vertical = 4.dp),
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
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(32.dp), verticalAlignment = Alignment.CenterVertically) {
        SeekTransportButton(
            symbol = R.drawable.symbol_rewind,
            badge = "-10s",
            label = "Back 10 Seconds",
            enabled = mayControl,
        ) { onIntent(PlaybackIntent.SeekBy(-10_000)) }

        IconButton(
            onClick = { onIntent(if (pause) PlaybackIntent.Pause else PlaybackIntent.Play) },
            enabled = mayControl,
            modifier = Modifier
                .size(68.dp)
                .background(MaterialTheme.colorScheme.primary.copy(alpha = if (mayControl) 0.96f else 0.4f), CircleShape),
        ) {
            Icon(
                painterResource(if (pause) R.drawable.symbol_pause else R.drawable.symbol_play_filled),
                contentDescription = centerLabel,
                tint = MaterialTheme.colorScheme.onPrimary.copy(alpha = if (mayControl) 1f else 0.5f),
                modifier = Modifier.size(32.dp),
            )
        }

        SeekTransportButton(
            symbol = R.drawable.symbol_forward,
            badge = "+10s",
            label = "Forward 10 Seconds",
            enabled = mayControl,
        ) { onIntent(PlaybackIntent.SeekBy(10_000)) }
    }
}

@Composable
private fun SeekTransportButton(
    @DrawableRes symbol: Int,
    badge: String,
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        IconButton(
            onClick = onClick,
            enabled = enabled,
            modifier = Modifier
                .size(52.dp)
                .background(Color.Black.copy(alpha = .68f), CircleShape),
        ) {
            Icon(
                painterResource(symbol),
                contentDescription = label,
                tint = Color.White.copy(alpha = if (enabled) 1f else .36f),
                modifier = Modifier.size(26.dp),
            )
        }
        Text(
            badge,
            style = MaterialTheme.typography.labelSmall,
            color = Color.White.copy(alpha = if (enabled) 0.85f else 0.36f),
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PlaybackScrubber(
    state: PlaybackUiState,
    dragPosition: Float?,
    enabled: Boolean,
    showRemaining: Boolean,
    onToggleRemaining: () -> Unit,
    onDrag: (Float) -> Unit,
    onCommit: () -> Unit,
) {
    val duration = state.durationMs.coerceAtLeast(1L)
    val currentMs = dragPosition?.let { (it * duration).toLong() } ?: state.positionMs
    val fraction = dragPosition ?: (state.positionMs.toDouble() / duration).coerceIn(0.0, 1.0).toFloat()
    val bufferedFraction = (state.bufferedPositionMs.toDouble() / duration).coerceIn(0.0, 1.0).toFloat()
    val elapsed = formatTime(currentMs)
    val rightLabel = if (showRemaining) "-${formatTime((state.durationMs - currentMs).coerceAtLeast(0L))}" else formatTime(state.durationMs)
    val activeColor = MaterialTheme.colorScheme.primary
    val bufferedColor = Color.White.copy(alpha = 0.42f)
    val trackColor = Color.White.copy(alpha = 0.20f)

    Column(Modifier.fillMaxWidth()) {
        Slider(
            value = fraction,
            onValueChange = onDrag,
            onValueChangeFinished = onCommit,
            enabled = enabled && duration > 1L,
            modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Playback Position" },
            colors = SliderDefaults.colors(
                thumbColor = activeColor,
                activeTrackColor = activeColor,
                inactiveTrackColor = trackColor,
            ),
            thumb = {
                Box(
                    Modifier
                        .size(16.dp)
                        .clip(CircleShape)
                        .background(if (enabled) activeColor else Color.White.copy(alpha = 0.5f)),
                )
            },
            track = { sliderState ->
                val activeFraction = sliderState.value.coerceIn(0f, 1f)
                Canvas(Modifier.fillMaxWidth().height(4.dp)) {
                    val radius = CornerRadius(size.height / 2f, size.height / 2f)
                    drawRoundRect(color = trackColor, size = size, cornerRadius = radius)
                    if (bufferedFraction > 0f) {
                        drawRoundRect(
                            color = bufferedColor,
                            size = Size(size.width * bufferedFraction, size.height),
                            cornerRadius = radius,
                        )
                    }
                    if (activeFraction > 0f) {
                        drawRoundRect(
                            color = activeColor,
                            topLeft = Offset.Zero,
                            size = Size(size.width * activeFraction, size.height),
                            cornerRadius = radius,
                        )
                    }
                }
            },
        )
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(elapsed, style = MaterialTheme.typography.labelMedium, color = Color.White)
            Text(
                rightLabel,
                style = MaterialTheme.typography.labelMedium,
                color = Color.White.copy(alpha = 0.85f),
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .clickable(
                        role = Role.Button,
                        onClickLabel = if (showRemaining) "Show Total Duration" else "Show Remaining Time",
                        onClick = onToggleRemaining,
                    )
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            )
        }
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
    Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.94f)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Next Episode in ${seconds}s", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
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
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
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
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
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
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)),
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
