package io.github.jovalle.watchtower.tv.cast

import android.content.Context
import android.util.Log
import androidx.appcompat.view.ContextThemeWrapper
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.viewinterop.AndroidView
import androidx.mediarouter.app.MediaRouteButton
import com.google.android.gms.cast.CastDevice
import com.google.android.gms.cast.CastMediaControlIntent
import com.google.android.gms.cast.HlsSegmentFormat
import com.google.android.gms.cast.HlsVideoSegmentFormat
import com.google.android.gms.cast.MediaError
import com.google.android.gms.cast.MediaInfo
import com.google.android.gms.cast.MediaLoadRequestData
import com.google.android.gms.cast.MediaMetadata
import com.google.android.gms.cast.MediaSeekOptions
import com.google.android.gms.cast.MediaStatus
import com.google.android.gms.cast.MediaTrack
import com.google.android.gms.cast.framework.CastButtonFactory
import com.google.android.gms.cast.framework.CastContext
import com.google.android.gms.cast.framework.CastOptions
import com.google.android.gms.cast.framework.CastReasonCodes
import com.google.android.gms.cast.framework.CastSession
import com.google.android.gms.cast.framework.OptionsProvider
import com.google.android.gms.cast.framework.SessionManagerListener
import com.google.android.gms.cast.framework.SessionProvider
import com.google.android.gms.cast.framework.media.CastMediaOptions
import com.google.android.gms.cast.framework.media.RemoteMediaClient
import io.github.jovalle.watchtower.tv.AppGraph
import io.github.jovalle.watchtower.tv.api.AudioCapability
import io.github.jovalle.watchtower.tv.api.AudioOutputCapability
import io.github.jovalle.watchtower.tv.api.AudioTrack
import io.github.jovalle.watchtower.tv.api.CapabilityDevice
import io.github.jovalle.watchtower.tv.api.CapabilityDisplay
import io.github.jovalle.watchtower.tv.api.DeviceCapabilities
import io.github.jovalle.watchtower.tv.api.MediaPart
import io.github.jovalle.watchtower.tv.api.MediaSummary
import io.github.jovalle.watchtower.tv.api.PlaybackDescriptor
import io.github.jovalle.watchtower.tv.api.PlaybackPart
import io.github.jovalle.watchtower.tv.api.SessionSnapshot
import io.github.jovalle.watchtower.tv.api.StopPlaybackRequest
import io.github.jovalle.watchtower.tv.api.TimelineRequest
import io.github.jovalle.watchtower.tv.api.VideoCapability
import io.github.jovalle.watchtower.tv.navigation.PlayerRoute
import io.github.jovalle.watchtower.tv.playback.PlaybackProgressTransport
import io.github.jovalle.watchtower.tv.playback.PlaybackRequestFactory
import io.github.jovalle.watchtower.tv.playback.ProgressReporter
import io.github.jovalle.watchtower.tv.playback.TrackIntent
import io.github.jovalle.watchtower.tv.settings.QUALITY_OPTIONS
import java.io.IOException
import java.net.InetAddress
import java.util.concurrent.Executors
import kotlin.coroutines.resume
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

class CastOptionsProvider : OptionsProvider {
    override fun getCastOptions(context: Context): CastOptions = CastOptions.Builder()
        .setReceiverApplicationId(CastMediaControlIntent.DEFAULT_MEDIA_RECEIVER_APPLICATION_ID)
        .setStopReceiverApplicationWhenEndingSession(true)
        .setCastMediaOptions(CastMediaOptions.Builder().build())
        .build()

    override fun getAdditionalSessionProviders(context: Context): List<SessionProvider> = emptyList()
}

internal data class CastUiState(
    val isAvailable: Boolean = false,
    val isConnected: Boolean = false,
    val deviceName: String? = null,
    val item: MediaSummary? = null,
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val isPlaying: Boolean = false,
    val isLoading: Boolean = false,
    val error: String? = null,
)

