package io.github.jovalle.watchtower.tv.platform

import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RoomInviteTest {
    private val hosted = "https://watchtower.zip/".toHttpUrl()
    private val fixture = "http://127.0.0.1:9031/".toHttpUrl()
    private val secret = "A".repeat(43)

    @Test fun resolvesAppLinksAndTheBrowserHandoff() {
        assertEquals("K7M4NP", RoomInvite.resolve("https://watchtower.zip/join/k7m-4np", hosted))
        assertEquals(secret, RoomInvite.resolve("https://watchtower.zip/join#i=$secret", hosted))
        assertEquals("K7M4NP", RoomInvite.resolve("watchtower://join?code=K7M4NP", fixture))
        assertEquals(secret, RoomInvite.resolve("watchtower://join#$secret", fixture))
        assertEquals(secret, RoomInvite.resolve("watchtower://join?origin=http%3A%2F%2F127.0.0.1%3A9031#i=$secret", fixture))
    }

    @Test fun rejectsAJoinLinkFromAnotherServer() {
        assertNull(RoomInvite.resolve("https://watchtower.zip/join/K7M4NP", fixture))
        assertNull(RoomInvite.resolve("watchtower://join?origin=https%3A%2F%2Fwatchtower.zip&code=K7M4NP", fixture))
        assertNull(RoomInvite.resolve("https://watchtower.zip/join/ABC/DEF", hosted))
        assertNull(RoomInvite.resolve("https://watchtower.zip@other.example/join/K7M4NP", hosted))
    }
}
