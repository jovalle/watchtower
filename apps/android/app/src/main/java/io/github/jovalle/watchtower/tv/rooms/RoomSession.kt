package io.github.jovalle.watchtower.tv.rooms

import io.github.jovalle.watchtower.tv.api.SessionSnapshot
import io.github.jovalle.watchtower.tv.auth.IdentityChange
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

enum class RoomConnectionStatus { IDLE, CONNECTING, CONNECTED, RECONNECTING, ENDED, ERROR }

data class RoomUiState(
    val status: RoomConnectionStatus = RoomConnectionStatus.IDLE,
    val snapshot: RoomSnapshot? = null,
    val membership: RoomMembership? = null,
    val invitation: RoomInvitation? = null,
    val clock: ClockEstimate? = null,
    val endedReason: String? = null,
    val errorCode: String? = null,
    val message: String? = null,
    val reconnects: Int = 0,
    val chatMessages: List<ChatMessage> = emptyList(),
    val chatRoster: List<ChatRosterMember> = emptyList(),
    val latestFloatingReaction: FloatingReactionEvent? = null,
    val unreadChatCount: Int = 0,
    val chatOpen: Boolean = false,
) {
    val isHost: Boolean get() = membership?.participantId?.let { it == snapshot?.hostParticipantId } == true
    val isActive: Boolean get() = status !in setOf(RoomConnectionStatus.IDLE, RoomConnectionStatus.ENDED, RoomConnectionStatus.ERROR)
    val participant: RoomParticipant? get() = snapshot?.participants?.find { it.participantId == membership?.participantId }
    val readyHostCandidates: List<RoomParticipant> get() = snapshot?.participants.orEmpty().filter {
        it.participantId != snapshot?.hostParticipantId && it.connected && it.ready && !it.buffering && it.error == null
    }
}

data class PresenceObservation(
    val playbackSessionId: String? = null,
    val positionMs: Long? = null,
    val ready: Boolean = false,
    val buffering: Boolean = false,
    val replacingSource: Boolean = false,
    val error: String? = null,
    val positionObservedAtMs: Long? = null,
    val captureGeneration: Long? = null,
)

private data class PresenceScope(
    val membershipVersion: Long?,
    val mediaGeneration: Long?,
    val preparationGeneration: Long?,
    val phase: String?,
    val syncStage: String?,
    val reconnects: Int,
)

private data class ScopedPresence(val observation: PresenceObservation, val scope: PresenceScope, val inLobby: Boolean?)

private suspend fun RoomTransport.leaveMembership(identity: SessionSnapshot, roomId: String, request: LeaveRequest) {
    try {
        leave(identity, roomId, request)
    } catch (error: RoomApiException) {
        if (error.code !in setOf("removed", "room_ended", "membership_ended", "stale_membership", "stale_epoch")) throw error
    }
}

private fun RoomUiState.presenceScope() = PresenceScope(
    membership?.membershipVersion,
    snapshot?.mediaGeneration,
    snapshot?.preparationGeneration,
    snapshot?.phase,
    snapshot?.sync?.stage,
    reconnects,
)