/** Process-owned so the Cast session and its media stream survive catalog navigation. */
internal class WatchtowerCast(context: Context, private val graph: AppGraph) {
    private val executor = Executors.newSingleThreadExecutor()
    private val _state = MutableStateFlow(CastUiState())
    val state: StateFlow<CastUiState> = _state.asStateFlow()
    private var castContext: CastContext? = null
    private var connectedSession: CastSession? = null
    private var remoteClient: RemoteMediaClient? = null
    private var active: ActivePlayback? = null
    private var openingRelay: CastMediaRelay? = null
    private var generation = 0L
    private val loadLock = Mutex()
    private val resumeWindow = CastResumeWindow<CastSession>(graph.appScope)

    private class ActivePlayback(
        val descriptor: PlaybackDescriptor,
        val part: PlaybackPart,
        val route: PlayerRoute,
        val relay: CastMediaRelay,
        val receiverAddress: InetAddress,
        var positionMs: Long,
        val reporter: ProgressReporter,
        var observedMedia: Boolean = false,
    )

    private val progressListener = RemoteMediaClient.ProgressListener { positionMs, _ ->
        val playback = active ?: return@ProgressListener
        if (remoteClient?.mediaInfo?.contentId == playback.relay.mediaUrl) setPosition(playback, positionMs)
    }

    private val callback = object : RemoteMediaClient.Callback() {
        override fun onStatusUpdated() = updatePlayback()

        override fun onMediaError(error: MediaError) {
            Log.w(TAG, "Cast receiver reported media error ${error.detailedErrorCode}")
        }
    }

    private val sessionListener = object : SessionManagerListener<CastSession> {
        override fun onSessionStarting(session: CastSession) = Unit
        override fun onSessionStarted(session: CastSession, sessionId: String) = connect(session)
        override fun onSessionStartFailed(session: CastSession, error: Int) = connectionFailed(error)
        override fun onSessionEnding(session: CastSession) {
            if (connectedSession === session) disconnect()
        }
        override fun onSessionEnded(session: CastSession, error: Int) {
            if (connectedSession === session) disconnect()
        }
        override fun onSessionResuming(session: CastSession, sessionId: String) = Unit
        override fun onSessionResumed(session: CastSession, wasSuspended: Boolean) = connect(session)
        override fun onSessionResumeFailed(session: CastSession, error: Int) {
            if (connectedSession === session) disconnect()
            connectionFailed(error)
        }
        override fun onSessionSuspended(session: CastSession, reason: Int) {
            if (connectedSession === session) suspendSession(session)
        }
    }

    init {
        CastContext.getSharedInstance(context.applicationContext, executor)
            .addOnSuccessListener { initialized ->
                castContext = initialized
                _state.value = _state.value.copy(isAvailable = true)
                initialized.sessionManager.addSessionManagerListener(sessionListener, CastSession::class.java)
                initialized.sessionManager.currentCastSession?.takeIf { it.isConnected }?.let(::connect)
            }
            .addOnFailureListener { Log.w(TAG, "Google Cast initialization failed", it) }
        graph.appScope.launch {
            graph.session.identityChanges.collect { change ->
                if (change.previous != null && change.previous != change.current) stop()
            }
        }
    }

    fun configureButton(context: Context, button: MediaRouteButton) {
        CastButtonFactory.setUpMediaRouteButton(context, executor, button)
            .addOnFailureListener { Log.w(TAG, "Unable to initialize the Cast button", it) }
    }

