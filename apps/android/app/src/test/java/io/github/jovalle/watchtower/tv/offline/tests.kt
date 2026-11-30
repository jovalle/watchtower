package io.github.jovalle.watchtower.tv.offline

import io.github.jovalle.watchtower.tv.api.IDENTITY_VERSION_HEADER
import io.github.jovalle.watchtower.tv.api.HttpClients
import io.github.jovalle.watchtower.tv.api.MeResponse
import io.github.jovalle.watchtower.tv.api.PlaybackDescriptor
import io.github.jovalle.watchtower.tv.api.PlaybackRequest
import io.github.jovalle.watchtower.tv.api.SessionSnapshot
import io.github.jovalle.watchtower.tv.api.WatchtowerApi
import io.github.jovalle.watchtower.tv.api.WatchtowerJson
import io.github.jovalle.watchtower.tv.auth.AuthState
import java.io.File
import java.util.Base64
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class OfflineDownloadsTest {
    @get:Rule val folder = TemporaryFolder()

    private val server = MockWebServer()
    private val http = HttpClients("android/test")
    private val title = OfflineTitle("5001", "Test Movie", "2021")
    private val capabilities = fixture<PlaybackRequest>("playback-request.json").capabilities
    private val me = fixture<MeResponse>("me.json")
    private val descriptorWithSubtitle = fixture<PlaybackDescriptor>("playback-descriptor-file.json").let {
        val part = it.delivery.parts.first()
        it.copy(startPositionMs = 0, durationMs = part.durationMs, delivery = it.delivery.copy(parts = listOf(part)))
    }
    private val descriptor = descriptorWithSubtitle.let {
        it.copy(tracks = it.tracks.copy(subtitleDelivery = "none", selectedSubtitleStreamId = null, sidecarUrl = null))
    }
    private lateinit var snapshot: SessionSnapshot
    private lateinit var auth: MutableStateFlow<AuthState>

    @Before fun setUp() {
        server.start()
        snapshot = SessionSnapshot(server.url("/"), "test_token", me.deviceSessionId, me.identityVersion, Long.MAX_VALUE)
        auth = MutableStateFlow(AuthState.SignedIn(snapshot, me))
    }

    @After fun tearDown() = server.close()

    @Test fun completedBookmarkSurvivesPlayerStopUntilSeekingBackIntoTheVideo() {
        val bookmark = OfflineBookmark()
        assertEquals(5_000L, bookmark.position(5_000))
        bookmark.reachedEnd()
        assertEquals(0L, bookmark.position(10_000))
        assertEquals(0L, bookmark.position(10_000))
        bookmark.seek(10_000, 10_000)
        assertEquals(0L, bookmark.position(10_000))
        bookmark.seek(0, 10_000)
        assertEquals(2_000L, bookmark.position(2_000))
    }

    @Test fun downloadsWithDeviceAuthorizationAndRestoresLocalPlaybackWithoutRequests() = runBlocking {
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        val downloads = downloads(scope)
        enqueueFile("original video")
        try {
            downloads.start(snapshot, title, "9001")
            val completed = downloads.await(OfflineStatus.Ready)
            val playback = requireNotNull(downloads.playback(title.ratingKey))
            assertEquals(14L, completed.bytesDownloaded)
            assertEquals("original video", playback.file.readText())
            downloads.savePosition(playback, 12_000)
            withTimeout(5_000) {
                while (downloads.playback(title.ratingKey)?.positionMs != 12_000L) delay(10)
            }

            val negotiation = server.takeRequest()
            assertEquals("/api/v1/playback", negotiation.url.encodedPath)
            val negotiationBody = WatchtowerJson.parseToJsonElement(negotiation.body!!.utf8()).jsonObject
            assertEquals("original", negotiationBody.getValue("quality").jsonPrimitive.content)
            assertEquals("9001", negotiationBody.getValue("mediaId").jsonPrimitive.content)
            assertEquals("false", negotiationBody.getValue("subtitlesOff").jsonPrimitive.content)
            val get = server.takeRequest()
            assertEquals("/api/v1/playback/${descriptor.playbackId}/file/9101", get.url.encodedPath)
            assertEquals("Bearer test_token", get.headers["Authorization"])
            assertEquals("1", get.headers[IDENTITY_VERSION_HEADER])
            val stop = server.takeRequest()
            assertEquals("/api/v1/playback/${descriptor.playbackId}/stop", stop.url.encodedPath)
            assertEquals("{\"positionMs\":null,\"durationMs\":null,\"sequence\":null}", stop.body!!.utf8())
        } finally {
            scope.cancel()
        }

        val restoredScope = CoroutineScope(coroutineContext + SupervisorJob())
        try {
            val restored = downloads(restoredScope)
            restored.await(OfflineStatus.Ready)
            val playback = requireNotNull(restored.playback(title.ratingKey))
            assertEquals("original video", playback.file.readText())
            assertNull(playback.subtitleFile)
            assertEquals(12_000L, playback.positionMs)
            assertEquals(3, server.requestCount)
        } finally {
            restoredScope.cancel()
        }
    }

    @Test fun rejectedPartialFileLeavesNoPlayableDataAndCanBeRetried() = runBlocking {
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        try {
            val downloads = downloads(scope)
            enqueueFile("partial", code = 206)
            downloads.start(snapshot, title)
            downloads.await(OfflineStatus.Failed)
            assertNull(downloads.playback(title.ratingKey))
            assertFalse(folder.root.walk().any { it.name == "media" || it.name == "partial" })

            enqueueFile("complete")
            downloads.retry(snapshot, title.ratingKey)
            downloads.await(OfflineStatus.Ready)
            assertEquals("complete", downloads.playback(title.ratingKey)?.file?.readText())
        } finally {
            scope.cancel()
        }
    }

    @Test fun malformedHlsNegotiationNeverRequestsAFile() = runBlocking {
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        try {
            val downloads = downloads(scope)
            server.enqueue(json(descriptor.copy(delivery = descriptor.delivery.copy(type = "hls", method = "transcode"))))
            server.enqueue(MockResponse.Builder().code(204).build())
            downloads.start(snapshot, title)
            val failed = downloads.await(OfflineStatus.Failed)
            assertTrue(failed.error.orEmpty().contains("invalid"))
            assertNull(downloads.playback(title.ratingKey))
            assertEquals(2, server.requestCount)
        } finally {
            scope.cancel()
        }
    }

    @Test fun archivesEveryPartOfAnOriginalDownload() = runBlocking {
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        try {
            val downloads = downloads(scope)
            val full = fixture<PlaybackDescriptor>("playback-descriptor-file.json").copy(startPositionMs = 0, tracks = descriptor.tracks)
            server.enqueue(json(full))
            server.enqueue(media("part one"))
            server.enqueue(media("part two"))
            server.enqueue(MockResponse.Builder().code(204).build())
            downloads.start(snapshot, title)
            downloads.await(OfflineStatus.Ready)
            val saved = requireNotNull(downloads.playback(title.ratingKey))
            assertEquals(listOf(0L, 3_600_000L), saved.parts.map { it.startMs })
            assertEquals(listOf("part one", "part two"), saved.parts.map { it.file.readText() })
            assertEquals(listOf("/api/v1/playback", full.delivery.parts[0].url, full.delivery.parts[1].url,
                "/api/v1/playback/${full.playbackId}/stop"), List(4) { takePath() })
        } finally {
            scope.cancel()
        }
    }

    @Test fun archivesConvertedHlsMasterAndSegmentsAsLocalFiles() = runBlocking {
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        try {
            val downloads = downloads(scope)
            val hls = hlsDescriptor()
            val prefix = "/api/v1/playback/${hls.playbackId}/hls"
            val stream = "$prefix/session/${hls.playbackId}"
            server.enqueue(json(hls))
            server.enqueue(playlist("#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=120000\n$stream/video.m3u8\n"))
            server.enqueue(playlist("#EXTM3U\n#EXT-X-TARGETDURATION:2\n#EXT-X-MAP:URI=\"$stream/initial.mp4\"\n#EXTINF:2,\n$stream/segment.m4s\n#EXT-X-ENDLIST\n"))
            server.enqueue(media("init"))
            server.enqueue(media("segment"))
            server.enqueue(MockResponse.Builder().code(204).build())
            downloads.start(snapshot, title, mediaId = "9001", quality = "720p-4")
            val completed = downloads.await(OfflineStatus.Ready)
            val saved = requireNotNull(downloads.playback(title.ratingKey)).parts.single()
            assertEquals("720p-4", completed.quality)
            assertEquals("application/x-mpegURL", saved.mimeType)
            val resources = saved.file.parentFile!!.listFiles().orEmpty()
            assertTrue(resources.any { it.readText() == "init" })
            assertTrue(resources.any { it.readText() == "segment" })
            assertTrue(resources.filter { it.extension == "m3u8" }.all { "/api/" !in it.readText() })
            assertEquals("720p-4", WatchtowerJson.parseToJsonElement(server.takeRequest().body!!.utf8()).jsonObject.getValue("quality").jsonPrimitive.content)
            assertEquals(listOf("$prefix/start.m3u8", "$stream/video.m3u8", "$stream/initial.mp4", "$stream/segment.m4s",
                "/api/v1/playback/${hls.playbackId}/stop"), List(5) { takePath() })
        } finally {
            scope.cancel()
        }
    }

    @Test fun rejectsHlsResourcesOutsideTheNegotiatedPlaybackSession() = runBlocking {
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        try {
            val downloads = downloads(scope)
            val hls = hlsDescriptor()
            server.enqueue(json(hls))
            server.enqueue(playlist("#EXTM3U\n#EXTINF:2,\n/api/v1/playback/incorrect/hls/session/incorrect/segment.ts\n#EXT-X-ENDLIST\n"))
            server.enqueue(MockResponse.Builder().code(204).build())
            downloads.start(snapshot, title)
            downloads.await(OfflineStatus.Failed)
            assertEquals(listOf("/api/v1/playback", "/api/v1/playback/${hls.playbackId}/hls/start.m3u8",
                "/api/v1/playback/${hls.playbackId}/stop"), List(3) { takePath() })
            assertNull(downloads.playback(title.ratingKey))
        } finally {
            scope.cancel()
        }
    }

    @Test fun waitsForHlsEndListAndDoesNotRefetchPreviouslySavedSegments() = runBlocking {
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        try {
            val downloads = downloads(scope)
            val hls = hlsDescriptor()
            val prefix = "/api/v1/playback/${hls.playbackId}/hls"
            val stream = "$prefix/session/${hls.playbackId}"
            val growing = "#EXTM3U\n#EXT-X-TARGETDURATION:1\n#EXTINF:1,\n$stream/first.ts\n"
            server.enqueue(json(hls))
            server.enqueue(playlist(growing))
            server.enqueue(media("first"))
            server.enqueue(playlist("$growing#EXTINF:1,\n$stream/second.ts\n#EXT-X-ENDLIST\n"))
            server.enqueue(media("second"))
            server.enqueue(MockResponse.Builder().code(204).build())
            downloads.start(snapshot, title)
            assertEquals(listOf("/api/v1/playback", "$prefix/start.m3u8", "$stream/first.ts"),
                withContext(Dispatchers.IO) { List(3) { takePath() } })
            assertNull(downloads.playback(title.ratingKey))
            downloads.await(OfflineStatus.Ready)
            assertEquals(listOf("$prefix/start.m3u8", "$stream/second.ts", "/api/v1/playback/${hls.playbackId}/stop"),
                List(3) { takePath() })
            assertTrue(requireNotNull(downloads.playback(title.ratingKey)).file.readText().contains("#EXT-X-ENDLIST"))
        } finally {
            scope.cancel()
        }
    }

    @Test fun opensAnIndependentHlsSessionForEachConvertedPart() = runBlocking {
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        try {
            val downloads = downloads(scope)
            val multipart = fixture<PlaybackDescriptor>("playback-descriptor-file.json").delivery.parts
                .mapIndexed { index, part -> part.copy(startMs = index * 2_000L, durationMs = 2_000L, url = null) }
            val base = hlsDescriptor().copy(durationMs = 4_000)
            val ids = listOf(base.playbackId, "second-converted-session")
            ids.forEachIndexed { index, id ->
                val prefix = "/api/v1/playback/$id/hls"
                val parts = multipart.map { part -> part.copy(url = "$prefix/start.m3u8".takeIf { index == part.index }) }
                server.enqueue(json(base.copy(playbackId = id, startPositionMs = parts[index].startMs,
                    media = base.media.copy(partId = parts[index].partId),
                    delivery = base.delivery.copy(activePartIndex = index, parts = parts))))
                server.enqueue(playlist("#EXTM3U\n#EXT-X-TARGETDURATION:2\n#EXTINF:2,\n$prefix/session/$id/segment.ts\n#EXT-X-ENDLIST\n"))
                server.enqueue(media("part $index"))
                server.enqueue(MockResponse.Builder().code(204).build())
            }
            downloads.start(snapshot, title, quality = "720p-4")
            downloads.await(OfflineStatus.Ready)
            val saved = requireNotNull(downloads.playback(title.ratingKey))
            assertEquals(listOf(0L, 2_000L), saved.parts.map { it.startMs })
            assertEquals(listOf("part 0", "part 1"), saved.parts.map { it.file.resolveSibling("segment0.bin").readText() })
            val requests = List(8) { requireNotNull(server.takeRequest(3, TimeUnit.SECONDS)) }
            val second = WatchtowerJson.parseToJsonElement(requests[4].body!!.utf8()).jsonObject
            assertEquals("2000", second.getValue("startPositionMs").jsonPrimitive.content)
            assertEquals("9001", second.getValue("mediaId").jsonPrimitive.content)
            assertEquals("/api/v1/playback/${ids[1]}/stop", requests.last().url.encodedPath)
        } finally {
            scope.cancel()
        }
    }

    @Test fun seasonEnqueuesOtherEpisodesAndCancellationPersistsTheGroupAndQuality() = runBlocking {
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        try {
            val downloads = downloads(scope)
            val season = OfflineSeason("33", "The Show", "Season 1")
            val first = title.copy(season = season, episodeNumber = 1)
            val second = OfflineTitle("5002", "Second", season = season, episodeNumber = 2)
            server.enqueue(json(descriptor))
            server.enqueue(media("delayed", delayMs = 10_000))
            server.enqueue(MockResponse.Builder().code(204).build())
            downloads.startSeason(snapshot, listOf(first, second), quality = "720p-4")
            withTimeout(5_000) { downloads.items.first { rows -> rows.any { it.title == second && it.status == OfflineStatus.Queued } } }
            downloads.cancel(second.ratingKey)
            val canceled = withTimeout(5_000) {
                downloads.items.first { rows -> rows.any { it.title == second && it.status == OfflineStatus.Interrupted } }
                    .single { it.title == second }
            }
            assertEquals(season, canceled.title.season)
            assertEquals("720p-4", canceled.quality)
        } finally {
            scope.cancel()
        }
    }

    @Test fun queuedAndRetriedDownloadsReadSubtitleOffFromThePairedProfile() = runBlocking {
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        var off = true
        val profileReads = mutableListOf<Pair<String, String>>()
        val downloads = OfflineDownloads(folder.root, scope, WatchtowerApi(http), http, auth, { capabilities },
            subtitlesDisabled = { serverId, profileId ->
                profileReads += serverId to profileId
                off
            })
        val second = OfflineTitle("5002", "Second Episode")
        val secondDescriptor = descriptor.copy(media = descriptor.media.copy(ratingKey = second.ratingKey))
        fun subtitleOff() = WatchtowerJson.parseToJsonElement(
            requireNotNull(server.takeRequest(3, TimeUnit.SECONDS)).body!!.utf8(),
        ).jsonObject.getValue("subtitlesOff").jsonPrimitive.content

        try {
            server.enqueue(json(descriptor))
            server.enqueue(media("first clip", delayMs = 1_000))
            server.enqueue(MockResponse.Builder().code(204).build())
            enqueueFile("incomplete second clip", code = 206, selected = secondDescriptor)

            downloads.startSeason(snapshot, listOf(title, second), quality = "720p-4")
            assertEquals("true", withContext(Dispatchers.IO) { subtitleOff() })
            assertTrue(downloads.items.value.any { it.title == second && it.status == OfflineStatus.Queued })
            off = false
            withTimeout(5_000) { downloads.items.first { rows -> rows.any { it.title == second && it.status == OfflineStatus.Failed } } }
            assertEquals("/api/v1/playback/${descriptor.playbackId}/file/9101", takePath())
            assertEquals("/api/v1/playback/${descriptor.playbackId}/stop", takePath())
            assertEquals("false", subtitleOff())
            assertEquals("/api/v1/playback/${descriptor.playbackId}/file/9101", takePath())
            assertEquals("/api/v1/playback/${descriptor.playbackId}/stop", takePath())

            off = true
            enqueueFile("complete second clip", selected = secondDescriptor)
            downloads.retry(snapshot, second.ratingKey)
            withTimeout(5_000) { downloads.items.first { rows -> rows.any { it.title == second && it.status == OfflineStatus.Ready } } }
            assertEquals("true", subtitleOff())
            assertEquals(List(3) { me.server.machineId to me.profile.userId }, profileReads)
        } finally {
            scope.cancel()
        }
    }

    @Test fun cancellationDuringResponseRemovesPartialData() = runBlocking {
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        try {
            val downloads = downloads(scope)
            server.enqueue(json(descriptor))
            server.enqueue(MockResponse.Builder().addHeader("Content-Type", "video/mp4")
                .body("would be late").bodyDelay(15, TimeUnit.SECONDS).build())
            server.enqueue(MockResponse.Builder().code(204).build())
            downloads.start(snapshot, title)
            withContext(Dispatchers.IO) {
                assertNotNull(server.takeRequest(3, TimeUnit.SECONDS))
                assertNotNull(server.takeRequest(3, TimeUnit.SECONDS))
            }
            downloads.cancel(title.ratingKey)
            val result = withTimeout(5_000) {
                downloads.items.first { rows -> rows.any { it.status != OfflineStatus.Downloading } }.single()
            }
            assertEquals(OfflineStatus.Interrupted, result.status)
            assertNull(downloads.playback(title.ratingKey))
            assertFalse(folder.root.walk().any { it.name == "media" || it.name == "partial" })
        } finally {
            scope.cancel()
        }
    }

    @Test fun profileSwitchHidesFilesAndSwitchingBackRestoresThem() = runBlocking {
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        try {
            val downloads = downloads(scope)
            enqueueFile("profile original")
            downloads.start(snapshot, title)
            downloads.await(OfflineStatus.Ready)
            val playback = requireNotNull(downloads.playback(title.ratingKey))

            auth.value = AuthState.SignedIn(snapshot.copy(identityVersion = 2), me.copy(
                identityVersion = 2, profile = me.profile.copy(userId = "another-profile"),
            ))
            assertNull(downloads.playback(title.ratingKey))
            withTimeout(5_000) { downloads.items.first { it.isEmpty() } }
            downloads.savePosition(playback, 19_000)

            auth.value = AuthState.SignedIn(snapshot.copy(identityVersion = 3), me.copy(identityVersion = 3))
            downloads.await(OfflineStatus.Ready)
            assertEquals(0L, downloads.playback(title.ratingKey)?.positionMs)

            downloads.remove(title.ratingKey)
            withTimeout(5_000) { downloads.items.first { it.isEmpty() } }
            assertFalse(playback.file.exists())
        } finally {
            scope.cancel()
        }
    }

    @Test fun reopeningAfterAnInterruptedCommitDiscardsItsPartialFile() = runBlocking {
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        val playback = try {
            val downloads = downloads(scope)
            enqueueFile("interrupted asset")
            downloads.start(snapshot, title)
            downloads.await(OfflineStatus.Ready)
            requireNotNull(downloads.playback(title.ratingKey))
        } finally {
            scope.cancel()
        }
        // Recreate a force-stop between saving the in-progress record and completing the file.
        val metadata = playback.file.resolveSibling("record.json")
        metadata.writeText(metadata.readText().replace("\"status\":\"Ready\"", "\"status\":\"Downloading\""))
        val partial = playback.file.resolveSibling("partial")
        assertTrue(playback.file.renameTo(partial))

        val restoredScope = CoroutineScope(coroutineContext + SupervisorJob())
        try {
            val restored = downloads(restoredScope)
            restored.await(OfflineStatus.Interrupted)
            assertNull(restored.playback(title.ratingKey))
            assertFalse(partial.exists())
            assertEquals(3, server.requestCount)
        } finally {
            restoredScope.cancel()
        }
    }

    @Test fun signingOutDeletesThePairedDevicesFiles() = runBlocking {
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        try {
            val downloads = downloads(scope)
            enqueueFile("private asset")
            downloads.start(snapshot, title)
            downloads.await(OfflineStatus.Ready)
            val playback = requireNotNull(downloads.playback(title.ratingKey))
            auth.value = AuthState.ReadyToPair(snapshot.baseUrl, null, null)
            assertNull(downloads.playback(title.ratingKey))
            assertFalse(playback.file.exists())
        } finally {
            scope.cancel()
        }
    }

    @Test fun downloadsTheSelectedSubtitleAndRestoresItWithoutRequests() = runBlocking {
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        val captions = "WEBVTT\n\n00:00:00.000 --> 00:00:05.000\nThis is a caption.\n"
        val downloads = downloads(scope)
        try {
            enqueueFile("video with captions", selected = descriptorWithSubtitle, subtitle = MockResponse.Builder()
                .addHeader("Content-Type", "text/vtt; charset=utf-8").body(captions).build())
            downloads.start(snapshot, title)
            downloads.await(OfflineStatus.Ready)
            val paths = List(4) { server.takeRequest() }
            val subtitle = paths.single { it.url.encodedPath.endsWith("/subtitles/21") }
            assertEquals("/api/v1/playback/${descriptor.playbackId}/subtitles/21", subtitle.url.encodedPath)
            assertEquals("Bearer test_token", subtitle.headers["Authorization"])
            assertEquals("1", subtitle.headers[IDENTITY_VERSION_HEADER])
        } finally {
            scope.cancel()
        }

        val restoredScope = CoroutineScope(coroutineContext + SupervisorJob())
        try {
            val restored = downloads(restoredScope)
            restored.await(OfflineStatus.Ready)
            val playback = requireNotNull(restored.playback(title.ratingKey))
            assertEquals("text/vtt", playback.subtitleMimeType)
            val subtitleFile = requireNotNull(playback.subtitleFile)
            assertEquals(captions, subtitleFile.readText())
            assertEquals(4, server.requestCount)
            subtitleFile.writeText("WEBVTT\n")
            assertNull(restored.playback(title.ratingKey))
            assertTrue(restored.await(OfflineStatus.Failed).error.orEmpty().contains("incomplete"))
        } finally {
            restoredScope.cancel()
        }
    }

    @Test fun rejectsASubtitleUrlForADifferentPlaybackSession() = runBlocking {
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        try {
            val downloads = downloads(scope)
            val invalid = descriptorWithSubtitle.copy(tracks = descriptorWithSubtitle.tracks.copy(
                sidecarUrl = "/api/v1/playback/another-session/subtitles/21",
            ))
            server.enqueue(json(invalid))
            server.enqueue(MockResponse.Builder().code(204).build())
            downloads.start(snapshot, title)
            downloads.await(OfflineStatus.Failed)
            assertEquals("/api/v1/playback", server.takeRequest().url.encodedPath)
            assertEquals("/api/v1/playback/${descriptor.playbackId}/stop", server.takeRequest().url.encodedPath)
            assertNull(downloads.playback(title.ratingKey))
        } finally {
            scope.cancel()
        }
    }

    @Test fun invalidSubtitleRollsBackTheVideoToo() = runBlocking {
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        try {
            val downloads = downloads(scope)
            enqueueFile("video", selected = descriptorWithSubtitle, subtitle = MockResponse.Builder()
                .addHeader("Content-Type", "text/vtt").body("invalid caption data").build())
            downloads.start(snapshot, title)
            val failed = downloads.await(OfflineStatus.Failed)
            assertTrue(failed.error.orEmpty().contains("subtitle"))
            assertNull(downloads.playback(title.ratingKey))
            assertFalse(folder.root.walk().any { it.name in setOf("media", "partial", "subtitle", "subtitle.part") })
        } finally {
            scope.cancel()
        }
    }

    @Test fun initialDefinitiveUnpairedStateCleansUpOldPairings() = runBlocking {
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        val staleFile = folder.newFolder("previous-pairing").resolve("old-movie").apply { writeText("old download") }
        try {
            auth.value = AuthState.Starting
            val downloads = downloads(scope)
            assertNull(downloads.playback(title.ratingKey))
            assertTrue(staleFile.exists())
            auth.value = AuthState.ReadyToPair(snapshot.baseUrl, null, null)
            assertNull(downloads.playback(title.ratingKey))
            assertFalse(staleFile.exists())
        } finally {
            scope.cancel()
        }
    }

    @Test fun prefetchesEpisodeThumbnailAndRestoresItFromDisk() = runBlocking {
        val requests = CopyOnWriteArrayList<RecordedRequest>()
        serveArtwork {
            requests += it
            image()
        }
        val episode = title.copy(
            posterUrl = "/api/v1/images?src=poster",
            thumbUrl = "/api/v1/images?src=episode",
            season = OfflineSeason("33", "The Show", "Season 1"),
            episodeNumber = 1,
        )
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        try {
            val downloads = downloads(scope)
            downloads.start(snapshot, episode)
            downloads.await(OfflineStatus.Ready)
            // The Downloads page has not asked for artwork yet.
            withTimeout(5_000) {
                while (folder.root.walk().none { it.name == "artwork" && it.isFile }) delay(10)
            }
            val request = requests.single()
            assertEquals("episode", request.url.queryParameter("src"))
            assertEquals("Bearer test_token", request.headers["Authorization"])
            assertEquals("1", request.headers[IDENTITY_VERSION_HEADER])
        } finally {
            scope.cancel()
        }
        val restoredScope = CoroutineScope(coroutineContext + SupervisorJob())
        try {
            val restored = downloads(restoredScope)
            restored.await(OfflineStatus.Ready)
            assertTrue(requireNotNull(restored.artwork(episode.ratingKey)).readBytes().contentEquals(artworkBytes))
            assertEquals(1, requests.size)
        } finally {
            restoredScope.cancel()
        }
    }

    @Test fun legacyArtworkBackfillSharesARequestAndKeepsMediaPlayableWhenArtworkFails() = runBlocking {
        val working = AtomicBoolean(false)
        val requests = CopyOnWriteArrayList<RecordedRequest>()
        serveArtwork {
            requests += it
            if (working.get()) image(delayMs = 300)
            else MockResponse.Builder().addHeader("Content-Type", "text/html").body("not an image").build()
        }
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        val metadata = try {
            val downloads = downloads(scope)
            downloads.start(snapshot, title)
            downloads.await(OfflineStatus.Ready)
            requireNotNull(downloads.playback(title.ratingKey)).file.resolveSibling("record.json")
        } finally {
            scope.cancel()
        }
        metadata.writeText(WatchtowerJson.encodeToString(WatchtowerJson.decodeFromString<OfflineDownload>(metadata.readText()).let { stored ->
            stored.copy(title = title.copy(posterUrl = "/api/v1/images?src=legacy", thumbUrl = "https://unpaired.example/api/v1/images?src=wrong"))
        }))

        val restoredScope = CoroutineScope(coroutineContext + SupervisorJob())
        try {
            val restored = downloads(restoredScope)
            restored.await(OfflineStatus.Ready)
            assertNull(restored.artwork(title.ratingKey))
            assertNotNull(restored.playback(title.ratingKey))

            working.set(true)
            val artwork = coroutineScope {
                val first = async { restored.artwork(title.ratingKey) }
                val second = async { restored.artwork(title.ratingKey) }
                listOf(requireNotNull(first.await()), requireNotNull(second.await()))
            }
            assertEquals(artwork[0], artwork[1])
            assertTrue(artwork[0].readBytes().contentEquals(artworkBytes))
            assertEquals(listOf("legacy", "legacy"), requests.map { it.url.queryParameter("src") })
        } finally {
            restoredScope.cancel()
        }
    }

    @Test fun deletingADownloadCancelsArtworkWithoutRecreatingItsFolder() = runBlocking {
        val requests = CopyOnWriteArrayList<RecordedRequest>()
        serveArtwork {
            requests += it
            image(delayMs = 10_000)
        }
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        try {
            val downloads = downloads(scope)
            downloads.start(snapshot, title.copy(posterUrl = "/api/v1/images?src=slow"))
            downloads.await(OfflineStatus.Ready)
            val file = requireNotNull(downloads.playback(title.ratingKey)).file
            withTimeout(5_000) { while (requests.isEmpty()) delay(10) }
            assertTrue(downloads.activeTransfers.value > 0)

            coroutineScope {
                val pending = async { downloads.artwork(title.ratingKey) }
                downloads.remove(title.ratingKey)
                withTimeout(5_000) { downloads.items.first { it.isEmpty() } }
                assertNull(pending.await())
            }
            assertFalse(file.parentFile!!.exists())
            assertEquals(1, requests.size)
        } finally {
            scope.cancel()
        }
    }

    @Test fun oversizedThumbnailFallsBackToPoster() = runBlocking {
        val sources = CopyOnWriteArrayList<String>()
        serveArtwork { request ->
            val source = requireNotNull(request.url.queryParameter("src"))
            sources += source
            if (source == "oversized") MockResponse.Builder().addHeader("Content-Type", "image/png")
                .body(Buffer().write(ByteArray(4 * 1024 * 1024 + 1))).build()
            else image()
        }
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        try {
            val downloads = downloads(scope)
            downloads.start(snapshot, title.copy(
                posterUrl = "/api/v1/images?src=poster", thumbUrl = "/api/v1/images?src=oversized",
            ))
            downloads.await(OfflineStatus.Ready)
            assertTrue(requireNotNull(downloads.artwork(title.ratingKey)).readBytes().contentEquals(artworkBytes))
            assertEquals(listOf("oversized", "poster"), sources.toList())
        } finally {
            scope.cancel()
        }
    }

    @Test fun cachedArtworkStaysWithItsProfileAfterSwitching() = runBlocking {
        val requests = CopyOnWriteArrayList<RecordedRequest>()
        serveArtwork {
            requests += it
            image()
        }
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        val selection = title.copy(posterUrl = "/api/v1/images?src=cover")
        try {
            val downloads = downloads(scope)
            downloads.start(snapshot, selection)
            downloads.await(OfflineStatus.Ready)
            val first = requireNotNull(downloads.artwork(title.ratingKey))

            val next = snapshot.copy(identityVersion = 2)
            auth.value = AuthState.SignedIn(next, me.copy(identityVersion = 2, profile = me.profile.copy(userId = "another-profile")))
            assertNull(downloads.artwork(title.ratingKey))
            downloads.start(next, selection)
            downloads.await(OfflineStatus.Ready)
            val second = requireNotNull(downloads.artwork(title.ratingKey))
            assertTrue(first != second)
            assertTrue(first.isFile && second.isFile)
            assertEquals(listOf("1", "2"), requests.map { it.headers[IDENTITY_VERSION_HEADER] })
        } finally {
            scope.cancel()
        }
    }

    private val artworkBytes = Base64.getDecoder().decode(
        "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAIAAACQd1PeAAAADElEQVR4nGP4lScEAAPgAXs/ebVNAAAAAElFTkSuQmCC",
    )

    private fun serveArtwork(response: (RecordedRequest) -> MockResponse) {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when (request.url.encodedPath) {
                "/api/v1/playback" -> json(descriptor)
                "/api/v1/playback/${descriptor.playbackId}/file/9101" -> media("offline media")
                "/api/v1/playback/${descriptor.playbackId}/stop" -> MockResponse.Builder().code(204).build()
                "/api/v1/images" -> response(request)
                else -> MockResponse.Builder().code(404).build()
            }
        }
    }

    private fun image(delayMs: Long = 0) = MockResponse.Builder().addHeader("Content-Type", "image/png")
        .body(Buffer().write(artworkBytes)).bodyDelay(delayMs, TimeUnit.MILLISECONDS).build()

    private fun downloads(scope: CoroutineScope) = OfflineDownloads(folder.root, scope, WatchtowerApi(http), http, auth, { capabilities })

    private suspend fun OfflineDownloads.await(status: OfflineStatus): OfflineDownload = withTimeout(5_000) {
        items.first { rows -> rows.any { it.status == status } }.single()
    }

    private fun enqueueFile(body: String, code: Int = 200, selected: PlaybackDescriptor = descriptor, subtitle: MockResponse? = null) {
        server.enqueue(json(selected))
        server.enqueue(MockResponse.Builder().code(code).addHeader("Content-Type", "video/mp4").body(body).build())
        subtitle?.let(server::enqueue)
        server.enqueue(MockResponse.Builder().code(204).build())
    }

    private fun hlsDescriptor(): PlaybackDescriptor = descriptor.copy(
        durationMs = 2_000,
        delivery = descriptor.delivery.copy(
            type = "hls", method = "transcode", mimeType = "application/x-mpegURL",
            parts = listOf(descriptor.delivery.parts.first().copy(
                durationMs = 2_000,
                url = "/api/v1/playback/${descriptor.playbackId}/hls/start.m3u8",
            )),
        ),
    )

    private fun takePath() = requireNotNull(server.takeRequest(3, TimeUnit.SECONDS)).url.encodedPath

    private fun media(body: String, delayMs: Long = 0) = MockResponse.Builder().addHeader("Content-Type", "video/mp4")
        .body(body).bodyDelay(delayMs, TimeUnit.MILLISECONDS).build()

    private fun playlist(body: String) = MockResponse.Builder().addHeader("Content-Type", "application/vnd.apple.mpegurl").body(body).build()

    private inline fun <reified T> fixture(name: String): T = WatchtowerJson.decodeFromString(
        File(System.getProperty("watchtower.contracts") ?: "../../../contracts", "native/v1/$name").readText(),
    )

    private inline fun <reified T> json(value: T) = MockResponse.Builder()
        .addHeader("Content-Type", "application/json").body(WatchtowerJson.encodeToString(value)).build()
}
