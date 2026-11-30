package io.github.jovalle.watchtower.tv.playback

import io.github.jovalle.watchtower.tv.api.AudioTrack
import io.github.jovalle.watchtower.tv.api.SubtitleTrack
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

/**
 * Lightweight, token-authenticated LAN HTTP control endpoint for the Watchtower Battlestation TUI.
 * Starts only when a non-empty bearer token is configured.
 */
class LanControlServer(
    private val scope: CoroutineScope,
    private val tokenProvider: () -> String,
    private val port: Int = DEFAULT_PORT,
) {
    interface Handler {
        fun snapshot(): PlaybackUiState
        fun submit(intent: PlaybackIntent)
        fun selectAudioById(streamId: String): Boolean
        fun selectSubtitleById(streamId: String): Boolean
    }

    private val active = AtomicReference<Handler?>(null)
    private var serverSocket: ServerSocket? = null
    private var acceptJob: Job? = null

    fun attach(handler: Handler) {
        active.set(handler)
    }

    fun detach(handler: Handler) {
        active.compareAndSet(handler, null)
    }

    fun start(): Int {
        if (tokenProvider().isBlank()) return -1
        if (serverSocket != null) return serverSocket!!.localPort
        val socket = ServerSocket(port, 8, InetAddress.getByName("0.0.0.0"))
        serverSocket = socket
        acceptJob = scope.launch(Dispatchers.IO) {
            while (isActive && !socket.isClosed) {
                val client = runCatching { socket.accept() }.getOrNull() ?: break
                launch(Dispatchers.IO) { handleClient(client) }
            }
        }
        return socket.localPort
    }

    fun stop() {
        acceptJob?.cancel()
        acceptJob = null
        runCatching { serverSocket?.close() }
        serverSocket = null
    }

    private fun handleClient(socket: Socket) {
        socket.use { s ->
            s.soTimeout = 3000
            val reader = BufferedReader(InputStreamReader(s.getInputStream(), Charsets.UTF_8))
            val requestLine = reader.readLine() ?: return
            val parts = requestLine.split(" ")
            if (parts.size < 2) return
            val method = parts[0]
            val path = parts[1].substringBefore('?')

            val headers = mutableMapOf<String, String>()
            while (true) {
                val line = reader.readLine() ?: break
                if (line.isEmpty()) break
                val idx = line.indexOf(':')
                if (idx > 0) {
                    headers[line.substring(0, idx).trim().lowercase()] = line.substring(idx + 1).trim()
                }
            }

            val expected = tokenProvider()
            val auth = headers["authorization"] ?: ""
            if (expected.isBlank() || !constantTimeEquals(auth, "Bearer $expected")) {
                writeResponse(s, 401, """{"error":"unauthorized"}""")
                return
            }

            val contentLen = headers["content-length"]?.toIntOrNull()?.coerceIn(0, 16384) ?: 0
            val body = if (contentLen > 0) {
                val buf = CharArray(contentLen)
                var read = 0
                while (read < contentLen) {
                    val n = reader.read(buf, read, contentLen - read)
                    if (n <= 0) break
                    read += n
                }
                String(buf, 0, read)
            } else {
                ""
            }

            val handler = active.get()
            if (method == "GET" && path == "/v1/state") {
                val json = buildStateJson(handler?.snapshot())
                writeResponse(s, 200, json)
                return
            }

            if (method != "POST") {
                writeResponse(s, 405, """{"error":"method not allowed"}""")
                return
            }
            if (handler == null) {
                writeResponse(s, 409, """{"error":"no active playback session"}""")
                return
            }

            val status = when (path) {
                "/v1/play" -> {
                    scope.launch { handler.submit(PlaybackIntent.Play) }
                    200
                }
                "/v1/pause" -> {
                    scope.launch { handler.submit(PlaybackIntent.Pause) }
                    200
                }
                "/v1/toggle" -> {
                    scope.launch { handler.submit(PlaybackIntent.Toggle) }
                    200
                }
                "/v1/next" -> {
                    scope.launch { handler.submit(PlaybackIntent.Next) }
                    200
                }
                "/v1/previous" -> {
                    scope.launch { handler.submit(PlaybackIntent.Previous) }
                    200
                }
                "/v1/seek" -> {
                    val obj = runCatching { Json.decodeFromString<JsonObject>(body) }.getOrNull()
                    val delta = obj?.get("delta_ms")?.jsonPrimitive?.longOrNull
                    val pos = obj?.get("position_ms")?.jsonPrimitive?.longOrNull
                    when {
                        delta != null -> {
                            scope.launch { handler.submit(PlaybackIntent.SeekBy(delta)) }
                            200
                        }
                        pos != null -> {
                            scope.launch { handler.submit(PlaybackIntent.SeekTo(pos)) }
                            200
                        }
                        else -> 400
                    }
                }
                "/v1/tracks" -> {
                    val obj = runCatching { Json.decodeFromString<JsonObject>(body) }.getOrNull()
                    val kind = obj?.get("kind")?.jsonPrimitive?.content ?: ""
                    val id = obj?.get("id")?.jsonPrimitive?.content ?: ""
                    when (kind) {
                        "audio" -> {
                            scope.launch { handler.selectAudioById(id) }
                            200
                        }
                        "subtitle" -> {
                            scope.launch { handler.selectSubtitleById(id) }
                            200
                        }
                        else -> 400
                    }
                }
                else -> 404
            }
            writeResponse(s, status, if (status == 200) """{"ok":true}""" else """{"error":"bad request"}""")
        }
    }

    private fun buildStateJson(state: PlaybackUiState?): String {
        if (state == null) {
            return """{"state":"idle"}"""
        }
        val tracks = state.descriptor?.tracks
        return buildJsonObject {
            put("title", state.title)
            put("state", if (state.isPlaying) "playing" else "paused")
            put("position_ms", state.positionMs)
            put("duration_ms", state.durationMs)
            put("audio_tracks", buildJsonArray {
                tracks?.audio?.forEach { a: AudioTrack ->
                    add(buildJsonObject {
                        put("id", a.streamId)
                        put("label", a.title)
                        put("language", a.language ?: "")
                        put("codec", a.codec ?: "")
                        put("selected", a.selected)
                    })
                }
            })
            put("subtitle_tracks", buildJsonArray {
                tracks?.subtitles?.forEach { s: SubtitleTrack ->
                    add(buildJsonObject {
                        put("id", s.streamId)
                        put("label", s.title)
                        put("language", s.language ?: "")
                        put("codec", s.codec ?: "")
                        put("selected", s.selected)
                    })
                }
            })
        }.toString()
    }

    private fun writeResponse(socket: Socket, code: Int, body: String) {
        val reason = when (code) {
            200 -> "OK"
            400 -> "Bad Request"
            401 -> "Unauthorized"
            404 -> "Not Found"
            405 -> "Method Not Allowed"
            409 -> "Conflict"
            else -> "Error"
        }
        val bytes = body.toByteArray(Charsets.UTF_8)
        val header = "HTTP/1.1 $code $reason\r\nContent-Type: application/json\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n"
        val out = socket.getOutputStream()
        out.write(header.toByteArray(Charsets.US_ASCII))
        out.write(bytes)
        out.flush()
    }

    private fun constantTimeEquals(a: String, b: String): Boolean {
        return MessageDigest.isEqual(a.toByteArray(Charsets.UTF_8), b.toByteArray(Charsets.UTF_8))
    }

    companion object {
        const val DEFAULT_PORT = 8910
    }
}
