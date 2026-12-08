package io.github.jovalle.watchtower.tv.luma.screens

import android.graphics.Color as AndroidColor
import android.os.SystemClock
import android.view.ViewGroup
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.tv.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.PlayerView
import coil3.ImageLoader
import coil3.compose.AsyncImage
import io.github.jovalle.watchtower.tv.AppGraph
import io.github.jovalle.watchtower.tv.R
import io.github.jovalle.watchtower.tv.luma.components.LumaAvatar
import io.github.jovalle.watchtower.tv.luma.components.LumaCircleAction
import io.github.jovalle.watchtower.tv.luma.components.LumaFloatingSheet
import io.github.jovalle.watchtower.tv.luma.components.LumaHeroLogoOrTitle
import io.github.jovalle.watchtower.tv.luma.components.LumaPillButton
import io.github.jovalle.watchtower.tv.luma.components.LumaRoomChat
import io.github.jovalle.watchtower.tv.luma.components.LumaSheetRow
import io.github.jovalle.watchtower.tv.luma.components.LumaSwitchRow
import io.github.jovalle.watchtower.tv.luma.components.LumaToastBanner
import io.github.jovalle.watchtower.tv.luma.components.LumaSpinner
import io.github.jovalle.watchtower.tv.luma.theme.LumaColors
import io.github.jovalle.watchtower.tv.luma.theme.LumaDimens
import io.github.jovalle.watchtower.tv.luma.theme.LumaType
import io.github.jovalle.watchtower.tv.navigation.PlayerRoute
import io.github.jovalle.watchtower.tv.playback.PLAYBACK_SPEEDS
import io.github.jovalle.watchtower.tv.playback.PlaybackController
import io.github.jovalle.watchtower.tv.playback.PlaybackIntent
import io.github.jovalle.watchtower.tv.playback.PlaybackUiState
import io.github.jovalle.watchtower.tv.playback.PlayerMenu
import io.github.jovalle.watchtower.tv.playback.SleepTimerOption
import io.github.jovalle.watchtower.tv.playback.formatTime
import io.github.jovalle.watchtower.tv.rooms.RoomChatDock
import io.github.jovalle.watchtower.tv.rooms.FloatingReactionEvent
import io.github.jovalle.watchtower.tv.rooms.RoomConnectionStatus
import io.github.jovalle.watchtower.tv.rooms.canResyncPlayback
import io.github.jovalle.watchtower.tv.rooms.playbackStatus
import io.github.jovalle.watchtower.tv.settings.QUALITY_OPTIONS
import io.github.jovalle.watchtower.tv.settings.VideoDisplayMode
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Exact Plex 2026.23.0 Next Player Screen (`playback.png` + `playbacksettings.png` parity):
 * - Top-left: Clearlogo + single metadata subtitle + hairline technical pills (Direct Play, 4K DoVi, Atmos, SRT).
 * - Top-right: Live clock + `Ends at`.
 * - Bottom right above scrubber: Prev, Next, Chapters, Subtitles, Audio, Watch Together, Settings.
 * - Full-width gold seekbar with chapter tick notches + Play Queue peeking below.
 * - Floating dark Settings Popup anchored cleanly above the gear button.
 * - Skip Intro/Recap/Credits floating pill, HDR Subtitle Brightness, Post-Play Curtain, Nerd Stats, & Watch Together sync toasts.
 */
