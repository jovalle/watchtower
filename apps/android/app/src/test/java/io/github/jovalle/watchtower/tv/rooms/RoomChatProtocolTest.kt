package io.github.jovalle.watchtower.tv.rooms

import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RoomChatProtocolTest {
    @Test
    fun `roomChatUrl normalizes code and points to companion chat path`() {
        val url = roomChatUrl("https://watchtower.zip/".toHttpUrl(), "k7m-4np")
        assertEquals("https://watchtower.zip/chat/K7M4NP", url)
    }

    @Test
    fun `parseRoomEvent decodes chat message, reaction, deleted, and floating burst frames`() {
        val msgEvent = parseRoomEvent(
            "chat_message",
            """{"id":"m1","seq":1,"kind":"text","sender":{"senderId":"guest:1","kind":"guest","displayName":"Alex","accentColor":"#10b981"},"body":"Hello TV!","mediaPositionMs":45000,"createdAtMs":1700000000,"reactions":{}}""",
        )
        assertTrue(msgEvent is RoomEvent.ChatMessageReceived)
        assertEquals("Alex", (msgEvent as RoomEvent.ChatMessageReceived).value.sender.displayName)
        assertEquals("Hello TV!", msgEvent.value.body)

        val reactEvent = parseRoomEvent(
            "chat_reaction",
            """{"messageId":"m1","reactions":{"🔥":["plex:100"]}}""",
        )
        assertTrue(reactEvent is RoomEvent.ChatReactionUpdated)
        assertEquals(listOf("plex:100"), (reactEvent as RoomEvent.ChatReactionUpdated).value.reactions["🔥"])

        val delEvent = parseRoomEvent("chat_deleted", """{"messageId":"m1"}""")
        assertTrue(delEvent is RoomEvent.ChatMessageDeleted)

        val burstEvent = parseRoomEvent(
            "floating_reaction",
            """{"id":"r1","emoji":"😂","senderId":"guest:1","senderName":"Alex","atMs":1700000001}""",
        )
        assertTrue(burstEvent is RoomEvent.FloatingReaction)
        assertEquals("😂", (burstEvent as RoomEvent.FloatingReaction).value.emoji)
    }

    @Test
    fun `floating reaction carries the sender avatar and accent color`() {
        val event = parseRoomEvent(
            "floating_reaction",
            """{"id":"r2","emoji":"👏","senderId":"plex:100","senderName":"Sam","senderAvatarUrl":"/avatars/cat.png","senderAccentColor":"#10b981"}""",
        ) as RoomEvent.FloatingReaction

        assertEquals("/avatars/cat.png", event.value.senderAvatarUrl)
        assertEquals("#10b981", event.value.senderAccentColor)
    }
}
