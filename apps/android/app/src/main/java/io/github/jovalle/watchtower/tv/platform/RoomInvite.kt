package io.github.jovalle.watchtower.tv.platform

import io.github.jovalle.watchtower.tv.api.ServerAddress
import io.github.jovalle.watchtower.tv.rooms.RoomProtocol
import java.net.URI
import java.net.URLDecoder
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

internal object RoomInvite {
    fun isLink(raw: String): Boolean = uri(raw)?.let {
        (it.scheme == "watchtower" && it.host == "join" && it.path.isEmpty()) ||
            (it.scheme in setOf("https", "http") && (it.path == "/join" || it.path.startsWith("/join/")))
    } == true

    fun resolve(raw: String, server: HttpUrl): String? {
        val link = uri(raw)?.takeIf { isLink(raw) } ?: return null
        val origin = if (link.scheme == "watchtower") {
            val declaredOrigin = parameter(link.rawQuery, "origin")
            if (declaredOrigin == null) server else declaredOrigin.toHttpUrlOrNull() ?: return null
        } else raw.toHttpUrlOrNull() ?: return null
        if (!ServerAddress.sameOrigin(origin, server) ||
            origin.username.isNotEmpty() || origin.password.isNotEmpty()
        ) return null
        val pathCode = link.path.removePrefix("/join/").takeIf { link.path.startsWith("/join/") && '/' !in it }
        val secret = parameter(link.rawFragment, "i") ?: link.fragment.takeIf { link.scheme == "watchtower" }
        return secret?.takeIf(RoomProtocol::isInviteSecret)
            ?: (parameter(link.rawQuery, "code") ?: pathCode)
                ?.takeIf(RoomProtocol::isRoomCode)?.let(RoomProtocol::normalizeRoomCode)
    }

    private fun uri(raw: String): URI? = runCatching { URI(raw) }.getOrNull()
        ?.takeIf { it.host != null && it.rawUserInfo == null }

    private fun parameter(raw: String?, name: String): String? = raw?.split('&')
        ?.firstOrNull { it.startsWith("$name=") }
        ?.substringAfter('=')
        ?.let { runCatching { URLDecoder.decode(it, Charsets.UTF_8.name()) }.getOrNull() }
}
