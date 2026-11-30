package io.github.jovalle.watchtower.tv.offline

import io.github.jovalle.watchtower.tv.api.ApiException
import io.github.jovalle.watchtower.tv.api.DeviceCapabilities
import io.github.jovalle.watchtower.tv.api.HttpClients
import io.github.jovalle.watchtower.tv.api.PlaybackDescriptor
import io.github.jovalle.watchtower.tv.api.PlaybackPart
import io.github.jovalle.watchtower.tv.api.PlaybackRequest
import io.github.jovalle.watchtower.tv.api.SessionSnapshot
import io.github.jovalle.watchtower.tv.api.StopPlaybackRequest
import io.github.jovalle.watchtower.tv.api.WatchtowerApi
import io.github.jovalle.watchtower.tv.api.WatchtowerJson
import io.github.jovalle.watchtower.tv.auth.AuthState
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.security.MessageDigest
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl
import okhttp3.Request

@Serializable
data class OfflineSeason(val ratingKey: String, val showTitle: String, val title: String)

@Serializable
data class OfflineTitle(
    val ratingKey: String,
    val title: String,
    val subtitle: String? = null,
    val posterUrl: String? = null,
    val season: OfflineSeason? = null,
    val episodeNumber: Int? = null,
    val thumbUrl: String? = null,
)

@Serializable
enum class OfflineStatus { Queued, Downloading, Ready, Failed, Interrupted }

@Serializable
data class OfflineDownload(
    val title: OfflineTitle,
    val mediaId: String?,
    val status: OfflineStatus,
    val bytesDownloaded: Long = 0,
    val totalBytes: Long? = null,
    val error: String? = null,
    internal val mimeType: String = "application/octet-stream",
    internal val durationMs: Long = 0,
    internal val positionMs: Long = 0,
    internal val transferId: String = UUID.randomUUID().toString(),
    internal val subtitleBytes: Long? = null,
    val quality: String = "original",
    internal val parts: List<OfflineStoredPart> = emptyList(),
)

@Serializable
@ConsistentCopyVisibility
data class OfflineStoredPart internal constructor(
    val startMs: Long,
    val durationMs: Long,
    val mimeType: String,
    val resources: Map<String, Long>,
)

@ConsistentCopyVisibility
data class OfflinePlaybackPart internal constructor(
    val file: File,
    val mimeType: String,
    val startMs: Long,
    val durationMs: Long,
    val subtitleFile: File? = null,
)

@ConsistentCopyVisibility
data class OfflinePlayback internal constructor(
    val parts: List<OfflinePlaybackPart>,
    val title: OfflineTitle,
    val durationMs: Long,
    val positionMs: Long,
    internal val snapshot: SessionSnapshot,
    internal val transferId: String,
) {
    val file: File get() = parts.first().file
    val mimeType: String get() = parts.first().mimeType
    val subtitleFile: File? get() = parts.first().subtitleFile
    val subtitleMimeType: String? get() = subtitleFile?.let { OFFLINE_SUBTITLE_MIME }
}

