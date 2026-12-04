package io.github.jovalle.watchtower.tv.luma.rooms

import android.os.SystemClock
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isOff
import androidx.compose.ui.test.isOn
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import io.github.jovalle.watchtower.tv.api.HttpClients
import io.github.jovalle.watchtower.tv.api.SessionSnapshot
import io.github.jovalle.watchtower.tv.api.WatchtowerApi
import io.github.jovalle.watchtower.tv.luma.components.LumaPillButton
import io.github.jovalle.watchtower.tv.luma.components.LumaRoomChat
import io.github.jovalle.watchtower.tv.luma.screens.LumaWatchTogetherScreen
import io.github.jovalle.watchtower.tv.luma.theme.LumaTheme
import io.github.jovalle.watchtower.tv.rooms.ChatMessage
import io.github.jovalle.watchtower.tv.rooms.ChatSender
import io.github.jovalle.watchtower.tv.rooms.ClockEstimate
import io.github.jovalle.watchtower.tv.rooms.CommandEnvelope
import io.github.jovalle.watchtower.tv.rooms.CommandResult
import io.github.jovalle.watchtower.tv.rooms.CreateMedia
import io.github.jovalle.watchtower.tv.rooms.LeaveRequest
import io.github.jovalle.watchtower.tv.rooms.MediaIdentity
import io.github.jovalle.watchtower.tv.rooms.PresenceAck
import io.github.jovalle.watchtower.tv.rooms.PresenceReport
import io.github.jovalle.watchtower.tv.rooms.PresenceResult
import io.github.jovalle.watchtower.tv.rooms.RoomAnchor
import io.github.jovalle.watchtower.tv.rooms.RoomChatDock
import io.github.jovalle.watchtower.tv.rooms.RoomEnvelope
import io.github.jovalle.watchtower.tv.rooms.RoomEvent
import io.github.jovalle.watchtower.tv.rooms.RoomEventListener
import io.github.jovalle.watchtower.tv.rooms.RoomEventStream
import io.github.jovalle.watchtower.tv.rooms.RoomManager
import io.github.jovalle.watchtower.tv.rooms.RoomMembership
import io.github.jovalle.watchtower.tv.rooms.RoomParticipant
import io.github.jovalle.watchtower.tv.rooms.RoomPolicyState
import io.github.jovalle.watchtower.tv.rooms.RoomSnapshot
import io.github.jovalle.watchtower.tv.rooms.RoomTransport
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonPrimitive
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class CinemaStageTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun dockedChatLeavesMostOfTheWideViewportForVideo() {
        compose.setContent {
            RoomChatDock(
                open = true,
                modifier = Modifier.requiredSize(720.dp, 400.dp).testTag("viewport"),
                chat = { Box(Modifier.fillMaxSize().testTag("chat")) },
            ) {
                Box(Modifier.fillMaxSize().testTag("video"))
            }
        }
        val viewport = compose.onNodeWithTag("viewport").getUnclippedBoundsInRoot()
        val video = compose.onNodeWithTag("video").getUnclippedBoundsInRoot()
        val chat = compose.onNodeWithTag("chat").getUnclippedBoundsInRoot()

        val viewportWidth = viewport.right - viewport.left
        val videoWidth = video.right - video.left
        assertTrue("Video should have at least 72% of the width: $videoWidth of $viewportWidth",
            videoWidth >= viewportWidth * .72f)
        assertTrue("Chat must dock beside the video with no overlap", video.right <= chat.left)
        assertTrue("The chat panel still needs readable space", chat.right - chat.left >= 170.dp)
    }

    @Test fun roomChatStaysVisibleWhileRoomActivityArrives() = withLobby { transport ->
        compose.onNodeWithText("Close Chat").assertDoesNotExist()
        compose.onNodeWithText("Room Chat").assertIsDisplayed().performClick()
        compose.onNodeWithText("Close Chat").assertIsDisplayed()
        compose.onNodeWithText("Guest").assertDoesNotExist()

        compose.runOnIdle { transport.guestJoins() }

        compose.onNodeWithText("Close Chat").assertIsDisplayed()
        compose.onNodeWithText("Participants").assertIsDisplayed()
        compose.onNodeWithText("Ready for the screening").assertIsDisplayed()

        compose.mainClock.advanceTimeBy(10_000)
        compose.onNodeWithText("Close Chat").assertIsDisplayed()
        compose.onNodeWithText("Ready for the screening").assertIsDisplayed()

        compose.onNodeWithText("Close Chat").performClick()
        compose.onNodeWithText("Ready for the screening").assertDoesNotExist()
        compose.onNodeWithText("Room Chat").performClick()
        compose.onNodeWithText("Ready for the screening").assertIsDisplayed()
    }

    @Test fun roomTogglesKeepTheirStateWhenReturningFromThePlayer() = withLobby {
        compose.onNodeWithText("Room Options").performClick()
        compose.onNodeWithText("Host-Only Controls").assertIsOff().performClick()
        compose.waitUntil(5_000) { compose.onAllNodes(hasText("Host-Only Controls") and isOn()).fetchSemanticsNodes().size == 1 }
        compose.onNodeWithText("Autoplay Next Episode").assertIsOff().performClick()
        compose.waitUntil(5_000) { compose.onAllNodes(hasText("Autoplay Next Episode") and isOn()).fetchSemanticsNodes().size == 1 }
        compose.onNodeWithText("Open to Everyone on Watchtower").assertIsOn().performClick()
        compose.waitUntil(5_000) { compose.onAllNodes(hasText("Open to Everyone on Watchtower") and isOff()).fetchSemanticsNodes().size == 1 }
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)

        compose.onNodeWithText("Start Watching Now").assertIsDisplayed().performClick()
        compose.onNodeWithText("Room Options").assertDoesNotExist()
        compose.onNodeWithText("Return to Lobby").assertIsDisplayed().performClick()
        compose.onNodeWithText("Return to Player").assertIsDisplayed()
        compose.onNodeWithText("Room Options").performClick()

        compose.onNode(hasText("Host-Only Controls") and hasClickAction()).assertIsOn()
        compose.onNodeWithText("Autoplay Next Episode").assertIsOn()
        compose.onNodeWithText("Open to Everyone on Watchtower").assertIsOff()
    }

    @Test fun openChatKeepsThePlaybackActionEnabledAndStaysOpenAcrossRoutes() = withLobby { transport ->
        compose.onNodeWithText("Room Chat").performClick()
        compose.runOnIdle { transport.guestJoins() }
        compose.onNodeWithText("Ready for the screening").assertIsDisplayed()
        compose.onNodeWithText("Start Watching Now").assertIsEnabled().performClick()
        compose.onNodeWithText("Return to Lobby").assertIsDisplayed()
        compose.onNodeWithText("Ready for the screening").assertIsDisplayed()
        compose.mainClock.advanceTimeBy(10_000)
        compose.onNodeWithText("Close Chat").assertIsDisplayed()

        compose.onNodeWithText("Return to Lobby").performClick()
        compose.onNodeWithText("Close Chat").assertIsDisplayed().performClick()
        compose.onNodeWithText("Ready for the screening").assertDoesNotExist()
        compose.onNodeWithText("Return to Player").performClick()
        compose.onNodeWithText("Close Chat").assertDoesNotExist()
    }

    private fun withLobby(test: (RoomFixture) -> Unit) {
        MockWebServer().use { server ->
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest) = MockResponse(code = 404)
            }
            server.start()
            val identity = SessionSnapshot(server.url("/"), "fixture-token", "fixture-tv", 1, Long.MAX_VALUE)
            val transport = RoomFixture()
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
            val rooms = RoomManager(transport, scope, { identity }, { true }, MutableSharedFlow(), SystemClock::elapsedRealtime)
            val api = WatchtowerApi(HttpClients("cinema-stage-test"))
            try {
                val membership = runBlocking { withContext(Dispatchers.Main) { rooms.recover(ROOM_ID) } }
                // This fixture exercises the lobby route and its navigation callbacks without starting video decoding.
                compose.setContent {
                    LumaTheme {
                        val navigation = rememberCoroutineScope()
                        var inLobby by remember { mutableStateOf(true) }
                        if (inLobby) {
                            LumaWatchTogetherScreen(
                                serverName = "Watchtower", session = identity, api = api, rooms = rooms, activeRooms = emptyList(),
                                imageLoader = null, onRefreshRooms = {}, onJoinRoom = { _, _ -> error("Unexpected join") },
                                onEnterPlayer = { route, start ->
                                    check(route.roomId == ROOM_ID)
                                    navigation.launch { if (membership.enterPlayback(start)) inLobby = false }
                                },
                                roomBusy = false, onToast = { error(it) }, onOpenSidebar = {},
                            )
                        } else {
                            val room by rooms.state.collectAsState()
                            RoomChatDock(open = room.chatOpen, chat = {
                                LumaRoomChat(room, null, rooms::markChatRead) { rooms.setChatOpen(false) }
                            }) {
                                LumaPillButton("Return to Lobby", onClick = {
                                    navigation.launch {
                                        membership.setInLobby(true)
                                        inLobby = true
                                    }
                                })
                            }
                        }
                    }
                }
                test(transport)
            } finally {
                scope.cancel()
            }
        }
    }

    private class RoomFixture : RoomTransport {
        private lateinit var listener: RoomEventListener
        private var room = RoomSnapshot(
            protocolVersion = 1, roomId = ROOM_ID, epoch = EPOCH, revision = 1, presenceRevision = 1,
            mediaGeneration = 1, preparationGeneration = 1, serverNowMs = 1, hostParticipantId = HOST_ID,
            phase = "lobby", reason = "created", resumeAfterPrepare = false, nextCountdown = null,
            policy = RoomPolicyState(autoAdvance = false, controlMode = "everyone"),
            media = MediaIdentity("fixture-server", "42", "7", "9"), durationMs = 120_000,
            anchor = RoomAnchor(0, 1, 1), openToServer = true,
            participants = listOf(RoomParticipant(HOST_ID, "Host", true, false, false, true, null, inLobby = true)),
        )

        fun guestJoins() {
            val guest = RoomParticipant("b1b2c3d4-e5f6-4a7b-8c9d-0e1f2a3b4c5d", "Guest", true, false, false, true, null)
            room = room.copy(presenceRevision = room.presenceRevision + 1, participants = room.participants + guest)
            listener.onEvent(RoomEvent.Snapshot(room))
            listener.onEvent(RoomEvent.ChatMessageReceived(ChatMessage(
                id = "message-1", seq = 1, kind = "text", sender = ChatSender("plex:guest", "plex", displayName = "Guest"),
                body = "Ready for the screening",
            )))
        }

        override suspend fun recover(snapshot: SessionSnapshot, roomId: String) =
            RoomEnvelope(room, RoomMembership(HOST_ID, 1, 1, 1), null)

        override suspend fun sampleClock(snapshot: SessionSnapshot, samples: Int) = ClockEstimate(EPOCH, 0.0, 1.0, 0.5, 0)

        override fun events(snapshot: SessionSnapshot, roomId: String, listener: RoomEventListener): RoomEventStream {
            this.listener = listener
            return RoomEventStream {}
        }

        override suspend fun command(snapshot: SessionSnapshot, roomId: String, body: CommandEnvelope): CommandResult {
            check(body.expectedRevision == room.revision)
            val payload = body.payload
            room = when (body.type) {
                "set-policy" -> room.copy(
                    policy = RoomPolicyState(
                        autoAdvance = payload.getValue("autoAdvance").jsonPrimitive.boolean,
                        controlMode = payload["controlMode"]?.jsonPrimitive?.content ?: room.policy.controlMode,
                    ),
                    openToServer = payload["openToServer"]?.jsonPrimitive?.boolean ?: room.openToServer,
                )
                "play" -> room.copy(phase = "preparing", resumeAfterPrepare = true)
                else -> error("Unexpected room command ${body.type}")
            }.let { it.copy(revision = it.revision + 1) }
            return CommandResult(true, room)
        }

        override suspend fun presence(snapshot: SessionSnapshot, roomId: String, body: PresenceReport) =
            PresenceResult(PresenceAck(body.presenceSequence, EPOCH, 1, false), room)

        override suspend fun create(snapshot: SessionSnapshot, media: CreateMedia, startPositionMs: Long, autoAdvance: Boolean, requestId: String) =
            error("Unexpected create")
        override suspend fun join(snapshot: SessionSnapshot, invite: String, requestId: String) = error("Unexpected join")
        override suspend fun takeover(snapshot: SessionSnapshot, roomId: String, requestId: String) = error("Unexpected takeover")
        override suspend fun invitation(snapshot: SessionSnapshot, roomId: String, membershipVersion: Long, action: String, requestId: String) =
            error("Unexpected invitation")
        override suspend fun leave(snapshot: SessionSnapshot, roomId: String, body: LeaveRequest) = error("Unexpected leave")
    }

    private companion object {
        const val ROOM_ID = "8e2f7a64-5b1c-4d3e-9f80-1a2b3c4d5e6f"
        const val EPOCH = "6f1c1d52-3f0e-4c7a-9d51-0d1b2c3a4e5f"
        const val HOST_ID = "a1b2c3d4-e5f6-4a7b-8c9d-0e1f2a3b4c5d"
    }
}
