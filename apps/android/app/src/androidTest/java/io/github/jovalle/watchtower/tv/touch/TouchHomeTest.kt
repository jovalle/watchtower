package io.github.jovalle.watchtower.tv.touch

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.unit.dp
import androidx.test.espresso.Espresso.closeSoftKeyboard
import androidx.test.platform.app.InstrumentationRegistry
import io.github.jovalle.watchtower.tv.WatchtowerApp
import io.github.jovalle.watchtower.tv.api.AccountInfo
import io.github.jovalle.watchtower.tv.api.MeFeatures
import io.github.jovalle.watchtower.tv.api.MeResponse
import io.github.jovalle.watchtower.tv.api.MediaSummary
import io.github.jovalle.watchtower.tv.api.ProfileSummary
import io.github.jovalle.watchtower.tv.api.ServerInfo
import io.github.jovalle.watchtower.tv.api.SessionSnapshot
import io.github.jovalle.watchtower.tv.auth.AuthState
import io.github.jovalle.watchtower.tv.fixtures.TvServer
import io.github.jovalle.watchtower.tv.offline.OfflineDownload
import io.github.jovalle.watchtower.tv.offline.OfflineSeason
import io.github.jovalle.watchtower.tv.offline.OfflineStatus
import io.github.jovalle.watchtower.tv.offline.OfflineTitle
import io.github.jovalle.watchtower.tv.rooms.ActiveRoomSummary
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import kotlinx.serialization.json.Json
import org.junit.Rule
import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue

class TouchHomeTest {
    @get:Rule val compose = createComposeRule()

    @Test fun seasonDownloadSelectsQualityAndOnlyQueuesMissingEpisodes() {
        val season = OfflineSeason("season", "Fixture Show", "Season 1")
        val episodes = (1..3).map { number ->
            MediaSummary("episode$number", "episode", "Episode $number", null, null, null, null,
                30_000, null, 0, null, null, null, season.showTitle, 1, number, season.ratingKey, null, null)
        }
        val existing = mapOf(
            "episode1" to OfflineDownload(OfflineTitle("episode1", "Episode 1"), null, OfflineStatus.Ready),
            "episode2" to OfflineDownload(OfflineTitle("episode2", "Episode 2"), null, OfflineStatus.Queued),
        )
        var request: Pair<List<OfflineTitle>, String>? = null
        compose.setContent {
            TouchSeasonDownloadAction(season, episodes, existing, onStart = { titles, quality -> request = titles to quality }, onView = {})
        }
        compose.onNodeWithText("1 of 3 saved").assertIsDisplayed()
        compose.onNodeWithText("Download Remaining Episodes").performClick()
        compose.onNodeWithText("Original").performClick()
        compose.onNodeWithText("720p (2 Mbps)").performClick()
        compose.onNodeWithText("Start Download").performClick()
        compose.runOnIdle {
            assertEquals(listOf(OfflineTitle("episode3", "Episode 3", season.showTitle, season = season, episodeNumber = 3)) to "720p-2", request)
        }
    }

    @Test fun homeAdvancesItsHeroAndShowsTheNextPlexEpisode() = withCatalog {
        waitForText("1 / 2")
        compose.mainClock.advanceTimeBy(7_500)
        waitForText("2 / 2", timeout = 12_000)
        compose.onNodeWithContentDescription("Pause Slideshow").performClick()
        compose.onNodeWithContentDescription("Play Slideshow").assertHasClickAction()
        compose.onAllNodes(hasScrollToIndexAction())[0].performScrollToIndex(1)
        compose.onNodeWithText("Continue Watching").assertExists()
        compose.onNodeWithText("Next Episode").assertExists()
    }

