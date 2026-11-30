package io.github.jovalle.watchtower.tv.playback

import android.app.Activity
import android.content.Context
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.hardware.display.DisplayManager
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.WindowManager
import androidx.media3.common.C
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackGroup
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.Timeline
import androidx.media3.common.VideoSize
import androidx.media3.common.text.Cue
import androidx.media3.common.text.CueGroup
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.FileDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaSession
import io.github.jovalle.watchtower.tv.AppGraph
import io.github.jovalle.watchtower.tv.R
import io.github.jovalle.watchtower.tv.api.AudioTrack
import io.github.jovalle.watchtower.tv.api.CreateIssueBody
import io.github.jovalle.watchtower.tv.api.Delivery
import io.github.jovalle.watchtower.tv.api.DeviceCapabilities
import io.github.jovalle.watchtower.tv.api.PlaybackDescriptor
import io.github.jovalle.watchtower.tv.api.PlaybackPart
import io.github.jovalle.watchtower.tv.api.SessionSnapshot
import io.github.jovalle.watchtower.tv.api.StopPlaybackRequest
import io.github.jovalle.watchtower.tv.api.SubtitleTrack
import io.github.jovalle.watchtower.tv.api.TimelineMapping
import io.github.jovalle.watchtower.tv.api.TimelineRequest
import io.github.jovalle.watchtower.tv.navigation.PlayerRoute
import io.github.jovalle.watchtower.tv.offline.OFFLINE_SUBTITLE_MIME
import io.github.jovalle.watchtower.tv.offline.OfflineBookmark
import io.github.jovalle.watchtower.tv.offline.OfflinePlayback
import io.github.jovalle.watchtower.tv.rooms.ObservedMediaState
import io.github.jovalle.watchtower.tv.rooms.PresenceObservation
import io.github.jovalle.watchtower.tv.rooms.ReconciliationAction
import io.github.jovalle.watchtower.tv.rooms.ReconciliationMemory
import io.github.jovalle.watchtower.tv.rooms.RoomAuthority
import io.github.jovalle.watchtower.tv.rooms.RoomCommand
import io.github.jovalle.watchtower.tv.rooms.RoomConnectionStatus
import io.github.jovalle.watchtower.tv.rooms.RoomPolicy
import io.github.jovalle.watchtower.tv.rooms.RoomSession
import io.github.jovalle.watchtower.tv.rooms.RoomUiState
import io.github.jovalle.watchtower.tv.rooms.estimatedServerNowMs
import io.github.jovalle.watchtower.tv.rooms.reconcileRoomPlayback
import io.github.jovalle.watchtower.tv.rooms.roomChatUrl
import io.github.jovalle.watchtower.tv.rooms.roomInvitationUrl
import io.github.jovalle.watchtower.tv.rooms.targetPositionMs
import io.github.jovalle.watchtower.tv.settings.SubtitleBackground
import io.github.jovalle.watchtower.tv.settings.SubtitleBrightness
import io.github.jovalle.watchtower.tv.settings.SubtitleSize
import io.github.jovalle.watchtower.tv.settings.SubtitleMode
import io.github.jovalle.watchtower.tv.settings.VideoDisplayMode
import io.github.jovalle.watchtower.tv.settings.ProfilePlaybackPrefs
import io.github.jovalle.watchtower.tv.settings.QUALITY_OPTIONS
import java.io.IOException
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.roundToLong
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

enum class PlayerMenu { AUDIO, SUBTITLES, QUALITY, CHAPTERS, MORE, OPTIONS, SPEED, SLEEP, DISPLAY, DIAGNOSTICS, REPORT_ISSUE }

data class LocalPlaybackTrack(val group: TrackGroup, val index: Int, val title: String, val selected: Boolean)

data class PlaybackUiState(
    val loading: Boolean = true,
    val title: String = "",
    val subtitle: String? = null,
    val durationMs: Long = 0,
    val positionMs: Long = 0,
    val bufferedPositionMs: Long = 0,
    val playWhenReady: Boolean = false,
    val isPlaying: Boolean = false,
    val buffering: Boolean = false,
    val controlsVisible: Boolean = true,
    val menu: PlayerMenu? = null,
    val menuBackStack: List<PlayerMenu> = emptyList(),
    val menuReturnFocus: PlayerMenu? = null,
    val scrubPositionMs: Long? = null,
    val error: String? = null,
    val cues: List<Cue> = emptyList(),
    val descriptor: PlaybackDescriptor? = null,
    val localAudio: List<LocalPlaybackTrack> = emptyList(),
    val localSubtitles: List<LocalPlaybackTrack> = emptyList(),
    val diagnostics: List<String> = emptyList(),
    val nextDeadlineMs: Long? = null,
    val skipIntroTargetMs: Long? = null,
    val activeSkipCue: SkipCue? = null,
    val playbackSpeed: Float = 1f,
    val videoDisplayMode: VideoDisplayMode = VideoDisplayMode.LETTERBOX,
    val subtitleBrightness: SubtitleBrightness = SubtitleBrightness.FULL,
    val subtitleSize: SubtitleSize = SubtitleSize.NORMAL,
    val subtitleBackground: SubtitleBackground = SubtitleBackground.TRANSLUCENT,
    val subtitleOffsetMs: Long = 0L,
    val sleepTimer: SleepTimerState = SleepTimerState(),
    val showStatistics: Boolean = false,
    val autoPlayOverride: Boolean? = null,
    val autoPlayError: String? = null,
    val videoDecoderName: String? = null,
    val audioDecoderName: String? = null,
    val bandwidth: PlaybackBandwidth = PlaybackBandwidth(),
    val postPlayMovie: Boolean = false,
    val postPlayRating: Double? = null,
    val canReportIssue: Boolean = false,
    val issueStatus: String? = null,
    val issueBusy: Boolean = false,
    val room: RoomUiState? = null,
    val roomPanelVisible: Boolean = false,
    val confirmLeave: Boolean = false,
    val roomMessage: String? = null,
    val roomInviteUrl: String? = null,
    val roomChatUrl: String? = null,
    val muteChatToasts: Boolean = false,
    val terminalRoom: Boolean = false,
) {
    val menuParent: PlayerMenu? get() = menuBackStack.lastOrNull()
    val autoPlayNextEpisode: Boolean get() = autoPlayOverride ?: (descriptor?.autoplay?.autoPlayNextEpisode == true)
}

/** Upper bound for the seek-latency lead applied to room hard seeks. */
private const val MAX_ROOM_SEEK_LEAD_MS = 2_000L