    suspend fun play(route: PlayerRoute, autoplay: Boolean = true): Boolean {
        if (route.roomId != null || route.offline) return false
        val session = connectedSession ?: return false
        val client = remoteClient ?: run {
            _state.value = _state.value.copy(error = "The Cast device is reconnecting. Try again in a moment.")
            return false
        }
        val receiver = session.castDevice ?: return false
        if (!receiver.hasCapability(CastDevice.CAPABILITY_VIDEO_OUT)) {
            _state.value = _state.value.copy(error = "Choose a Cast device that supports video.")
            return false
        }
        val identity = graph.session.current() ?: return false
        val me = graph.session.currentMe() ?: return false
        val request = ++generation
        _state.value = _state.value.copy(isLoading = true, error = null)

        return loadLock.withCastLoad(onFinished = {
            if (request == generation) _state.value = _state.value.copy(isLoading = false)
        }) {
            if (request != generation) return@withCastLoad false
            var descriptor: PlaybackDescriptor? = null
            var relay: CastMediaRelay? = null
            try {
                val detail = graph.api.media(identity, route.ratingKey)
                val choices = graph.localPlaybackPrefs.titleForPlayback(me.server.machineId, me.profile.userId, detail).apply(route, detail)
                val prefs = graph.localPlaybackPrefs.get(me.server.machineId, me.profile.userId)
                val preferredTracks = TrackIntent(choices.audioStreamId, choices.subtitleStreamId, choices.subtitlesOff)
                val tracks = castTrackIntent(preferredTracks, PlaybackRequestFactory.selectTracks(detail, choices.mediaId, prefs, preferredTracks))
                val version = detail.versions.firstOrNull { it.mediaId == choices.mediaId }
                val resumeMs = (route.startPositionMs ?: detail.viewOffsetMs ?: 0).coerceAtLeast(0)
                // Negotiating from the part boundary makes Cast's native seek bar cover the full part.
                val partStartMs = castPartStart(version?.parts.orEmpty(), resumeMs)
                val firstPartAudio = version?.audioTracks.orEmpty()
                // Catalog details only include first-part tracks. The server resolves all other parts.
                val forceAudioTranscode = partStartMs == 0L && firstPartAudio.any { it.streamId == tracks.audioStreamId } &&
                    castRequiresAudioTranscode(firstPartAudio, tracks.audioStreamId)
                val playback = graph.api.createPlayback(identity, PlaybackRequestFactory.create(
                    detail, choices.mediaId, partStartMs, prefs, castCapabilities(receiver.modelName, prefs.maxBitrateKbps),
                    quality = choices.quality?.takeIf { quality -> QUALITY_OPTIONS.any { it.value == quality } } ?: prefs.defaultQuality,
                    forceTranscode = forceAudioTranscode,
                    preservedIntent = tracks,
                ).copy(target = "google-cast"))
                descriptor = playback
                if (request != generation || graph.session.current() != identity) return@withCastLoad false
                if (forceAudioTranscode && (playback.delivery.type != "hls" ||
                        playback.tracks.selectedAudioStreamId != tracks.audioStreamId)
                ) throw IOException("The Cast stream did not include the requested audio track.")

                val part = playback.delivery.parts.first { it.index == playback.delivery.activePartIndex }
                val receiverAddress = receiver.inetAddress
                withContext(Dispatchers.IO) {
                    relay = CastMediaRelay(graph.http.forSession(identity), identity, playback.playbackId, receiverAddress,
                        requireNotNull(part.url), playback.tracks.sidecarUrl,
                        isCurrentIdentity = { graph.session.current() == identity })
                }
                val candidate = requireNotNull(relay)
                if (request != generation) return@withCastLoad false
                openingRelay = candidate
                val position = (resumeMs - part.startMs).coerceIn(0, part.durationMs)
                val mediaRequest = buildMediaRequest(playback, part, candidate, position, autoplay)
                if (!load(client, mediaRequest)) {
                    if (request == generation) {
                        if (active != null && client.mediaInfo?.contentId != active?.relay?.mediaUrl) releasePlayback()
                        _state.value = _state.value.copy(error = "The Cast device couldn’t start this stream. Try another playback quality.")
                    }
                    return@withCastLoad false
                }
                if (request != generation || connectedSession !== session || graph.session.current() != identity) return@withCastLoad false

                releasePlayback()
                val reporter = createReporter(identity, playback)
                val carry = choices.copy(
                    audioStreamId = tracks.audioStreamId ?: playback.tracks.selectedAudioStreamId,
                    subtitleStreamId = if (tracks.subtitlesOff) null else tracks.subtitleStreamId ?: playback.tracks.selectedSubtitleStreamId,
                    subtitlesOff = tracks.subtitlesOff,
                )
                val current = ActivePlayback(playback, part, carry, candidate, receiverAddress, part.startMs + position, reporter)
                active = current
                descriptor = null
                relay = null
                openingRelay = null
                reporter.start()
                _state.value = _state.value.copy(item = playback.item, positionMs = current.positionMs,
                    durationMs = playback.durationMs, isPlaying = autoplay, isLoading = false)
                updatePlayback()
                graph.appScope.launch { reporter.reportNow() }
                true
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                if (request == generation) {
                    Log.w(TAG, "Unable to load Cast media (${error.javaClass.simpleName})")
                    if (active != null && client.mediaInfo?.contentId != active?.relay?.mediaUrl) releasePlayback()
                    _state.value = _state.value.copy(error = "Couldn’t play this title on the Cast device. Check that it’s on the same network and try again.")
                }
                false
            } finally {
                relay?.let { candidate ->
                    if (openingRelay === candidate) openingRelay = null
                    if (client === remoteClient && client.mediaInfo?.contentId == candidate.mediaUrl) client.stop()
                    candidate.close()
                }
                descriptor?.let { playback ->
                    graph.appScope.launch {
                        withTimeoutOrNull(5_000) {
                            runCatching { graph.api.stopPlayback(identity, playback.playbackId, StopPlaybackRequest(null, null, null)) }
                        }
                    }
                }
            }
        }
    }