    @Test fun blankSearchAndProfileSettingsAreReachable() = withCatalog {
        waitForText("1 / 2")
        compose.onNodeWithText("Search").performClick()
        waitForText("Trending Series")
        compose.onNodeWithText("Fixture Series").assertHasClickAction()
        compose.onNodeWithContentDescription("Settings").performClick()
        waitForText("Change Profile Picture")
        compose.onNodeWithText("Switch Plex Home Profile").assertHasClickAction()
        compose.onNodeWithText("Change Profile Picture").performClick()
        waitForText("Use Plex Profile Picture")
        compose.onNodeWithText("Black Cat").performClick()
        waitForText("Black Cat", selected = true)
    }

    @Test fun phoneSetupValidatesTheAddressAndFindsAPairingServer() {
        TvServer().use { fixture ->
            compose.setContent {
                TouchApp(fixture.graph, AuthState.NeedsServer("https://watchtower.test/link", null))
            }
            compose.onNodeWithText("Continue").performClick()
            waitForText("Enter only the server address, without a path.")
            val address = compose.onNode(hasSetTextAction())
            address.performTextReplacement(fixture.session.baseUrl.toString())
            address.performImeAction()
            compose.waitUntil(5_000) { fixture.graph.session.state.value is AuthState.ReadyToPair }
        }
    }

    @Test fun backingOutOfSettingsRestoresTheSearchTab() = withCatalog {
        compose.onNodeWithText("Search").performClick()
        waitForText("Trending Series")
        compose.onNodeWithContentDescription("Settings").performClick()
        waitForText("Change Profile Picture")
        compose.onNodeWithContentDescription("Back").performClick()
        compose.onNode(hasText("Search") and SemanticsMatcher.keyIsDefined(SemanticsProperties.Selected)).assertIsSelected()
    }

    @Test fun clearingSearchReturnsToBrowse() = withCatalog {
        compose.onNodeWithText("Search").performClick()
        compose.onNode(hasSetTextAction()).performTextInput("featured")
        waitForText("Search Result")
        compose.onNodeWithContentDescription("Clear Search").performClick()
        waitForText("Trending Series")
        compose.onNodeWithText("Search Result").assertDoesNotExist()
    }