@OptIn(UnstableApi::class)
@Composable
fun LumaPlayerScreen(
    graph: AppGraph,
    route: PlayerRoute,
    imageLoader: ImageLoader?,
    onExit: () -> Unit,
    onOpenItem: (PlayerRoute) -> Unit,
    onReturnToLobby: (() -> Unit)? = null,
    onStartWatchTogether: ((ratingKey: String, title: String, positionMs: Long) -> Unit)? = null,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val controller = remember(route) {
        PlaybackController(
            context = context,
            graph = graph,
            route = route,
            onExit = onExit,
            onOpenItem = onOpenItem,
        )
    }

    DisposableEffect(controller) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> controller.onStart()
                Lifecycle.Event.ON_STOP -> controller.onStop()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            controller.dispose()
        }
    }

    val state by controller.state.collectAsState()
    val room = state.room?.takeIf { it.isActive }
    RoomChatDock(
        open = room?.chatOpen == true,
        chat = {
            if (room != null) {
                LumaRoomChat(room, state.roomChatUrl ?: state.roomInviteUrl, graph.rooms::markChatRead) {
                    graph.rooms.setChatOpen(false)
                }
            }
        },
    ) {
        key(controller) {
            LumaPlayerContent(
                state, controller, imageLoader, onReturnToLobby, onStartWatchTogether,
                onToggleChat = { graph.rooms.setChatOpen(room?.chatOpen != true) },
            )
        }
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun LumaPlayerContent(
    state: PlaybackUiState,
    controller: PlaybackController,
    imageLoader: ImageLoader?,
    onReturnToLobby: (() -> Unit)?,
    onStartWatchTogether: ((ratingKey: String, title: String, positionMs: Long) -> Unit)?,
    onToggleChat: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val chatOpen = state.room?.let { it.isActive && it.chatOpen } == true
    val playingRatingKey = state.descriptor?.item?.ratingKey
    val playPauseFocus = remember { FocusRequester() }
    val surfaceFocus = remember { FocusRequester() }
    val timelineFocus = remember { FocusRequester() }
    val queueFocus = remember { FocusRequester() }
    val nextEpisodeFocus = remember { FocusRequester() }
    val postPlayFocus = remember { FocusRequester() }
    val errorRetryFocus = remember { FocusRequester() }
    val leaveCancelFocus = remember { FocusRequester() }
    val settingsFocus = remember { FocusRequester() }
    val audioFocus = remember { FocusRequester() }
    val subtitlesFocus = remember { FocusRequester() }
    val chaptersFocus = remember { FocusRequester() }
    var controlsFocus by remember { mutableStateOf(playPauseFocus) }
    var surfaceHasFocus by remember { mutableStateOf(false) }
    var timelineFocused by remember { mutableStateOf(false) }
    var confirmEnd by remember(controller) { mutableStateOf(false) }
    val nextEpisode = state.descriptor?.nextItem?.takeIf { state.nextDeadlineMs != null }
    val nextEpisodeOpen = nextEpisode != null
    val modalOpen = state.menu != null || state.roomPanelVisible || state.confirmLeave || confirmEnd ||
        state.postPlayMovie || state.error != null || nextEpisodeOpen || chatOpen
    val hudInteractive = state.controlsVisible && !modalOpen
    val surfaceInteractive = !state.controlsVisible && !modalOpen
    val queue = state.descriptor?.queue.orEmpty().filter { it.ratingKey != null }
    val currentQueueIndex = queue.indexOfFirst { it.ratingKey == playingRatingKey }
    val queueAnchorIndex = currentQueueIndex.takeIf { it >= 0 }
        ?: queue.indexOfFirst { it.ratingKey == state.descriptor?.nextItem?.ratingKey }.coerceAtLeast(0)
    val queueStart = (queueAnchorIndex - 2).coerceAtLeast(0)
    val queueState = key(playingRatingKey, queueAnchorIndex) { rememberLazyListState(queueStart) }

    var nextRemainingSec by remember(state.nextDeadlineMs) {
        mutableLongStateOf(
            state.nextDeadlineMs?.let { ((it - SystemClock.elapsedRealtime() + 999L) / 1000L).coerceAtLeast(0L) } ?: 0L,
        )
    }
    LaunchedEffect(state.nextDeadlineMs) {
        val deadline = state.nextDeadlineMs ?: return@LaunchedEffect
        while (true) {
            val remaining = ((deadline - SystemClock.elapsedRealtime() + 999L) / 1000L).coerceAtLeast(0L)
            nextRemainingSec = remaining
            if (remaining <= 0L) break
            delay(500L)
        }
    }

    LaunchedEffect(hudInteractive, surfaceInteractive, surfaceHasFocus) {
        when {
            hudInteractive -> {
                val ok = runCatching { controlsFocus.requestFocus() }.isSuccess
                if (!ok) runCatching { playPauseFocus.requestFocus() }
            }
            surfaceInteractive -> runCatching { surfaceFocus.requestFocus() }
        }
    }
    LaunchedEffect(nextEpisodeOpen) {
        if (nextEpisodeOpen) {
            delay(40L)
            runCatching { nextEpisodeFocus.requestFocus() }
        }
    }
    LaunchedEffect(state.postPlayMovie) {
        if (state.postPlayMovie) {
            delay(50L)
            runCatching { postPlayFocus.requestFocus() }
        }
    }
    LaunchedEffect(state.error, state.roomPanelVisible) {
        if (state.error != null && !state.roomPanelVisible) {
            delay(50L)
            runCatching { errorRetryFocus.requestFocus() }
        }
    }
    LaunchedEffect(state.confirmLeave) {
        if (state.confirmLeave) {
            delay(50L)
            runCatching { leaveCancelFocus.requestFocus() }
        }
    }

    fun returnToLobby() {
        if (onReturnToLobby == null || state.terminalRoom) {
            controller.exit()
        } else {
            controller.dispose()
            onReturnToLobby()
        }
    }

    // Live toast for Watch Together lastAction (`Sam paused`, `Jay jumped to 42:10`)
    var actionToast by remember { mutableStateOf<String?>(null) }
    val lastAction = state.room?.snapshot?.lastAction
    LaunchedEffect(lastAction?.atMs, lastAction?.type, lastAction?.actorName) {
        if (lastAction != null && lastAction.actorName.isNotBlank()) {
            actionToast = when (lastAction.type) {
                "play" -> "${lastAction.actorName} resumed playback"
                "pause" -> "${lastAction.actorName} paused playback"
                "seek" -> "${lastAction.actorName} jumped to ${formatClockMs(lastAction.positionMs ?: 0L)}"
                "media" -> "${lastAction.actorName} changed title"
                else -> "${lastAction.actorName} updated playback"
            }
            delay(3000L)
            actionToast = null
        }
    }

    // Unobtrusive live chat message toast & floating reaction toast during playback
    var chatToast by remember { mutableStateOf<Pair<String, String>?>(null) }
    val latestTextChat = state.room?.chatMessages?.lastOrNull { it.kind == "text" && !it.deleted }
    LaunchedEffect(latestTextChat?.id) {
        val msg = latestTextChat ?: return@LaunchedEffect
        if (!state.muteChatToasts && !chatOpen && !state.roomPanelVisible) {
            chatToast = msg.sender.displayName to msg.body
            delay(4500L)
            if (chatToast?.second == msg.body) chatToast = null
        }
    }

    var reactionToast by remember { mutableStateOf<FloatingReactionEvent?>(null) }
    val latestReaction = state.room?.latestFloatingReaction
    LaunchedEffect(latestReaction?.id) {
        val reaction = latestReaction ?: return@LaunchedEffect
        if (!state.muteChatToasts) {
            reactionToast = reaction
            delay(2600L)
            reactionToast = null
        }
    }

    BackHandler {
        when {
            chatOpen -> onToggleChat()
            onReturnToLobby != null && !state.confirmLeave && !state.roomPanelVisible &&
                state.menu == null && state.scrubPositionMs == null -> returnToLobby()
            else -> {
                val hadControls = controller.state.value.controlsVisible
                controller.handleBack()
                if (hadControls && !controller.state.value.controlsVisible && !modalOpen) {
                    runCatching { surfaceFocus.requestFocus() }
                }
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(LumaColors.Black)
            .onPreviewKeyEvent { ev ->
                if (ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                val controlsVisible = controller.state.value.controlsVisible
                val revealControls = !controlsVisible && !modalOpen
                when (ev.key) {
                    Key.MediaPlayPause, Key.Spacebar -> {
                        val intent = when {
                            state.room != null -> PlaybackIntent.Toggle
                            state.isPlaying -> PlaybackIntent.Pause
                            else -> PlaybackIntent.Play
                        }
                        controller.submit(intent)
                        true
                    }
                    Key.MediaPlay -> {
                        controller.submit(PlaybackIntent.Play)
                        true
                    }
                    Key.MediaPause -> {
                        controller.submit(PlaybackIntent.Pause)
                        true
                    }
                    Key.MediaFastForward -> {
                        controller.submit(PlaybackIntent.SeekBy(15_000L))
                        true
                    }
                    Key.MediaRewind -> {
                        controller.submit(PlaybackIntent.SeekBy(-10_000L))
                        true
                    }
                    Key.DirectionLeft, Key.DirectionRight -> {
                        if (revealControls) {
                            val offset = if (ev.key == Key.DirectionLeft) -10_000L else 15_000L
                            controller.submit(PlaybackIntent.SeekBy(offset))
                        } else if (hudInteractive) controller.showControls()
                        revealControls
                    }
                    Key.DirectionCenter, Key.Enter -> {
                        if (revealControls && state.activeSkipCue != null) {
                            controller.skipIntro()
                            true
                        } else {
                            if (!modalOpen) controller.showControls()
                            revealControls
                        }
                    }
                    Key.DirectionUp, Key.DirectionDown -> {
                        if (!modalOpen) controller.showControls()
                        revealControls
                    }
                    else -> false
                }
            },
    ) {
        // Native Media3 Video Surface with HDR Subtitle Brightness & Display Mode applied
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    useController = false
                    isFocusable = false
                    descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                    )
                    player = controller.surfacePlayer
                }
            },
            update = { view ->
                if (view.player !== controller.surfacePlayer) view.player = controller.surfacePlayer
                view.resizeMode = when (state.videoDisplayMode) {
                    VideoDisplayMode.LETTERBOX -> AspectRatioFrameLayout.RESIZE_MODE_FIT
                    VideoDisplayMode.STRETCH -> AspectRatioFrameLayout.RESIZE_MODE_FILL
                    VideoDisplayMode.ZOOM -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                }
                view.subtitleView?.let { sv ->
                    val fg = AndroidColor.argb(state.subtitleBrightness.alpha, 255, 255, 255)
                    val bg = AndroidColor.argb(state.subtitleBackground.alpha, 0, 0, 0)
                    sv.setStyle(
                        CaptionStyleCompat(
                            fg,
                            bg,
                            AndroidColor.TRANSPARENT,
                            CaptionStyleCompat.EDGE_TYPE_DROP_SHADOW,
                            AndroidColor.BLACK,
                            null,
                        ),
                    )
                    sv.setFractionalTextSize(state.subtitleSize.fraction)
                }
            },
            modifier = Modifier.fillMaxSize().focusProperties { canFocus = false },
        )

        Box(
            Modifier
                .fillMaxSize()
                .focusRequester(surfaceFocus)
                .focusProperties { canFocus = !modalOpen && !controller.state.value.controlsVisible }
                .onFocusChanged { surfaceHasFocus = it.hasFocus }
                .focusable()
                .pointerInput(controller, modalOpen) {
                    if (!modalOpen) detectTapGestures { controller.showControls() }
                },
        )

        // Buffering Spinner
        if (state.loading || state.buffering) {
            LumaSpinner(
                color = LumaColors.Gold,
                strokeWidth = 3.dp,
                modifier = Modifier.align(Alignment.Center).size(42.dp),
            )
        }

        // Skip Intro / Recap / Credits floating pill (1-click OK/Enter skips directly!)
        state.activeSkipCue?.let { cue ->
            if (!state.controlsVisible && !modalOpen) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = LumaDimens.SafeEnd, bottom = 52.dp)
                        .border(2.dp, LumaColors.White, CircleShape)
                        .padding(2.dp),
                ) {
                    LumaPillButton(
                        label = skipCueLabel(cue.type),
                        primary = true,
                        onClick = { controller.skipIntro() },
                    )
                }
            }
        }

        // Nerd Statistics HUD overlay (top-left compact telemetry)
        if (state.showStatistics) {
            NextPlayerNerdStats(
                state = state,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(start = 40.dp, top = 28.dp),
            )
        }

        // --- EXACT PLEX 2026.23.0 NEXT PLAYER HUD (`playback.png` parity!) ---
        AnimatedVisibility(
            visible = state.controlsVisible && !state.postPlayMovie && state.error == null,
            enter = fadeIn(tween(140)),
            exit = fadeOut(tween(180)),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .focusProperties { onEnter = { if (!hudInteractive) cancelFocusChange() } }
                    .focusGroup()
                    .background(
                        Brush.verticalGradient(
                            colorStops = arrayOf(
                                0.0f to Color(0xDC000000),
                                0.28f to Color(0x22000000),
                                0.66f to Color(0x22000000),
                                1.0f to Color(0xEE000000),
                            ),
                        ),
                    ),
            ) {
                // TOP BAR: Clearlogo + Subtitle + Hairline Technical Stream Chips (Left) | Clock + Ends At (Right)
                Row(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .padding(horizontal = LumaDimens.SafeEnd, vertical = 27.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Top,
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        val item = state.descriptor?.item
                        LumaHeroLogoOrTitle(
                            title = item?.showTitle ?: state.title,
                            clearLogoUrl = item?.clearLogoUrl,
                            imageLoader = imageLoader,
                            maxHeight = 40.dp,
                            maxWidth = 260.dp,
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (item?.seasonNumber != null && item.episodeNumber != null) {
                                Text(
                                    text = "S${item.seasonNumber} E${item.episodeNumber}",
                                    style = LumaType.Meta.copy(color = LumaColors.TextPrimary.copy(alpha = 0.92f), fontWeight = FontWeight.SemiBold),
                                    maxLines = 1,
                                )
                            }
                            Text(
                                text = state.subtitle ?: state.title,
                                style = LumaType.Meta.copy(color = LumaColors.TextPrimary.copy(alpha = 0.88f)),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (state.durationMs > 0L) {
                                Text(
                                    text = formatDurationShort(state.durationMs),
                                    style = LumaType.Meta.copy(color = LumaColors.TextSecondary),
                                    maxLines = 1,
                                )
                            }
                        }

                        // Sleek Plex Next Player hairline technical pills (`Direct Play`, `4K DoVi`, `EAC3 5.1`, `SRT`)
                        val desc = state.descriptor
                        if (desc != null) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                val methodLabel = when (desc.delivery.method) {
                                    "direct_play" -> "Direct Play"
                                    "direct_stream" -> "Direct Stream"
                                    else -> "Transcode"
                                }
                                NextTechBadge(methodLabel)
                                val src = desc.source
                                val videoText = listOfNotNull(
                                    src.height?.let { if (it >= 2000) "4K" else "${it}p" },
                                    src.hdr?.uppercase(),
                                    src.videoCodec?.uppercase(),
                                ).joinToString(" ")
                                if (videoText.isNotBlank()) NextTechBadge(videoText)
                                val audioText = listOfNotNull(
                                    src.audioCodec?.uppercase(),
                                    src.audioChannels?.let { if (it == 6) "5.1" else if (it == 8) "7.1" else "${it}ch" },
                                ).joinToString(" ")
                                if (audioText.isNotBlank()) NextTechBadge(audioText)
                                state.room?.snapshot?.let { snap ->
                                    NextTechBadge("Watch Together (${snap.participants.size})")
                                }
                            }
                        }
                        if (!state.roomPanelVisible) {
                            state.room?.playbackStatus(context)?.forEach { message ->
                                Text(message, style = LumaType.Meta.copy(color = LumaColors.Gold))
                            }
                        }
                    }

                    // Top-Right Clock + Ends At (exact `playback.png`!)
                    Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        val now = remember(state.positionMs / 15_000L) {
                            SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date())
                        }
                        val remainingMs = (state.durationMs - state.positionMs).coerceAtLeast(0L)
                        val endsAt = remember(remainingMs / 30_000L) {
                            SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date(System.currentTimeMillis() + remainingMs))
                        }
                        Text(now, style = LumaType.NavLabel.copy(color = LumaColors.White, fontWeight = FontWeight.SemiBold))
                        if (state.durationMs > 0L) {
                            Text("Ends at $endsAt", style = LumaType.Meta)
                        }
                    }
                }

                // BOTTOM BAR: Transport & Controls Row -> Full-Width Gold Scrubber -> Play Queue peeking underneath!
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(horizontal = LumaDimens.SafeEnd, vertical = 27.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    // Right-aligned Plex Next Player icon bar + Left Play/Pause + Skip Cue
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            val pause = state.room?.snapshot?.playRequested ?: state.isPlaying
                            LumaCircleAction(
                                iconRes = if (pause) R.drawable.symbol_pause else R.drawable.symbol_play_filled,
                                contentDescription = if (pause) "Pause" else "Play",
                                size = 38.dp,
                                modifier = Modifier.focusRequester(playPauseFocus),
                                onClick = {
                                    controller.submit(if (pause) PlaybackIntent.Pause else PlaybackIntent.Play)
                                },
                            )
                            LumaCircleAction(
                                iconRes = R.drawable.symbol_rewind,
                                contentDescription = "Rewind 10s",
                                size = 34.dp,
                                onClick = { controller.submit(PlaybackIntent.SeekBy(-10_000L)) },
                            )
                            LumaCircleAction(
                                iconRes = R.drawable.symbol_forward,
                                contentDescription = "Forward 15s",
                                size = 34.dp,
                                onClick = { controller.submit(PlaybackIntent.SeekBy(15_000L)) },
                            )
                            state.activeSkipCue?.let { cue ->
                                LumaPillButton(label = skipCueLabel(cue.type), primary = true, onClick = { controller.skipIntro() })
                            }
                        }

                        // Exact Plex right-side control icons (`Prev | Next | Chapters | Subtitles | Audio | Room | Settings`)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (state.descriptor?.previousItem != null) {
                                LumaCircleAction(
                                    iconRes = R.drawable.symbol_previous,
                                    contentDescription = "Previous",
                                    size = 34.dp,
                                    onClick = { controller.submit(PlaybackIntent.Previous) },
                                )
                            }
                            if (state.descriptor?.nextItem != null) {
                                LumaCircleAction(
                                    iconRes = R.drawable.symbol_next,
                                    contentDescription = "Next",
                                    size = 34.dp,
                                    onClick = { controller.submit(PlaybackIntent.Next) },
                                )
                            }
                            if (state.descriptor?.chapters?.isNotEmpty() == true) {
                                LumaCircleAction(
                                    iconRes = R.drawable.symbol_list,
                                    contentDescription = "Chapters",
                                    size = 34.dp,
                                    modifier = Modifier.focusRequester(chaptersFocus),
                                    onClick = {
                                        controlsFocus = chaptersFocus
                                        controller.toggleMenu(PlayerMenu.CHAPTERS)
                                    },
                                )
                            }
                            LumaCircleAction(
                                iconRes = R.drawable.symbol_subtitles,
                                contentDescription = "Subtitles",
                                size = 34.dp,
                                modifier = Modifier.focusRequester(subtitlesFocus),
                                onClick = {
                                    controlsFocus = subtitlesFocus
                                    controller.toggleMenu(PlayerMenu.SUBTITLES)
                                },
                            )
                            LumaCircleAction(
                                iconRes = R.drawable.symbol_audio,
                                contentDescription = "Audio",
                                size = 34.dp,
                                modifier = Modifier.focusRequester(audioFocus),
                                onClick = {
                                    controlsFocus = audioFocus
                                    controller.toggleMenu(PlayerMenu.AUDIO)
                                },
                            )
                            if (state.room?.isActive == true) {
                                Box {
                                    LumaCircleAction(
                                        iconRes = R.drawable.symbol_chat,
                                        contentDescription = if (chatOpen) "Hide Room Chat" else "Open Room Chat",
                                        size = 34.dp,
                                        active = chatOpen,
                                        onClick = onToggleChat,
                                    )
                                    if (state.room.unreadChatCount > 0 && !chatOpen) {
                                        Box(
                                            modifier = Modifier
                                                .align(Alignment.TopEnd)
                                                .size(10.dp)
                                                .clip(CircleShape)
                                                .background(LumaColors.Gold),
                                        )
                                    }
                                }
                                LumaCircleAction(
                                    iconRes = R.drawable.symbol_group,
                                    contentDescription = "Room Options",
                                    size = 34.dp,
                                    active = state.roomPanelVisible,
                                    onClick = controller::toggleRoomPanel,
                                )
                            } else if (onStartWatchTogether != null && playingRatingKey != null) {
                                LumaCircleAction(
                                    iconRes = R.drawable.symbol_group,
                                    contentDescription = "Start Watch Together",
                                    size = 34.dp,
                                    onClick = {
                                        onStartWatchTogether(playingRatingKey, state.title, state.positionMs)
                                    },
                                )
                            }
                            LumaCircleAction(
                                iconRes = R.drawable.symbol_settings,
                                contentDescription = "Playback Settings",
                                size = 34.dp,
                                active = state.menu == PlayerMenu.MORE,
                                modifier = Modifier.focusRequester(settingsFocus),
                                onClick = {
                                    controlsFocus = settingsFocus
                                    controller.toggleMenu(PlayerMenu.MORE)
                                },
                            )
                        }
                    }

                    // Full-width Sleek Gold Progress Bar with Chapter Ticks + Focus Halo + Floating Scrub Pill
                    val pos = state.scrubPositionMs ?: state.positionMs
                    val dur = state.durationMs.coerceAtLeast(1L)
                    val fraction = (pos.toFloat() / dur.toFloat()).coerceIn(0f, 1f)
                    val bufferedFraction = (state.bufferedPositionMs.toFloat() / dur.toFloat()).coerceIn(0f, 1f)
                    val chapters = state.descriptor?.chapters.orEmpty()

                    if (timelineFocused || state.scrubPositionMs != null) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(22.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(fraction.coerceIn(0.06f, 1f))
                                    .align(Alignment.CenterStart),
                                contentAlignment = Alignment.CenterEnd,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .background(LumaColors.PanelBlack)
                                        .border(1.dp, LumaColors.Gold, CircleShape)
                                        .padding(horizontal = 8.dp, vertical = 2.dp),
                                ) {
                                    Text(
                                        text = formatClockMs(pos),
                                        style = LumaType.Micro.copy(color = LumaColors.White, fontWeight = FontWeight.Bold),
                                    )
                                }
                            }
                        }
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(20.dp)
                            .focusRequester(timelineFocus)
                            .focusProperties { down = FocusRequester.Cancel }
                            .onFocusChanged {
                                timelineFocused = it.hasFocus
                                if (!it.hasFocus) controller.cancelScrub()
                            }
                            .onPreviewKeyEvent { event ->
                                if (event.key == Key.DirectionDown && queue.isNotEmpty()) {
                                    if (event.type == KeyEventType.KeyDown) scope.launch {
                                        queueState.scrollToItem(queueStart)
                                        runCatching { queueFocus.requestFocus() }
                                    }
                                    return@onPreviewKeyEvent true
                                }
                                val direction = when (event.key) {
                                    Key.DirectionLeft -> -1
                                    Key.DirectionRight -> 1
                                    else -> return@onPreviewKeyEvent false
                                }
                                when (event.type) {
                                    KeyEventType.KeyDown -> controller.beginScrub(direction)
                                    KeyEventType.KeyUp -> controller.commitScrub()
                                }
                                true
                            }
                            .pointerInput(controller, state.durationMs) {
                                if (state.durationMs > 0L) {
                                    detectTapGestures { tap ->
                                        val tapFraction = (tap.x / size.width).coerceIn(0f, 1f)
                                        controller.submit(PlaybackIntent.SeekTo((state.durationMs * tapFraction).toLong()))
                                    }
                                }
                            }
                            .semantics { contentDescription = "Playback Position" }
                            .focusable(enabled = state.durationMs > 0L),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(if (timelineFocused) 6.dp else 4.dp)
                                .clip(CircleShape)
                                .background(Color(0x45FFFFFF)),
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxHeight()
                                    .fillMaxWidth(bufferedFraction)
                                    .background(Color(0x40FFFFFF)),
                            )
                            Box(
                                modifier = Modifier
                                    .fillMaxHeight()
                                    .fillMaxWidth(fraction)
                                    .background(LumaColors.Gold),
                            )
                            if (chapters.isNotEmpty() && state.durationMs > 0L) {
                                Canvas(modifier = Modifier.fillMaxSize()) {
                                    chapters.forEach { ch ->
                                        if (ch.startMs in 1L until dur) {
                                            val x = (ch.startMs.toFloat() / dur.toFloat()).coerceIn(0f, 1f) * size.width
                                            drawLine(
                                                color = LumaColors.Black.copy(alpha = 0.85f),
                                                start = Offset(x, 0f),
                                                end = Offset(x, size.height),
                                                strokeWidth = 2.dp.toPx(),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        // Crisp white scrubber thumb with mango focus halo when focused
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(fraction.coerceAtLeast(0.01f)),
                            contentAlignment = Alignment.CenterEnd,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(if (timelineFocused) 20.dp else 12.dp)
                                    .clip(CircleShape)
                                    .background(if (timelineFocused) LumaColors.Gold.copy(alpha = 0.38f) else Color.Transparent),
                                contentAlignment = Alignment.Center,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(if (timelineFocused) 13.dp else 12.dp)
                                        .clip(CircleShape)
                                        .background(LumaColors.White)
                                        .then(
                                            if (timelineFocused) Modifier.border(1.5.dp, LumaColors.Gold, CircleShape)
                                            else Modifier,
                                        ),
                                )
                            }
                        }
                    }

                    // Elapsed & Remaining timestamps (`2:09` / `-45:15`)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(formatClockMs(pos), style = LumaType.Meta.copy(color = LumaColors.White))
                        Text("-${formatClockMs((dur - pos).coerceAtLeast(0L))}", style = LumaType.Meta.copy(color = LumaColors.White))
                    }

                    // Play Queue Strip Peeking Right Underneath (exact `playback.png`!)
                    if (queue.isNotEmpty()) {
                        Text("Play Queue", style = LumaType.NavLabel.copy(fontWeight = FontWeight.Bold))
                        LazyRow(
                            state = queueState,
                            modifier = Modifier
                                .onFocusChanged { controller.onQueueFocusChanged(it.hasFocus) }
                                .focusGroup(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            itemsIndexed(queue, key = { idx, item -> "${item.ratingKey}-$idx" }) { idx, qItem ->
                                val interaction = remember { MutableInteractionSource() }
                                val focused by interaction.collectIsFocusedAsState()
                                val current = idx == currentQueueIndex
                                Box(
                                    modifier = Modifier
                                        .size(148.dp, 64.dp)
                                        .then(if (idx == queueAnchorIndex) Modifier.focusRequester(queueFocus) else Modifier)
                                        .focusProperties { up = timelineFocus; down = FocusRequester.Cancel }
                                        .semantics {
                                            contentDescription = qItem.title
                                            selected = current
                                        }
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(Color(0xFF1A1B20))
                                        .border(
                                            width = if (focused || current) 2.dp else 0.75.dp,
                                            color = when {
                                                focused -> LumaColors.White
                                                current -> LumaColors.Gold
                                                else -> LumaColors.BorderHairline
                                            },
                                            shape = RoundedCornerShape(6.dp),
                                        )
                                        .clickable(interactionSource = interaction, indication = null) {
                                            qItem.ratingKey?.let { controller.openQueueItem(it) }
                                        },
                                ) {
                                    val thumb = qItem.thumbUrl ?: qItem.backdropUrl ?: qItem.posterUrl
                                    if (!thumb.isNullOrBlank() && imageLoader != null) {
                                        AsyncImage(
                                            model = thumb,
                                            imageLoader = imageLoader,
                                            contentDescription = null,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize(),
                                        )
                                    }
                                    Box(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xCC000000)))),
                                    )
                                    Column(
                                        modifier = Modifier.align(Alignment.BottomStart).padding(6.dp),
                                        verticalArrangement = Arrangement.spacedBy(1.dp),
                                    ) {
                                        if (qItem.seasonNumber != null && qItem.episodeNumber != null) {
                                            Text(
                                                text = "S${qItem.seasonNumber} E${qItem.episodeNumber}",
                                                style = LumaType.Micro.copy(color = LumaColors.TextSecondary, fontSize = 9.sp, fontWeight = FontWeight.SemiBold),
                                                maxLines = 1,
                                            )
                                        }
                                        Text(
                                            text = qItem.title,
                                            style = LumaType.Micro.copy(color = LumaColors.White),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // --- FLOATING NEXT PLAYER POPUP MENUS (`playbacksettings.png` parity!) ---
        when (state.menu) {
            PlayerMenu.MORE -> {
                LumaFloatingSheet(title = "Playback Settings", onDismiss = controller::handleBack) {
                    if (state.room?.isActive == true) {
                        LumaSheetRow(label = "Room Options", iconRes = R.drawable.symbol_group, onClick = controller::toggleRoomPanel)
                    }
                    val requestedQuality = state.descriptor?.quality?.requested
                    val qualityLabel = state.descriptor?.quality?.options
                        ?.firstOrNull { it.id == requestedQuality }
                        ?.label
                        ?.substringBefore(" · ")
                        ?.substringBefore(" (")
                        ?.trim()
                        ?: QUALITY_OPTIONS.firstOrNull { it.value == (requestedQuality ?: "original") }
                            ?.let { stringResource(it.label).substringBefore(" (").trim() }
                        ?: "Original"
                    LumaSheetRow(
                        label = "Quality",
                        trailing = qualityLabel,
                        showChevron = true,
                        onClick = { controller.toggleMenu(PlayerMenu.QUALITY) },
                    )
                    LumaSheetRow(
                        label = "Playback Speed",
                        trailing = if (state.playbackSpeed == 1f) "Normal" else "${state.playbackSpeed}x",
                        showChevron = true,
                        onClick = { controller.toggleMenu(PlayerMenu.SPEED) },
                    )
                    LumaSheetRow(
                        label = "Display Mode",
                        trailing = state.videoDisplayMode.name.lowercase().replaceFirstChar { it.uppercase() },
                        showChevron = true,
                        onClick = { controller.toggleMenu(PlayerMenu.DISPLAY) },
                    )
                    LumaSheetRow(
                        label = "Sleep Timer",
                        trailing = sleepTimerLabel(state.sleepTimer.option),
                        showChevron = true,
                        onClick = { controller.toggleMenu(PlayerMenu.SLEEP) },
                    )
                    LumaSheetRow(
                        label = "Playback Info (Stats)",
                        checked = state.showStatistics,
                        onClick = {
                            controller.setStatistics(!state.showStatistics)
                            controller.handleBack()
                        },
                    )
                    if (state.canReportIssue) {
                        LumaSheetRow(
                            label = "Report Playback Issue",
                            iconRes = R.drawable.symbol_issues,
                            onClick = { controller.toggleMenu(PlayerMenu.REPORT_ISSUE) },
                        )
                    }
                    LumaSheetRow(
                        label = "Auto Play",
                        checked = state.autoPlayNextEpisode,
                        onClick = { controller.setAutoPlay(!state.autoPlayNextEpisode) },
                    )
                }
            }

            PlayerMenu.AUDIO -> {
                val tracks = state.descriptor?.tracks?.audio.orEmpty()
                LumaFloatingSheet(title = "Audio Stream", onDismiss = { controller.handleBack() }) {
                    Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        tracks.forEach { t ->
                            val chLabel = when (t.channels) {
                                8 -> "7.1"
                                6 -> "5.1"
                                2 -> "Stereo"
                                else -> t.channels?.let { "${it}ch" }
                            }
                            LumaSheetRow(
                                label = t.language ?: t.title,
                                trailing = listOfNotNull(t.codec?.uppercase(), chLabel).joinToString(" ").ifBlank { null },
                                checked = state.descriptor?.tracks?.selectedAudioStreamId == t.streamId,
                                onClick = { controller.selectAudio(t) },
                            )
                        }
                    }
                }
            }

            PlayerMenu.SUBTITLES -> {
                val tracks = state.descriptor?.tracks?.subtitles.orEmpty()
                LumaFloatingSheet(title = "Subtitles", onDismiss = { controller.handleBack() }) {
                    Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        LumaSheetRow(
                            label = "None (Off)",
                            checked = state.descriptor?.tracks?.selectedSubtitleStreamId == null,
                            onClick = { controller.selectSubtitle(null) },
                        )
                        tracks.forEach { t ->
                            LumaSheetRow(
                                label = t.language ?: t.title,
                                trailing = t.codec?.uppercase(),
                                badges = listOfNotNull(
                                    if (t.forced) "Forced" else null,
                                    if (t.hearingImpaired) "SDH" else null,
                                ),
                                checked = state.descriptor?.tracks?.selectedSubtitleStreamId == t.streamId,
                                onClick = { controller.selectSubtitle(t) },
                            )
                        }
                    }
                }
            }

            PlayerMenu.QUALITY -> {
                val options = state.descriptor?.quality?.options.orEmpty()
                LumaFloatingSheet(title = "Quality", onDismiss = { controller.handleBack() }) {
                    Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        options.forEach { opt ->
                            val clean = opt.label.replace(" · ", " (") + if (opt.label.contains(" · ")) ")" else ""
                            val primary = clean.substringBefore(" (").trim()
                            val detail = clean.substringAfter(" (", "").removeSuffix(")").takeIf { it.isNotBlank() }
                            LumaSheetRow(
                                label = primary,
                                trailing = detail,
                                checked = state.descriptor?.quality?.requested == opt.id,
                                onClick = { controller.selectQuality(opt.id) },
                            )
                        }
                    }
                }
            }

            PlayerMenu.CHAPTERS -> {
                val chapters = state.descriptor?.chapters.orEmpty()
                LumaFloatingSheet(title = "Chapters", onDismiss = { controller.handleBack() }) {
                    Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        chapters.forEach { ch ->
                            LumaSheetRow(
                                label = ch.title.ifBlank { "Chapter ${ch.index + 1}" },
                                trailing = formatClockMs(ch.startMs),
                                onClick = { controller.jumpToChapter(ch.startMs) },
                            )
                        }
                    }
                }
            }

            PlayerMenu.SPEED -> {
                LumaFloatingSheet(title = "Playback Speed", onDismiss = { controller.handleBack() }) {
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        PLAYBACK_SPEEDS.forEach { spd ->
                            LumaSheetRow(
                                label = if (spd == 1f) "Normal (1.0x)" else "${spd}x",
                                checked = kotlin.math.abs(state.playbackSpeed - spd) < 0.05f,
                                onClick = { controller.selectSpeed(spd) },
                            )
                        }
                    }
                }
            }

            PlayerMenu.DISPLAY -> {
                LumaFloatingSheet(title = "Display Mode", onDismiss = { controller.handleBack() }) {
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        VideoDisplayMode.entries.forEach { mode ->
                            LumaSheetRow(
                                label = mode.name.lowercase().replaceFirstChar { it.uppercase() },
                                checked = state.videoDisplayMode == mode,
                                onClick = { controller.selectDisplayMode(mode) },
                            )
                        }
                    }
                }
            }

            PlayerMenu.OPTIONS -> {
                LumaFloatingSheet(
                    title = "Subtitle Offset",
                    subtitle = "Current offset: ${state.subtitleOffsetMs}ms",
                    onDismiss = { controller.handleBack() },
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        LumaSheetRow(label = "Earlier (-100ms)", onClick = { controller.adjustSubtitleOffset(-100L) })
                        LumaSheetRow(label = "Earlier (-50ms)", onClick = { controller.adjustSubtitleOffset(-50L) })
                        LumaSheetRow(label = "Reset (0ms)", onClick = { controller.resetSubtitleOffset() })
                        LumaSheetRow(label = "Later (+50ms)", onClick = { controller.adjustSubtitleOffset(50L) })
                        LumaSheetRow(label = "Later (+100ms)", onClick = { controller.adjustSubtitleOffset(100L) })
                    }
                }
            }

            PlayerMenu.SLEEP -> {
                LumaFloatingSheet(title = "Sleep Timer", onDismiss = { controller.handleBack() }) {
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        SleepTimerOption.entries.forEach { opt ->
                            LumaSheetRow(
                                label = sleepTimerLabel(opt),
                                checked = state.sleepTimer.option == opt,
                                onClick = { controller.selectSleepTimer(opt) },
                            )
                        }
                    }
                }
            }

            PlayerMenu.REPORT_ISSUE -> {
                LumaFloatingSheet(
                    title = "Report Playback Issue",
                    subtitle = "Automatically attaches stream diagnostics & timestamp (${formatClockMs(state.positionMs)}).",
                    onDismiss = { controller.handleBack() },
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        LumaSheetRow(label = "Video Stuttering / Corrupted", onClick = { controller.reportPlaybackIssue(1, "Video stuttering or corrupted") })
                        LumaSheetRow(label = "Audio Out of Sync / Missing", onClick = { controller.reportPlaybackIssue(2, "Audio out of sync or missing") })
                        LumaSheetRow(label = "Subtitles Wrong / Out of Sync", onClick = { controller.reportPlaybackIssue(3, "Subtitles missing or out of sync") })
                        LumaSheetRow(label = "Other Playback Problem", onClick = { controller.reportPlaybackIssue(4, "General playback issue") })
                        state.issueStatus?.let { msg ->
                            Text(msg, style = LumaType.Meta.copy(color = LumaColors.Gold), modifier = Modifier.padding(top = 8.dp))
                        }
                    }
                }
            }

            else -> Unit
        }

        // Watch Together controls remain accessible independently of the chat panel.
        val room = state.room
        val roomSnapshot = room?.snapshot
        if (state.roomPanelVisible && room != null && roomSnapshot != null) {
            val snap = roomSnapshot
            LumaFloatingSheet(
                title = "Room Options",
                subtitle = "${snap.participants.size} watching",
                badges = listOf((if (snap.policy.controlMode == "host_only") "Host-Only" else "Everyone controls") to LumaColors.Gold),
                width = 430.dp,
                onDismiss = { controller.toggleRoomPanel() },
            ) {
                Column(
                    modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    room.playbackStatus(context).forEach { message ->
                        Text(message, style = LumaType.Meta.copy(color = LumaColors.Gold))
                    }
                    if (room.canResyncPlayback) {
                        LumaSheetRow(label = stringResource(R.string.room_resync_playback), onClick = controller::resyncRoom)
                    }
                    val sync = snap.sync
                    if (sync?.stage == "decision" && room.isHost && room.status == RoomConnectionStatus.CONNECTED) {
                        val confirmedPosition = sync.lastConfirmedPositionMs
                        if (sync.needsPosition && confirmedPosition != null) {
                            LumaSheetRow(
                                label = stringResource(R.string.room_use_last_confirmed_position),
                                subtitle = formatTime(confirmedPosition),
                                onClick = controller::useLastConfirmedRoomPosition,
                            )
                        }
                        if (sync.canContinue && room.participant?.ready == true) {
                            LumaSheetRow(
                                label = stringResource(R.string.room_continue_without_waiting),
                                onClick = controller::continueRoomWithoutMissingViewers,
                            )
                        }
                        if (room.participant?.ready != true) {
                            room.readyHostCandidates.forEach { candidate ->
                                LumaSheetRow(
                                    label = stringResource(R.string.room_transfer_host_to, candidate.displayName),
                                    onClick = { controller.transferRoomHost(candidate.participantId) },
                                )
                            }
                        }
                        LumaSheetRow(label = stringResource(R.string.room_keep_waiting), onClick = controller::toggleRoomPanel)
                    }
                    // Quick D-Pad Emoji Reactions
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("😂", "🔥", "😱", "❤️", "👏").forEach { emoji ->
                            LumaPillButton(
                                label = emoji,
                                onClick = { controller.sendQuickReaction(emoji) },
                            )
                        }
                    }

                    LumaSwitchRow(
                        label = "Mute Chat Toasts",
                        subtitle = "Hide live message popups over video.",
                        checked = state.muteChatToasts,
                        onToggle = { controller.toggleMuteChatToasts() },
                    )

                }
                Spacer(Modifier.height(8.dp))
                if (onReturnToLobby != null) LumaPillButton("Return to Lobby", onClick = ::returnToLobby)
                LumaPillButton("Leave Room", onClick = {
                    controller.toggleRoomPanel()
                    controller.requestLeave()
                })
                if (room.isHost && room.status == RoomConnectionStatus.CONNECTED) {
                    LumaPillButton("End Room", onClick = { controller.toggleRoomPanel(); confirmEnd = true })
                }
            }
        }

        if (confirmEnd && room?.isHost == true && room.isActive) {
            LumaFloatingSheet(
                title = "End Watch Together?",
                subtitle = "This ends playback for everyone in the room.",
                onDismiss = { confirmEnd = false },
                alignment = Alignment.Center,
            ) {
                LumaPillButton("Keep Room Open", onClick = { confirmEnd = false })
                LumaPillButton("End Room", primary = true, onClick = { confirmEnd = false; controller.endRoom() })
            }
        }

        // Next Episode Countdown Curtain
        if (nextEpisode != null) {
            val nextThumb = nextEpisode.thumbUrl ?: nextEpisode.backdropUrl ?: nextEpisode.posterUrl
            val nextCode = if (nextEpisode.seasonNumber != null && nextEpisode.episodeNumber != null) {
                "S${nextEpisode.seasonNumber} E${nextEpisode.episodeNumber}"
            } else {
                null
            }
            val playNowLabel = if (nextRemainingSec > 0L) "Play Now (${nextRemainingSec}s)" else "Play Now"
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = LumaDimens.SafeEnd, bottom = 36.dp)
                    .width(380.dp)
                    .clip(RoundedCornerShape(LumaDimens.PanelRadius))
                    .background(Color(0xEE0C0D10))
                    .border(1.dp, LumaColors.BorderHairline, RoundedCornerShape(LumaDimens.PanelRadius))
                    .padding(16.dp),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (!nextThumb.isNullOrBlank() && imageLoader != null) {
                            AsyncImage(
                                model = nextThumb,
                                imageLoader = imageLoader,
                                contentDescription = nextEpisode.title,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(112.dp, 63.dp)
                                    .clip(RoundedCornerShape(LumaDimens.CardRadius)),
                            )
                        }
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text("Up Next", style = LumaType.Micro.copy(color = LumaColors.Gold))
                                if (nextCode != null) {
                                    Text(nextCode, style = LumaType.Micro.copy(color = LumaColors.TextSecondary))
                                }
                            }
                            Text(
                                text = nextEpisode.title,
                                style = LumaType.ShelfTitle,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        LumaPillButton(
                            playNowLabel,
                            modifier = Modifier.focusRequester(nextEpisodeFocus),
                            iconRes = R.drawable.symbol_play_filled,
                            primary = true,
                            onClick = controller::playNextNow,
                        )
                        LumaPillButton("Watch Credits", onClick = { controller.cancelNextCountdown() })
                    }
                }
            }
        }

        // Movie Post-Play Rating Curtain
        if (state.postPlayMovie) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xE0000000)),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    modifier = Modifier
                        .width(420.dp)
                        .clip(RoundedCornerShape(LumaDimens.PanelRadius))
                        .background(LumaColors.PanelBlack)
                        .border(1.dp, LumaColors.BorderHairline, RoundedCornerShape(LumaDimens.PanelRadius))
                        .focusGroup()
                        .padding(28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Text("Finished Watching", style = LumaType.Micro.copy(color = LumaColors.Gold))
                    Text(state.title, style = LumaType.ScreenTitle)
                    Text("How did you like it?", style = LumaType.Meta)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(1.0, 2.0, 3.0, 4.0, 5.0).forEach { stars ->
                            val starNum = stars.toInt()
                            LumaPillButton(
                                label = "${starNum}★",
                                primary = state.postPlayRating == stars,
                                onClick = { controller.ratePostPlay(stars) },
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        LumaPillButton("Watch Again", onClick = { controller.watchAgainFromPostPlay() })
                        LumaPillButton(
                            "Done",
                            primary = true,
                            modifier = Modifier.focusRequester(postPlayFocus),
                            onClick = { controller.exit() },
                        )
                    }
                }
            }
        }

        // Playback Error Overlay
        state.error?.takeUnless { state.roomPanelVisible }?.let { err ->
            Box(
                modifier = Modifier.fillMaxSize().background(Color(0xE0000000)),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    modifier = Modifier
                        .width(420.dp)
                        .clip(RoundedCornerShape(LumaDimens.PanelRadius))
                        .background(LumaColors.PanelBlack)
                        .border(1.dp, LumaColors.BorderHairline, RoundedCornerShape(LumaDimens.PanelRadius))
                        .focusGroup()
                        .padding(28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text("Playback error", style = LumaType.ScreenTitle)
                    Text(err, style = LumaType.Meta)
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        LumaPillButton(
                            "Retry",
                            primary = true,
                            modifier = Modifier.focusRequester(errorRetryFocus),
                            onClick = { controller.retry() },
                        )
                        if (state.room != null) LumaPillButton("Watch Together", onClick = controller::toggleRoomPanel)
                        LumaPillButton("Close", onClick = ::returnToLobby)
                    }
                }
            }
        }

        // Watch Together Leave Confirmation
        if (state.confirmLeave) {
            Box(
                modifier = Modifier.fillMaxSize().background(Color(0xD8000000)),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    modifier = Modifier
                        .width(380.dp)
                        .clip(RoundedCornerShape(LumaDimens.PanelRadius))
                        .background(LumaColors.PanelBlack)
                        .border(1.dp, LumaColors.BorderHairline, RoundedCornerShape(LumaDimens.PanelRadius))
                        .focusGroup()
                        .padding(24.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Text("Leave Watch Together?", style = LumaType.ShelfTitle)
                    Text("You will disconnect from the synced playback room.", style = LumaType.Meta)
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        LumaPillButton(
                            "Stay",
                            modifier = Modifier.focusRequester(leaveCancelFocus),
                            onClick = { controller.cancelLeave() },
                        )
                        LumaPillButton("Leave", primary = true, onClick = { controller.confirmLeave() })
                    }
                }
            }
        }

        // Unobtrusive Live Chat Message Toast (bottom-left, toggleable via Mute Chat Toasts)
        chatToast?.let { (sender, body) ->
            if (!chatOpen && !state.roomPanelVisible && !state.muteChatToasts) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(start = 36.dp, bottom = if (state.controlsVisible) 168.dp else 36.dp)
                        .width(340.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xD80B0C10))
                        .border(1.dp, LumaColors.BorderHairline, RoundedCornerShape(12.dp))
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = sender,
                            style = LumaType.Micro.copy(color = LumaColors.Gold, fontWeight = FontWeight.SemiBold),
                            maxLines = 1,
                        )
                        Text(
                            text = body,
                            style = LumaType.Meta.copy(color = LumaColors.TextPrimary),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }

        // Unobtrusive Floating Reaction Pill (top-end)
        reactionToast?.let { reaction ->
            if (!state.muteChatToasts) {
                val avatarColor = remember(reaction.senderAccentColor) {
                    reaction.senderAccentColor?.let {
                        runCatching { Color(AndroidColor.parseColor(it)) }.getOrNull()
                    } ?: LumaColors.Gold
                }
                Row(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = 24.dp, end = 36.dp)
                        .clip(CircleShape)
                        .background(Color(0xD80B0C10))
                        .border(1.dp, LumaColors.BorderHairline, CircleShape)
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    LumaAvatar(
                        thumbUrl = reaction.senderAvatarUrl,
                        title = reaction.senderName,
                        imageLoader = imageLoader,
                        modifier = Modifier.clearAndSetSemantics {},
                        size = 24.dp,
                        backgroundColor = avatarColor,
                    )
                    Text("${reaction.emoji}  ${reaction.senderName}", style = LumaType.NavLabel.copy(color = LumaColors.White))
                }
            }
        }

        // Subtle Plex-style Watch Together Action Toast
        LumaToastBanner(
            message = actionToast ?: state.roomMessage,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 20.dp),
        )
    }
}

