package io.github.jovalle.watchtower.tv.rooms

import io.github.jovalle.watchtower.tv.api.SessionSnapshot
import io.github.jovalle.watchtower.tv.auth.IdentityChange
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class RoomSessionTest {
    @Test fun `stale command refreshes snapshot and never resends stale command`() = runTest {
        val transport = FakeRoomTransport().apply { commandFailure = RoomApiException(409, "stale_revision", "changed", snapshot(revision = 2)) }
        val session = RoomSession(identity(), ROOM_ID, envelope(), transport, backgroundScope, { testScheduler.currentTime }, ::uuid)
        session.start()

        assertFalse(session.send(RoomCommand.Play))

        assertEquals(1, transport.commands.size)
        assertEquals(1L, transport.commands.single().commandSequence)
        assertEquals(1L, transport.commands.single().expectedRevision)
        assertEquals(2L, session.state.value.snapshot?.revision)
        assertEquals("stale_revision", session.state.value.errorCode)
        session.stop()
    }

    @Test fun `pause retries once if the queued start moves from capture to alignment`() = runTest {
        val sync = RoomSyncState("capturing", emptyList(), false, false)
        val capturing = snapshot().copy(phase = "preparing", resumeAfterPrepare = true, sync = sync)
        val aligning = capturing.copy(revision = 2, preparationGeneration = 2, sync = sync.copy(stage = "aligning"))
        val transport = FakeRoomTransport().apply {
            commandFailures += RoomApiException(409, "stale_revision", "changed", aligning)
        }
        val session = RoomSession(identity(), ROOM_ID, envelope().copy(snapshot = capturing), transport, backgroundScope, { testScheduler.currentTime }, ::uuid)
        session.start()

        assertTrue(session.send(RoomCommand.Pause))

        assertEquals(listOf(1L, 2L), transport.commands.map { it.expectedRevision })
        assertEquals(listOf("pause", "pause"), transport.commands.map { it.type })
        session.stop()
    }

    @Test fun `play is already fulfilled when alignment moves to scheduled playback`() = runTest {
        val aligning = snapshot().copy(phase = "preparing", resumeAfterPrepare = true)
        val scheduled = aligning.copy(revision = 2, phase = "playing", resumeAfterPrepare = false, anchor = RoomAnchor(0, 1_000, 1))
        val transport = FakeRoomTransport().apply {
            commandFailures += RoomApiException(409, "stale_revision", "changed", scheduled)
        }
        val session = RoomSession(identity(), ROOM_ID, envelope().copy(snapshot = aligning), transport, backgroundScope, { testScheduler.currentTime }, ::uuid)
        session.start()

        assertTrue(session.send(RoomCommand.Play))

        assertEquals(1, transport.commands.size)
        session.stop()
    }

    @Test fun `lobby play retries when a room policy change makes its revision stale`() = runTest {
        val lobby = snapshot().copy(phase = "lobby")
        val updatedLobby = lobby.copy(revision = 2, policy = RoomPolicyState(false, "host_only"))
        val transport = object : FakeRoomTransport() {
            override suspend fun command(snapshot: SessionSnapshot, roomId: String, body: CommandEnvelope): CommandResult {
                val result = super.command(snapshot, roomId, body)
                return result.copy(snapshot = updatedLobby.copy(revision = 3, phase = "preparing", resumeAfterPrepare = true))
            }
        }.apply {
            presenceSnapshot = lobby
            commandFailures += RoomApiException(409, "stale_revision", "changed", updatedLobby)
        }
        val session = RoomSession(identity(), ROOM_ID, envelope().copy(snapshot = lobby), transport, backgroundScope, { testScheduler.currentTime }, ::uuid)
        session.start()

        assertTrue(session.enterPlayback(start = true))
        assertEquals(false, transport.presences.single().inLobby)
        assertEquals(listOf("play", "play"), transport.commands.map { it.type })
        assertEquals(listOf(1L, 2L), transport.commands.map { it.expectedRevision })
        assertEquals(true, session.state.value.snapshot?.playRequested)
        assertEquals(RoomPolicyState(false, "host_only"), session.state.value.snapshot?.policy)
        session.stop()
    }

    @Test fun `starting playback waits for the room to accept leaving the lobby`() = runTest {
        val lobby = snapshot().let { it.copy(phase = "lobby", participants = it.participants.map { p -> p.copy(inLobby = true) }) }
        val transport = object : FakeRoomTransport() {
            override suspend fun presence(snapshot: SessionSnapshot, roomId: String, body: PresenceReport): PresenceResult {
                val result = super.presence(snapshot, roomId, body)
                return if (body.inLobby == false) result.copy(ack = result.ack.copy(ignored = true)) else result
            }
        }.apply { presenceSnapshot = lobby }
        val session = RoomSession(identity(), ROOM_ID, envelope().copy(snapshot = lobby), transport, backgroundScope, { testScheduler.currentTime }, ::uuid)
        session.start()

        assertFalse(session.enterPlayback(start = true))
        assertTrue(transport.commands.isEmpty())
        assertEquals(listOf(false, true), transport.presences.map { it.inLobby })
        session.stop()
    }

    @Test fun `superseded presence can confirm the host already left the lobby`() = runTest {
        val lobby = snapshot().let { it.copy(phase = "lobby", participants = it.participants.map { p -> p.copy(inLobby = true) }) }
        val entered = lobby.copy(presenceRevision = 2, participants = lobby.participants.map { it.copy(inLobby = false) })
        val transport = object : FakeRoomTransport() {
            override suspend fun presence(snapshot: SessionSnapshot, roomId: String, body: PresenceReport): PresenceResult {
                val result = super.presence(snapshot, roomId, body)
                return if (body.inLobby == false) result.copy(ack = result.ack.copy(ignored = true), snapshot = entered) else result
            }
        }.apply { presenceSnapshot = lobby }
        val session = RoomSession(identity(), ROOM_ID, envelope().copy(snapshot = lobby), transport, backgroundScope, { testScheduler.currentTime }, ::uuid)
        session.start()

        assertTrue(session.enterPlayback(start = true))
        assertEquals(listOf("play"), transport.commands.map { it.type })
        assertEquals(listOf(false), transport.presences.map { it.inLobby })
        session.stop()
    }

    @Test fun `guest can rejoin the same room after the departure event arrives before the leave response`() = runTest {
        val oldMembership = guestEnvelope(membershipVersion = 4)
        val leaveResponse = CompletableDeferred<Unit>()
        val transport = object : FakeRoomTransport() {
            override suspend fun recover(snapshot: SessionSnapshot, roomId: String): RoomEnvelope {
                assertEquals(ROOM_ID, roomId)
                return oldMembership
            }
            override suspend fun leave(snapshot: SessionSnapshot, roomId: String, body: LeaveRequest) {
                assertEquals(ROOM_ID, roomId)
                assertEquals(LeaveRequest(EPOCH, 4), body)
                super.leave(snapshot, roomId, body)
                leaveResponse.await()
            }
            override suspend fun joinByCode(snapshot: SessionSnapshot, code: String, requestId: String): RoomEnvelope {
                assertEquals("ABC234", code)
                assertTrue(leaveResponse.isCompleted)
                return guestEnvelope(membershipVersion = 5).also { presenceSnapshot = it.snapshot }
            }
        }
        val manager = RoomManager(transport, backgroundScope, ::identity, { true }, MutableSharedFlow(), { testScheduler.currentTime }, ::uuid)
        val original = manager.recover(ROOM_ID)
        val stream = requireNotNull(transport.stream)
        val listener = requireNotNull(transport.listener)
        assertFalse(original.state.value.isHost)
        assertEquals(RoomConnectionStatus.CONNECTED, original.state.value.status)

        val leaving = async { manager.leave() }
        runCurrent()
        assertEquals(1, transport.leaveCalls)
        assertFalse(leaving.isCompleted)
        listener.onEvent(endedEvent("left"))
        runCurrent()

        assertEquals("left", manager.state.value.endedReason)
        assertEquals("You left the room.", manager.state.value.message)
        assertTrue(stream.cancelled)
        assertFalse(leaving.isCompleted)

        leaveResponse.complete(Unit)
        leaving.await()
        assertEquals("You left the room.", manager.state.value.message)
        assertNull(manager.activeSession())

        val rejoined = manager.joinByCode("ABC-234")
        listener.onClosed()
        runCurrent()
        assertEquals(RoomConnectionStatus.CONNECTED, manager.state.value.status)
        assertEquals(ROOM_ID, rejoined.roomId)
        assertNull(manager.state.value.message)
        assertTrue(rejoined.reportPresence())
        assertEquals(5L, transport.presences.single().membershipVersion)
        assertEquals(1, transport.leaveCalls)
    }

    @Test fun `an acknowledged leave reports departure when no ended event is delivered`() = runTest {
        val transport = object : FakeRoomTransport() {
            override suspend fun recover(snapshot: SessionSnapshot, roomId: String): RoomEnvelope {
                return guestEnvelope(membershipVersion = 4)
            }
        }
        val manager = RoomManager(transport, backgroundScope, ::identity, { true }, MutableSharedFlow(), { testScheduler.currentTime }, ::uuid)
        manager.recover(ROOM_ID)

        manager.leave()

        assertEquals(1, transport.leaveCalls)
        assertEquals(RoomConnectionStatus.ENDED, manager.state.value.status)
        assertEquals("left", manager.state.value.endedReason)
        assertEquals("You left the room.", manager.state.value.message)
        assertNull(manager.activeSession())
    }

    @Test fun `a host-ended room closes the guest membership and cannot resume or reconnect`() = runTest {
        val transport = object : FakeRoomTransport() {
            override suspend fun recover(snapshot: SessionSnapshot, roomId: String): RoomEnvelope {
                recoverCalls++
                return guestEnvelope(membershipVersion = 4)
            }
        }
        val manager = RoomManager(transport, backgroundScope, ::identity, { true }, MutableSharedFlow(), { testScheduler.currentTime }, ::uuid)
        val guest = manager.recover(ROOM_ID)
        val listener = requireNotNull(transport.listener)

        listener.onEvent(endedEvent("host_ended"))
        runCurrent()

        assertEquals("host_ended", manager.state.value.endedReason)
        assertEquals("The host ended the room.", manager.state.value.message)
        assertNull(manager.activeSession())
        assertTrue(requireNotNull(transport.stream).cancelled)
        assertFalse(guest.send(RoomCommand.Play))
        assertTrue(transport.commands.isEmpty())

        listener.onClosed()
        advanceTimeBy(10_000)
        runCurrent()
        assertEquals(RoomConnectionStatus.ENDED, manager.state.value.status)
        assertEquals(1, transport.recoverCalls)
        assertEquals(0, transport.leaveCalls)
    }

    @Test fun `presence carries playback identity generations and recovered sequence`() = runTest {
        val transport = FakeRoomTransport()
        val session = RoomSession(identity(), ROOM_ID, envelope(), transport, backgroundScope, { testScheduler.currentTime }, ::uuid)
        session.start()

        assertTrue(
            session.reportPresence(
                PresenceObservation("c3d4e5f6-a7b8-4c9d-8e0f-1a2b3c4d5e6f", 42_000, ready = true, buffering = false),
            ),
        )

        assertEquals(
            PresenceReport(EPOCH, 1, 1, 1, 7, "c3d4e5f6-a7b8-4c9d-8e0f-1a2b3c4d5e6f", 42_000, true, false, false, null),
            transport.presences.single(),
        )
        session.stop()
    }

    @Test fun `heartbeat cannot reuse readiness after the preparation generation changes`() = runTest {
        val transport = FakeRoomTransport()
        val session = RoomSession(identity(), ROOM_ID, envelope(), transport, backgroundScope, { testScheduler.currentTime }, ::uuid)
        session.start()
        session.observePresence(PresenceObservation(positionMs = 42_000, ready = true))
        runCurrent()

        session.applySnapshot(snapshot(revision = 2).copy(preparationGeneration = 2))
        advanceTimeBy(RoomPolicy.PRESENCE_HEARTBEAT_MS)
        runCurrent()

        assertTrue(transport.presences.none { it.preparationGeneration == 2L && (it.ready || it.positionMs != null) })
        session.stop()
    }

    @Test fun `capture claims are sent once while heartbeats retain the original sample time`() = runTest {
        val capturing = snapshot().copy(phase = "preparing", sync = RoomSyncState("capturing", emptyList(), false, false))
        val transport = FakeRoomTransport().apply { presenceSnapshot = capturing }
        val session = RoomSession(identity(), ROOM_ID, envelope().copy(snapshot = capturing), transport, backgroundScope, { testScheduler.currentTime }, ::uuid)
        session.start()

        session.observePresence(PresenceObservation(positionMs = 42_000, positionObservedAtMs = 399, captureGeneration = 1), reportImmediately = true)
        advanceTimeBy(RoomPolicy.PRESENCE_HEARTBEAT_MS)
        runCurrent()

        assertEquals(listOf(1L, null), transport.presences.map { it.captureGeneration })
        assertEquals(listOf(399L, 399L), transport.presences.map { it.positionObservedAtMs })
        session.stop()
    }

    @Test fun `not host command rejection stays connected and applies returned snapshot`() = runTest {
        assertAnsweredCommandRejection(403, "not_host")
    }

    @Test fun `not found command rejection stays connected and applies returned snapshot`() = runTest {
        assertAnsweredCommandRejection(404, "not_found")
    }

    @Test fun `membership ended command rejection terminates the session`() = runTest {
        val transport = FakeRoomTransport().apply {
            commandFailure = RoomApiException(410, "membership_ended", "ended")
        }
        val session = RoomSession(identity(), ROOM_ID, envelope(), transport, backgroundScope, { testScheduler.currentTime }, ::uuid)
        session.start()

        assertFalse(session.send(RoomCommand.Play))

        assertEquals(RoomConnectionStatus.ENDED, session.state.value.status)
        assertEquals("membership_ended", session.state.value.endedReason)
        assertTrue(requireNotNull(transport.stream).cancelled)
    }

    @Test fun `invitation rejection stays connected and applies returned snapshot`() = runTest {
        val transport = FakeRoomTransport().apply {
            invitationFailure = RoomApiException(403, "not_host", "host only", snapshot(revision = 2))
        }
        val session = RoomSession(identity(), ROOM_ID, envelope(), transport, backgroundScope, { testScheduler.currentTime }, ::uuid)
        session.start()

        assertFalse(session.updateInvitation("rotate"))

        assertEquals(RoomConnectionStatus.CONNECTED, session.state.value.status)
        assertEquals("not_host", session.state.value.errorCode)
        assertEquals(2L, session.state.value.snapshot?.revision)
        assertFalse(requireNotNull(transport.stream).cancelled)
        session.stop()
    }

    @Test fun `presence rate limit retries latest observation without reconnecting`() = runTest {
        val transport = FakeRoomTransport().apply {
            presenceFailures += RoomApiException(429, "rate_limited", "slow down", retryAfterMs = 1_500)
        }
        val session = RoomSession(identity(), ROOM_ID, envelope(), transport, backgroundScope, { testScheduler.currentTime }, ::uuid)
        session.start()

        assertFalse(session.reportPresence(PresenceObservation(positionMs = 1_000)))
        session.observePresence(PresenceObservation(positionMs = 2_000))
        advanceTimeBy(1_499)
        runCurrent()
        assertEquals(1, transport.presences.size)

        advanceTimeBy(1)
        runCurrent()

        assertEquals(listOf(1_000L, 2_000L), transport.presences.map { it.positionMs })
        assertEquals(RoomConnectionStatus.CONNECTED, session.state.value.status)
        assertEquals(0, session.state.value.reconnects)
        assertEquals(0, transport.recoverCalls)
        session.stop()
    }

    @Test fun `manager replacement leaves previous membership`() = runTest {
        val changes = MutableSharedFlow<IdentityChange>(extraBufferCapacity = 1)
        val transport = FakeRoomTransport()
        val manager = RoomManager(transport, backgroundScope, ::identity, { true }, changes, { testScheduler.currentTime }, ::uuid)
        manager.recover(ROOM_ID)

        manager.create(CreateMedia("42", "7", "9"), 0, true)

        assertEquals(1, transport.leaveCalls)
        assertEquals(RoomConnectionStatus.CONNECTED, requireNotNull(manager.activeSession()).state.value.status)
        manager.leave()
    }

    @Test fun `reopening the same room preserves the connected membership`() = runTest {
        val changes = MutableSharedFlow<IdentityChange>(extraBufferCapacity = 1)
        val transport = FakeRoomTransport()
        val manager = RoomManager(transport, backgroundScope, ::identity, { true }, changes, { testScheduler.currentTime }, ::uuid)
        val first = manager.join("A".repeat(43))

        val reopened = manager.join("A".repeat(43))

        assertTrue(first === reopened)
        assertEquals(0, transport.leaveCalls)
        manager.leave()
    }

    @Test fun `failed switch keeps the old room and retries the existing new room`() = runTest {
        val changes = MutableSharedFlow<IdentityChange>(extraBufferCapacity = 1)
        val transport = FakeRoomTransport()
        val manager = RoomManager(transport, backgroundScope, ::identity, { true }, changes, { testScheduler.currentTime }, ::uuid)
        val current = manager.recover(ROOM_ID)
        transport.leaveFailures += IOException("Network disconnected")
        val media = CreateMedia("42", "7", "9")

        assertTrue(runCatching { manager.create(media, 0, false) }.exceptionOrNull() is IOException)
        assertTrue(manager.activeSession() === current)
        assertEquals(RoomConnectionStatus.CONNECTED, current.state.value.status)

        val next = manager.create(media, 0, false)
        assertEquals(1, transport.createCalls)
        assertEquals(2, transport.leaveCalls)
        assertTrue(manager.activeSession() === next)
        manager.leave()
    }

    @Test fun `initial clock failure recovers into periodic lobby presence`() = runTest {
        val transport = FakeRoomTransport().apply { clockFailures += IOException("Clock temporarily unreachable") }
        val session = RoomSession(identity(), ROOM_ID, envelope(), transport, backgroundScope, { testScheduler.currentTime }, ::uuid)
        session.start()
        session.setInLobby(true)
        runCurrent()

        assertEquals(RoomConnectionStatus.CONNECTED, session.state.value.status)
        advanceTimeBy(RoomPolicy.PRESENCE_HEARTBEAT_MS)
        runCurrent()

        assertEquals(listOf(true), transport.presences.map { it.inLobby })
        session.stop()
    }

    @Test fun `lobby heartbeat discards player observations until reentry`() = runTest {
        val transport = FakeRoomTransport()
        val session = RoomSession(identity(), ROOM_ID, envelope(), transport, backgroundScope, { testScheduler.currentTime }, ::uuid)
        session.start()

        session.setInLobby(true)
        session.reportPresence(PresenceObservation(positionMs = 10_000, ready = true))
        session.setInLobby(false)
        session.reportPresence(PresenceObservation(positionMs = 20_000, ready = true))

        assertEquals(listOf(true, true, false, false), transport.presences.map { it.inLobby })
        assertEquals(listOf(null, null, null, 20_000L), transport.presences.map { it.positionMs })
        assertEquals(listOf(false, false, false, true), transport.presences.map { it.ready })
        session.stop()
    }

    @Test fun `newer participant activity cannot roll back confirmed room options`() = runTest {
        val transport = FakeRoomTransport()
        val initial = envelope()
        val session = RoomSession(identity(), ROOM_ID, initial, transport, backgroundScope, { testScheduler.currentTime }, ::uuid)
        session.start()
        val listener = requireNotNull(transport.listener)

        listener.onEvent(RoomEvent.Snapshot(initial.snapshot.copy(
            revision = 2,
            policy = RoomPolicyState(false, "host_only"),
            openToServer = false,
        )))
        runCurrent()
        listener.onEvent(RoomEvent.Snapshot(snapshot(revision = 1, presenceRevision = 3, participantName = "New Name")))
        runCurrent()
        listener.onEvent(RoomEvent.Snapshot(snapshot(revision = 1, presenceRevision = 2, participantName = "Old Name")))
        runCurrent()

        val current = requireNotNull(session.state.value.snapshot)
        assertEquals(2L, current.revision)
        assertEquals(3L, current.presenceRevision)
        assertEquals("New Name", current.participants.single().displayName)
        assertEquals(RoomPolicyState(false, "host_only"), current.policy)
        assertFalse(current.openToServer)
        session.stop()
    }

    @Test fun `identity change cancels stream before old session can send again`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val changes = MutableSharedFlow<IdentityChange>(extraBufferCapacity = 1)
        val transport = FakeRoomTransport()
        val old = identity(1)
        val current = arrayOf<SessionSnapshot?>(old)
        val manager = RoomManager(transport, backgroundScope, { current[0] }, { true }, changes, { testScheduler.currentTime }, ::uuid)
        manager.recover(ROOM_ID)
        runCurrent()
        val openedStream = requireNotNull(transport.stream)

        val replacement = identity(2)
        current[0] = replacement
        changes.emit(IdentityChange(old, replacement))
        runCurrent()

        assertTrue(openedStream.cancelled)
        assertEquals("identity_changed", manager.state.value.endedReason)
        assertNull(manager.activeSession())
        assertEquals(listOf(old), transport.requestIdentities.distinct())
    }

    @Test fun `stale connection recovers membership clock and event stream with virtual time`() = runTest {
        val transport = FakeRoomTransport().apply { presenceBlock = CompletableDeferred() }
        val session = RoomSession(identity(), ROOM_ID, envelope(), transport, backgroundScope, { testScheduler.currentTime }, ::uuid)
        session.start()
        runCurrent()
        val first = requireNotNull(transport.stream)

        advanceTimeBy(RoomPolicy.CLIENT_STALE_MS)
        runCurrent()

        assertTrue(first.cancelled)
        assertEquals(1, session.state.value.reconnects)
        assertEquals(RoomConnectionStatus.CONNECTED, session.state.value.status)
        assertEquals(1, transport.recoverCalls)
        assertTrue(transport.stream !== first)
        session.stop()
    }

    @Test fun `event for a new epoch terminates instead of applying stale room state`() = runTest {
        val transport = FakeRoomTransport()
        val session = RoomSession(identity(), ROOM_ID, envelope(), transport, backgroundScope, { testScheduler.currentTime }, ::uuid)
        session.start()

        requireNotNull(transport.listener).onEvent(
            RoomEvent.Heartbeat(HeartbeatEvent(1, ROOM_ID, "99999999-9999-4999-8999-999999999999", 1, 1, 1)),
        )
        runCurrent()

        assertEquals(RoomConnectionStatus.ENDED, session.state.value.status)
        assertEquals("server_restarted", session.state.value.endedReason)
        assertTrue(requireNotNull(transport.stream).cancelled)
    }

    @Test fun `missing room after a server restart stops reconnection and old playback commands`() = runTest {
        val transport = FakeRoomTransport()
        val session = RoomSession(identity(), ROOM_ID, envelope(), transport, backgroundScope, { testScheduler.currentTime }, ::uuid)
        session.start()
        val originalStream = requireNotNull(transport.stream)
        val listener = requireNotNull(transport.listener)
        transport.recoverFailure = RoomApiException(404, "not_found", "Room not found.")
        transport.clockEpoch = "99999999-9999-4999-8999-999999999999"

        listener.onClosed()
        runCurrent()
        listener.onFailure(IOException("Late callback from the closed stream"))
        advanceTimeBy(10_000)
        runCurrent()

        assertEquals(RoomConnectionStatus.ENDED, session.state.value.status)
        assertEquals("server_restarted", session.state.value.endedReason)
        assertEquals(1, transport.recoverCalls)
        assertTrue(originalStream.cancelled)
        assertFalse(session.send(RoomCommand.Play))
        assertTrue(transport.commands.isEmpty())
    }

    @Test fun `missing room on the same coordinator also ends recovery`() = runTest {
        val transport = FakeRoomTransport()
        val session = RoomSession(identity(), ROOM_ID, envelope(), transport, backgroundScope, { testScheduler.currentTime }, ::uuid)
        session.start()
        transport.recoverFailure = RoomApiException(404, "not_found", "Room not found.")

        requireNotNull(transport.listener).onClosed()
        advanceTimeBy(4_000)
        runCurrent()

        assertEquals(RoomConnectionStatus.ENDED, session.state.value.status)
        assertEquals("room_unavailable", session.state.value.endedReason)
        assertEquals(1, transport.recoverCalls)
    }

    private suspend fun kotlinx.coroutines.test.TestScope.assertAnsweredCommandRejection(status: Int, code: String) {
        val transport = FakeRoomTransport().apply {
            commandFailure = RoomApiException(status, code, "rejected", snapshot(revision = 2))
        }
        val session = RoomSession(identity(), ROOM_ID, envelope(), transport, backgroundScope, { testScheduler.currentTime }, ::uuid)
        session.start()

        assertFalse(session.send(RoomCommand.Play))

        assertEquals(RoomConnectionStatus.CONNECTED, session.state.value.status)
        assertEquals(code, session.state.value.errorCode)
        assertEquals(2L, session.state.value.snapshot?.revision)
        assertFalse(requireNotNull(transport.stream).cancelled)
        session.stop()
    }

    private open class FakeRoomTransport : RoomTransport {
        val commands = mutableListOf<CommandEnvelope>()
        val presences = mutableListOf<PresenceReport>()
        val requestIdentities = mutableListOf<SessionSnapshot>()
        var commandFailure: RoomApiException? = null
        val commandFailures = ArrayDeque<RoomApiException>()
        var invitationFailure: RoomApiException? = null
        var stream: FakeStream? = null
        var listener: RoomEventListener? = null
        var recoverCalls = 0
        var recoverFailure: RoomApiException? = null
        var createCalls = 0
        var leaveCalls = 0
        val leaveFailures = ArrayDeque<IOException>()
        val clockFailures = ArrayDeque<IOException>()
        var clockEpoch = EPOCH
        var presenceBlock: CompletableDeferred<Unit>? = null
        var presenceSnapshot = snapshot()
        val presenceFailures = ArrayDeque<RoomApiException>()

        override suspend fun sampleClock(snapshot: SessionSnapshot, samples: Int): ClockEstimate {
            requestIdentities += snapshot
            if (clockFailures.isNotEmpty()) throw clockFailures.removeFirst()
            return ClockEstimate(clockEpoch, 0.0, 1.0, 0.5, 0)
        }
        override suspend fun create(snapshot: SessionSnapshot, media: CreateMedia, startPositionMs: Long, autoAdvance: Boolean, requestId: String): RoomEnvelope {
            val created = envelope()
            createCalls++
            return created.copy(snapshot = created.snapshot.copy(roomId = requestId))
        }
        override suspend fun join(snapshot: SessionSnapshot, invite: String, requestId: String) = envelope()
        override suspend fun takeover(snapshot: SessionSnapshot, roomId: String, requestId: String) = envelope()
        override suspend fun recover(snapshot: SessionSnapshot, roomId: String): RoomEnvelope {
            requestIdentities += snapshot
            recoverCalls++
            recoverFailure?.let { throw it }
            return envelope()
        }
        override suspend fun command(snapshot: SessionSnapshot, roomId: String, body: CommandEnvelope): CommandResult {
            requestIdentities += snapshot
            commands += body
            if (commandFailures.isNotEmpty()) throw commandFailures.removeFirst()
            commandFailure?.let { throw it }
            return CommandResult(true, snapshot(revision = body.expectedRevision + 1))
        }
        override suspend fun presence(snapshot: SessionSnapshot, roomId: String, body: PresenceReport): PresenceResult {
            requestIdentities += snapshot
            presences += body
            if (presenceFailures.isNotEmpty()) throw presenceFailures.removeFirst()
            presenceBlock?.await()
            return PresenceResult(PresenceAck(body.presenceSequence, EPOCH, 1, false), presenceSnapshot)
        }
        override suspend fun invitation(
            snapshot: SessionSnapshot,
            roomId: String,
            membershipVersion: Long,
            action: String,
            requestId: String,
        ): RoomEnvelope {
            invitationFailure?.let { throw it }
            return envelope()
        }
        override suspend fun leave(snapshot: SessionSnapshot, roomId: String, body: LeaveRequest) {
            requestIdentities += snapshot
            leaveCalls++
            if (leaveFailures.isNotEmpty()) throw leaveFailures.removeFirst()
        }
        override fun events(snapshot: SessionSnapshot, roomId: String, listener: RoomEventListener): RoomEventStream {
            requestIdentities += snapshot
            this.listener = listener
            return FakeStream().also { stream = it }
        }
    }

    private class FakeStream : RoomEventStream {
        var cancelled = false
        override fun cancel() { cancelled = true }
    }

    companion object {
        private const val ROOM_ID = "8e2f7a64-5b1c-4d3e-9f80-1a2b3c4d5e6f"
        private const val EPOCH = "6f1c1d52-3f0e-4c7a-9d51-0d1b2c3a4e5f"
        private var idCounter = 0
        private fun uuid() = "00000000-0000-4000-8000-${(++idCounter).toString().padStart(12, '0')}"
        private fun identity(version: Long = 1) = SessionSnapshot("https://watchtower.test/".toHttpUrl(), "token-$version", "device", version, Long.MAX_VALUE)
        private fun envelope() = RoomEnvelope(snapshot(), RoomMembership("a1b2c3d4-e5f6-4a7b-8c9d-0e1f2a3b4c5d", 1, 1, 7), null)
        private fun guestEnvelope(membershipVersion: Long): RoomEnvelope {
            val host = snapshot(participantName = "jayroglyph")
            val guestId = "b1b2c3d4-e5f6-4a7b-8c9d-0e1f2a3b4c5d"
            val guest = RoomParticipant(guestId, "Guest", true, false, false, false, null)
            return RoomEnvelope(
                host.copy(participants = host.participants + guest),
                RoomMembership(guestId, membershipVersion, 1, 1),
                null,
            )
        }
        private fun endedEvent(reason: String) = requireNotNull(parseRoomEvent(
            "ended",
            """{"protocolVersion":1,"roomId":"$ROOM_ID","epoch":"$EPOCH","reason":"$reason"}""",
        ))
        private fun snapshot(revision: Long = 1, presenceRevision: Long = 1, participantName: String = "Host") = RoomSnapshot(
            1, ROOM_ID, EPOCH, revision, presenceRevision, 1, 1, 1,
            "a1b2c3d4-e5f6-4a7b-8c9d-0e1f2a3b4c5d", "paused", "created", false, null,
            RoomPolicyState(true), MediaIdentity("server", "42", "7", "9"), 100_000, RoomAnchor(0, 1, 1),
            listOf(RoomParticipant("a1b2c3d4-e5f6-4a7b-8c9d-0e1f2a3b4c5d", participantName, true, true, false, true, null)),
        )
    }
}