    fun togglePlayback() {
        val client = remoteClient?.takeIf { active != null && !_state.value.isLoading } ?: return
        _state.value.toggleTransport(play = { client.play() }, pause = { client.pause() })
    }

    fun seek(positionMs: Long) {
        val playback = active?.takeUnless { _state.value.isLoading } ?: return
        val position = positionMs.coerceIn(0, playback.descriptor.durationMs)
        val currentPart = position >= playback.part.startMs &&
            (position < playback.part.startMs + playback.part.durationMs || position == playback.descriptor.durationMs &&
                playback.part.index == playback.descriptor.delivery.parts.lastIndex)
        if (currentPart) {
            remoteClient?.seek(MediaSeekOptions.Builder().setPosition(position - playback.part.startMs).build())
                ?.setResultCallback { result ->
                    if (result.status.isSuccess && active === playback) {
                        setPosition(playback, position - playback.part.startMs)
                        graph.appScope.launch { playback.reporter.seekCompleted() }
                    }
                }
        } else {
            graph.appScope.launch { play(playback.route.copy(startPositionMs = position), _state.value.isPlaying) }
        }
    }

    fun stop() {
        disconnect()
        val manager = castContext?.sessionManager
        if (manager?.currentCastSession != null) manager.endCurrentSession(true)
    }

    fun clearError() {
        _state.value = _state.value.copy(error = null)
    }

    private fun connect(session: CastSession) {
        val client = session.remoteMediaClient ?: return
        if (session === connectedSession && client === remoteClient) return
        val device = session.castDevice
        val resumed = resumeWindow.resume(session, device?.inetAddress)
        if (!resumed) disconnect()
        connectedSession = session
        remoteClient = client
        _state.value = _state.value.copy(isConnected = true, deviceName = device?.friendlyName, isLoading = false, error = null)
        client.registerCallback(callback)
        client.addProgressListener(progressListener, 1_000)
        if (resumed) client.requestStatus()
    }

    private fun suspendSession(session: CastSession) {
        val playback = active ?: return disconnect()
        cancelOpeningPlayback()
        detachRemoteClient()
        _state.value = _state.value.copy(isLoading = true)
        resumeWindow.start(session, playback.receiverAddress) {
            stop()
            _state.value = _state.value.copy(error = "The Cast connection was lost. Reconnect to continue playback.")
        }
    }