internal fun formatTime(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val h = totalSec / 3600L
    val m = (totalSec % 3600L) / 60L
    val s = totalSec % 60L
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

@androidx.annotation.OptIn(UnstableApi::class)
class PlaybackController(
    private val context: Context,
    private val graph: AppGraph,
    private val route: PlayerRoute,
    private val onExit: () -> Unit,
    private val onOpenItem: (PlayerRoute) -> Unit,
) : Player.Listener {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val player = ExoPlayer.Builder(context)
        .setLoadControl(DefaultLoadControl.Builder()
            .setTargetBufferBytes(playbackBufferTargetBytes(Runtime.getRuntime().maxMemory()))
            .build())
        .build().apply {
            setAudioAttributes(DeviceCapabilityDetector.MEDIA_AUDIO_ATTRIBUTES, true)
            setHandleAudioBecomingNoisy(true)
        }
    private var roomSession = route.roomId?.let(graph.rooms::activeSession)
    private var roomAuthority = roomSession?.let(::createRoomAuthority)
    private val activeAuthority: TransportAuthority? get() = when (playbackRouteMode(route.roomId, roomAuthority != null)) {
        PlaybackRouteMode.ROOM -> roomAuthority
        PlaybackRouteMode.SOLO -> SoloAuthority
        PlaybackRouteMode.TERMINAL_ROOM -> null
    }
    private val authority = object : TransportAuthority {
        override fun authorize(intent: PlaybackIntent): AuthorityDecision = activeAuthority?.authorize(intent)
            ?: AuthorityDecision.Deny(context.getString(R.string.room_session_unavailable))

        override fun authorizeAutomatic(intent: PlaybackIntent): AuthorityDecision = activeAuthority?.authorizeAutomatic(intent)
            ?: AuthorityDecision.Deny(context.getString(R.string.room_session_unavailable))
    }
    private val gate = PlaybackIntentGate(authority, ::executeIntent)
    private val sessionPlayer = GatedPlayer(player, gate) { index, position ->
        mapper?.toAbsolute(index, position) ?: position
    }
    val mediaSession: MediaSession = MediaSession.Builder(context, sessionPlayer)
        .setId("watchtower-player-${java.util.UUID.randomUUID()}")
        .build()
    val surfacePlayer: Player get() = player

    private val _state = MutableStateFlow(
        PlaybackUiState(sleepTimer = route.restoredSleepTimer(), muteChatToasts = roomSession?.muteChatToasts == true),
    )
    val state: StateFlow<PlaybackUiState> = _state.asStateFlow()
    private val capabilityDetector = DeviceCapabilityDetector(context.applicationContext)
    private val scrubController = ScrubController()
    private val bingePolicy = BingePolicy()
    private val recoveryPolicy = RecoveryPolicy()
    private val resourcesReleased = AtomicBoolean()
    private val exited = AtomicBoolean()
    private val audioManager = context.getSystemService(AudioManager::class.java)
    private val displayMode = DisplayModeController(context)
    private var snapshot: SessionSnapshot? = null
    private var prefs = ProfilePlaybackPrefs()
    private var autoPlayUpdate: Job? = null
    private var detail: io.github.jovalle.watchtower.tv.api.MediaDetail? = null
    private var descriptor: PlaybackDescriptor? = null
    private var mapper: TimelineMapper? = null
    private var reporter: ProgressReporter? = null
    private var offlinePlayback: OfflinePlayback? = null
    private var offlineBookmark = OfflineBookmark()
    private var offlineSavedAtMs = 0L
    private var trackIntent: TrackIntent? = null
    private var lastCapabilities: DeviceCapabilities? = null
    private var quality = "original"
    private var hideControlsJob: Job? = null
    private var queueFocused = false
    private var lifecycleStopped = false
    private var deferredOnlineStart = false
    private var transportInterruptionLatched = false
    private var nextCountdownCancelled = false
    private var decoderName: String? = null
    private var droppedFrames = 0
    private var ticker: Job? = null
    private var initializationJob: Job? = null
    private var replacementJob: Job? = null
    private var sleepTimerJob: Job? = null
    private var scheduledPlayJob: Job? = null
    private var bufferingPresenceJob: Job? = null
    private var reconciliationMemory = ReconciliationMemory()
    private var lastRoomObservationAtMs = 0L
    private var roomMediaGeneration = roomSession?.state?.value?.snapshot?.mediaGeneration
    private var roomPresence = PresenceObservation()
    private var lastReadyClaim: Triple<Boolean, Long, Long>? = null
    private var nextRequestedGeneration: Long? = null
    private var roomSeekStartedAtMs: Long? = null
    private var roomSeekLatencyMs = 500L
    private var playableRoomPlaybackId: String? = null
    private var captureGenerationAtInstall: Long? = null
    private var observedRoomReconnects = 0
    private var reconnectPresencePending = false
    private var reconnectPresenceJob: Job? = null

    private val analyticsListener = object : AnalyticsListener {
        override fun onVideoDecoderInitialized(
            eventTime: AnalyticsListener.EventTime,
            decoderName: String,
            initializedTimestampMs: Long,
            initializationDurationMs: Long,
        ) {
            this@PlaybackController.decoderName = decoderName
            _state.value = _state.value.copy(videoDecoderName = decoderName)
            refreshDiagnostics()
        }

        override fun onAudioDecoderInitialized(
            eventTime: AnalyticsListener.EventTime, decoderName: String,
            initializedTimestampMs: Long, initializationDurationMs: Long,
        ) {
            _state.value = _state.value.copy(audioDecoderName = decoderName)
        }

        override fun onBandwidthEstimate(eventTime: AnalyticsListener.EventTime, totalLoadTimeMs: Int, totalBytesLoaded: Long, bitrateEstimate: Long) {
            _state.value = _state.value.copy(bandwidth = _state.value.bandwidth.sample(totalLoadTimeMs, totalBytesLoaded))
        }

        override fun onDroppedVideoFrames(eventTime: AnalyticsListener.EventTime, droppedFrames: Int, elapsedMs: Long) {
            this@PlaybackController.droppedFrames += droppedFrames
            refreshDiagnostics()
        }
    }

    private val audioDeviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) = routeChanged()
        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) = routeChanged()
    }

    private val lanControlHandler = object : LanControlServer.Handler {
        override fun snapshot(): PlaybackUiState = state.value
        override fun submit(intent: PlaybackIntent) {
            this@PlaybackController.submit(intent)
        }
        override fun selectAudioById(streamId: String): Boolean {
            val track = descriptor?.tracks?.audio?.firstOrNull { it.streamId == streamId } ?: return false
            selectAudio(track)
            return true
        }
        override fun selectSubtitleById(streamId: String): Boolean {
            if (streamId == "0" || streamId.equals("off", ignoreCase = true)) {
                selectSubtitle(null)
                return true
            }
            val track = descriptor?.tracks?.subtitles?.firstOrNull { it.streamId == streamId } ?: return false
            selectSubtitle(track)
            return true
        }
    }

    init {
        player.addListener(this)
        player.addAnalyticsListener(analyticsListener)
        audioManager.registerAudioDeviceCallback(audioDeviceCallback, Handler(Looper.getMainLooper()))
        graph.lanControl.attach(lanControlHandler)
        scope.launch {
            graph.session.identityChanges.collect { change ->
                if (snapshot != null && change.current != snapshot) forceExit()
            }
        }
        roomSession?.let(::observeRoomSession)
        initializationJob = scope.launch { initialize() }
        scheduleSleepTimer()
    }

    fun submit(intent: PlaybackIntent): AuthorityDecision {
        showControls()
        val roomSnapshot = roomSession?.state?.value?.snapshot
        val asksToPlay = intent == PlaybackIntent.Play || (intent == PlaybackIntent.Toggle && roomSnapshot?.playRequested == false)
        if (roomSnapshot != null && asksToPlay && transportInterruptionLatched) {
            transportInterruptionLatched = false
            reconcileRoom()
            evaluateRoomReadiness()
            if (roomSnapshot.phase == "playing") return AuthorityDecision.Handled
        }
        return gate.submitUserIntent(intent).also { decision ->
            if (decision is AuthorityDecision.Deny) _state.value = _state.value.copy(roomMessage = decision.reason)
        }
    }

    fun resumeAfterCastAttempt() {
        if (!resourcesReleased.get() && !lifecycleStopped && graph.session.current() == snapshot) {
            submit(PlaybackIntent.Play)
        }
    }

    fun selectLocalTrack(type: Int, track: LocalPlaybackTrack?) {
        if (offlinePlayback == null || resourcesReleased.get()) return
        val selection = player.trackSelectionParameters.buildUpon()
            .clearOverridesOfType(type)
            .setTrackTypeDisabled(type, track == null)
        if (track != null) selection.addOverride(TrackSelectionOverride(track.group, track.index))
        player.trackSelectionParameters = selection.build()
    }

    fun toggleMenu(menu: PlayerMenu) {
        if (descriptor == null) return
        _state.value = _state.value.togglePlayerMenu(menu).copy(roomPanelVisible = false)
        showControls()
    }

    fun handleBack() {
        when {
            _state.value.terminalRoom -> forceExit()
            _state.value.confirmLeave -> cancelLeave()
            _state.value.roomPanelVisible -> _state.value = _state.value.copy(roomPanelVisible = false)
            _state.value.postPlayMovie -> exit()
            _state.value.menu != null -> {
                _state.value = _state.value.backFromPlayerMenu()
                showControls()
            }
            _state.value.nextDeadlineMs != null && (_state.value.room == null || _state.value.room?.isHost == true) -> cancelNextCountdown()
            _state.value.scrubPositionMs != null -> cancelScrub()
            _state.value.controlsVisible -> _state.value = _state.value.copy(controlsVisible = false)
            else -> exit()
        }
    }

    fun toggleRoomPanel() {
        val nextOpen = !_state.value.roomPanelVisible
        _state.value = _state.value.copy(
            roomPanelVisible = nextOpen,
            menu = null,
            controlsVisible = true,
        )
    }

    fun toggleMuteChatToasts() {
        val muted = !_state.value.muteChatToasts
        roomSession?.muteChatToasts = muted
        _state.value = _state.value.copy(muteChatToasts = muted)
    }

    fun sendQuickReaction(emoji: String) {
        val session = roomSession ?: return
        scope.launch { session.sendFloatingReaction(emoji) }
    }

    fun requestLeave() {
        if (roomSession == null) return forceExit()
        _state.value = _state.value.copy(confirmLeave = true, controlsVisible = true)
    }

    fun cancelLeave() {
        _state.value = _state.value.copy(confirmLeave = false)
    }

    fun confirmLeave() {
        if (roomSession == null) return forceExit()
        _state.value = _state.value.copy(confirmLeave = false)
        scope.launch {
            try {
                graph.rooms.leave()
                forceExit()
            } catch (error: IOException) {
                _state.value = _state.value.copy(
                    roomMessage = error.message ?: "Could not leave the room. Try again.",
                    controlsVisible = true,
                )
            }
        }
    }

    fun endRoom() = sendHostCommand(RoomCommand.End)

    fun resyncRoom() = sendHostCommand(RoomCommand.Resync)

    fun continueRoomWithoutMissingViewers() = sendHostCommand(RoomCommand.ContinueWithout)

    fun useLastConfirmedRoomPosition() {
        val sync = roomSession?.state?.value?.snapshot?.sync ?: return
        if (!sync.needsPosition) return
        sync.lastConfirmedPositionMs?.let { sendHostCommand(RoomCommand.Seek(it)) }
    }

    fun transferRoomHost(participantId: String) = sendHostCommand(RoomCommand.TransferHost(participantId))

    fun rotateInvitation() {
        roomSession?.let { session -> scope.launch { session.updateInvitation("rotate") } }
    }

    fun revokeInvitation() {
        roomSession?.let { session -> scope.launch { session.updateInvitation("revoke") } }
    }

    fun beginScrub(direction: Int) {
        if (descriptor == null || _state.value.durationMs <= 0 || _state.value.menu != null) return
        if (scrubController.preview() == null) scrubController.begin(absolutePosition())
        val preview = scrubController.repeat(direction, _state.value.durationMs)
        _state.value = _state.value.copy(scrubPositionMs = preview, controlsVisible = true)
        hideControlsJob?.cancel()
    }

    fun commitScrub() {
        val target = scrubController.commit() ?: return
        _state.value = _state.value.copy(scrubPositionMs = null)
        submit(PlaybackIntent.SeekTo(target))
    }

    fun cancelScrub() {
        scrubController.cancel()
        if (_state.value.scrubPositionMs == null) return
        _state.value = _state.value.copy(scrubPositionMs = null)
        showControls()
    }

    fun onQueueFocusChanged(focused: Boolean) {
        if (queueFocused == focused) return
        queueFocused = focused
        if (focused) hideControlsJob?.cancel()
        else if (_state.value.controlsVisible) showControls()
    }

    fun cancelNextCountdown() {
        if (roomSession != null) {
            sendHostCommand(RoomCommand.CancelNext)
            return
        }
        nextCountdownCancelled = true
        _state.value = _state.value.copy(nextDeadlineMs = null)
    }

    fun playNextNow() {
        if (roomSession != null) {
            sendHostCommand(RoomCommand.SelectNext(0))
        } else {
            submit(PlaybackIntent.Next)
        }
    }

    fun skipIntro() {
        val target = _state.value.activeSkipCue?.targetMs ?: _state.value.skipIntroTargetMs ?: return
        submit(PlaybackIntent.SeekTo(target))
    }

    fun jumpToChapter(startMs: Long) {
        _state.value = _state.value.copy(menu = null, menuBackStack = emptyList(), menuReturnFocus = null)
        submit(PlaybackIntent.SeekTo(startMs))
    }

    fun openQueueItem(ratingKey: String) {
        if (ratingKey == descriptor?.item?.ratingKey) return
        openItem(ratingKey)
    }

    fun adjustSubtitleOffset(deltaMs: Long) {
        val next = (_state.value.subtitleOffsetMs + deltaMs).coerceIn(-10_000L, 10_000L)
        _state.value = _state.value.copy(subtitleOffsetMs = next)
        showControls()
    }

    fun resetSubtitleOffset() {
        _state.value = _state.value.copy(subtitleOffsetMs = 0L)
        showControls()
    }

    fun ratePostPlay(stars: Double?) {
        val captured = snapshot ?: return
        val key = descriptor?.media?.ratingKey ?: return
        _state.value = _state.value.copy(postPlayRating = stars)
        scope.launch(Dispatchers.IO) {
            runCatching { graph.api.setRating(captured, key, stars?.times(2.0)) }
        }
    }

    fun watchAgainFromPostPlay() {
        _state.value = _state.value.copy(postPlayMovie = false)
        submit(PlaybackIntent.StartOver)
        submit(PlaybackIntent.Play)
    }

    fun reportPlaybackIssue(issueType: Int, note: String) {
        val captured = snapshot ?: return
        val loaded = detail ?: return
        val current = descriptor ?: return
        val tmdbId = loaded.guids.tmdb?.toIntOrNull() ?: return
        val mediaType = if (loaded.type == "movie") "movie" else "tv"
        if (_state.value.issueBusy) return
        val diagnostic = buildString {
            append(note.trim())
            if (isNotEmpty()) append("\n\n")
            append("[Watchtower TV Playback Diagnostics]\n")
            append("Position: ").append(formatTime(absolutePosition())).append(" / ").append(formatTime(current.durationMs)).append('\n')
            append("Delivery: ").append(current.delivery.method).append(" (").append(current.delivery.type).append(")\n")
            val format = listOfNotNull(current.source.container, current.source.videoCodec, current.source.hdr, current.source.audioCodec).joinToString("  ")
            if (format.isNotBlank()) append("Source: ").append(format).append('\n')
            current.tracks.audio.firstOrNull { it.streamId == current.tracks.selectedAudioStreamId }?.let {
                append("Audio: ").append(it.title).append('\n')
            }
            current.tracks.subtitles.firstOrNull { it.streamId == current.tracks.selectedSubtitleStreamId }?.let {
                append("Subtitles: ").append(it.title).append(" (").append(current.tracks.subtitleDelivery).append(')')
            }
        }
        scope.launch {
            _state.value = _state.value.copy(issueBusy = true, issueStatus = null)
            try {
                withContext(Dispatchers.IO) {
                    graph.api.createIssue(captured, CreateIssueBody(mediaType, tmdbId, issueType, diagnostic))
                }
                if (graph.session.current() == captured) {
                    _state.value = _state.value.copy(
                        issueBusy = false,
                        issueStatus = context.getString(R.string.player_issue_submitted),
                    )
                }
            } catch (error: Exception) {
                if (graph.session.current() == captured) {
                    _state.value = _state.value.copy(
                        issueBusy = false,
                        issueStatus = error.message ?: context.getString(R.string.settings_save_failed),
                    )
                }
            }
        }
    }

    fun selectAudio(track: AudioTrack) {
        val current = descriptor ?: return
        val requestedTrackIntent = TrackIntent(track.streamId, trackIntent?.subtitleStreamId, trackIntent?.subtitlesOff ?: false)
        if (current.delivery.type == "hls") {
            replace("track_change", absolutePosition(), requirePresenceAck = true, requestedTrackIntent = requestedTrackIntent)
        }
        else {
            trackIntent = requestedTrackIntent
            applyFileTrack(track.streamId, TrackKind.AUDIO)
            updateSelectedTracks(audioStreamId = track.streamId)
        }
        _state.value = _state.value.copy(menu = null, menuBackStack = emptyList(), menuReturnFocus = null)
        if (_state.value.controlsVisible) showControls()
    }

    fun selectSubtitle(track: SubtitleTrack?) {
        val current = descriptor ?: return
        val requestedTrackIntent = TrackIntent(trackIntent?.audioStreamId, track?.streamId, track == null)
        if (current.delivery.type == "hls") {
            replace("track_change", absolutePosition(), requirePresenceAck = true, requestedTrackIntent = requestedTrackIntent)
        }
        else if (track == null) {
            trackIntent = requestedTrackIntent
            player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).build()
        } else {
            trackIntent = requestedTrackIntent
            player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false).build()
            applyFileTrack(track.streamId, TrackKind.TEXT)
        }
        if (current.delivery.type == "file") updateSelectedTracks(subtitleStreamId = track?.streamId, subtitlesOff = track == null)
        _state.value = _state.value.copy(menu = null, menuBackStack = emptyList(), menuReturnFocus = null)
        if (_state.value.controlsVisible) showControls()
    }

    fun selectQuality(id: String) {
        if (quality == id) {
            if (_state.value.menu == PlayerMenu.QUALITY) {
                _state.value = _state.value.backFromPlayerMenu()
                showControls()
            }
            return
        }
        _state.value = _state.value.copy(menu = null, menuBackStack = emptyList(), menuReturnFocus = null)
        replace("quality_change", absolutePosition(), requirePresenceAck = true, requestedQuality = id)
    }

    fun selectSpeed(value: Float) {
        if (value !in PLAYBACK_SPEEDS || !updateLocalPrefs { it.copy(playbackSpeed = value) }) return
        player.setPlaybackSpeed(value)
        _state.value = _state.value.copy(playbackSpeed = value).backFromPlayerMenu()
        showControls()
    }

    fun selectDisplayMode(value: VideoDisplayMode) {
        if (!updateLocalPrefs { it.copy(videoDisplayMode = value) }) return
        _state.value = _state.value.copy(videoDisplayMode = value).backFromPlayerMenu()
        showControls()
    }

    fun selectSleepTimer(value: SleepTimerOption) {
        val timer = _state.value.sleepTimer.select(value, SystemClock.elapsedRealtime())
        _state.value = _state.value.copy(sleepTimer = timer, nextDeadlineMs = null).backFromPlayerMenu()
        scheduleSleepTimer()
        showControls()
    }

    fun setAutoPlay(enabled: Boolean) {
        val captured = snapshot ?: return
        if (autoPlayUpdate?.isActive == true || graph.session.current() != captured) return
        autoPlayUpdate = scope.launch {
            _state.value = _state.value.copy(autoPlayError = null)
            try {
                val updated = graph.api.updatePreferences(captured, buildJsonObject {
                    put("autoPlayNextEpisode", JsonPrimitive(enabled))
                })
                if (graph.session.current() == captured) {
                    _state.value = _state.value.copy(
                        autoPlayOverride = updated.autoPlayNextEpisode,
                        nextDeadlineMs = _state.value.nextDeadlineMs.takeIf { updated.autoPlayNextEpisode },
                    )
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                if (graph.session.current() == captured) {
                    _state.value = _state.value.copy(autoPlayError = error.message ?: context.getString(R.string.settings_save_failed))
                }
            }
        }
    }

    fun setStatistics(visible: Boolean) {
        _state.value = _state.value.copy(showStatistics = visible)
        refreshDiagnostics()
        showControls()
    }

    private fun updateLocalPrefs(update: (ProfilePlaybackPrefs) -> ProfilePlaybackPrefs): Boolean {
        if (resourcesReleased.get() || graph.session.current() != snapshot) return false
        val me = graph.session.currentMe() ?: return false
        prefs = update(prefs)
        graph.localPlaybackPrefs.set(me.server.machineId, me.profile.userId, prefs)
        return true
    }

    private fun scheduleSleepTimer() {
        sleepTimerJob?.cancel()
        val deadline = _state.value.sleepTimer.deadlineElapsedMs ?: return
        sleepTimerJob = scope.launchPlaybackSleepTimer(deadline, SystemClock::elapsedRealtime) {
            if (_state.value.sleepTimer.automaticIntent(SystemClock.elapsedRealtime()) != null) expireSleepTimer()
        }
    }

    private fun expireSleepTimer() {
        sleepTimerJob?.cancel()
        _state.value = _state.value.copy(sleepTimer = SleepTimerState(), nextDeadlineMs = null)
        gate.submitAutomaticIntent(PlaybackIntent.Stop)
    }

    fun retry() {
        if (resourcesReleased.get() || initializationJob?.isActive == true || replacementJob?.isActive == true) return
        _state.value = _state.value.copy(error = null, loading = true)
        if (descriptor == null) initializationJob = scope.launch { initialize() }
        else replace("retry", absolutePosition())
    }

    fun onStop() {
        if (resourcesReleased.get()) return
        saveOfflinePosition()
        lifecycleStopped = true
        interruptRoomPlayback()
        gate.applyState {
            player.pause()
            player.stop()
        }
        _state.value = _state.value.copy(controlsVisible = true)
    }

    fun onStart() {
        if (resourcesReleased.get()) return
        if (lifecycleStopped) {
            lifecycleStopped = false
            val startDeferredPlayback = deferredOnlineStart
            deferredOnlineStart = false
            gate.applyState {
                if (startDeferredPlayback) player.playWhenReady = true
                player.prepare()
            }
            if (startDeferredPlayback) ticker = scope.launch { tick() }
            _state.value = _state.value.copy(controlsVisible = true)
            reconcileRoom()
            evaluateRoomReadiness()
        }
    }

    fun exit() {
        if (roomSession?.state?.value?.isActive == true) return requestLeave()
        forceExit()
    }

    private fun forceExit() {
        releaseAndStop()
        if (exited.compareAndSet(false, true)) onExit()
    }

    fun dispose() {
        releaseAndStop()
    }

    /** Reads the final position on the player thread, then releases; the stop report outlives the screen. */
    private fun releaseAndStop() {
        if (!resourcesReleased.compareAndSet(false, true)) return
        val finalReporter = reporter
        val finalPosition = absolutePosition()
        saveOfflinePosition()
        release()
        graph.appScope.launch(Dispatchers.IO) { finalReporter?.stopFinal(finalPosition) }
    }

    private suspend fun initialize() {
        val captured = graph.session.current() ?: return exit()
        val me = graph.session.currentMe() ?: return exit()
        if (route.roomId != null && roomSession == null) {
            val roomId = route.roomId
            val recovered = runCatching { graph.rooms.recover(roomId) }.getOrNull()
                ?.takeIf { it.state.value.isActive }
            if (playbackRouteMode(route.roomId, recovered != null) == PlaybackRouteMode.TERMINAL_ROOM) {
                terminateRoomPlayback(context.getString(R.string.room_session_unavailable))
                return
            }
            roomSession = recovered
            roomAuthority = recovered?.let(::createRoomAuthority)
            roomMediaGeneration = recovered?.state?.value?.snapshot?.mediaGeneration
            recovered?.let(::observeRoomSession)
        }
        snapshot = captured
        prefs = graph.localPlaybackPrefs.get(me.server.machineId, me.profile.userId)
        if (route.offline) {
            if (route.roomId != null) {
                terminateRoomPlayback(context.getString(R.string.room_session_unavailable))
                return
            }
            installOffline()
            return
        }
        try {
            val loadedDetail = withContext(Dispatchers.IO) { graph.api.media(captured, route.ratingKey) }
            detail = loadedDetail
            val choices = graph.localPlaybackPrefs.titleForPlayback(me.server.machineId, me.profile.userId, loadedDetail)
                .apply(route, loadedDetail)
            quality = choices.quality?.takeIf { requested -> QUALITY_OPTIONS.any { it.value == requested } } ?: prefs.defaultQuality
            val capabilities = capabilityDetector.detect(prefs.maxBitrateKbps)
            lastCapabilities = capabilities
            val initialTracks = PlaybackRequestFactory.selectTracks(loadedDetail, choices.mediaId, prefs,
                TrackIntent(choices.audioStreamId, choices.subtitleStreamId, choices.subtitlesOff))
            val request = PlaybackRequestFactory.create(
                loadedDetail, choices.mediaId, route.startPositionMs, prefs, capabilities, quality = quality,
                preservedIntent = initialTracks,
            )
            trackIntent = initialTracks
            val playback = withContext(Dispatchers.IO) { graph.api.createPlayback(captured, request) }
            install(playback)
        } catch (error: Exception) {
            reportRoomPresence(ready = false, buffering = false, error = "stream_unavailable")
            if (!resourcesReleased.get()) _state.value = _state.value.copy(
                loading = false,
                error = error.message ?: context.getString(R.string.player_error_start),
            )
        }
    }

    private suspend fun installOffline() {
        val media = graph.downloads.playback(route.ratingKey)
        if (resourcesReleased.get()) return
        if (media == null) {
            _state.value = _state.value.copy(loading = false, error = "This download is unavailable. Download it again.")
            return
        }
        offlinePlayback = media
        offlineBookmark = OfflineBookmark()
        val start = (route.startPositionMs ?: media.positionMs).coerceIn(0L, media.durationMs)
        // Each local Media3 window is a complete part, including when it was saved as HLS.
        val absoluteTimeline = TimelineMapper.from(
            Delivery("file", "direct_play", null, media.mimeType, media.parts.mapIndexed { index, part ->
                PlaybackPart(index.toString(), index, part.startMs, part.durationMs, null)
            }, 0, TimelineMapping("absolute", 0)),
            media.durationMs,
        )
        mapper = absoluteTimeline
        val initialPosition = requireNotNull(absoluteTimeline.seekPlan(start).playerPosition)
        _state.value = _state.value.copy(
            loading = false,
            title = media.title.title,
            subtitle = media.title.subtitle,
            durationMs = media.durationMs,
            positionMs = start,
            buffering = true,
            playWhenReady = !lifecycleStopped,
            playbackSpeed = prefs.playbackSpeed,
            videoDisplayMode = prefs.videoDisplayMode,
            subtitleBrightness = prefs.subtitleBrightness,
            subtitleSize = prefs.subtitleSize,
            subtitleBackground = prefs.subtitleBackground,
        )
        val localFactory = DefaultMediaSourceFactory { FileDataSource() }
        val sources = media.parts.map { part ->
            val item = MediaItem.Builder()
                .setUri(Uri.fromFile(part.file))
                .setMimeType(part.mimeType)
                .setMediaMetadata(MediaMetadata.Builder().setTitle(media.title.title).build())
                .setSubtitleConfigurations(part.subtitleFile?.let { subtitle ->
                    listOf(MediaItem.SubtitleConfiguration.Builder(Uri.fromFile(subtitle))
                        .setMimeType(OFFLINE_SUBTITLE_MIME)
                        .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
                        .build())
                }.orEmpty())
                .build()
            localFactory.createMediaSource(item)
        }
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setPreferredAudioLanguage(prefs.preferredAudioLanguage)
            .setPreferredTextLanguage(prefs.preferredSubtitleLanguage)
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, prefs.subtitleMode == SubtitleMode.OFF)
            .build()
        player.setMediaSources(sources, initialPosition.mediaItemIndex, initialPosition.positionMs)
        player.setPlaybackSpeed(prefs.playbackSpeed)
        player.playWhenReady = !lifecycleStopped
        if (!lifecycleStopped) player.prepare()
        ticker?.cancel()
        ticker = scope.launch { tick() }
    }

    private fun saveOfflinePosition() {
        val media = offlinePlayback ?: return
        graph.downloads.savePosition(media, offlineBookmark.position(absolutePosition()))
        offlineSavedAtMs = SystemClock.elapsedRealtime()
    }

    private fun install(playback: PlaybackDescriptor) {
        if (resourcesReleased.get()) return
        val roomSnapshot = roomSession?.state?.value?.snapshot
        val roomMedia = roomSnapshot?.media
        if (roomMedia != null && (
            playback.media.serverMachineId != roomMedia.serverMachineId ||
                playback.media.ratingKey != roomMedia.ratingKey ||
                playback.media.mediaId != roomMedia.mediaId ||
                playback.media.partId != roomMedia.partId
            )
        ) {
            snapshot?.let { owner ->
                graph.appScope.launch(Dispatchers.IO) {
                    runCatching {
                        graph.api.stopPlayback(owner, playback.playbackId, StopPlaybackRequest(playback.startPositionMs, playback.durationMs, 1))
                    }
                }
            }
            if (roomSnapshot.mediaGeneration != roomMediaGeneration) {
                roomMediaGeneration = roomSnapshot.mediaGeneration
                openItem(roomMedia.ratingKey, roomMedia.mediaId)
                return
            }
            _state.value = _state.value.copy(loading = false, error = context.getString(R.string.room_media_mismatch))
            reportRoomPresence(ready = false, buffering = false, error = "unsupported_media", playbackSessionId = playback.playbackId)
            return
        }
        if (descriptor == null && roomSnapshot?.phase == "playing" && roomSession?.state?.value?.participant?.blocking == true) {
            reconnectPresencePending = true
        }
        descriptor = playback
        playableRoomPlaybackId = null
        captureGenerationAtInstall = roomSnapshot?.takeIf { it.sync?.stage == "capturing" }?.preparationGeneration
        roomSeekStartedAtMs = null
        lastReadyClaim = null
        nextCountdownCancelled = false
        decoderName = null
        droppedFrames = 0
        _state.value = _state.value.copy(videoDecoderName = null, audioDecoderName = null, bandwidth = PlaybackBandwidth())
        quality = playback.quality.requested
        mapper = TimelineMapper.from(playback.delivery, playback.durationMs)
        val captured = requireNotNull(snapshot)
        val sources = PlaybackMediaSourceFactory(captured, graph.http.forSession(captured)).create(playback)
        player.setMediaSources(sources)
        when (playback.delivery.type) {
            "file" -> mapper?.seekPlan(playback.startPositionMs)?.playerPosition?.let {
                player.seekTo(it.mediaItemIndex, it.positionMs)
            }
            "hls" -> if (playback.delivery.timeline.mapping == "absolute") {
                val part = playback.delivery.parts.first { it.index == playback.delivery.activePartIndex }
                player.seekTo((playback.startPositionMs - part.startMs).coerceAtLeast(0))
            }
        }
        reporter = ProgressReporter(
            playback.playbackId,
            playback.durationMs,
            playback.timelineIntervalMs,
            playback.heartbeatIntervalMs,
            scope,
            ApiProgressTransport(graph, captured),
            ::absolutePosition,
            onSessionExpired = { position -> scope.launch { replaceSessionExpired(position) } },
        ).also(ProgressReporter::start)
        val canReport = graph.session.currentMe()?.features?.requests == true && detail?.guids?.tmdb?.toIntOrNull() != null
        val previousState = _state.value
        deferredOnlineStart = roomSession == null && lifecycleStopped
        val startImmediately = roomSession == null && !deferredOnlineStart
        _state.value = PlaybackUiState(
            loading = false,
            title = playback.item.title,
            subtitle = playback.item.showTitle,
            durationMs = playback.durationMs,
            positionMs = playback.startPositionMs,
            playWhenReady = startImmediately,
            buffering = true,
            descriptor = playback,
            diagnostics = playback.diagnostics + timelineDiagnostic(),
            playbackSpeed = if (roomSession == null) prefs.playbackSpeed else 1f,
            videoDisplayMode = prefs.videoDisplayMode,
            subtitleBrightness = prefs.subtitleBrightness,
            subtitleSize = prefs.subtitleSize,
            subtitleBackground = prefs.subtitleBackground,
            subtitleOffsetMs = previousState.subtitleOffsetMs,
            sleepTimer = previousState.sleepTimer,
            showStatistics = previousState.showStatistics,
            autoPlayOverride = previousState.autoPlayOverride,
            postPlayRating = detail?.userRating?.div(2.0),
            canReportIssue = canReport,
            room = previousState.room,
            roomPanelVisible = previousState.roomPanelVisible,
            roomMessage = previousState.roomMessage,
            roomInviteUrl = previousState.roomInviteUrl,
            roomChatUrl = previousState.roomChatUrl,
            muteChatToasts = previousState.muteChatToasts,
        )
        player.setPlaybackSpeed(if (roomSession == null) prefs.playbackSpeed else 1f)
        player.playWhenReady = startImmediately
        ticker?.cancel()
        if (!deferredOnlineStart) {
            player.prepare()
            ticker = scope.launch { tick() }
        }
        showControls()
    }

    private fun executeIntent(intent: PlaybackIntent) {
        when (intent) {
            PlaybackIntent.Play -> player.play()
            PlaybackIntent.Pause -> player.pause()
            PlaybackIntent.Toggle -> if (player.playWhenReady) player.pause() else player.play()
            is PlaybackIntent.SeekBy -> seekAbsolute(absolutePosition() + intent.deltaMs)
            is PlaybackIntent.SeekTo -> seekAbsolute(intent.positionMs)
            PlaybackIntent.StartOver -> seekAbsolute(0)
            PlaybackIntent.Next -> descriptor?.nextItem?.ratingKey?.let { openItem(it) }
            PlaybackIntent.Previous -> descriptor?.previousItem?.ratingKey?.let { openItem(it) }
            PlaybackIntent.Stop -> {
                _state.value = _state.value.copy(sleepTimer = SleepTimerState())
                exit()
            }
        }
    }

    private fun seekAbsolute(targetMs: Long) {
        val plan = mapper?.seekPlan(targetMs) ?: return
        offlinePlayback?.let { offlineBookmark.seek(targetMs, it.durationMs) }
        if (plan.replacementReason != null) {
            replace(plan.replacementReason, targetMs, requirePresenceAck = true)
            return
        }
        plan.playerPosition?.let { player.seekTo(it.mediaItemIndex, it.positionMs) }
    }

    private fun replace(
        reason: String,
        positionMs: Long,
        forceTranscode: Boolean = false,
        requirePresenceAck: Boolean = false,
        requestedQuality: String? = null,
        requestedTrackIntent: TrackIntent? = null,
    ) {
        if (resourcesReleased.get()) return
        if (replacementJob?.isActive == true) return
        val captured = snapshot ?: return
        val current = descriptor ?: return
        val loadedDetail = detail ?: return
        replacementJob = scope.launch {
            try {
                if (!prepareRoomSourceReplacement(requirePresenceAck)) return@launch
                player.pause()
                _state.value = _state.value.copy(loading = true, buffering = true, controlsVisible = true)
                val capabilities = capabilityDetector.detect(prefs.maxBitrateKbps)
                val request = PlaybackRequestFactory.create(
                    loadedDetail,
                    current.media.mediaId,
                    positionMs,
                    prefs,
                    capabilities,
                    requestedQuality ?: quality,
                    forceTranscode,
                    current.playbackId,
                    reason,
                    requestedTrackIntent ?: trackIntent,
                )
                val replacement = withContext(Dispatchers.IO) { graph.api.createPlayback(captured, request) }
                lastCapabilities = capabilities
                requestedQuality?.let { quality = it }
                requestedTrackIntent?.let { trackIntent = it }
                val oldReporter = reporter
                oldReporter?.stopFinal(absolutePosition())
                install(replacement)
            } catch (error: Exception) {
                reportRoomPresence(ready = false, buffering = false, error = "stream_unavailable")
                _state.value = _state.value.copy(
                    loading = false,
                    buffering = false,
                    error = error.message ?: context.getString(R.string.player_error_reconfigure),
                )
            } finally {
                replacementJob = null
                finishRoomSeek()
                reconcileRoom()
                evaluateRoomReadiness()
            }
        }
    }

    private suspend fun replaceSessionExpired(positionMs: Long) {
        if (!resourcesReleased.get()) replace("retry", positionMs)
    }

    private fun applyFileTrack(streamId: String, kind: TrackKind) {
        val current = descriptor ?: return
        val plex = buildList {
            current.tracks.audio.forEach { add(PlexTrackFact(it.streamId, TrackKind.AUDIO, it.languageCode ?: it.language, false)) }
            current.tracks.subtitles.forEach { add(PlexTrackFact(it.streamId, TrackKind.TEXT, it.languageCode ?: it.language, it.external)) }
        }
        val playerFacts = buildPlayerTrackFacts(player.currentTracks)
        val target = TrackMapper.mapByContainerOrder(streamId, plex, playerFacts, kind) ?: return
        val group = player.currentTracks.groups[target.groupIndex].mediaTrackGroup
        val override = TrackSelectionOverride(group, target.trackIndex)
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .clearOverridesOfType(if (kind == TrackKind.AUDIO) C.TRACK_TYPE_AUDIO else C.TRACK_TYPE_TEXT)
            .addOverride(override)
            .build()
    }

    private fun buildPlayerTrackFacts(tracks: Tracks): List<PlayerTrackFact> = tracks.groups.mapIndexedNotNull { index, group ->
        val kind = when (group.type) {
            C.TRACK_TYPE_AUDIO -> TrackKind.AUDIO
            C.TRACK_TYPE_TEXT -> TrackKind.TEXT
            else -> null
        } ?: return@mapIndexedNotNull null
        (0 until group.length).map { trackIndex ->
            PlayerTrackFact(index, trackIndex, kind, group.getTrackFormat(trackIndex).language)
        }
    }.flatten()

    private fun routeChanged() {
        scope.launch {
            val capabilities = capabilityDetector.detect(prefs.maxBitrateKbps)
            val codec = descriptor?.source?.audioCodec?.lowercase(Locale.ROOT) ?: return@launch
            val previous = lastCapabilities?.audio?.firstOrNull { it.codec == codec }
            val current = capabilities.audio.firstOrNull { it.codec == codec }
            val channels = descriptor?.source?.audioChannels ?: 2
            val lostPassthrough = previous?.passthrough == true && current?.passthrough != true
            val unsupportedChannels = current != null && channels > current.maxChannels && !current.passthrough
            if (current == null || lostPassthrough || unsupportedChannels) {
                replace("track_change", absolutePosition(), forceTranscode = true)
            } else {
                lastCapabilities = capabilities
            }
        }
    }

    private fun updateSelectedTracks(
        audioStreamId: String? = descriptor?.tracks?.selectedAudioStreamId,
        subtitleStreamId: String? = descriptor?.tracks?.selectedSubtitleStreamId,
        subtitlesOff: Boolean = false,
    ) {
        val current = descriptor ?: return
        val tracks = current.tracks.copy(
            audio = current.tracks.audio.map { it.copy(selected = it.streamId == audioStreamId) },
            subtitles = current.tracks.subtitles.map { it.copy(selected = !subtitlesOff && it.streamId == subtitleStreamId) },
            selectedAudioStreamId = audioStreamId,
            selectedSubtitleStreamId = subtitleStreamId.takeUnless { subtitlesOff },
        )
        descriptor = current.copy(tracks = tracks)
        _state.value = _state.value.copy(descriptor = descriptor)
    }

    private suspend fun tick() {
        while (!resourcesReleased.get()) {
            val current = descriptor
            if (offlinePlayback != null) {
                _state.value = _state.value.copy(
                    positionMs = absolutePosition(),
                    bufferedPositionMs = mapper?.toAbsolute(player.currentMediaItemIndex.coerceAtLeast(0), player.bufferedPosition)
                        ?: absolutePosition(),
                )
                if (player.isPlaying && SystemClock.elapsedRealtime() - offlineSavedAtMs >= 10_000) saveOfflinePosition()
            } else if (current != null) {
                if (_state.value.sleepTimer.automaticIntent(SystemClock.elapsedRealtime()) != null) {
                    expireSleepTimer()
                    return
                }
                val position = absolutePosition()
                val activeRoomSession = roomSession
                val nextDeadline = if (activeRoomSession != null) {
                    val room = activeRoomSession.state.value
                    val deadline = room.snapshot?.nextCountdown?.deadlineMs
                    val offset = room.clock?.offsetMs
                    if (deadline != null && offset != null) (deadline - offset).toLong() else null
                } else {
                    soloNextDeadline(position, current)
                }
                val activeCue = bingePolicy.activeSkipCue(position, current.markers)
                val introEnd = activeCue?.takeIf { it.type == "intro" || it.type == "recap" }?.targetMs
                if (roomSession == null) bingePolicy.skipTarget(position, current.markers, current.autoplay.autoSkipIntro)?.let {
                    gate.submitAutomaticIntent(PlaybackIntent.SeekTo(it))
                }
                if (roomSession == null && nextDeadline != null && android.os.SystemClock.elapsedRealtime() >= nextDeadline) {
                    _state.value = _state.value.copy(nextDeadlineMs = null)
                    nextCountdownCancelled = true
                    gate.submitAutomaticIntent(PlaybackIntent.Next)
                    return
                }
                _state.value = _state.value.copy(
                    positionMs = position,
                    bufferedPositionMs = mapper?.toAbsolute(player.currentMediaItemIndex.coerceAtLeast(0), player.bufferedPosition)
                        ?: position,
                    nextDeadlineMs = nextDeadline,
                    skipIntroTargetMs = introEnd,
                    activeSkipCue = activeCue,
                )
                if (roomSession != null && android.os.SystemClock.elapsedRealtime() - lastRoomObservationAtMs >= RoomPolicy.OBSERVATION_INTERVAL_MS) {
                    lastRoomObservationAtMs = android.os.SystemClock.elapsedRealtime()
                    reconcileRoom()
                    evaluateRoomReadiness()
                    observeRoomPresence()
                    requestRoomAutoAdvance(position, current)
                }
            }
            delay(500)
        }
    }

    private fun soloNextDeadline(positionMs: Long, current: PlaybackDescriptor): Long? {
        val state = _state.value
        if (nextCountdownCancelled || state.sleepTimer.suppressAutoNext) return null
        return state.nextDeadlineMs ?: bingePolicy.nextCountdown(
            positionMs,
            current.durationMs,
            current.markers,
            current.nextItem != null,
            state.autoPlayNextEpisode,
            SystemClock.elapsedRealtime(),
        )?.deadlineMs
    }

    private fun openItem(ratingKey: String, mediaId: String? = null) {
        if (roomSession == null && _state.value.sleepTimer.automaticIntent(SystemClock.elapsedRealtime()) != null) {
            expireSleepTimer()
            return
        }
        if (!exited.compareAndSet(false, true)) return
        val roomId = roomSession?.roomId ?: route.roomId
        val nextRoute = if (roomId != null) {
            PlayerRoute(ratingKey, mediaId = mediaId, roomId = roomId)
        } else {
            _state.value.sleepTimer.nextRoute(ratingKey).copy(mediaId = mediaId)
        }
        releaseAndStop()
        onOpenItem(nextRoute)
    }

    fun showControls() {
        _state.value = _state.value.copy(controlsVisible = true)
        hideControlsJob?.cancel()
        if (queueFocused || _state.value.menu != null || _state.value.scrubPositionMs != null) return
        hideControlsJob = scope.launch {
            delay(5_500)
            if (player.isPlaying) _state.value = _state.value.copy(controlsVisible = false)
        }
    }

    private fun absolutePosition(): Long = mapper?.toAbsolute(player.currentMediaItemIndex.coerceAtLeast(0), player.currentPosition)
        ?: _state.value.positionMs

    override fun onPlaybackStateChanged(playbackState: Int) {
        val buffering = playbackState == Player.STATE_BUFFERING
        _state.value = _state.value.copy(buffering = buffering, loading = false)
        bufferingPresenceJob?.cancel()
        if (roomSession != null && buffering) {
            bufferingPresenceJob = scope.launch {
                delay(RoomPolicy.BUFFERING_REPORT_DELAY_MS)
                if (player.playbackState == Player.STATE_BUFFERING) reportRoomPresence(ready = false, buffering = true)
            }
        }
        if (playbackState == Player.STATE_READY) {
            resolveHlsTimelineIfPossible()
            playableRoomPlaybackId = descriptor?.playbackId
            displayMode.requestOnce(player.videoFormat?.frameRate, prefs.matchFrameRate)
            finishRoomSeek()
            reconcileRoom()
            evaluateRoomReadiness()
        }
        if (playbackState == Player.STATE_ENDED) {
            if (offlinePlayback != null) {
                offlineBookmark.reachedEnd()
                saveOfflinePosition()
                if (_state.value.sleepTimer.automaticIntent(SystemClock.elapsedRealtime(), itemEnded = true) != null) {
                    expireSleepTimer()
                } else {
                    _state.value = _state.value.copy(postPlayMovie = true, controlsVisible = true, playWhenReady = false)
                }
                return
            }
            val current = descriptor ?: return
            playableRoomPlaybackId = current.playbackId
            finishRoomSeek()
            val active = current.delivery.activePartIndex
            if (current.delivery.type == "hls" && active < current.delivery.parts.lastIndex) {
                replace("part_change", current.delivery.parts[active + 1].startMs)
            } else if (roomSession != null) {
                gate.applyState { player.pause() }
                evaluateRoomReadiness()
            } else if (_state.value.sleepTimer.automaticIntent(SystemClock.elapsedRealtime(), itemEnded = true) != null) {
                expireSleepTimer()
            } else if (current.nextItem != null) {
                _state.value = _state.value.copy(
                    controlsVisible = true,
                    playWhenReady = false,
                    isPlaying = false,
                    nextDeadlineMs = soloNextDeadline(current.durationMs, current),
                )
            } else if (current.item.type == "movie") {
                _state.value = _state.value.copy(postPlayMovie = true, controlsVisible = false, playWhenReady = false, isPlaying = false)
            } else {
                exit()
            }
        }
    }

    override fun onIsPlayingChanged(isPlaying: Boolean) {
        _state.value = _state.value.copy(isPlaying = isPlaying, playWhenReady = player.playWhenReady)
        scope.launch { reporter?.transition(if (player.playWhenReady) "playing" else "paused") }
        if (isPlaying) {
            showControls()
            evaluateRoomReadiness()
        }
    }

    override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
        _state.value = _state.value.copy(playWhenReady = playWhenReady)
        if (!playWhenReady && reason == Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST) showControls()
        scope.launch { reporter?.transition(if (playWhenReady) "playing" else "paused") }
        if (reason in setOf(
                Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS,
                Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY,
            )
        ) {
            transportInterruptionLatched = true
            interruptRoomPlayback(reason)
        }
    }

    override fun onPlaybackSuppressionReasonChanged(playbackSuppressionReason: Int) {
        if (resourcesReleased.get()) return
        if (playbackSuppressionReason == Player.PLAYBACK_SUPPRESSION_REASON_NONE) {
            reconcileRoom()
            evaluateRoomReadiness()
        } else {
            interruptRoomPlayback()
        }
    }

    override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) {
        if (reason == Player.DISCONTINUITY_REASON_SEEK) scope.launch { reporter?.seekCompleted() }
    }

    override fun onEvents(player: Player, events: Player.Events) {
        if (events.contains(Player.EVENT_POSITION_DISCONTINUITY) &&
            player.playbackState in setOf(Player.STATE_READY, Player.STATE_ENDED)
        ) {
            finishRoomSeek()
            evaluateRoomReadiness()
        }
    }

    private fun finishRoomSeek() {
        val started = roomSeekStartedAtMs ?: return
        val measured = (SystemClock.elapsedRealtime() - started).coerceIn(0, MAX_ROOM_SEEK_LEAD_MS)
        roomSeekLatencyMs = (roomSeekLatencyMs + measured) / 2
        roomSeekStartedAtMs = null
    }

    override fun onPlayerError(error: PlaybackException) {
        if (offlinePlayback != null) {
            _state.value = _state.value.copy(loading = false, buffering = false, controlsVisible = true,
                error = context.getString(R.string.player_error_failed, error.errorCodeName))
            return
        }
        val current = descriptor ?: return
        reportRoomPresence(ready = false, buffering = false, error = "media_error")
        when (recoveryPolicy.onFailure(current.delivery.method)) {
            RecoveryAction.DECODER_FALLBACK -> replace("decoder_fallback", absolutePosition(), forceTranscode = true)
            RecoveryAction.RETRY_HLS -> replace("retry", absolutePosition())
            RecoveryAction.SHOW_ERROR -> _state.value = _state.value.copy(
                loading = false,
                buffering = false,
                controlsVisible = true,
                error = context.getString(R.string.player_error_failed, error.errorCodeName),
            )
        }
    }

    override fun onCues(cueGroup: CueGroup) {
        _state.value = _state.value.copy(cues = cueGroup.cues)
    }

    override fun onTracksChanged(tracks: Tracks) {
        if (offlinePlayback == null) return
        fun choices(type: Int): List<LocalPlaybackTrack> = tracks.groups.filter { it.type == type }.flatMap { group ->
            (0 until group.length).filter { group.isTrackSupported(it) }.map { index ->
                val format = group.getTrackFormat(index)
                val title = format.label ?: format.language?.let(Locale::forLanguageTag)
                    ?.displayLanguage?.takeIf(String::isNotBlank)
                    ?: if (type == C.TRACK_TYPE_AUDIO) "Audio Track" else "Subtitle Track"
                LocalPlaybackTrack(group.mediaTrackGroup, index, title, group.isTrackSelected(index))
            }
        }
        _state.value = _state.value.copy(localAudio = choices(C.TRACK_TYPE_AUDIO), localSubtitles = choices(C.TRACK_TYPE_TEXT))
    }

    override fun onTimelineChanged(timeline: Timeline, reason: Int) {
        resolveHlsTimelineIfPossible()
    }

    override fun onVideoSizeChanged(videoSize: VideoSize) {
        displayMode.requestOnce(player.videoFormat?.frameRate, prefs.matchFrameRate)
    }

    private fun timelineDiagnostic(): String = "timeline mapping: ${descriptor?.delivery?.timeline?.mapping ?: "unknown"}"

    private fun resolveHlsTimelineIfPossible() {
        val currentMapper = mapper
        if (currentMapper?.hlsMapping != HlsTimelineMapping.UNKNOWN || player.duration == C.TIME_UNSET) return
        val resolution = currentMapper.resolveUnknownHls(player.duration)
        mapper = resolution.mapper
        if (resolution.initialSeekMs > 0) player.seekTo(resolution.initialSeekMs)
        refreshDiagnostics(resolution.diagnostic)
    }

    private fun refreshDiagnostics(extra: String? = null) {
        val current = descriptor ?: return
        val delivered = player.videoFormat?.let { format ->
            "delivered: ${format.sampleMimeType ?: "unknown"} ${format.width}x${format.height} ${format.bitrate.takeIf { it > 0 }?.let { "$it bps" } ?: "bitrate unknown"}"
        }
        _state.value = _state.value.copy(
            diagnostics = current.diagnostics + listOfNotNull(
                "timeline mapping: ${mapper?.hlsMapping?.name?.lowercase() ?: current.delivery.timeline.mapping}",
                delivered,
                decoderName?.let { "decoder: $it" },
                "dropped frames: $droppedFrames",
                extra,
            ),
        )
    }

    private fun release() {
        graph.lanControl.detach(lanControlHandler)
        ticker?.cancel()
        replacementJob?.cancel()
        sleepTimerJob?.cancel()
        scheduledPlayJob?.cancel()
        bufferingPresenceJob?.cancel()
        if (roomSession != null) gate.applyState { player.setPlaybackSpeed(1f) }
        audioManager.unregisterAudioDeviceCallback(audioDeviceCallback)
        displayMode.restore()
        player.removeListener(this)
        player.removeAnalyticsListener(analyticsListener)
        mediaSession.release()
        player.release()
        scope.cancel()
    }

    private fun reportRoomPresence(
        ready: Boolean,
        buffering: Boolean,
        replacingSource: Boolean = false,
        error: String? = null,
        playbackSessionId: String? = descriptor?.playbackId,
    ) {
        val session = roomSession ?: return
        val room = session.state.value
        if (reconnectPresencePending || room.reconnects != observedRoomReconnects) return
        roomPresence = sampleRoomPresence(room, PresenceObservation(
            playbackSessionId = playbackSessionId,
            ready = ready,
            buffering = buffering,
            replacingSource = replacingSource,
            error = error,
        ))
        if (!ready) {
            lastReadyClaim = room.snapshot?.let { Triple(false, it.mediaGeneration, it.preparationGeneration) }
        }
        session.observePresence(roomPresence, reportImmediately = true)
    }

    private fun observeRoomPresence() {
        val session = roomSession ?: return
        val current = descriptor ?: return
        val room = session.state.value
        val roomSnapshot = room.snapshot ?: return
        if (room.status != RoomConnectionStatus.CONNECTED || reconnectPresencePending || room.reconnects != observedRoomReconnects) return
        val ready = lastReadyClaim == Triple(true, roomSnapshot.mediaGeneration, roomSnapshot.preparationGeneration)
        roomPresence = sampleRoomPresence(room, roomPresence.copy(playbackSessionId = current.playbackId, ready = ready))
        session.observePresence(roomPresence)
    }

    private fun sampleRoomPresence(room: RoomUiState, observation: PresenceObservation): PresenceObservation {
        val roomSnapshot = room.snapshot
        val clock = room.clock
        val current = descriptor
        val timeline = mapper
        val trustworthy = roomSnapshot != null && clock != null && current != null &&
            current.playbackId == observation.playbackSessionId && current.playbackId == playableRoomPlaybackId &&
            current.media.serverMachineId == roomSnapshot.media.serverMachineId &&
            current.media.ratingKey == roomSnapshot.media.ratingKey && current.media.mediaId == roomSnapshot.media.mediaId &&
            current.media.partId == roomSnapshot.media.partId &&
            timeline != null && timeline.hlsMapping != HlsTimelineMapping.UNKNOWN && !player.currentTimeline.isEmpty &&
            player.playbackState != Player.STATE_IDLE && player.playerError == null && observation.error == null &&
            !observation.replacingSource && replacementJob?.isActive != true && roomSeekStartedAtMs == null &&
            !reconnectPresencePending && room.reconnects == observedRoomReconnects && currentInterruption().ready
        val position = if (trustworthy) absolutePosition().takeIf { it in 0..roomSnapshot.durationMs } else null
        val observedAt = if (position != null && clock != null) {
            estimatedServerNowMs(clock, SystemClock.elapsedRealtime()).roundToLong().coerceAtLeast(0L)
        } else null
        return observation.copy(
            positionMs = position,
            positionObservedAtMs = observedAt,
            captureGeneration = roomSnapshot?.preparationGeneration?.takeIf {
                roomSnapshot.sync?.stage == "capturing" && it != captureGenerationAtInstall &&
                    position != null && !player.playWhenReady && room.participant?.blocking == true
            },
        )
    }

    private fun evaluateRoomReadiness() {
        val session = roomSession ?: return
        val room = session.state.value
        val roomSnapshot = room.snapshot ?: return
        val clock = room.clock ?: return
        if (room.status != RoomConnectionStatus.CONNECTED || descriptor == null ||
            reconnectPresencePending || room.reconnects != observedRoomReconnects
        ) return
        if (roomSnapshot.sync?.stage == "capturing") {
            val observation = sampleRoomPresence(room, roomPresence.copy(ready = false))
            if (observation.captureGeneration != null) {
                roomPresence = observation
                session.observePresence(observation, reportImmediately = true)
            }
            return
        }
        if (!currentInterruption().ready) {
            val claim = Triple(false, roomSnapshot.mediaGeneration, roomSnapshot.preparationGeneration)
            if (claim != lastReadyClaim) reportRoomPresence(ready = false, buffering = false)
            return
        }
        if (player.playbackState == Player.STATE_BUFFERING) return
        val observation = sampleRoomPresence(room, roomPresence.copy(replacingSource = false, error = null))
        val serverNowMs = observation.positionObservedAtMs?.toDouble() ?: estimatedServerNowMs(clock, SystemClock.elapsedRealtime())
        val started = roomSnapshot.phase == "playing" && serverNowMs >= roomSnapshot.anchor.effectiveAtMs
        val targetMs = targetPositionMs(roomSnapshot, serverNowMs)
        val aligned = observation.positionMs?.let { abs(it - targetMs) <= RoomPolicy.DEAD_BAND_MS } == true
        val finishedAtTarget = player.playbackState == Player.STATE_ENDED && targetMs == roomSnapshot.durationMs && aligned
        val positionReady = when {
            roomSnapshot.sync?.stage == "decision" -> !player.playWhenReady
            finishedAtTarget -> !player.playWhenReady
            started && room.participant?.blocking == true -> player.isPlaying
            roomSnapshot.phase == "playing" && room.participant?.blocking != true -> started && aligned && player.isPlaying
            else -> aligned && !player.playWhenReady
        }
        val ready = (player.playbackState == Player.STATE_READY || finishedAtTarget) && observation.positionMs != null && positionReady
        val claim = Triple(ready, roomSnapshot.mediaGeneration, roomSnapshot.preparationGeneration)
        if (claim == lastReadyClaim) return
        roomPresence = observation.copy(ready = ready, buffering = false, error = if (ready) null else roomPresence.error)
        lastReadyClaim = claim
        session.observePresence(roomPresence, reportImmediately = true)
    }

    private fun requestRoomAutoAdvance(positionMs: Long, current: PlaybackDescriptor) {
        val session = roomSession ?: return
        val room = session.state.value
        val roomSnapshot = room.snapshot ?: return
        if (!room.isHost || room.status != RoomConnectionStatus.CONNECTED || roomSnapshot.phase != "playing") return
        if (!roomSnapshot.policy.autoAdvance || roomSnapshot.nextCountdown != null) return
        val inCredits = current.markers.any { it.type == "credits" && positionMs in it.startMs until it.endMs }
        if (!inCredits && player.playbackState != Player.STATE_ENDED) return
        if (nextRequestedGeneration == roomSnapshot.mediaGeneration) return
        nextRequestedGeneration = roomSnapshot.mediaGeneration
        scope.launch { session.send(RoomCommand.SelectNext(RoomPolicy.NEXT_COUNTDOWN_MS)) }
    }

    private fun reconcileRoom() {
        val session = roomSession ?: return
        val room = session.state.value
        val roomSnapshot = room.snapshot ?: return
        val clock = room.clock ?: return
        if (room.status != RoomConnectionStatus.CONNECTED || descriptor == null) return
        if (sendReconnectPresence(session, room)) return
        if (!currentInterruption().reconcile) {
            scheduledPlayJob?.cancel()
            gate.applyState {
                player.pause()
                player.setPlaybackSpeed(1f)
            }
            return
        }
        val localNowMs = SystemClock.elapsedRealtime()
        val decision = reconcileRoomPlayback(
            roomSnapshot,
            ObservedMediaState(
                positionMs = absolutePosition(),
                paused = !player.playWhenReady,
                buffering = player.playbackState !in setOf(Player.STATE_READY, Player.STATE_ENDED) ||
                    mapper?.hlsMapping == HlsTimelineMapping.UNKNOWN,
                seeking = roomSeekStartedAtMs != null,
                playbackRate = player.playbackParameters.speed.toDouble(),
                replacingSource = replacementJob?.isActive == true,
                error = player.playerError != null,
            ),
            clock,
            localNowMs,
            reconciliationMemory,
            preserveContinuity = room.participant?.blocking == true,
        )
        reconciliationMemory = decision.memory
        gate.applyState {
            when (val action = decision.action) {
                ReconciliationAction.HoldPaused -> {
                    scheduledPlayJob?.cancel()
                    player.pause()
                    player.setPlaybackSpeed(1f)
                }
                is ReconciliationAction.SchedulePlay -> {
                    player.pause()
                    player.setPlaybackSpeed(1f)
                    scheduledPlayJob?.cancel()
                    scheduledPlayJob = scope.launch {
                        delay((action.localTimeMs - android.os.SystemClock.elapsedRealtime()).toLong().coerceAtLeast(0))
                        if (roomSession?.state?.value?.snapshot?.revision == roomSnapshot.revision && currentInterruption().reconcile) {
                            if (player.playbackState == Player.STATE_READY && roomSeekStartedAtMs == null &&
                                replacementJob?.isActive != true && abs(absolutePosition() - roomSnapshot.anchor.positionMs) <= RoomPolicy.DEAD_BAND_MS
                            ) {
                                gate.applyState { player.play() }
                            }
                        }
                    }
                }
                ReconciliationAction.Play -> player.play()
                is ReconciliationAction.Seek -> {
                    val started = roomSnapshot.phase == "playing" &&
                        estimatedServerNowMs(clock, localNowMs) >= roomSnapshot.anchor.effectiveAtMs
                    val leadMs = if (started) roomSeekLatencyMs else 0L
                    roomSeekStartedAtMs = localNowMs
                    seekAbsolute((action.positionMs + leadMs).coerceAtMost(roomSnapshot.durationMs))
                }
                is ReconciliationAction.Rate -> player.setPlaybackSpeed(action.rate.toFloat())
                ReconciliationAction.None -> Unit
            }
        }
    }

    private fun sendReconnectPresence(session: RoomSession, room: RoomUiState): Boolean {
        if (room.reconnects != observedRoomReconnects) {
            observedRoomReconnects = room.reconnects
            reconnectPresencePending = true
            lastReadyClaim = null
        }
        if (!reconnectPresencePending) return false
        scheduledPlayJob?.cancel()
        gate.applyState {
            player.pause()
            player.setPlaybackSpeed(1f)
        }
        if (reconnectPresenceJob?.isActive != true) {
            val observation = PresenceObservation(playbackSessionId = descriptor?.playbackId, replacingSource = true)
            roomPresence = observation
            reconnectPresenceJob = scope.launch {
                val acknowledged = session.reportPresence(observation)
                val current = session.state.value
                if (acknowledged && current.reconnects == room.reconnects &&
                    (current.snapshot?.phase != "playing" || current.participant?.blocking != true)
                ) {
                    reconnectPresencePending = false
                    reconcileRoom()
                    evaluateRoomReadiness()
                }
            }
        }
        return true
    }

    private fun createRoomAuthority(session: RoomSession) = RoomAuthority(
        state = { session.state.value },
        positionMs = ::absolutePosition,
        send = { command -> scope.launch { session.send(command) } },
        requestLeave = ::requestLeave,
    )

    private fun observeRoomSession(session: RoomSession) {
        scope.launch {
            session.state.collect { room ->
                val previousRoom = _state.value.room
                val enterDecision = room.isHost && room.snapshot?.sync?.stage == "decision" &&
                    (previousRoom?.isHost != true || previousRoom.snapshot?.sync?.stage != "decision")
                _state.value = _state.value.copy(
                    room = room,
                    roomPanelVisible = _state.value.roomPanelVisible || enterDecision,
                    controlsVisible = _state.value.controlsVisible || enterDecision,
                    roomMessage = room.message,
                    roomInviteUrl = room.invitation?.let { roomInvitationUrl(session.identity.baseUrl, it.secret) },
                    roomChatUrl = room.invitation?.shortCode?.let { roomChatUrl(session.identity.baseUrl, it) },
                )
                if (room.isHost && room.snapshot?.largeDrift == true && previousRoom?.snapshot?.largeDrift != true) showControls()
                if (room.status in setOf(RoomConnectionStatus.ENDED, RoomConnectionStatus.ERROR)) {
                    terminateRoomPlayback(room.message ?: context.getString(R.string.room_ended_generic))
                    return@collect
                }
                if (room.status == RoomConnectionStatus.RECONNECTING) {
                    scheduledPlayJob?.cancel()
                    gate.applyState {
                        player.pause()
                        player.setPlaybackSpeed(1f)
                    }
                }
                val roomSnapshot = room.snapshot
                val currentDescriptor = descriptor
                if (roomSnapshot != null && currentDescriptor != null &&
                    roomSnapshot.mediaGeneration > (roomMediaGeneration ?: 0) &&
                    (
                        roomSnapshot.media.ratingKey != currentDescriptor.media.ratingKey ||
                            roomSnapshot.media.mediaId != currentDescriptor.media.mediaId ||
                            roomSnapshot.media.partId != currentDescriptor.media.partId ||
                            roomSnapshot.media.serverMachineId != currentDescriptor.media.serverMachineId
                        )
                ) {
                    roomMediaGeneration = roomSnapshot.mediaGeneration
                    openItem(roomSnapshot.media.ratingKey, roomSnapshot.media.mediaId)
                } else {
                    reconcileRoom()
                    evaluateRoomReadiness()
                }
            }
        }
    }

    private fun currentInterruption(reason: Int? = null): LocalInterruptionDecision = localInterruptionDecision(
        lifecycleStopped = lifecycleStopped,
        playbackSuppressionReason = player.playbackSuppressionReason,
        playWhenReadyChangeReason = reason,
        transportInterruptionLatched = transportInterruptionLatched,
    )

    private fun interruptRoomPlayback(reason: Int? = null) {
        if (roomSession == null || !currentInterruption(reason).interrupted) return
        scheduledPlayJob?.cancel()
        reportRoomPresence(ready = false, buffering = false)
    }

    private suspend fun prepareRoomSourceReplacement(required: Boolean): Boolean {
        val session = roomSession ?: return true
        val previous = roomPresence
        val generation = session.state.value.snapshot?.mediaGeneration
        val replacing = PresenceObservation(
            playbackSessionId = descriptor?.playbackId,
            replacingSource = true,
        )
        roomPresence = replacing
        if (!required) {
            session.observePresence(replacing, reportImmediately = true)
            return true
        }
        val acknowledged = withTimeoutOrNull(ROOM_REPLACEMENT_ACK_TIMEOUT_MS) {
            session.reportPresence(replacing)
        } == true && session.state.value.snapshot?.mediaGeneration == generation
        if (acknowledged) return true
        roomPresence = sampleRoomPresence(session.state.value, previous.copy(
            playbackSessionId = descriptor?.playbackId,
            ready = false,
            replacingSource = false,
        ))
        session.observePresence(roomPresence, reportImmediately = true)
        lastReadyClaim = null
        _state.value = _state.value.copy(roomMessage = context.getString(R.string.room_replacement_not_acknowledged))
        evaluateRoomReadiness()
        return false
    }

    private fun sendHostCommand(command: RoomCommand) {
        val session = roomSession ?: return
        if (!session.state.value.isHost) {
            _state.value = _state.value.copy(roomMessage = context.getString(R.string.room_error_not_host))
            return
        }
        scope.launch { session.send(command) }
    }

    private fun terminateRoomPlayback(message: String) {
        _state.value = _state.value.copy(
            loading = false,
            buffering = false,
            controlsVisible = false,
            menu = null,
            roomPanelVisible = false,
            confirmLeave = false,
            nextDeadlineMs = null,
            roomMessage = message,
            terminalRoom = true,
        )
        releaseAndStop()
    }

    private companion object {
        const val ROOM_REPLACEMENT_ACK_TIMEOUT_MS = 3_000L
    }
}