class RoomSession(
    val identity: SessionSnapshot,
    val roomId: String,
    initialEnvelope: RoomEnvelope?,
    private val transport: RoomTransport,
    parentScope: CoroutineScope,
    private val nowMs: () -> Long,
    private val newId: () -> String = { UUID.randomUUID().toString() },
) {
    private val job = SupervisorJob(parentScope.coroutineContext[Job])
    private val scope = CoroutineScope(parentScope.coroutineContext + job)
    private val commandMutex = Mutex()
    private val stateMutex = Mutex()
    private val lobbyMutex = Mutex()
    private val _state = MutableStateFlow(
        RoomUiState(
            snapshot = initialEnvelope?.snapshot,
            membership = initialEnvelope?.membership,
            invitation = initialEnvelope?.invitation,
        ),
    )
    val state: StateFlow<RoomUiState> = _state.asStateFlow()
    internal var muteChatToasts: Boolean = false

    private var commandSequence = initialEnvelope?.membership?.nextCommandSequence ?: 0
    private var presenceSequence = initialEnvelope?.membership?.nextPresenceSequence ?: 0
    private var latestPresence: ScopedPresence? = null
    private var inLobby: Boolean? = null
    private var sentCapture: Pair<Long, Long>? = null
    private var stream: RoomEventStream? = null
    private var reconnectJob: Job? = null
    private var livenessJob: Job? = null
    private var presenceJob: Job? = null
    private var presenceRetryJob: Job? = null
    private var lastAcknowledgementMs = nowMs()
    private var stopped = false

    suspend fun start() {
        if (_state.value.status != RoomConnectionStatus.IDLE) return
        update { it.copy(status = RoomConnectionStatus.CONNECTING) }
        try {
            if (_state.value.membership == null) applyEnvelope(transport.recover(identity, roomId))
            val estimate = transport.sampleClock(identity)
            val current = _state.value.snapshot ?: throw IOException("Room membership is unavailable.")
            if (estimate.epoch != current.epoch) return terminate("server_restarted")
            update { it.copy(status = RoomConnectionStatus.CONNECTED, clock = estimate, message = null) }
            acknowledge()
            openEvents()
            startTimers()
            scope.launch {
                val bootstrap = runCatching { transport.getChatBootstrap(identity, roomId) }.getOrNull()
                if (bootstrap != null) {
                    update { cur ->
                        val merged = LinkedHashMap<String, ChatMessage>()
                        bootstrap.messages.filter { !it.deleted }.forEach { merged[it.id] = it }
                        cur.chatMessages.forEach { merged[it.id] = it }
                        cur.copy(
                            chatMessages = merged.values.sortedBy { it.seq }.takeLast(200),
                            chatRoster = bootstrap.roster.ifEmpty { cur.chatRoster },
                        )
                    }
                }
            }
        } catch (error: Throwable) {
            handleFailure(error)
        }
    }

    suspend fun send(command: RoomCommand): Boolean = send { command }

    internal suspend fun sendPolicy(autoAdvance: Boolean?, controlMode: String?, openToServer: Boolean?): Boolean =
        send { snapshot -> RoomCommand.SetPolicy(autoAdvance ?: snapshot.policy.autoAdvance, controlMode, openToServer) }

    private suspend fun send(resolveCommand: (RoomSnapshot) -> RoomCommand): Boolean = commandMutex.withLock {
        repeat(2) { attempt ->
            val current = _state.value
            val snapshot = current.snapshot ?: return false
            val membership = current.membership ?: return false
            if (current.status != RoomConnectionStatus.CONNECTED) return false
            val command = resolveCommand(snapshot)
            val body = CommandEnvelope(
                commandId = newId(),
                commandSequence = commandSequence++,
                membershipVersion = membership.membershipVersion,
                epoch = snapshot.epoch,
                mediaGeneration = snapshot.mediaGeneration,
                expectedRevision = snapshot.revision,
                type = command.type,
                payload = command.payload(),
            )
            try {
                applySnapshot(transport.command(identity, roomId, body).snapshot)
                acknowledge()
                if (command is RoomCommand.SetPolicy && _state.value.status == RoomConnectionStatus.CONNECTED) {
                    update { it.copy(errorCode = null, message = null) }
                }
                return true
            } catch (error: RoomApiException) {
                if (handleTerminalFailure(error)) return false
                error.snapshot?.let { applySnapshot(it) }
                    ?: if (error.status == 409) recoverOnce() else Unit
                val latest = _state.value
                val updated = latest.snapshot
                if (attempt == 0 &&
                    error.code == "stale_revision" && updated != null && updated.revision > snapshot.revision &&
                    latest.status == RoomConnectionStatus.CONNECTED && latest.membership?.membershipVersion == membership.membershipVersion &&
                    updated.epoch == snapshot.epoch && updated.mediaGeneration == snapshot.mediaGeneration
                ) {
                    if (command is RoomCommand.SetPolicy) return@repeat
                    if ((command == RoomCommand.Play || command == RoomCommand.Pause) &&
                        (hasPendingSync(snapshot) || hasPendingSync(updated) ||
                            (command == RoomCommand.Play && snapshot.phase == "lobby" && updated.phase == "lobby"))
                    ) {
                        if (updated.playRequested == (command == RoomCommand.Play)) return true
                        return@repeat
                    }
                }
                update { it.copy(errorCode = error.code, message = roomErrorMessage(error.code, error.message)) }
                return false
            } catch (error: Throwable) {
                beginReconnect()
                return false
            }
        }
        false
    }

    private fun hasPendingSync(snapshot: RoomSnapshot): Boolean =
        snapshot.phase == "preparing" || snapshot.sync?.stage == "decision" ||
            (snapshot.phase == "playing" && snapshot.anchor.effectiveAtMs > snapshot.serverNowMs)

    fun observePresence(observation: PresenceObservation, reportImmediately: Boolean = false) {
        if (inLobby == true) return
        val scoped = ScopedPresence(observation, _state.value.presenceScope(), inLobby)
        latestPresence = scoped
        val capture = observation.captureGeneration
        if (reportImmediately && (capture == null || sentCapture != scoped.scope.mediaGeneration?.let { it to capture })) {
            scope.launch { sendPresence(scoped) }
        }
    }

    suspend fun setInLobby(value: Boolean) {
        lobbyMutex.withLock {
            if (inLobby != value) changeLobby(value)
        }
    }

    private suspend fun changeLobby(value: Boolean): Boolean {
        inLobby = value
        latestPresence = null
        val transition = ScopedPresence(PresenceObservation(), _state.value.presenceScope(), value)
        return sendPresence(transition, acceptConfirmedLobby = true)
    }

    suspend fun enterPlayback(start: Boolean): Boolean = lobbyMutex.withLock {
        // The coordinator can start without a host who is still marked in the lobby.
        if (!changeLobby(false) ||
            (start && _state.value.snapshot?.phase == "lobby" && !send(RoomCommand.Play))
        ) {
            changeLobby(true)
            return@withLock false
        }
        _state.value.isActive
    }

    suspend fun reportPresence(observation: PresenceObservation? = null): Boolean {
        val scoped = if (observation != null && inLobby != true) {
            ScopedPresence(observation, _state.value.presenceScope(), inLobby).also { latestPresence = it }
        } else {
            latestPresence ?: ScopedPresence(PresenceObservation(), _state.value.presenceScope(), inLobby)
        }
        return sendPresence(scoped)
    }

    private suspend fun sendPresence(scoped: ScopedPresence, acceptConfirmedLobby: Boolean = false): Boolean {
        val current = _state.value
        val snapshot = current.snapshot ?: return false
        val membership = current.membership ?: return false
        if (current.status != RoomConnectionStatus.CONNECTED || scoped.scope != current.presenceScope() || scoped.inLobby != inLobby) return false
        val observation = scoped.observation
        val capture = (snapshot.mediaGeneration to snapshot.preparationGeneration).takeIf {
            snapshot.sync?.stage == "capturing" && observation.captureGeneration == snapshot.preparationGeneration &&
                observation.positionMs != null && observation.positionObservedAtMs != null && it != sentCapture
        }
        val body = PresenceReport(
            epoch = snapshot.epoch,
            membershipVersion = membership.membershipVersion,
            mediaGeneration = snapshot.mediaGeneration,
            preparationGeneration = snapshot.preparationGeneration,
            presenceSequence = presenceSequence++,
            playbackSessionId = observation.playbackSessionId,
            positionMs = observation.positionMs,
            ready = observation.ready,
            buffering = observation.buffering,
            replacingSource = observation.replacingSource,
            error = observation.error,
            positionObservedAtMs = observation.positionObservedAtMs,
            captureGeneration = capture?.second,
            inLobby = scoped.inLobby,
        )
        if (capture != null) sentCapture = capture
        var accepted = false
        return try {
            val result = transport.presence(identity, roomId, body)
            applySnapshot(result.snapshot)
            acknowledge()
            val latest = _state.value
            // A later heartbeat can apply the same lobby state before this report arrives.
            accepted = !result.ack.ignored || (acceptConfirmedLobby && scoped.inLobby != null &&
                latest.status == RoomConnectionStatus.CONNECTED && latest.membership == membership &&
                latest.snapshot?.epoch == snapshot.epoch && latest.participant?.inLobby == scoped.inLobby)
            accepted
        } catch (error: RoomApiException) {
            if (error.status == 429) {
                schedulePresenceRetry(error.retryAfterMs ?: PRESENCE_RETRY_DELAY_MS)
            } else {
                handleFailure(error)
            }
            false
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            handleFailure(error)
            false
        } finally {
            if (!accepted && capture != null && sentCapture == capture) sentCapture = null
        }
    }

    suspend fun updateInvitation(action: String): Boolean {
        val membership = _state.value.membership ?: return false
        return try {
            applyEnvelope(transport.invitation(identity, roomId, membership.membershipVersion, action, newId()))
            true
        } catch (error: RoomApiException) {
            if (!handleTerminalFailure(error)) {
                error.snapshot?.let { applySnapshot(it) }
                update { it.copy(errorCode = error.code, message = roomErrorMessage(error.code, error.message)) }
            }
            false
        } catch (error: Throwable) {
            handleFailure(error)
            false
        }
    }

    suspend fun sendChat(text: String) = transport.sendChat(identity, roomId, text)

    internal fun setChatOpen(open: Boolean) {
        updateNow { it.copy(chatOpen = open) }
    }

    fun markChatRead() {
        updateNow { it.copy(unreadChatCount = 0) }
    }

    suspend fun sendFloatingReaction(emoji: String) {
        runCatching { transport.sendFloatingReaction(identity, roomId, emoji) }
    }

    suspend fun leave() = commandMutex.withLock {
        if (stopped) return@withLock
        val current = _state.value
        val snapshot = current.snapshot
        val membership = current.membership
        if (snapshot != null && membership != null) {
            transport.leaveMembership(identity, roomId, LeaveRequest(snapshot.epoch, membership.membershipVersion))
        }
        terminate("left")
    }

    fun terminate(reason: String) {
        updateNow { it.copy(status = RoomConnectionStatus.ENDED, endedReason = reason, errorCode = null, message = terminalMessage(reason)) }
        stop()
    }

    fun stop() {
        if (stopped) return
        stopped = true
        closeTransport()
        scope.cancel()
    }

    internal suspend fun applySnapshot(incoming: RoomSnapshot): Boolean = stateMutex.withLock {
        if (!RoomProtocol.validate(incoming) || incoming.roomId != roomId) return false
        val current = _state.value.snapshot
        if (current == null) {
            update { it.copy(snapshot = incoming) }
            acknowledge()
            return true
        }
        if (incoming.epoch != current.epoch) {
            terminate("server_restarted")
            return false
        }
        val newerControl = incoming.revision > current.revision
        val newerPresence = incoming.presenceRevision > current.presenceRevision
        if (!newerControl && !newerPresence) {
            if (incoming.revision == current.revision && incoming.presenceRevision == current.presenceRevision) acknowledge()
            return false
        }
        val next = when {
            newerControl && incoming.presenceRevision < current.presenceRevision -> incoming.copy(
                presenceRevision = current.presenceRevision,
                participants = current.participants,
                largeDrift = incoming.phase == "playing" && incoming.anchor == current.anchor && current.largeDrift,
            )
            newerControl -> incoming
            else -> current.copy(
                presenceRevision = incoming.presenceRevision,
                participants = incoming.participants,
                serverNowMs = incoming.serverNowMs,
                largeDrift = current.phase == "playing" && incoming.anchor == current.anchor && incoming.largeDrift,
            )
        }
        val hostChanged = next.hostParticipantId != current.hostParticipantId
        update { it.copy(snapshot = next, invitation = if (hostChanged) null else it.invitation) }
        val membership = _state.value.membership
        if (hostChanged && membership != null && next.hostParticipantId == membership.participantId) {
            scope.launch {
                val envelope = try {
                    transport.recover(identity, roomId)
                } catch (error: CancellationException) {
                    throw error
                } catch (_: IOException) {
                    return@launch
                }
                val state = _state.value
                if (!stopped && state.isHost && state.snapshot?.epoch == next.epoch &&
                    envelope.snapshot.epoch == next.epoch && state.membership == membership &&
                    envelope.membership.membershipVersion == membership.membershipVersion
                ) {
                    updateNow { it.copy(invitation = envelope.invitation) }
                }
            }
        }
        acknowledge()
        true
    }

    private fun openEvents() {
        stream?.cancel()
        stream = transport.events(
            identity,
            roomId,
            object : RoomEventListener {
                override fun onOpen() = acknowledge()

                override fun onEvent(event: RoomEvent) {
                    scope.launch {
                        when (event) {
                            is RoomEvent.Snapshot -> applySnapshot(event.value)
                            is RoomEvent.Heartbeat -> {
                                val current = _state.value.snapshot
                                if (event.value.roomId != roomId) return@launch
                                if (current != null && event.value.epoch != current.epoch) terminate("server_restarted")
                                else acknowledge()
                            }
                            is RoomEvent.Ended -> {
                                if (event.value.roomId != roomId) return@launch
                                val current = _state.value.snapshot
                                if (current != null && event.value.epoch != current.epoch) return@launch
                                event.value.snapshot?.let { applySnapshot(it) }
                                terminate(event.value.reason)
                            }
                            is RoomEvent.ChatMessageReceived -> {
                                val msg = event.value
                                if (!msg.deleted) {
                                    update { cur ->
                                        if (cur.chatMessages.any { it.id == msg.id }) cur
                                        else cur.copy(
                                            chatMessages = (cur.chatMessages + msg).takeLast(200),
                                            unreadChatCount = if (msg.kind == "text") cur.unreadChatCount + 1 else cur.unreadChatCount,
                                        )
                                    }
                                }
                            }
                            is RoomEvent.ChatReactionUpdated -> {
                                val upd = event.value
                                update { cur ->
                                    cur.copy(
                                        chatMessages = cur.chatMessages.map { item ->
                                            if (item.id == upd.messageId) item.copy(reactions = upd.reactions) else item
                                        },
                                    )
                                }
                            }
                            is RoomEvent.ChatMessageDeleted -> {
                                val del = event.value
                                update { cur ->
                                    cur.copy(chatMessages = cur.chatMessages.filterNot { it.id == del.messageId })
                                }
                            }
                            is RoomEvent.FloatingReaction -> {
                                update { cur -> cur.copy(latestFloatingReaction = event.value) }
                            }
                            is RoomEvent.ChatRosterUpdated -> {
                                update { cur -> cur.copy(chatRoster = event.value.roster) }
                            }
                        }
                    }
                }

                override fun onFailure(error: Throwable) = beginReconnect()
                override fun onClosed() = beginReconnect()
            },
        )
    }

    private fun startTimers() {
        livenessJob?.cancel()
        livenessJob = scope.launch {
            while (true) {
                delay(1_000)
                if (nowMs() - lastAcknowledgementMs >= RoomPolicy.CLIENT_STALE_MS) beginReconnect()
            }
        }
        presenceJob?.cancel()
        presenceJob = scope.launch {
            while (true) {
                delay(RoomPolicy.PRESENCE_HEARTBEAT_MS)
                if (_state.value.status == RoomConnectionStatus.CONNECTED) reportPresence()
            }
        }
    }

    private fun beginReconnect() {
        if (stopped || _state.value.status in setOf(RoomConnectionStatus.ENDED, RoomConnectionStatus.ERROR)) return
        stream?.cancel()
        stream = null
        if (reconnectJob?.isActive == true) return
        updateNow { it.copy(status = RoomConnectionStatus.RECONNECTING, reconnects = it.reconnects + 1, message = "Reconnecting to the room...") }
        reconnectJob = scope.launch {
            while (!stopped) {
                try {
                    val previousEpoch = _state.value.snapshot?.epoch
                    val envelope = try {
                        transport.recover(identity, roomId)
                    } catch (error: RoomApiException) {
                        if (error.status != 404 || error.code != "not_found") throw error
                        val restarted = previousEpoch != null && transport.sampleClock(identity, samples = 1).epoch != previousEpoch
                        terminate(if (restarted) "server_restarted" else "room_unavailable")
                        return@launch
                    }
                    if (previousEpoch != null && envelope.snapshot.epoch != previousEpoch) {
                        terminate("server_restarted")
                        return@launch
                    }
                    applyEnvelope(envelope)
                    val estimate = transport.sampleClock(identity)
                    if (estimate.epoch != envelope.snapshot.epoch) {
                        terminate("server_restarted")
                        return@launch
                    }
                    update { it.copy(status = RoomConnectionStatus.CONNECTED, clock = estimate, message = null, errorCode = null) }
                    acknowledge()
                    openEvents()
                    startTimers()
                    return@launch
                } catch (error: Throwable) {
                    if (handleTerminalFailure(error)) return@launch
                    delay(RECONNECT_DELAY_MS)
                }
            }
        }
    }

    private suspend fun recoverOnce() {
        try {
            applyEnvelope(transport.recover(identity, roomId))
        } catch (error: Throwable) {
            handleFailure(error)
        }
    }

    private fun applyEnvelope(envelope: RoomEnvelope) {
        if (envelope.snapshot.roomId != roomId || !RoomProtocol.validate(envelope.snapshot)) {
            throw IOException("Watchtower returned an invalid room envelope.")
        }
        commandSequence = envelope.membership.nextCommandSequence
        presenceSequence = envelope.membership.nextPresenceSequence
        updateNow {
            it.copy(snapshot = envelope.snapshot, membership = envelope.membership, invitation = envelope.invitation)
        }
    }

    private fun acknowledge() {
        lastAcknowledgementMs = nowMs()
        if (_state.value.status in setOf(RoomConnectionStatus.CONNECTING, RoomConnectionStatus.RECONNECTING)) {
            updateNow { it.copy(status = RoomConnectionStatus.CONNECTED, message = null, errorCode = null) }
        }
    }

    private fun handleFailure(error: Throwable) {
        if (!handleTerminalFailure(error)) beginReconnect()
    }

    private fun handleTerminalFailure(error: Throwable): Boolean {
        if (error !is RoomApiException || (error.status != 410 && error.code !in TERMINAL_ERROR_CODES)) return false
        if (error.code == "stale_epoch") {
            terminate("server_restarted")
            return true
        }
        val ended = error.status == 410 || error.code in setOf("removed", "room_ended", "membership_ended")
        updateNow {
            it.copy(
                status = if (ended) RoomConnectionStatus.ENDED else RoomConnectionStatus.ERROR,
                endedReason = if (ended) error.code else null,
                errorCode = error.code,
                message = roomErrorMessage(error.code, error.message),
            )
        }
        stop()
        return true
    }

    private fun schedulePresenceRetry(delayMs: Long) {
        presenceRetryJob?.cancel()
        presenceRetryJob = scope.launch {
            delay(delayMs.coerceAtLeast(0))
            presenceRetryJob = null
            reportPresence()
        }
    }

    private fun closeTransport() {
        stream?.cancel()
        stream = null
        reconnectJob?.cancel()
        livenessJob?.cancel()
        presenceJob?.cancel()
        presenceRetryJob?.cancel()
        reconnectJob = null
        livenessJob = null
        presenceJob = null
        presenceRetryJob = null
    }

    private suspend fun update(transform: (RoomUiState) -> RoomUiState) {
        _state.emit(transform(_state.value))
    }

    private fun updateNow(transform: (RoomUiState) -> RoomUiState) {
        _state.value = transform(_state.value)
    }

    private fun terminalMessage(reason: String) = when (reason) {
        "server_restarted" -> "The Watch Together server restarted. Create a new room."
        "room_unavailable" -> "This Watch Together room is no longer available."
        "left" -> "You left the room."
        "host_ended" -> "The host ended the room."
        "host_lost" -> "The host did not reconnect, so the room ended."
        "removed" -> "The host removed this device from the room."
        "access_denied" -> "This profile cannot access the next item."
        "identity_changed" -> "The active profile changed. Rejoin the room."
        else -> "This Watch Together room has ended."
    }

    private companion object {
        const val RECONNECT_DELAY_MS = 1_000L
        const val PRESENCE_RETRY_DELAY_MS = 1_000L
        val TERMINAL_ERROR_CODES = setOf(
            "unauthenticated",
            "identity_version_mismatch",
            "identity_ambiguous",
            "server_changed",
            "removed",
            "room_ended",
            "membership_ended",
            "stale_epoch",
            "feature_disabled",
        )
    }
}

