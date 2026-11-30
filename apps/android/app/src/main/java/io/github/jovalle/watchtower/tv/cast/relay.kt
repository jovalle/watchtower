package io.github.jovalle.watchtower.tv.cast

import io.github.jovalle.watchtower.tv.api.SessionSnapshot
import java.io.Closeable
import java.io.IOException
import java.io.OutputStream
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.UUID
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import okhttp3.Call
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okio.buffer
import okio.sink

/** Serves a single negotiated playback to the receiver selected in the Cast SDK. */
internal class CastMediaRelay(
    private val client: OkHttpClient,
    private val snapshot: SessionSnapshot,
    playbackId: String,
    private val receiverAddress: InetAddress,
    media: String,
    sidecar: String?,
    bindAddress: InetAddress = addressFor(receiverAddress),
    private val isCurrentIdentity: () -> Boolean = { true },
) : Closeable {
    private val prefix = "/api/v1/playback/${playbackId.takeIf(SAFE_SEGMENT::matches) ?: error("Invalid playback ID.")}"
    private val mediaSource = snapshot.resolve(media).also {
        require(it.query == null && (it.encodedPath == "$prefix/hls/start.m3u8" ||
            it.encodedPath.removePrefix("$prefix/file/").matches(SAFE_SEGMENT))) { "Invalid Cast media resource." }
    }
    private val sidecarSource = sidecar?.let(snapshot::resolve)?.also {
        require(it.query == null && it.encodedPath.removePrefix("$prefix/subtitles/").matches(SAFE_SEGMENT)) {
            "Invalid Cast subtitle resource."
        }
    }
    private val token = UUID.randomUUID().toString()
    private val socket = ServerSocket(0, 12, bindAddress)
    private val origin = HttpUrl.Builder().scheme("http").host(requireNotNull(bindAddress.hostAddress))
        .port(socket.localPort).build().toString()
    private val workers = ThreadPoolExecutor(4, 4, 0, TimeUnit.SECONDS, ArrayBlockingQueue(8)) { task ->
        thread(start = false, isDaemon = true, name = "watchtower-cast-http", block = task::run)
    }
    private val connections = mutableSetOf<Socket>()
    private val calls = mutableSetOf<Call>()
    private val paths = mutableMapOf<String, HttpUrl>()
    private val urls = mutableMapOf<HttpUrl, String>()
    private val hlsSessionPath = "$prefix/hls/session/$playbackId/"

    val mediaUrl = register(mediaSource)
    val sidecarUrl = sidecarSource?.let(::register)

    init {
        thread(isDaemon = true, name = "watchtower-cast-relay") { accept() }
    }

    private fun accept() {
        while (!socket.isClosed) {
            val peer = try {
                socket.accept()
            } catch (_: IOException) {
                return
            }
            if (peer.inetAddress != receiverAddress) {
                peer.closeQuietly()
                continue
            }
            synchronized(this) {
                if (socket.isClosed) {
                    peer.closeQuietly()
                    return
                }
                connections += peer
                try {
                    workers.execute {
                        try {
                            peer.use(::serve)
                        } catch (_: IOException) {
                            // Disconnections and cancelled reads are normal during Cast seeking and stopping.
                        } finally {
                            synchronized(this) { connections -= peer }
                        }
                    }
                } catch (_: RejectedExecutionException) {
                    connections -= peer
                    peer.closeQuietly()
                }
            }
        }
    }

    private fun serve(peer: Socket) {
        peer.soTimeout = 5_000
        val input = peer.getInputStream().buffered()
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
        fun line(): String {
            val bytes = ByteArray(4096)
            for (index in bytes.indices) {
                if (System.nanoTime() > deadline) throw IOException("Cast request timed out.")
                when (val byte = input.read()) {
                    -1 -> throw IOException("Incomplete Cast request.")
                    10 -> return String(bytes, 0, index, Charsets.US_ASCII).removeSuffix("\r")
                    else -> bytes[index] = byte.toByte()
                }
            }
            throw IOException("Cast request header is too long.")
        }

        val parts = line().split(' ')
        if (parts.size != 3) return
        val (method, path, protocol) = parts
        if (protocol != "HTTP/1.1" && protocol != "HTTP/1.0") return
        var range: String? = null
        var headerCount = 0
        while (true) {
            val header = line()
            if (header.isEmpty()) break
            if (++headerCount > 40) return
            if (header.substringBefore(':').equals("Range", ignoreCase = true)) {
                if (range != null) return
                range = header.substringAfter(':').trim()
            }
        }
        val sink = peer.sink().buffer()
        sink.timeout().timeout(20, TimeUnit.SECONDS)
        val output = sink.outputStream()
        val source = synchronized(this) { paths[path] }
        when {
            source == null || !isCurrentIdentity() -> output.reply(404)
            method == "OPTIONS" -> output.reply(204)
            method != "GET" && method != "HEAD" -> output.reply(405)
            range != null && !RANGE.matches(range) -> output.reply(416)
            else -> sendMedia(source, output, range, head = method == "HEAD")
        }
        output.flush()
    }

    private fun sendMedia(source: HttpUrl, output: OutputStream, range: String?, head: Boolean) {
        val request = Request.Builder().url(source).apply {
            range?.let { header("Range", it) }
        }.build()
        val call = client.newCall(request)
        synchronized(this) {
            if (socket.isClosed || !isCurrentIdentity()) return
            calls += call
        }
        try {
            val response = try {
                call.execute()
            } catch (_: IOException) {
                return output.reply(502)
            }
            response.use {
                if (!it.isSuccessful) {
                    val contentRange = it.header("Content-Range")
                    if (it.code == 416 && contentRange != null) {
                        output.reply(416, mapOf("Content-Range" to contentRange))
                    } else output.reply(502)
                    return
                }

                val contentType = it.header("Content-Type").orEmpty()
                if (source.encodedPath.endsWith(".m3u8") || contentType.contains("mpegurl", ignoreCase = true)) {
                    val bytes = try {
                        val body = it.body.source()
                        if (body.request(MAX_PLAYLIST_BYTES + 1)) throw IOException("Cast playlist is too large.")
                        rewritePlaylist(body.readUtf8(), source).toByteArray()
                    } catch (_: IOException) {
                        return output.reply(502)
                    }
                    output.reply(200, mapOf("Content-Type" to "application/vnd.apple.mpegurl"), bytes, head)
                } else {
                    val headers = MEDIA_HEADERS.mapNotNull { name -> it.header(name)?.let { value -> name to value } }.toMap()
                    output.reply(it.code, headers, head = head, streamed = true)
                    if (!head) it.body.byteStream().copyTo(output, 64 * 1024)
                }
            }
        } finally {
            synchronized(this) { calls -= call }
        }
    }

    private fun rewritePlaylist(text: String, source: HttpUrl): String {
        if (!text.startsWith("#EXTM3U")) throw IOException("Invalid Cast playlist.")
        fun rewrite(uri: String): String {
            val url = snapshot.resolve(source.resolve(uri)?.toString() ?: throw IOException("Invalid Cast playlist URI."))
            val tail = url.encodedPath.removePrefix(hlsSessionPath)
            if (!url.encodedPath.startsWith(hlsSessionPath) ||
                !tail.split('/').all(SAFE_SEGMENT::matches) ||
                tail.substringAfterLast('/') in setOf("stop", "ping") || url.username.isNotEmpty() || url.password.isNotEmpty()
            ) throw IOException("Blocked a resource outside this Cast playlist.")
            return register(url)
        }
        return text.lineSequence().joinToString("\n") { line ->
            val entry = line.trim()
            when {
                entry.isEmpty() -> ""
                entry.startsWith('#') -> URI_ATTRIBUTE.replace(entry) { match -> "URI=\"${rewrite(match.groupValues[1])}\"" }
                else -> rewrite(entry)
            }
        }
    }

    @Synchronized
    private fun register(source: HttpUrl): String = urls.getOrPut(source) {
        if (urls.size >= MAX_RESOURCES) throw IOException("Cast playlist contains too many resources.")
        val extension = when (source) {
            mediaSource -> if (source.encodedPath.endsWith(".m3u8")) ".m3u8" else ".mp4"
            sidecarSource -> ".vtt"
            else -> source.encodedPath.substringAfterLast('.').takeIf { it in HLS_EXTENSIONS }?.let { ".$it" }.orEmpty()
        }
        val path = "/$token/${urls.size}$extension"
        paths[path] = source
        origin.trimEnd('/') + path
    }

    @Synchronized
    override fun close() {
        socket.closeQuietly()
        calls.forEach(Call::cancel)
        connections.forEach(Closeable::closeQuietly)
        workers.shutdownNow()
        paths.clear()
        urls.clear()
    }

    private companion object {
        val SAFE_SEGMENT = Regex("[A-Za-z0-9_-]+(?:\\.[A-Za-z0-9_-]+)*")
        val URI_ATTRIBUTE = Regex("""\bURI="([^"]+)"""")
        val RANGE = Regex("bytes=(?:[0-9]{1,19}-[0-9]{0,19}|-[0-9]{1,19})")
        val MEDIA_HEADERS = listOf("Content-Type", "Content-Length", "Content-Range", "Accept-Ranges")
        val HLS_EXTENSIONS = setOf("m3u8", "ts", "m4s", "mp4", "aac", "vtt")
        const val MAX_RESOURCES = 25_000
        const val MAX_PLAYLIST_BYTES = 2L * 1024 * 1024

        fun addressFor(receiver: InetAddress): InetAddress {
            val privateV6 = receiver.address.size == 16 && (receiver.address[0].toInt() and 0xfe) == 0xfc
            if (!receiver.isSiteLocalAddress && !privateV6) throw IOException("The Cast device must be on the local network.")
            return DatagramSocket().use {
                it.connect(receiver, 9)
                it.localAddress.takeUnless { address -> address.isAnyLocalAddress || address.isLoopbackAddress || address.isLinkLocalAddress }
                    ?: throw IOException("The Cast device is unreachable from this phone.")
            }
        }
    }
}

private fun Closeable.closeQuietly() {
    try {
        close()
    } catch (_: IOException) {
        // The connection may already have been closed by the peer.
    }
}

private fun OutputStream.reply(
    code: Int,
    headers: Map<String, String> = emptyMap(),
    body: ByteArray = ByteArray(0),
    head: Boolean = false,
    streamed: Boolean = false,
) {
    val reason = when (code) {
        200 -> "OK"
        204 -> "No Content"
        206 -> "Partial Content"
        404 -> "Not Found"
        405 -> "Method Not Allowed"
        416 -> "Range Not Satisfiable"
        else -> "Bad Gateway"
    }
    val response = buildString {
        append("HTTP/1.1 $code $reason\r\n")
        append("Connection: close\r\nCache-Control: no-store\r\nAccess-Control-Allow-Origin: *\r\n")
        append("Access-Control-Allow-Methods: GET, HEAD, OPTIONS\r\nAccess-Control-Allow-Headers: Range\r\n")
        append("Access-Control-Expose-Headers: Content-Length, Content-Range, Accept-Ranges\r\n")
        append("Access-Control-Allow-Private-Network: true\r\n")
        headers.forEach { (name, value) -> append("$name: $value\r\n") }
        if (!streamed && code != 204) append("Content-Length: ${body.size}\r\n")
        append("\r\n")
    }
    write(response.toByteArray(Charsets.US_ASCII))
    if (!head) write(body)
}