    @Test fun watchlistActionUpdatesTheTitleAndSavedTitles() = withCatalog {
        waitForText("Featured One")
        compose.onAllNodes(hasText("Details"))[0].performClick()
        compose.waitUntil(5_000) {
            compose.onAllNodes(androidx.compose.ui.test.hasContentDescription("Add to Watchlist")).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithContentDescription("Add to Watchlist").performClick()
        compose.waitUntil(5_000) {
            compose.onAllNodes(androidx.compose.ui.test.hasContentDescription("Remove from Watchlist")).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithContentDescription("Back").performClick()
        compose.onNodeWithText("Library").performClick()
        compose.onNodeWithText("Watchlist").performClick()
        waitForText("Featured One")
    }

    @Test fun watchedStatusCanBeChangedInBothDirections() = withCatalog {
        waitForText("Featured One")
        compose.onAllNodes(hasText("Details"))[0].performClick()
        waitForText("More")
        compose.onNodeWithText("More").performClick()
        waitForText("Mark as Watched")
        compose.onNodeWithText("Mark as Watched").performClick()
        compose.onNodeWithText("More").performClick()
        waitForText("Mark as Unwatched")
        compose.onNodeWithText("Mark as Unwatched").performClick()
        compose.onNodeWithText("More").performClick()
        waitForText("Mark as Watched")
    }

    @Test fun aNewListOpensAfterSave() = withCatalog {
        compose.onNodeWithText("Library").performClick()
        compose.onNodeWithText("Lists").performClick()
        waitForText("Fixture List")
        compose.onNodeWithText("New List").performClick()
        compose.onNode(hasSetTextAction()).performTextInput("Weekend Movies")
        compose.onNode(hasText("Create List") and hasClickAction()).performClick()
        waitForText("Weekend Movies")
        waitForText("This list is empty")
    }

    @Test fun theLibraryLoadsTheNextPageAtTheEndOfTheGrid() = withCatalog {
        compose.onNodeWithText("Library").performClick()
        waitForText("First Library Title")
        waitForText("Second Library Title")
        compose.onNodeWithText("All Titles").assertIsDisplayed()
    }

    @Test fun activityShowsStreamDiagnosticsAndLibraryHoldsSavedTitles() = withCatalog {
        compose.onNodeWithText("Activity").performClick()
        waitForText("Fixture Stream")
        compose.onNodeWithText("All Streams").assertDoesNotExist()
        compose.onNodeWithText("Fixture Stream").performClick()
        compose.onNodeWithText("HEVC → H264 · 2160p → 1080p · Transcoding").assertIsDisplayed()
        compose.onNodeWithText("4.2 Mbps").assertIsDisplayed()
        compose.onNodeWithText("Fixture Stream").performClick()
        waitForText("Fixture Notification")
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Request Updates"))
        waitForText("Fixture Request")
        compose.onNodeWithText("Fixture Request").performScrollTo().assertIsDisplayed().performClick()
        waitForText("Request processing")
        compose.onNodeWithContentDescription("Close").performClick()
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Load More"))
        compose.onNodeWithText("Load More").performClick()
        waitForText("Fixture Older Request")
        compose.onNodeWithText("Library").performClick()
        compose.onNodeWithText("Watchlist").performClick()
        waitForText("Your watchlist is empty")
        compose.onNodeWithText("Lists").performClick()
        waitForText("Fixture List")
    }

    @Test fun activityOpensFilteredIssuesAndUsesTheIssuesApiForFollowUp() = withCatalog {
        compose.onNodeWithText("Activity").performClick()
        compose.waitUntil(5_000) { compose.onAllNodes(hasScrollToIndexAction()).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Issues"))
        waitForText("Issues")
        compose.onNodeWithText("Issues").performClick()
        waitForText("Fixture Issue")
        compose.onNodeWithText("Load More").performClick()
        waitForText("Older Fixture Issue")
        compose.onNodeWithText("Resolved").performClick()
        waitForText("No resolved issues")
        compose.onNodeWithText("Open").performClick()
        waitForText("Fixture Issue")
        compose.onNodeWithText("Fixture Issue").performClick()
        waitForText("Checking the source file.")
        compose.onNode(hasSetTextAction()).performScrollTo().performTextInput("The video still stutters.")
        closeSoftKeyboard()
        compose.onNodeWithText("Post Comment").performScrollTo().assertIsDisplayed().performClick()
        waitForText("Fixture User")
        compose.onNodeWithText("The video still stutters.").assertExists()
        compose.onNodeWithText("Resolve Issue").performScrollTo().assertIsDisplayed().performClick()
        waitForText("Reopen Issue")
        compose.onNodeWithContentDescription("Close Issue Details").performClick()
        waitForText("No open issues")
        compose.onNodeWithText("Resolved").performClick()
        waitForText("Fixture Issue")
        compose.onNodeWithText("Fixture Issue").performClick()
        waitForText("Reopen Issue")
        compose.onNodeWithText("Reopen Issue").performScrollTo().assertIsDisplayed().performClick()
        waitForText("Resolve Issue")
        compose.onNodeWithContentDescription("Close Issue Details").performClick()
        waitForText("No resolved issues")
        compose.onNodeWithContentDescription("Back").performClick()
        waitForText("Fixture Notification")
    }

    @Test fun ownerCanSwitchBetweenTheirStreamsAndAllStreams() = withCatalog(canViewAllStreams = true) {
        compose.onNodeWithText("Activity").performClick()
        waitForText("Fixture Stream")
        waitForText("My Streams")
        compose.onNodeWithText("Other Stream").assertDoesNotExist()
        compose.onNodeWithText("All Streams").performClick()
        waitForText("Other Stream")
        compose.onNodeWithText("Other Viewer", substring = true).assertIsDisplayed()
        compose.onNodeWithText("My Streams").performClick()
        waitForText("Fixture Stream")
        compose.onNodeWithText("Other Stream").assertDoesNotExist()
    }

    @Test fun watchTogetherIsReachableFromNarrowActivity() = withCatalog(width = 320, roomsEnabled = true) {
        compose.onNodeWithText("Activity").performClick()
        waitForText("See All Rooms")
        compose.onNodeWithText("See All Rooms").performClick()
        compose.onNodeWithText("Join by Code").assertIsDisplayed()
        compose.onNodeWithContentDescription("Back").performClick()
        waitForText("Watch Together")
    }

    @Test fun invitationsLeadOpenRoomsAndLiveStreams() {
        val rooms = listOf(
            ActiveRoomSummary("open", "lobby", "1", "Open Showing", hostName = "Sam", memberCount = 1, joinSecret = "open-secret", createdAtMs = 0),
            ActiveRoomSummary("invite", "lobby", "2", "Invited Showing", hostName = "Lee", memberCount = 1, joinSecret = "invite-secret", invited = true, createdAtMs = 0),
        )
        var joined: Pair<String, String?>? = null
        withCatalog(activityRooms = rooms, onJoin = { secret, id -> joined = secret to id }) {
            waitForText("Fixture Stream")
            val inviteTop = compose.onNodeWithText("Invited Showing").fetchSemanticsNode().boundsInRoot.top
            val openTop = compose.onNodeWithText("Open Showing").fetchSemanticsNode().boundsInRoot.top
            val streamTop = compose.onNodeWithText("Live Streams").fetchSemanticsNode().boundsInRoot.top
            assertTrue(inviteTop < openTop && openTop < streamTop)
            compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Invited Showing"))
            compose.onAllNodes(hasText("Join") and hasClickAction())[0].assertIsDisplayed().performClick()
            compose.runOnIdle { assertEquals("invite-secret" to "invite", joined) }
        }
    }

    private fun waitForText(text: String, timeout: Long = 5_000, selected: Boolean = false) {
        compose.waitUntil(timeout) {
            runCatching {
                val node = compose.onNodeWithText(text)
                if (selected) node.assertContentDescriptionEquals("Selected")
                node.fetchSemanticsNode()
            }.isSuccess
        }
    }

    private fun withCatalog(
        activityRooms: List<ActiveRoomSummary>? = null,
        onJoin: (String, String?) -> Unit = { _, _ -> },
        width: Int = 390,
        roomsEnabled: Boolean = false,
        canViewAllStreams: Boolean = false,
        test: () -> Unit,
    ) {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as WatchtowerApp
        MockWebServer().use { server ->
            var saved = false
            var issueStatus = "open"
            var issueReply = ""
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    val body = when (request.url.encodedPath) {
                        "/api/v1/home" -> """{"hero":[${media("1", "Featured One")},${media("2", "Featured Two")}],"rows":[{"id":"continue","kind":"continue_watching","title":"Continue Watching","items":[${media("3", "Next Episode", "episode")}]}],"errors":[]}"""
                        "/api/v1/discover" -> """{"rows":[{"id":"trending","title":"Trending Now","items":[{"tmdbId":42,"type":"show","title":"Fixture Series"}]}]}"""
                        "/api/v1/search" -> """{"library":[${media("4", "Search Result")}],"external":[]}"""
                        "/api/v1/media/1" -> media("1", "Featured One").dropLast(1) +
                            ""","summary":"Fixture synopsis","tagline":null,"studio":null,"genres":[],"directors":[],"cast":[],
                            "audienceRating":null,"criticRating":null,"userRating":null,"originallyAvailableAt":null,"editionTitle":null,
                            "editions":[],"guids":{"imdb":null,"tmdb":null,"tvdb":null,"plex":"plex://movie/1"},"versions":[],
                            "markers":[],"onWatchlist":null,"playable":true}"""
                        "/api/v1/media/1/watchlist" -> """{"onWatchlist":$saved}"""
                        "/api/v1/media/1/watched" -> {
                            if (request.method !in setOf("PUT", "DELETE")) return MockResponse(code = 405)
                            return MockResponse(code = 204)
                        }
                        "/api/v1/watchlist" -> {
                            if (request.method == "PUT") {
                                val body = request.body?.utf8()?.let(Json::parseToJsonElement)
                                if (body != Json.parseToJsonElement("""{"ratingKey":"1","plexGuid":null}""")) {
                                    return MockResponse(code = 400)
                                }
                                saved = true
                                return MockResponse(code = 204)
                            }
                            val items = if (saved) """{"id":"fixture","ratingKey":"1","type":"movie","title":"Featured One","year":2026,"posterUrl":null,"external":null,"sources":["plex"],"plexGuid":null,"imdbId":null,"addedAtMs":null}""" else ""
                            """{"items":[$items],"counts":{"all":0,"plex":0,"trakt":0,"imdb":0},"errors":[]}"""
                        }
                        "/api/v1/libraries" -> """{"items":[{"sectionId":"1","type":"movie","title":"Fixture Movies"}]}"""
                        "/api/v1/libraries/1/filters" -> """{"genres":["Drama"],"years":[2026]}"""
                        "/api/v1/libraries/1/items" -> if (request.url.queryParameter("cursor") == "next") {
                            """{"items":[${media("6", "Second Library Title")}],"nextCursor":null,"totalCount":2}"""
                        } else """{"items":[${media("5", "First Library Title")}],"nextCursor":"next","totalCount":2}"""
                        "/api/v1/lists" -> if (request.method == "POST") {
                            """{"listId":"2","title":"Weekend Movies","canEdit":true,"canContribute":true}"""
                        } else """{"items":[{"listId":"1","title":"Fixture List"}]}"""
                        "/api/v1/lists/2" -> """{"listId":"2","title":"Weekend Movies","canEdit":true,"canContribute":true}"""
                        "/api/v1/streams" -> {
                            val mine = """{"id":"stream","title":"Fixture Stream","state":"buffering","videoDecision":"transcode","sourceVideoCodec":"hevc","videoCodec":"h264","sourceHeight":2160,"height":1080,"bandwidthKbps":4200}"""
                            val all = request.url.queryParameter("scope") == "all"
                            if (all && !canViewAllStreams) return MockResponse(code = 403)
                            val other = if (all) """,{"id":"other","title":"Other Stream","viewer":"Other Viewer"}""" else ""
                            """{"items":[$mine$other],"canViewAll":$canViewAllStreams}"""
                        }
                        "/api/v1/notifications" -> """{"items":[{"id":"notice","title":"Fixture Notification","state":"Available","createdAtMs":1764300000000,"read":false}],"unreadCount":1}"""
                        "/api/v1/issues" -> {
                            val filter = request.url.queryParameter("filter")
                            val page = request.url.queryParameter("page")
                            val entries = when {
                                filter == "all" && page == "2" -> issue("8", "Older Fixture Issue", "open")
                                filter == "all" || filter == issueStatus -> issue("7", "Fixture Issue", issueStatus)
                                else -> ""
                            }
                            val pages = if (filter == "all") 2 else 1
                            """{"items":[$entries],"page":$page,"pages":$pages,"totalResults":$pages}"""
                        }
                        "/api/v1/issues/7" -> {
                            if (request.method == "POST") {
                                val body = request.body?.utf8()?.let(Json::parseToJsonElement)
                                when (body) {
                                    Json.parseToJsonElement("""{"action":"resolved","message":null}""") -> issueStatus = "resolved"
                                    Json.parseToJsonElement("""{"action":"open","message":null}""") -> issueStatus = "open"
                                    Json.parseToJsonElement("""{"action":"comment","message":"The video still stutters."}""") ->
                                        issueReply = """,{"id":2,"author":"Fixture User","message":"The video still stutters.","createdAt":"2026-11-30"}"""
                                    else -> return MockResponse(code = 400)
                                }
                            }
                            issue("7", "Fixture Issue", issueStatus).dropLast(1) +
                                ""","comments":[{"id":1,"author":"Fixture Admin","message":"Checking the source file.","createdAt":"2026-11-30"}$issueReply]}"""
                        }
                        "/api/v1/requests" -> if (request.url.queryParameter("page") == "2") {
                            """{"items":[{"id":2,"type":"movie","tmdbId":43,"title":"Fixture Older Request","posterUrl":null,"ratingKey":null,"status":"Available","is4k":false,"createdAt":"2026-11-26T00:00:00Z"}],"page":2,"pages":2,"totalResults":2}"""
                        } else {
                            """{"items":[{"id":1,"type":"tv","tmdbId":42,"title":"Fixture Request","posterUrl":null,"ratingKey":null,"status":"Processing","is4k":false,"createdAt":"2026-11-27T00:00:00Z"}],"page":1,"pages":2,"totalResults":2}"""
                        }
                        "/api/v1/requests/availability" -> {
                            if (request.url.queryParameter("type") != "tv") return MockResponse(code = 400)
                            """{"status":"processing","status4k":"unknown","requests":[],"seasons":[],"canRequest":false}"""
                        }
                        "/api/v1/preferences" -> """{"autoSkipIntro":false,"autoPlayNextEpisode":true,"showContinueWatching":true,"showRecentlyAdded":true,"showTrending":true,"showCollections":true,"discoveryDisabled":false}"""
                        "/api/v1/profile" -> {
                            val selected = if (request.method == "PATCH") """"cat"""" else "null"
                            """{"avatarId":$selected,"plexThumbUrl":null,"presets":[{"id":"cat","label":"Black Cat","src":"/avatars/cat.png"}]}"""
                        }
                        else -> return MockResponse(code = 404)
                    }
                    return MockResponse.Builder().addHeader("Content-Type", "application/json").body(body).build()
                }
            }
            server.start()
            val session = SessionSnapshot(server.url("/"), "fixture", "touch-test", 1, Long.MAX_VALUE)
            val me = MeResponse("touch-test", 1, Long.MAX_VALUE, ServerInfo("test", "Fixture Server"),
                AccountInfo("1", "Fixture User"), ProfileSummary("1", "Fixture User", false, true, false),
                MeFeatures(profiles = true, requests = true, discovery = true, rooms = roomsEnabled))
            compose.setContent {
                Box(Modifier.width(width.dp).fillMaxHeight()) {
                    if (activityRooms == null) {
                        TouchApp(app.graph, AuthState.SignedIn(session, me))
                    } else {
                        TouchActivity(
                            app.graph.api, session, app.graph.imageLoader(session), roomsEnabled = true, currentRoom = null,
                            rooms = Result.success(activityRooms), roomBusy = false, roomError = null, requestsEnabled = true,
                            onRooms = {}, onJoinByCode = {}, onRoomsRetry = {}, onJoin = onJoin, onIssues = {}, onOpen = {}, onExternal = {},
                        )
                    }
                }
            }
            test()
        }
    }

    private fun media(id: String, title: String, type: String = "movie") = """
        {"ratingKey":"$id","type":"$type","title":"$title","year":2026,"posterUrl":null,"backdropUrl":null,"thumbUrl":null,
        "durationMs":400000,"viewOffsetMs":0,"viewCount":0,"leafCount":null,"viewedLeafCount":null,"contentRating":null,
        "showTitle":${if (type == "episode") """"Fixture Show"""" else "null"},"seasonNumber":null,"episodeNumber":null,"parentRatingKey":null,"grandparentRatingKey":null,"external":null}
    """.trimIndent()

    private fun issue(id: String, title: String, status: String) =
        """{"id":$id,"type":"movie","tmdbId":42,"title":"$title","posterUrl":null,"ratingKey":null,
            "status":"$status","issueType":1,"message":"Playback stutters.","createdAt":"2026-11-30"}""".trimIndent()
}