    private fun disconnect() {
        resumeWindow.cancel()
        cancelOpeningPlayback()
        releasePlayback()
        detachRemoteClient()
        connectedSession = null
        _state.value = _state.value.copy(isConnected = false, deviceName = null, isLoading = false)
    }

    private fun cancelOpeningPlayback() {
        ++generation
        openingRelay?.close()
        openingRelay = null
    }

    private fun detachRemoteClient() {
        remoteClient?.unregisterCallback(callback)
        remoteClient?.removeProgressListener(progressListener)
        remoteClient = null
    }

    private fun connectionFailed(error: Int) {
        val reason = castContext?.getCastReasonCodeForCastStatusCode(error)
        if (reason != CastReasonCodes.CAST_CANCELLED) {
            Log.w(TAG, "Cast session failed with reason $reason")
            _state.value = _state.value.copy(error = "Couldn’t connect to the Cast device. Try again.")
        }
    }

    private fun updatePlayback() {
        val playback = active ?: return
        val client = remoteClient ?: return
        val matches = client.mediaInfo?.contentId == playback.relay.mediaUrl
        if (matches) playback.observedMedia = true
        if (!matches && !playback.observedMedia) return
        if (client.playerState == MediaStatus.PLAYER_STATE_IDLE && !_state.value.isLoading) {
            when (client.idleReason) {
                MediaStatus.IDLE_REASON_FINISHED -> {
                    val end = playback.part.startMs + playback.part.durationMs
                    setPosition(playback, playback.part.durationMs)
                    releasePlayback()
                    if (end < playback.descriptor.durationMs) {
                        graph.appScope.launch { play(playback.route.copy(startPositionMs = end)) }
                    }
                }
                MediaStatus.IDLE_REASON_ERROR -> {
                    releasePlayback()
                    _state.value = _state.value.copy(error = "Playback stopped on the Cast device. Try playing this title again.")
                }
                MediaStatus.IDLE_REASON_CANCELED, MediaStatus.IDLE_REASON_INTERRUPTED -> releasePlayback()
            }
            return
        }

        if (!matches) {
            if (!_state.value.isLoading && client.mediaInfo != null) releasePlayback()
            return
        }
        if ((client.isPlaying || client.isPaused) && (client.approximateStreamPosition > 0L || playback.positionMs == playback.part.startMs)) {
            setPosition(playback, client.approximateStreamPosition)
        }
        val playing = client.isPlaying || (client.isBuffering && _state.value.isPlaying)
        _state.value = _state.value.copy(isPlaying = playing)
        graph.appScope.launch { playback.reporter.transition(if (playing) "playing" else "paused") }
    }

    private fun setPosition(playback: ActivePlayback, partPositionMs: Long) {
        playback.positionMs = playback.part.startMs + partPositionMs.coerceIn(0, playback.part.durationMs)
        _state.value = _state.value.copy(positionMs = playback.positionMs)
    }

    private fun releasePlayback() {
        val playback = active ?: return
        active = null
        playback.relay.close()
        val finalPosition = playback.positionMs
        graph.appScope.launch { playback.reporter.stopFinal(finalPosition) }
        _state.value = _state.value.copy(item = null, positionMs = 0, durationMs = 0, isPlaying = false)
    }

    private fun createReporter(identity: SessionSnapshot, playback: PlaybackDescriptor) = ProgressReporter(
        playback.playbackId, playback.durationMs, playback.timelineIntervalMs, playback.heartbeatIntervalMs, graph.appScope,
        object : PlaybackProgressTransport {
            override suspend fun timeline(playbackId: String, request: TimelineRequest) {
                graph.api.reportTimeline(identity, playbackId, request)
            }
            override suspend fun heartbeat(playbackId: String) = graph.api.heartbeat(identity, playbackId)
            override suspend fun stop(playbackId: String, request: StopPlaybackRequest) = graph.api.stopPlayback(identity, playbackId, request)
        },
        positionMs = { active?.takeIf { it.descriptor.playbackId == playback.playbackId }?.positionMs ?: playback.startPositionMs },
        onSessionExpired = {
            if (active?.descriptor?.playbackId == playback.playbackId) {
                stop()
                _state.value = _state.value.copy(error = "The Cast playback session expired. Play the title again to resume.")
            }
        },
    )