class RoomManager(
    private val transport: RoomTransport,
    private val appScope: CoroutineScope,
    private val currentIdentity: () -> SessionSnapshot?,
    private val roomsEnabled: () -> Boolean,
    identityChanges: Flow<IdentityChange>,
    private val nowMs: () -> Long,
    private val newId: () -> String = { UUID.randomUUID().toString() },
) {
    private data class Creation(
        val media: CreateMedia,
        val startPositionMs: Long,
        val autoAdvance: Boolean,
        val invitedUserIds: List<String>,
        val openToServer: Boolean,
        val controlMode: String,
    )
    private data class PendingRoom(val request: Any, val envelope: RoomEnvelope)

    private val operationMutex = Mutex()
    private var active: RoomSession? = null
    private var pendingRoom: PendingRoom? = null
    private var stateJob: Job? = null
    private val _state = MutableStateFlow(RoomUiState())
    val state: StateFlow<RoomUiState> = _state.asStateFlow()

    init {
        appScope.launch {
            identityChanges.collect {
                operationMutex.withLock {
                    pendingRoom = null
                    val session = active ?: return@withLock
                    session.terminate("identity_changed")
                    active = null
                    stateJob?.cancel()
                    stateJob = null
                    _state.value = RoomUiState(status = RoomConnectionStatus.ENDED, endedReason = "identity_changed")
                }
            }
        }
    }

    fun activeSession(roomId: String? = null): RoomSession? = active?.takeIf {
        it.state.value.isActive && (roomId == null || it.roomId == roomId)
    }

    suspend fun create(
        media: CreateMedia,
        startPositionMs: Long,
        autoAdvance: Boolean,
        invitedUserIds: List<String> = emptyList(),
        openToServer: Boolean = false,
        controlMode: String = "everyone",
    ): RoomSession = operationMutex.withLock {
        val identity = requireEnabledIdentity()
        val request = Creation(media, startPositionMs, autoAdvance, invitedUserIds, openToServer, controlMode)
        replace(identity, request) {
            transport.createWithOptions(
                identity, media, startPositionMs, autoAdvance,
                invitedUserIds, openToServer, controlMode, newId(),
            )
        }
    }

    suspend fun join(invite: String): RoomSession = operationMutex.withLock {
        val identity = requireEnabledIdentity()
        val code = RoomProtocol.normalizeRoomCode(invite).takeIf(RoomProtocol::isRoomCode)
        require(code != null || RoomProtocol.isInviteSecret(invite)) { "Enter a valid Watch Together room code or invitation." }
        replace(identity, code ?: invite) {
            if (code != null) transport.joinByCode(identity, code, newId())
            else transport.join(identity, invite, newId())
        }
    }

    suspend fun joinByCode(code: String): RoomSession {
        val normalized = RoomProtocol.normalizeRoomCode(code)
        require(RoomProtocol.isRoomCode(normalized)) { "Enter a valid 6-character room code." }
        return join(normalized)
    }

    suspend fun recover(roomId: String): RoomSession = operationMutex.withLock {
        activeSession(roomId)?.let { return@withLock it }
        val identity = requireEnabledIdentity()
        replace(identity, roomId) { transport.recover(identity, roomId) }
    }

    suspend fun listActive(): List<ActiveRoomSummary> {
        val identity = requireEnabledIdentity()
        return transport.listActive(identity)
    }

    suspend fun listFriends(): List<RoomFriend> {
        val identity = requireEnabledIdentity()
        return transport.listFriends(identity)
    }

    suspend fun inviteUsers(roomId: String, userIds: List<String>): List<String> {
        val identity = requireEnabledIdentity()
        return transport.inviteUsers(identity, roomId, userIds)
    }

    suspend fun sendPolicy(autoAdvance: Boolean? = null, controlMode: String? = null, openToServer: Boolean? = null): Boolean {
        val session = activeSession() ?: return false
        return session.sendPolicy(autoAdvance, controlMode, openToServer)
    }

    suspend fun endRoom(): Boolean = operationMutex.withLock {
        val session = activeSession() ?: return@withLock false
        discardPendingRoom(session.identity)
        session.send(RoomCommand.End)
    }

    suspend fun sendFloatingReaction(emoji: String) {
        active?.sendFloatingReaction(emoji)
    }

    fun markChatRead() {
        active?.markChatRead()
    }

    internal fun setChatOpen(open: Boolean) {
        activeSession()?.setChatOpen(open)
    }

    suspend fun leave() = operationMutex.withLock {
        val session = active ?: return@withLock
        discardPendingRoom(session.identity)
        session.leave()
        active = null
        stateJob?.cancel()
        stateJob = null
        _state.value = session.state.value
    }

    fun endForIdentityChange() {
        pendingRoom = null
        active?.terminate("identity_changed")
        active = null
        stateJob?.cancel()
        stateJob = null
    }

    private suspend fun discardPendingRoom(identity: SessionSnapshot) {
        val envelope = pendingRoom?.envelope ?: return
        transport.leaveMembership(
            identity, envelope.snapshot.roomId,
            LeaveRequest(envelope.snapshot.epoch, envelope.membership.membershipVersion),
        )
        pendingRoom = null
    }

    private suspend fun replace(identity: SessionSnapshot, request: Any, openRoom: suspend () -> RoomEnvelope): RoomSession {
        val pending = pendingRoom
        val envelope = if (pending?.request == request) pending.envelope else {
            discardPendingRoom(identity)
            openRoom()
        }
        activeSession(envelope.snapshot.roomId)?.let { return it }
        pendingRoom = PendingRoom(request, envelope)
        try {
            active?.leave()
        } catch (error: IOException) {
            throw IOException("Could not leave your current room. Try again to finish switching rooms.", error)
        }
        pendingRoom = null
        stateJob?.cancel()
        val session = RoomSession(identity, envelope.snapshot.roomId, envelope, transport, appScope, nowMs, newId)
        active = session
        stateJob = appScope.launch { session.state.collect { _state.value = it } }
        session.start()
        return session
    }

    private fun requireEnabledIdentity(): SessionSnapshot {
        check(roomsEnabled()) { "Watch Together is unavailable for this profile." }
        return checkNotNull(currentIdentity()) { "Sign in before joining a room." }
    }
}