/**
 * The only player MediaSession controllers see. Every transport path (play/pause, playWhenReady, seeks, next/previous,
 * stop) goes through the intent gate; commands that could swap media or change speed are not offered at all.
 */
@androidx.annotation.OptIn(UnstableApi::class)
internal class GatedPlayer(
    player: Player,
    private val gate: PlaybackIntentGate,
    private val toAbsolute: (Int, Long) -> Long,
) : ForwardingPlayer(player) {
    override fun play() { gate.submitUserIntent(PlaybackIntent.Play) }
    override fun pause() { gate.submitUserIntent(PlaybackIntent.Pause) }
    override fun setPlayWhenReady(playWhenReady: Boolean) {
        gate.submitUserIntent(if (playWhenReady) PlaybackIntent.Play else PlaybackIntent.Pause)
    }
    override fun seekTo(positionMs: Long) { gate.submitUserIntent(PlaybackIntent.SeekTo(toAbsolute(currentMediaItemIndex, positionMs))) }
    override fun seekTo(mediaItemIndex: Int, positionMs: Long) { gate.submitUserIntent(PlaybackIntent.SeekTo(toAbsolute(mediaItemIndex, positionMs))) }
    override fun seekToDefaultPosition() { gate.submitUserIntent(PlaybackIntent.StartOver) }
    override fun seekToDefaultPosition(mediaItemIndex: Int) { gate.submitUserIntent(PlaybackIntent.SeekTo(toAbsolute(mediaItemIndex, 0))) }
    override fun seekBack() { gate.submitUserIntent(PlaybackIntent.SeekBy(-10_000)) }
    override fun seekForward() { gate.submitUserIntent(PlaybackIntent.SeekBy(10_000)) }
    override fun seekToNext() { gate.submitUserIntent(PlaybackIntent.Next) }
    override fun seekToNextMediaItem() { gate.submitUserIntent(PlaybackIntent.Next) }
    override fun seekToPrevious() { gate.submitUserIntent(PlaybackIntent.Previous) }
    override fun seekToPreviousMediaItem() { gate.submitUserIntent(PlaybackIntent.Previous) }
    override fun stop() { gate.submitUserIntent(PlaybackIntent.Stop) }

    override fun getAvailableCommands(): Player.Commands =
        super.getAvailableCommands().buildUpon().removeAll(*BLOCKED_COMMANDS).build()

    override fun isCommandAvailable(command: Int): Boolean = command !in BLOCKED_COMMANDS && super.isCommandAvailable(command)

    private companion object {
        val BLOCKED_COMMANDS = intArrayOf(
            Player.COMMAND_SET_MEDIA_ITEM,
            Player.COMMAND_CHANGE_MEDIA_ITEMS,
            Player.COMMAND_SEEK_TO_MEDIA_ITEM,
            Player.COMMAND_SET_SPEED_AND_PITCH,
            Player.COMMAND_SET_SHUFFLE_MODE,
            Player.COMMAND_SET_REPEAT_MODE,
            Player.COMMAND_SET_PLAYLIST_METADATA,
            Player.COMMAND_SET_TRACK_SELECTION_PARAMETERS,
            Player.COMMAND_PREPARE,
            Player.COMMAND_RELEASE,
        )
    }
}