    private suspend fun load(client: RemoteMediaClient, request: MediaLoadRequestData): Boolean {
        val contentId = requireNotNull(request.mediaInfo).contentId
        val ready = CompletableDeferred<Boolean>()
        val observer = object : RemoteMediaClient.Callback() {
            private var observedMedia = false

            override fun onStatusUpdated() {
                val matches = client.mediaInfo?.contentId == contentId
                observedMedia = observedMedia || matches
                when {
                    matches && (client.isPlaying || client.isPaused) -> ready.complete(true)
                    observedMedia && client.playerState == MediaStatus.PLAYER_STATE_IDLE -> ready.complete(false)
                }
            }

            override fun onMediaError(error: MediaError) {
                if (error.type == MediaError.ERROR_TYPE_LOAD_FAILED) ready.complete(false)
            }
        }
        client.registerCallback(observer)
        try {
            return withTimeoutOrNull(20_000) {
                val accepted = suspendCancellableCoroutine { continuation ->
                    val pending = client.load(request)
                    pending.setResultCallback { result ->
                        if (!result.status.isSuccess) Log.w(TAG, "Cast load failed with status ${result.status.statusCode}")
                        continuation.resume(result.status.isSuccess)
                    }
                    continuation.invokeOnCancellation { pending.cancel() }
                }
                observer.onStatusUpdated()
                accepted && ready.await()
            } ?: false
        } finally {
            client.unregisterCallback(observer)
        }
    }
}

internal fun CastUiState.toggleTransport(play: () -> Unit, pause: () -> Unit) {
    if (isPlaying) pause() else play()
}

internal suspend inline fun <T> Mutex.withCastLoad(onFinished: () -> Unit, load: () -> T): T =
    try {
        withLock(action = load)
    } finally {
        onFinished()
    }

@Composable
internal fun CastRouteButton(caster: WatchtowerCast, modifier: Modifier = Modifier, tint: Color = LocalContentColor.current) {
    val theme = if (tint.luminance() < 0.5f) androidx.appcompat.R.style.Theme_AppCompat_Light_NoActionBar
        else androidx.appcompat.R.style.Theme_AppCompat_NoActionBar
    key(theme) {
        AndroidView(
            modifier = modifier,
            factory = { context ->
                MediaRouteButton(ContextThemeWrapper(context, theme)).also { button ->
                    button.contentDescription = "Cast"
                    button.tooltipText = "Cast"
                    caster.configureButton(context, button)
                }
            },
        )
    }
}

internal fun castPartStart(parts: List<MediaPart>, positionMs: Long): Long {
    var startMs = 0L
    for (part in parts.sortedBy(MediaPart::index).dropLast(1)) {
        val durationMs = part.durationMs?.takeIf { it > 0 } ?: break
        if (positionMs < startMs + durationMs) break
        startMs += durationMs
    }
    return startMs
}

// The Default Media Receiver chooses embedded audio itself. Have Plex select it for HLS when the file's order or flags differ.
internal fun castRequiresAudioTranscode(tracks: List<AudioTrack>, selectedId: String?): Boolean {
    if (selectedId == null || tracks.isEmpty()) return false
    return tracks.first().streamId != selectedId || tracks.any { it.default && it.streamId != selectedId }
}