@Composable
private fun NextTechBadge(text: String) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(4.dp))
            .background(Color(0x68000000))
            .border(0.75.dp, Color(0x32FFFFFF), RoundedCornerShape(4.dp))
            .padding(horizontal = 7.dp, vertical = 2.dp),
    ) {
        Text(text = text, style = LumaType.Micro.copy(fontSize = 9.5.sp, color = LumaColors.TextPrimary.copy(alpha = 0.9f)))
    }
}

@Composable
private fun NextPlayerNerdStats(state: PlaybackUiState, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .width(300.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(Color(0xCC000000))
            .border(1.dp, LumaColors.BorderHairline, RoundedCornerShape(10.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text("Playback Info", style = LumaType.Micro.copy(color = LumaColors.Gold))
        val desc = state.descriptor
        Text("Delivery: ${desc?.delivery?.method ?: "—"} (${desc?.delivery?.type ?: "—"})", style = LumaType.Micro)
        Text("Video: ${desc?.source?.videoCodec ?: "—"} ${desc?.source?.width ?: 0}x${desc?.source?.height ?: 0} ${desc?.source?.hdr ?: ""}", style = LumaType.Micro)
        Text("Decoder: ${state.videoDecoderName ?: "—"}", style = LumaType.Micro)
        Text("Audio: ${desc?.source?.audioCodec ?: "—"} ${desc?.source?.audioChannels ?: 0}ch (${state.audioDecoderName ?: "—"})", style = LumaType.Micro)
        Text("Buffer: ${formatClockMs((state.bufferedPositionMs - state.positionMs).coerceAtLeast(0L))} ahead", style = LumaType.Micro)
    }
}

private fun sleepTimerLabel(option: SleepTimerOption): String = when (option) {
    SleepTimerOption.OFF -> "Off"
    SleepTimerOption.FIFTEEN_MINUTES -> "15 Minutes"
    SleepTimerOption.THIRTY_MINUTES -> "30 Minutes"
    SleepTimerOption.ONE_HOUR -> "1 Hour"
    SleepTimerOption.TWO_HOURS -> "2 Hours"
    SleepTimerOption.AFTER_THIS_ITEM -> "After This Item"
}

private fun skipCueLabel(type: String): String = when (type) {
    "recap" -> "Skip Recap"
    "credits" -> "Skip Credits"
    else -> "Skip Intro"
}

private fun formatClockMs(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val h = totalSec / 3600L
    val m = (totalSec % 3600L) / 60L
    val s = totalSec % 60L
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}