private class ApiProgressTransport(
    private val graph: AppGraph,
    private val snapshot: SessionSnapshot,
) : PlaybackProgressTransport {
    override suspend fun timeline(playbackId: String, request: TimelineRequest) {
        graph.api.reportTimeline(snapshot, playbackId, request)
    }

    override suspend fun heartbeat(playbackId: String) {
        graph.api.heartbeat(snapshot, playbackId)
    }

    override suspend fun stop(playbackId: String, request: StopPlaybackRequest) {
        graph.api.stopPlayback(snapshot, playbackId, request)
    }
}

private class DisplayModeController(context: Context) {
    private val activity = context as? Activity
    private val originalModeId = activity?.window?.attributes?.preferredDisplayModeId ?: 0
    private var requested = false

    fun requestOnce(frameRate: Float?, enabled: Boolean) {
        val window = activity?.window ?: return
        if (!enabled || requested || frameRate == null || frameRate <= 0) return
        val display = activity.getSystemService(DisplayManager::class.java).getDisplay(android.view.Display.DEFAULT_DISPLAY)
            ?: return
        val current = display.mode
        val candidate = display.supportedModes
            .filter { it.physicalWidth == current.physicalWidth && it.physicalHeight == current.physicalHeight }
            .minByOrNull { mode -> integerMultipleDistance(mode.refreshRate.toDouble(), frameRate.toDouble()) }
            ?.takeIf { integerMultipleDistance(it.refreshRate.toDouble(), frameRate.toDouble()) < 0.02 }
            ?: return
        requested = true
        window.attributes = window.attributes.apply { preferredDisplayModeId = candidate.modeId }
    }

    fun restore() {
        val window = activity?.window ?: return
        if (requested) window.attributes = window.attributes.apply { preferredDisplayModeId = originalModeId }
        requested = false
    }

    private fun integerMultipleDistance(refreshRate: Double, frameRate: Double): Double {
        val ratio = refreshRate / frameRate
        return kotlin.math.abs(ratio - ratio.toInt().coerceAtLeast(1))
    }
}
