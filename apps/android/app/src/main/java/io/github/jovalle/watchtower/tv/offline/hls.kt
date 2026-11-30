package io.github.jovalle.watchtower.tv.offline

import io.github.jovalle.watchtower.tv.api.ServerAddress
import java.io.File
import java.io.FileOutputStream
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl

/** Saves a complete, clear Plex HLS presentation with only relative local resource names. */
internal class OfflineHls(
    private val start: HttpUrl,
    private val playbackId: String,
    private val directory: File,
    private val readPlaylist: suspend (HttpUrl) -> String,
    private val saveResource: suspend (HttpUrl, File) -> Unit,
) {
    private val resources = linkedMapOf<HttpUrl, String>()
    private val prefix = listOf("api", "v1", "playback", playbackId, "hls")

    suspend fun save(expectedDurationMs: Long) {
        val lines = read(start)
        val streamTag = "#EXT-X-STREAM-INF:"
        val selected = lines.withIndex().filter { it.value.startsWith(streamTag) }
            .maxByOrNull { attribute(it.value, "BANDWIDTH")?.toLongOrNull() ?: 0 }
        if (selected == null) {
            saveMediaPlaylist(start, lines, OFFLINE_HLS_PLAYLIST, expectedDurationMs)
            return
        }

        val stream = lines.getOrNull(selected.index + 1)?.takeUnless { it.startsWith('#') } ?: throw invalidHls()
        val output = mutableListOf("#EXTM3U")
        output += lines.filter { it.startsWith("#EXT-X-VERSION:") || it == "#EXT-X-INDEPENDENT-SEGMENTS" }
        for (kind in listOf("AUDIO", "SUBTITLES", "VIDEO", "CLOSED-CAPTIONS")) {
            val group = attribute(selected.value, kind)?.takeUnless { it == "NONE" } ?: continue
            val matching = lines.filter { it.startsWith("#EXT-X-MEDIA:") && attribute(it, "TYPE") == kind && attribute(it, "GROUP-ID") == group }
            val rendition = matching.firstOrNull { attribute(it, "DEFAULT") == "YES" }
                ?: matching.firstOrNull() ?: throw invalidHls()
            val uri = attribute(rendition, "URI")
            if (uri == null) {
                if (kind == "SUBTITLES" || kind == "VIDEO") throw invalidHls()
                output += rendition
            } else {
                val url = resolve(start, uri)
                val name = "${kind.lowercase()}.m3u8"
                saveMediaPlaylist(url, read(url), name, expectedDurationMs.takeIf { kind != "SUBTITLES" })
                output += replaceUri(rendition, name)
            }
        }
        val url = resolve(start, stream)
        saveMediaPlaylist(url, read(url), "video.m3u8", expectedDurationMs)
        output += selected.value
        output += "video.m3u8"
        write(OFFLINE_HLS_PLAYLIST, output)
    }

    private suspend fun saveMediaPlaylist(url: HttpUrl, initial: List<String>, name: String, expectedDurationMs: Long?) {
        var lines = initial
        var previous = emptyList<HttpUrl>()
        var initialSequence: Long? = null
        var idlePolls = 0
        while (true) {
            val sequence = lines.firstOrNull { it.startsWith("#EXT-X-MEDIA-SEQUENCE:") }
                ?.substringAfter(':')?.toLongOrNull() ?: 0L
            if (initialSequence == null) initialSequence = sequence
            if (sequence != initialSequence) throw OfflineProblem("The converted video omitted earlier segments. Try downloading again.")
            val segments = lines.filterNot { it.startsWith('#') }.map { resolve(url, it) }
            if (segments.take(previous.size) != previous) throw OfflineProblem("The converted video changed while downloading. Try again.")
            val rewritten = lines.mapNotNull { line ->
                when {
                    !line.startsWith('#') -> resource(resolve(url, line))
                    line.startsWith("#EXT-X-MAP:") -> replaceUri(line, resource(resolve(url, attribute(line, "URI") ?: throw invalidHls())))
                    line.startsWith("#EXT-X-KEY:") && attribute(line, "METHOD") == "NONE" -> line
                    line.startsWith("#EXT-X-KEY:") || line.startsWith("#EXT-X-STREAM-INF:") || line.startsWith("#EXT-X-SKIP:") -> throw invalidHls()
                    line.startsWith("#EXT-X-PART:") || line.startsWith("#EXT-X-PRELOAD-HINT:") || line.startsWith("#EXT-X-RENDITION-REPORT:") ||
                        line.startsWith("#EXT-X-SERVER-CONTROL:") || line.startsWith("#EXT-X-PART-INF:") -> null
                    attribute(line, "URI") != null -> throw invalidHls()
                    else -> line
                }
            }
            if ("#EXT-X-ENDLIST" in lines) {
                val durations = lines.filter { it.startsWith("#EXTINF:") }
                    .map { it.substringAfter(':').substringBefore(',').toDoubleOrNull() ?: throw invalidHls() }
                if (segments.isEmpty() || durations.size != segments.size || durations.any { !it.isFinite() || it <= 0 }) throw invalidHls()
                if (expectedDurationMs != null && abs(durations.sum() * 1_000 - expectedDurationMs) > maxOf(2_000.0, expectedDurationMs * 0.02)) {
                    throw OfflineProblem("The converted video is incomplete. Try downloading again.")
                }
                write(name, rewritten)
                return
            }
            idlePolls = if (segments.size > previous.size) 0 else idlePolls + 1
            if (idlePolls >= 30) throw OfflineProblem("Watchtower timed out waiting for the converted video. Try again.")
            previous = segments
            delay(2_000)
            lines = read(url)
        }
    }

    private suspend fun resource(url: HttpUrl): String {
        resources[url]?.let { return it }
        if (resources.size >= 30_000) throw invalidHls()
        val name = "segment${resources.size}.bin"
        saveResource(url, directory.resolve(name))
        resources[url] = name
        return name
    }

    private suspend fun read(url: HttpUrl): List<String> = readPlaylist(url).lineSequence()
        .map(String::trim).filter(String::isNotEmpty).toList()
        .takeIf { it.firstOrNull() == "#EXTM3U" } ?: throw invalidHls()

    private suspend fun write(name: String, lines: List<String>) = withContext(Dispatchers.IO) {
        FileOutputStream(directory.resolve(name)).use { stream ->
            stream.write(lines.joinToString("\n", postfix = "\n").encodeToByteArray())
            stream.fd.sync()
        }
    }

    private fun resolve(parent: HttpUrl, value: String): HttpUrl {
        val url = parent.resolve(value) ?: throw invalidHls()
        val path = url.pathSegments
        if (!ServerAddress.sameOrigin(parent, url) || path.take(prefix.size + 2) != prefix + listOf("session", playbackId) ||
            path.size <= prefix.size + 2 || path.last().isEmpty()
        ) throw invalidHls()
        return url
    }

    private companion object {
        fun attribute(line: String, name: String): String? {
            if (!line.contains(':')) return null
            return Regex("(?:^|,)$name=(?:\"([^\"]*)\"|([^,]*))").find(line.substringAfter(':'))
                ?.let { it.groups[1]?.value ?: it.groups[2]?.value }
        }

        fun replaceUri(line: String, file: String) = line.replace(Regex("(?<=[: ,])URI=\"[^\"]+\""), "URI=\"$file\"")

        fun invalidHls() = OfflineProblem("Watchtower returned an invalid converted video. Try again.")
    }
}

internal const val OFFLINE_HLS_MIME = "application/x-mpegURL"
internal const val OFFLINE_HLS_PLAYLIST = "index.m3u8"
internal class OfflineProblem(message: String) : java.io.IOException(message)