internal fun castTrackIntent(preferred: TrackIntent, fallback: TrackIntent): TrackIntent {
    val subtitlesOff = preferred.subtitlesOff || (preferred.subtitleStreamId == null && fallback.subtitlesOff)
    return TrackIntent(
        audioStreamId = preferred.audioStreamId ?: fallback.audioStreamId,
        subtitleStreamId = if (subtitlesOff) null else preferred.subtitleStreamId ?: fallback.subtitleStreamId,
        subtitlesOff = subtitlesOff,
    )
}

internal class CastResumeWindow<S : Any>(private val scope: CoroutineScope) {
    private data class Suspension<S>(val session: S, val receiver: InetAddress, val timeout: Job)

    private var pending: Suspension<S>? = null

    fun start(session: S, receiver: InetAddress, onExpired: () -> Unit) {
        if (pending != null) return
        val timeout = scope.launch {
            delay(15_000)
            pending = null
            onExpired()
        }
        pending = Suspension(session, receiver, timeout)
    }

    fun resume(session: S, receiver: InetAddress?): Boolean {
        val suspended = pending ?: return false
        cancel()
        return suspended.session === session && suspended.receiver == receiver
    }

    fun cancel() {
        pending?.timeout?.cancel()
        pending = null
    }
}

private fun castCapabilities(model: String?, maxVideoBitrateKbps: Int?): DeviceCapabilities = DeviceCapabilities(
    device = CapabilityDevice("Google Cast", model.orEmpty(), 0),
    display = CapabilityDisplay(1920, 1080, listOf(24.0, 30.0), emptyList()),
    video = listOf(VideoCapability("h264", listOf("baseline", "main", "high"), 1920, 1080, 30.0, 20_000, false, emptyList())),
    audio = listOf(AudioCapability("aac", 2, false)),
    containers = listOf("mp4"),
    subtitles = emptyList(),
    audioOutput = AudioOutputCapability("hdmi", 2),
    maxVideoBitrateKbps = maxVideoBitrateKbps,
)

internal fun buildMediaRequest(
    playback: PlaybackDescriptor,
    part: PlaybackPart,
    relay: CastMediaRelay,
    positionMs: Long,
    autoplay: Boolean,
): MediaLoadRequestData {
    val item = playback.item
    val metadata = MediaMetadata(if (item.type == "episode") MediaMetadata.MEDIA_TYPE_TV_SHOW else MediaMetadata.MEDIA_TYPE_MOVIE).apply {
        putString(MediaMetadata.KEY_TITLE, item.title)
        item.showTitle?.let { putString(MediaMetadata.KEY_SERIES_TITLE, it) }
        item.seasonNumber?.let { putInt(MediaMetadata.KEY_SEASON_NUMBER, it) }
        item.episodeNumber?.let { putInt(MediaMetadata.KEY_EPISODE_NUMBER, it) }
    }
    val media = MediaInfo.Builder(relay.mediaUrl)
        .setStreamType(MediaInfo.STREAM_TYPE_BUFFERED)
        .setContentType(playback.delivery.mimeType)
        .setStreamDuration(part.durationMs)
        .setMetadata(metadata)
    if (playback.delivery.type == "hls") {
        media.setHlsSegmentFormat(HlsSegmentFormat.TS)
            .setHlsVideoSegmentFormat(HlsVideoSegmentFormat.MPEG2_TS)
    }
    val request = MediaLoadRequestData.Builder().setCurrentTime(positionMs).setAutoplay(autoplay)
    relay.sidecarUrl?.let { url ->
        val subtitle = playback.tracks.subtitles.firstOrNull { it.streamId == playback.tracks.selectedSubtitleStreamId }
        media.setMediaTracks(listOf(MediaTrack.Builder(1L, MediaTrack.TYPE_TEXT)
            .setContentId(url).setContentType("text/vtt").setSubtype(MediaTrack.SUBTYPE_SUBTITLES)
            .setLanguage(subtitle?.languageCode ?: "und").setName(subtitle?.title ?: "Subtitles").build()))
        request.setActiveTrackIds(longArrayOf(1L))
    }
    return request.setMediaInfo(media.build()).build()
}

private const val TAG = "WatchtowerCast"