/** Phone downloads live in the app's non-backed-up directory and belong to one paired profile. */
class OfflineDownloads(
    private val directory: File,
    private val scope: CoroutineScope,
    private val api: WatchtowerApi,
    private val http: HttpClients,
    private val authState: StateFlow<AuthState>,
    private val capabilities: () -> DeviceCapabilities,
    private val startForeground: () -> Unit = {},
    private val subtitlesDisabled: (serverId: String, profileUserId: String) -> Boolean = { _, _ -> false },
) {
    private data class Access(
        val snapshot: SessionSnapshot,
        val serverId: String,
        val profileUserId: String,
        val device: String,
        val profile: String,
    )

    private val appContext = scope.coroutineContext.minusKey(Job)
    private val commands = Mutex()
    private val transfers = Semaphore(1)
    private val artworkTransfers = Semaphore(2)
    private val jobs = mutableMapOf<String, Job>()
    private val artworkJobs = mutableMapOf<String, Deferred<File?>>()
    private var loaded: Access? = null
    private var checkedSignedOut = false
    private val records = linkedMapOf<String, OfflineDownload>()
    private val _items = MutableStateFlow<List<OfflineDownload>>(emptyList())
    private val _activeTransfers = MutableStateFlow(0)
    val items = _items.asStateFlow()
    internal val activeTransfers = _activeTransfers.asStateFlow()

    init {
        scope.launch {
            authState.collect { commands.withLock { loadCurrentProfile() } }
        }
    }

    fun start(snapshot: SessionSnapshot, title: OfflineTitle, mediaId: String? = null, quality: String = "original") = command { access ->
        if (access.snapshot == snapshot) launchTransfer(access, title, mediaId, quality)
    }

    fun startSeason(snapshot: SessionSnapshot, episodes: List<OfflineTitle>, quality: String = "original") = command { access ->
        if (access.snapshot != snapshot) return@command
        episodes.forEach { launchTransfer(access, it, mediaId = null, quality) }
    }

    fun retry(snapshot: SessionSnapshot, ratingKey: String) = command { access ->
        if (access.snapshot != snapshot) return@command
        val record = records[ratingKey] ?: return@command
        launchTransfer(access, record.title, record.mediaId, record.quality)
    }

    fun cancel(ratingKey: String) = command {
        jobs[ratingKey]?.cancel(InterruptedDownload("Download canceled."))
        artworkJobs[ratingKey]?.cancel()
    }

    internal fun interruptTransfers() {
        scope.launch {
            commands.withLock {
                jobs.values.forEach { it.cancel(InterruptedDownload("Download interrupted. Try again to restart it.")) }
                artworkJobs.values.toList().forEach { it.cancel() }
            }
        }
    }

    fun remove(ratingKey: String) = command { access ->
        val work = listOfNotNull(jobs[ratingKey], artworkJobs[ratingKey])
        work.forEach { it.cancel() }
        work.joinAll()
        val record = records[ratingKey] ?: return@command
        val removed = withContext(Dispatchers.IO) { asset(access, ratingKey).deleteRecursively() }
        if (removed) records.remove(ratingKey)
        else records[ratingKey] = record.copy(error = "Watchtower couldn’t remove this download. Try again.")
        publish()
    }

    suspend fun artwork(ratingKey: String): File? = withContext(appContext) {
        val (access, artwork) = commands.withLock {
            val owner = loadCurrentProfile() ?: return@withLock null
            val record = records[ratingKey] ?: return@withLock null
            owner to artworkJob(owner, record.title)
        } ?: return@withContext null

        try {
            artwork.await()?.takeIf { currentAccess() == access && records.containsKey(ratingKey) }
        } catch (error: CancellationException) {
            currentCoroutineContext().ensureActive()
            null
        }
    }

    suspend fun playback(ratingKey: String): OfflinePlayback? = withContext(appContext) {
        commands.withLock {
            val access = loadCurrentProfile() ?: return@withLock null
            val record = records[ratingKey]?.takeIf { it.status == OfflineStatus.Ready } ?: return@withLock null
            val asset = asset(access, ratingKey)
            if (!withContext(Dispatchers.IO) { validFiles(asset, record) }) {
                val failed = record.copy(status = OfflineStatus.Failed, error = INCOMPLETE_DOWNLOAD)
                withContext(Dispatchers.IO) { runCatching { writeRecord(asset, failed) } }
                records[ratingKey] = failed
                publish()
                return@withLock null
            }
            if (currentAccess() != access) return@withLock null
            val parts = if (record.parts.isEmpty()) {
                listOf(OfflinePlaybackPart(asset.resolve("media"), record.mimeType, 0, record.durationMs,
                    record.subtitleBytes?.let { asset.resolve("subtitle") }))
            } else record.parts.mapIndexed { index, part ->
                val folder = bundlePart(asset.resolve("bundle"), index)
                OfflinePlaybackPart(folder.resolve(part.mainFile), part.mimeType, part.startMs, part.durationMs,
                    folder.resolve("subtitle").takeIf { "subtitle" in part.resources })
            }
            OfflinePlayback(
                parts = parts,
                title = record.title,
                durationMs = record.durationMs,
                positionMs = record.positionMs,
                snapshot = access.snapshot,
                transferId = record.transferId,
            )
        }
    }

    fun savePosition(playback: OfflinePlayback, positionMs: Long) = command { access ->
        if (access.snapshot != playback.snapshot) return@command
        val record = records[playback.title.ratingKey]?.takeIf {
            it.status == OfflineStatus.Ready && it.transferId == playback.transferId
        } ?: return@command
        val updated = record.copy(positionMs = positionMs.coerceIn(0L, record.durationMs))
        if (updated == record) return@command
        val saved = withContext(Dispatchers.IO) { runCatching { writeRecord(asset(access, record.title.ratingKey), updated) }.isSuccess }
        if (saved) records[record.title.ratingKey] = updated
    }

    private fun command(action: suspend (Access) -> Unit) {
        val initiatingSession = (authState.value as? AuthState.SignedIn)?.session ?: return
        scope.launch {
            commands.withLock {
                val access = loadCurrentProfile() ?: return@withLock
                if (access.snapshot == initiatingSession) action(access)
            }
        }
    }

    private fun currentAccess(state: AuthState = authState.value): Access? {
        val (snapshot, me) = state as? AuthState.SignedIn ?: return null
        if (me == null || me.deviceSessionId != snapshot.deviceSessionId || me.identityVersion != snapshot.identityVersion) return null
        return Access(snapshot, me.server.machineId, me.profile.userId,
            hash(snapshot.baseUrl.toString(), snapshot.deviceSessionId), hash(me.server.machineId, me.account.userId, me.profile.userId))
    }

    private suspend fun loadCurrentProfile(): Access? {
        val state = authState.value
        val current = currentAccess(state)
        val signedOut = state is AuthState.ReadyToPair || state is AuthState.NeedsServer
        if (current == loaded && (!signedOut || checkedSignedOut)) return current
        checkedSignedOut = signedOut
        loaded = current
        _items.value = emptyList()
        (jobs.values.toList() + artworkJobs.values).let { inFlight ->
            inFlight.forEach { it.cancel(InterruptedDownload(PROFILE_CHANGED)) }
            inFlight.joinAll()
        }
        records.clear()
        val restored = withContext(Dispatchers.IO) {
            if (current != null) {
                directory.listFiles()?.filter { it.name != current.device }?.forEach { it.deleteRecursively() }
                restoreRecords(profileDirectory(current))
            } else {
                if (signedOut) directory.listFiles()?.forEach { it.deleteRecursively() }
                emptyList()
            }
        }
        restored.forEach { records[it.title.ratingKey] = it }
        publish()
        return current.takeIf { currentAccess() == it }
    }

    private fun publish() {
        _items.value = if (loaded == currentAccess()) records.values.toList().asReversed() else emptyList()
    }

    private fun updateActiveTransfers() {
        _activeTransfers.value = jobs.size + artworkJobs.size
    }

    private fun launchTransfer(access: Access, title: OfflineTitle, mediaId: String?, quality: String) {
        val key = title.ratingKey
        if (key.isBlank() || jobs.containsKey(key) || records[key]?.status == OfflineStatus.Ready) return
        val entry = OfflineDownload(title, mediaId, OfflineStatus.Queued, quality = quality)
        records[key] = entry
        publish()
        try {
            if (jobs.isEmpty()) startForeground()
        } catch (error: RuntimeException) {
            if (error !is IllegalStateException && error !is SecurityException) throw error
            val failed = entry.copy(status = OfflineStatus.Failed, error = "Android couldn’t start the download. Open Watchtower and try again.")
            records[key] = failed
            publish()
            scope.launch {
                commands.withLock {
                    if (loaded == access && records[key] == failed) {
                        withContext(Dispatchers.IO) { runCatching { writeRecord(asset(access, key), failed) } }
                    }
                }
            }
            return
        }
        val started = CompletableDeferred<Unit>()
        val job = scope.launch(start = CoroutineStart.UNDISPATCHED) { download(access, entry, started) }
        jobs[key] = job
        updateActiveTransfers()
        started.complete(Unit)
    }

    private suspend fun download(access: Access, entry: OfflineDownload, started: CompletableDeferred<Unit>) {
        val key = entry.title.ratingKey
        val asset = asset(access, key)
        try {
            started.await()
            val ready = coroutineScope {
                val persisted = async(Dispatchers.IO) { writeRecord(asset, entry) }
                transfers.withPermit {
                    persisted.await()
                    if (currentAccess() != access) throw InterruptedDownload(PROFILE_CHANGED)
                    val active = entry.copy(status = OfflineStatus.Downloading)
                    records[key] = active
                    publish()
                    withContext(Dispatchers.IO) { writeRecord(asset, active) }
                    if (entry.title.thumbUrl != null || entry.title.posterUrl != null) artworkJob(access, entry.title)
                    val completed = transfer(access, active, asset)
                    if (currentAccess() != access) throw InterruptedDownload(PROFILE_CHANGED)
                    withContext(Dispatchers.IO) {
                        if (completed.parts.isEmpty()) {
                            move(asset.resolve("partial"), asset.resolve("media"))
                            if (completed.subtitleBytes != null) move(asset.resolve("subtitle.part"), asset.resolve("subtitle"))
                        } else move(asset.resolve("bundle.part"), asset.resolve("bundle"))
                        writeRecord(asset, completed)
                    }
                    completed
                }
            }
            if (loaded == access) {
                records[key] = ready
                publish()
            }
        } catch (error: CancellationException) {
            recordFailure(access, entry.copy(status = OfflineStatus.Interrupted,
                error = (error as? InterruptedDownload)?.message ?: "Download interrupted. Try again to restart it."), asset)
            throw error
        } catch (error: Exception) {
            val message = when (error) {
                is ApiException, is OfflineProblem -> error.message
                else -> "The download couldn’t finish. Check the connection and available storage, then try again."
            }
            recordFailure(access, entry.copy(status = OfflineStatus.Failed, error = message), asset)
        } finally {
            jobs.remove(key)
            updateActiveTransfers()
        }
    }

    private suspend fun recordFailure(access: Access, record: OfflineDownload, asset: File) = withContext(NonCancellable) {
        withContext(Dispatchers.IO) {
            listOf("partial", "media", "subtitle.part", "subtitle").forEach { asset.resolve(it).delete() }
            asset.resolve("bundle.part").deleteRecursively()
            asset.resolve("bundle").deleteRecursively()
            runCatching { writeRecord(asset, record) }
        }
        if (loaded == access) {
            records[record.title.ratingKey] = record
            publish()
        }
    }

    private fun artworkJob(access: Access, title: OfflineTitle): Deferred<File?> {
        val key = title.ratingKey
        artworkJobs[key]?.let { return it }
        val started = CompletableDeferred<Unit>()
        val job = scope.async(start = CoroutineStart.UNDISPATCHED) {
            try {
                started.await()
                loadArtwork(access, title)
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                // Artwork never determines whether the video can be saved or played.
                null
            } finally {
                artworkJobs.remove(key)
                updateActiveTransfers()
            }
        }
        artworkJobs[key] = job
        updateActiveTransfers()
        started.complete(Unit)
        return job
    }

    private suspend fun loadArtwork(access: Access, title: OfflineTitle): File? {
        val asset = asset(access, title.ratingKey)
        val file = asset.resolve("artwork")
        if (withContext(Dispatchers.IO) { file.isFile && file.length() in 1..TransferFile.Artwork.maxBytes }) return file
        val urls = listOfNotNull(title.thumbUrl, title.posterUrl).mapNotNull { source ->
            runCatching { access.snapshot.resolve(source) }.getOrNull()?.takeIf { url ->
                url.pathSegments == listOf("api", "v1", "images") && !url.queryParameter("src").isNullOrBlank() &&
                    url.username.isEmpty() && url.password.isEmpty()
            }
        }.distinct()
        if (urls.isEmpty()) return null
        val partial = asset.resolve("artwork.part")
        return withTimeoutOrNull(ARTWORK_TIMEOUT_MS) {
            artworkTransfers.withPermit {
                try {
                    withContext(Dispatchers.IO) {
                        if (!asset.mkdirs() && !asset.isDirectory) throw IOException("Could not open artwork storage.")
                    }
                    for (url in urls) {
                        if (currentAccess() != access) return@withPermit null
                        try {
                            fetchFile(access.snapshot, url, partial, TransferFile.Artwork)
                        } catch (_: IOException) {
                            continue
                        }
                        if (currentAccess() != access) return@withPermit null
                        withContext(Dispatchers.IO) { move(partial, file) }
                        return@withPermit file
                    }
                    null
                } finally {
                    withContext(NonCancellable + Dispatchers.IO) { partial.delete() }
                }
            }
        }
    }

    private suspend fun transfer(access: Access, entry: OfflineDownload, asset: File): OfflineDownload {
        val snapshot = access.snapshot
        val request = PlaybackRequest(
            ratingKey = entry.title.ratingKey,
            mediaId = entry.mediaId,
            startPositionMs = 0,
            audioStreamId = null,
            subtitleStreamId = null,
            subtitlesOff = subtitlesDisabled(access.serverId, access.profileUserId),
            quality = entry.quality,
            forceTranscode = false,
            capabilities = withContext(Dispatchers.IO) { capabilities() },
            replacesPlaybackId = null,
            reason = "start",
        )
        val initial = api.createPlayback(snapshot, request)
        var active: PlaybackDescriptor? = initial
        try {
            val parts = validateDelivery(access, request, initial, 0)
            val direct = initial.delivery.type == "file"
            if (direct && parts.size == 1) {
                val url = partUrl(snapshot, initial, parts.single())
                val subtitle = selectedSubtitleUrl(snapshot, initial)
                val videoBytes = fetchFile(snapshot, url, asset.resolve("partial")) { count, length ->
                    reportProgress(access, entry, count, length)
                }
                val subtitleBytes = subtitle?.let { fetchFile(snapshot, it, asset.resolve("subtitle.part"), TransferFile.Subtitle) }
                val bytes = videoBytes + (subtitleBytes ?: 0L)
                return entry.copy(
                    mediaId = initial.media.mediaId, status = OfflineStatus.Ready, bytesDownloaded = bytes, totalBytes = bytes,
                    mimeType = initial.delivery.mimeType, durationMs = initial.durationMs, subtitleBytes = subtitleBytes,
                )
            }

            var transferred = 0L
            val stored = mutableListOf<OfflineStoredPart>()
            for (part in parts) {
                val descriptor = if (direct || part.index == 0) initial else {
                    val nextRequest = request.copy(mediaId = initial.media.mediaId, startPositionMs = part.startMs, reason = "part_change")
                    api.createPlayback(snapshot, nextRequest).also { next ->
                        active = next
                        val nextParts = validateDelivery(access, nextRequest, next, part.index)
                        if (next.delivery.type != "hls" || nextParts.map { it.copy(url = null) } != parts.map { it.copy(url = null) }) {
                            throw OfflineProblem(INVALID_MEDIA)
                        }
                    }
                }
                val folder = bundlePart(asset.resolve("bundle.part"), part.index)
                withContext(Dispatchers.IO) {
                    if (!folder.mkdirs() && !folder.isDirectory) throw IOException("Could not open download storage.")
                }
                val subtitle = selectedSubtitleUrl(snapshot, descriptor).takeIf { !direct || part.index == 0 }
                if (subtitle != null) transferred += fetchFile(snapshot, subtitle, folder.resolve("subtitle"), TransferFile.Subtitle)
                val url = partUrl(snapshot, descriptor, descriptor.delivery.parts.first { it.index == part.index })
                if (direct) {
                    transferred += fetchFile(snapshot, url, folder.resolve("media")) { count, _ ->
                        reportProgress(access, entry, transferred + count, null)
                    }
                } else {
                    withHeartbeat(snapshot, descriptor) {
                        val manifest = folder.resolve("playlist.part")
                        OfflineHls(url, descriptor.playbackId, folder, readPlaylist = { playlistUrl ->
                            fetchFile(snapshot, playlistUrl, manifest, TransferFile.Playlist)
                            withContext(Dispatchers.IO) { manifest.readText().also { manifest.delete() } }
                        }, saveResource = { resourceUrl, file ->
                            transferred += fetchFile(snapshot, resourceUrl, file, TransferFile.Segment)
                            reportProgress(access, entry, transferred, null)
                        }).save(part.durationMs)
                    }
                    stopDownloadSession(snapshot, descriptor)
                    active = null
                }
                val resources = withContext(Dispatchers.IO) {
                    requireNotNull(folder.listFiles()).associate { it.name to it.length() }
                }
                stored += OfflineStoredPart(part.startMs, part.durationMs, if (direct) descriptor.delivery.mimeType else OFFLINE_HLS_MIME, resources)
            }
            val bytes = stored.sumOf { it.resources.values.sum() }
            return entry.copy(mediaId = initial.media.mediaId, status = OfflineStatus.Ready, bytesDownloaded = bytes,
                totalBytes = bytes, durationMs = initial.durationMs, parts = stored)
        } finally {
            active?.let { stopDownloadSession(snapshot, it) }
        }
    }

    private fun validateDelivery(
        access: Access,
        request: PlaybackRequest,
        descriptor: PlaybackDescriptor,
        activePartIndex: Int,
    ): List<PlaybackPart> {
        val delivery = descriptor.delivery
        val allowed = when (delivery.type) {
            "file" -> delivery.method == "direct_play"
            "hls" -> delivery.method == "direct_stream" || delivery.method == "transcode"
            else -> false
        }
        if (!allowed ||
            descriptor.media.serverMachineId != access.serverId || descriptor.media.ratingKey != request.ratingKey ||
            (request.mediaId != null && descriptor.media.mediaId != request.mediaId) || descriptor.durationMs <= 0 ||
            delivery.activePartIndex != activePartIndex || descriptor.startPositionMs != request.startPositionMs
        ) throw OfflineProblem(INVALID_MEDIA)
        val parts = delivery.parts.sortedBy(PlaybackPart::index)
        var position = 0L
        parts.forEachIndexed { index, part ->
            if (part.index != index || part.startMs != position || part.durationMs !in 1..(descriptor.durationMs - position)) {
                throw OfflineProblem(INVALID_MEDIA)
            }
            position += part.durationMs
        }
        val active = parts.getOrNull(activePartIndex)
        if (position != descriptor.durationMs || active == null || active.partId != descriptor.media.partId) throw OfflineProblem(INVALID_MEDIA)
        return parts
    }

    private fun partUrl(snapshot: SessionSnapshot, descriptor: PlaybackDescriptor, part: PlaybackPart): HttpUrl {
        val url = part.url?.let { runCatching { snapshot.resolve(it) }.getOrNull() } ?: throw OfflineProblem(INVALID_MEDIA)
        val path = listOf("api", "v1", "playback", descriptor.playbackId) +
            if (descriptor.delivery.type == "file") listOf("file", part.partId) else listOf("hls", "start.m3u8")
        if (url.pathSegments != path || url.query != null) throw OfflineProblem(INVALID_MEDIA)
        return url
    }

    private suspend fun reportProgress(access: Access, entry: OfflineDownload, bytes: Long, length: Long?) = withContext(appContext) {
        if (loaded == access) {
            records[entry.title.ratingKey] = entry.copy(bytesDownloaded = bytes, totalBytes = length)
            publish()
        }
    }

    private suspend fun stopDownloadSession(snapshot: SessionSnapshot, descriptor: PlaybackDescriptor) {
        // Downloading must never send a watch-progress timeline update.
        withContext(NonCancellable) {
            withTimeoutOrNull(3_000) {
                runCatching { api.stopPlayback(snapshot, descriptor.playbackId, StopPlaybackRequest(null, null, null)) }
            }
        }
    }

    private suspend fun withHeartbeat(snapshot: SessionSnapshot, descriptor: PlaybackDescriptor, action: suspend () -> Unit) = coroutineScope {
        val heartbeat = launch {
            while (true) {
                delay(descriptor.heartbeatIntervalMs.coerceIn(1_000L, 30_000L))
                try { api.heartbeat(snapshot, descriptor.playbackId) } catch (_: IOException) { /* The transfer observes failed resource requests. */ }
            }
        }
        try { action() } finally { heartbeat.cancel() }
    }

    private fun selectedSubtitleUrl(snapshot: SessionSnapshot, descriptor: PlaybackDescriptor): HttpUrl? {
        val tracks = descriptor.tracks
        if (tracks.subtitleDelivery != "sidecar") return null
        val track = tracks.subtitles.firstOrNull { it.external && it.streamId == tracks.selectedSubtitleStreamId }
        val url = tracks.sidecarUrl?.let { runCatching { snapshot.resolve(it) }.getOrNull() }
        if (track == null || url == null || url.query != null ||
            url.pathSegments != listOf("api", "v1", "playback", descriptor.playbackId, "subtitles", track.streamId)
        ) throw OfflineProblem("Watchtower returned an invalid subtitle for this download. Try again.")
        return url
    }

    private enum class TransferFile(val label: String, val maxBytes: Long) {
        Video("video", Long.MAX_VALUE),
        Subtitle("subtitle", 8L * 1024 * 1024),
        Playlist("playlist", 4L * 1024 * 1024),
        Segment("media segment", Long.MAX_VALUE),
        Artwork("artwork", 4L * 1024 * 1024),
    }

    private suspend fun fetchFile(
        snapshot: SessionSnapshot,
        url: HttpUrl,
        destination: File,
        type: TransferFile = TransferFile.Video,
        progress: suspend (Long, Long?) -> Unit = { _, _ -> },
    ): Long = coroutineScope {
        val request = Request.Builder().url(url).header("Accept-Encoding", "identity").build()
        val call = http.forSession(snapshot).newCall(request)
        val kind = type.label
        val maxBytes = type.maxBytes
        val cancelCall = launch(start = CoroutineStart.UNDISPATCHED) {
            try { awaitCancellation() } finally { call.cancel() }
        }
        try {
            withContext(Dispatchers.IO) {
                call.execute().use { response ->
                    if (type != TransferFile.Artwork && (response.code == 401 || response.code == 409)) {
                        val code = runCatching {
                            WatchtowerJson.parseToJsonElement(response.peekBody(8192).string()).jsonObject
                                .getValue("error").jsonObject.getValue("code").jsonPrimitive.content
                        }.getOrDefault("unauthenticated")
                        val error = ApiException(response.code, code, "Your download authorization changed. Try again.", false, null, null)
                        if (error.isAuthFailure || error.isIdentityMismatch) api.events?.onAuthenticatedFailure(snapshot, error)
                        throw error
                    }
                    if (type == TransferFile.Video && response.code == 422) {
                        throw OfflineProblem("Plex couldn’t authorize this video for direct playback. Choose another version to download.")
                    }
                    val contentType = response.body.contentType()
                    val mediaType = contentType?.type == "video" ||
                        (contentType?.type == "application" && contentType.subtype in MEDIA_APPLICATION_TYPES)
                    val expectedType = when (type) {
                        TransferFile.Video -> mediaType
                        TransferFile.Subtitle -> contentType?.type == "text" && contentType.subtype == "vtt"
                        TransferFile.Playlist -> contentType?.subtype?.endsWith("mpegurl") == true
                        TransferFile.Segment -> mediaType || contentType?.type == "audio" ||
                            (contentType?.type == "text" && contentType.subtype == "vtt")
                        TransferFile.Artwork -> contentType?.type == "image" && contentType.subtype in ARTWORK_TYPES
                    }
                    if (response.code != 200 || response.header("Content-Range") != null || !expectedType) {
                        throw OfflineProblem("Watchtower couldn’t return a complete $kind file. Try again.")
                    }
                    val length = response.body.contentLength().takeIf { it >= 0 }
                    if (length == 0L) throw OfflineProblem("Watchtower returned an empty $kind file. Try again.")
                    if (length != null && length > maxBytes) throw OfflineProblem("The $kind is too large to download.")
                    if (length != null && length > destination.parentFile!!.usableSpace) {
                        throw OfflineProblem("There isn’t enough storage on this device for this download.")
                    }
                    progress(0, length)
                    var total = 0L
                    var reportedAt = System.nanoTime()
                    response.body.byteStream().use { input ->
                        FileOutputStream(destination).use { output ->
                            val buffer = ByteArray(256 * 1024)
                            while (true) {
                                currentCoroutineContext().ensureActive()
                                val count = input.read(buffer)
                                if (count < 0) break
                                if (count > maxBytes - total) throw OfflineProblem("The $kind is too large to download.")
                                output.write(buffer, 0, count)
                                total += count
                                val now = System.nanoTime()
                                if (now - reportedAt >= 250_000_000L) {
                                    reportedAt = now
                                    progress(total, length)
                                }
                            }
                            output.fd.sync()
                        }
                    }
                    if (total == 0L || (length != null && total != length)) throw OfflineProblem("The $kind download was incomplete. Try again.")
                    if (type == TransferFile.Subtitle && !destination.bufferedReader().use { it.readLine().orEmpty().startsWith("WEBVTT") }) {
                        throw OfflineProblem("Watchtower returned an invalid subtitle file. Try again.")
                    }
                    total
                }
            }
        } catch (error: IOException) {
            // OkHttp can surface a closed socket before withContext propagates cancellation.
            currentCoroutineContext().ensureActive()
            throw error
        } finally {
            cancelCall.cancel()
        }
    }

    private fun profileDirectory(access: Access) = directory.resolve(access.device).resolve(access.profile)
    private fun asset(access: Access, key: String) = profileDirectory(access).resolve(hash(key))

    private class InterruptedDownload(message: String) : CancellationException(message)

    private companion object {
        val MEDIA_APPLICATION_TYPES = setOf("octet-stream", "mp4", "x-matroska")
        val ARTWORK_TYPES = setOf("jpeg", "jpg", "png", "webp", "gif", "avif")
        const val ARTWORK_TIMEOUT_MS = 8_000L
        const val INVALID_MEDIA = "Watchtower returned an invalid video download. Try again."
        const val PROFILE_CHANGED = "Download interrupted by a profile change. Try again to restart it."
        const val INCOMPLETE_DOWNLOAD = "The saved download is missing or incomplete. Download it again."

        fun hash(vararg values: String): String = MessageDigest.getInstance("SHA-256")
            .digest(values.joinToString("\u0000").encodeToByteArray()).joinToString("") { "%02x".format(it) }

        fun bundlePart(bundle: File, index: Int) = bundle.resolve("part$index")

        fun validFiles(asset: File, record: OfflineDownload): Boolean {
            if (record.parts.isNotEmpty()) {
                var position = 0L
                var bytes = 0L
                for ((index, part) in record.parts.withIndex()) {
                    if (part.startMs != position || part.durationMs !in 1..(record.durationMs - position) ||
                        part.mainFile !in part.resources
                    ) return false
                    val folder = bundlePart(asset.resolve("bundle"), index)
                    for ((name, length) in part.resources) {
                        if (!name.matches(Regex("[A-Za-z0-9]+(?:[.][A-Za-z0-9]+)?")) || length <= 0) return false
                        val file = folder.resolve(name)
                        if (!file.isFile || file.length() != length) return false
                        bytes += length
                    }
                    position += part.durationMs
                }
                return position == record.durationMs && bytes == record.bytesDownloaded
            }
            val file = asset.resolve("media")
            val videoBytes = record.bytesDownloaded - (record.subtitleBytes ?: 0)
            if (videoBytes <= 0 || !file.isFile || file.length() != videoBytes) return false
            val subtitleBytes = record.subtitleBytes ?: return true
            val subtitle = asset.resolve("subtitle")
            return subtitleBytes > 0 && subtitle.isFile && subtitle.length() == subtitleBytes
        }

        fun restoreRecords(profile: File): List<OfflineDownload> = profile.listFiles().orEmpty().mapNotNull { asset ->
            asset.resolve("partial").delete()
            asset.resolve("subtitle.part").delete()
            asset.resolve("artwork.part").delete()
            asset.resolve("bundle.part").deleteRecursively()
            asset.resolve("record.tmp").delete()
            val record = runCatching {
                WatchtowerJson.decodeFromString<OfflineDownload>(asset.resolve("record.json").readText())
            }.getOrNull()
            if (record == null || asset.name != hash(record.title.ratingKey)) {
                asset.deleteRecursively()
                return@mapNotNull null
            }
            if (record.status == OfflineStatus.Ready && validFiles(asset, record)) return@mapNotNull record
            asset.resolve("media").delete()
            asset.resolve("subtitle").delete()
            asset.resolve("bundle").deleteRecursively()
            val restored = when (record.status) {
                OfflineStatus.Queued, OfflineStatus.Downloading -> record.copy(status = OfflineStatus.Interrupted, error = "Download interrupted. Try again to restart it.")
                OfflineStatus.Ready -> record.copy(status = OfflineStatus.Failed, error = INCOMPLETE_DOWNLOAD)
                else -> record
            }
            if (restored != record) runCatching { writeRecord(asset, restored) }
            restored
        }

        fun writeRecord(asset: File, record: OfflineDownload) {
            if (!asset.mkdirs() && !asset.isDirectory) throw IOException("Could not open download storage.")
            val temporary = asset.resolve("record.tmp")
            FileOutputStream(temporary).use { stream ->
                stream.write(WatchtowerJson.encodeToString(record).encodeToByteArray())
                stream.fd.sync()
            }
            move(temporary, asset.resolve("record.json"))
        }

        fun move(from: File, to: File) {
            Files.move(from.toPath(), to.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
        }
    }
}

internal const val OFFLINE_SUBTITLE_MIME = "text/vtt"

private val OfflineStoredPart.mainFile: String get() = if (mimeType == OFFLINE_HLS_MIME) OFFLINE_HLS_PLAYLIST else "media"
