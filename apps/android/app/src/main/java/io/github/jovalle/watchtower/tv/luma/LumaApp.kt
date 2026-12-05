package io.github.jovalle.watchtower.tv.luma

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.unit.dp
import io.github.jovalle.watchtower.tv.AppGraph
import io.github.jovalle.watchtower.tv.R
import io.github.jovalle.watchtower.tv.api.CollectionSummary
import io.github.jovalle.watchtower.tv.api.HomeResponse
import io.github.jovalle.watchtower.tv.api.LibrarySection
import io.github.jovalle.watchtower.tv.api.MediaSummary
import io.github.jovalle.watchtower.tv.api.NotificationItem
import io.github.jovalle.watchtower.tv.api.PlaylistSummary
import io.github.jovalle.watchtower.tv.api.WatchlistMutationRequest
import io.github.jovalle.watchtower.tv.auth.AuthState
import io.github.jovalle.watchtower.tv.luma.components.LumaBrandWordmark
import io.github.jovalle.watchtower.tv.luma.components.LumaCollapsedRailCapsule
import io.github.jovalle.watchtower.tv.luma.components.LumaExpandedSidebarOverlay
import io.github.jovalle.watchtower.tv.luma.components.LumaFloatingSheet
import io.github.jovalle.watchtower.tv.luma.components.LumaNavDestination
import io.github.jovalle.watchtower.tv.luma.components.LumaPillButton
import io.github.jovalle.watchtower.tv.luma.components.LumaSheetRow
import io.github.jovalle.watchtower.tv.luma.components.LumaSpinner
import io.github.jovalle.watchtower.tv.luma.components.LumaToastBanner
import io.github.jovalle.watchtower.tv.luma.screens.LumaCollectionDetailScreen
import io.github.jovalle.watchtower.tv.luma.screens.LumaDetailsScreen
import io.github.jovalle.watchtower.tv.luma.screens.LumaDiscoverScreen
import io.github.jovalle.watchtower.tv.luma.screens.LumaHomeScreen
import io.github.jovalle.watchtower.tv.luma.screens.LumaIssuesScreen
import io.github.jovalle.watchtower.tv.luma.screens.LumaLibraryScreen
import io.github.jovalle.watchtower.tv.luma.screens.LumaListsScreen
import io.github.jovalle.watchtower.tv.luma.screens.LumaNotificationsScreen
import io.github.jovalle.watchtower.tv.luma.screens.LumaPairingScreen
import io.github.jovalle.watchtower.tv.luma.screens.LumaPlayerScreen
import io.github.jovalle.watchtower.tv.luma.screens.LumaProfilePickerOverlay
import io.github.jovalle.watchtower.tv.luma.screens.LumaRequestsScreen
import io.github.jovalle.watchtower.tv.luma.screens.LumaSearchScreen
import io.github.jovalle.watchtower.tv.luma.screens.LumaServerSetupScreen
import io.github.jovalle.watchtower.tv.luma.screens.LumaSettingsScreen
import io.github.jovalle.watchtower.tv.luma.screens.LumaWatchTogetherScreen
import io.github.jovalle.watchtower.tv.luma.theme.LumaBrand
import io.github.jovalle.watchtower.tv.luma.theme.LumaColors
import io.github.jovalle.watchtower.tv.luma.theme.LumaTheme
import io.github.jovalle.watchtower.tv.navigation.PlayerRoute
import io.github.jovalle.watchtower.tv.platform.DeepLinkAction
import io.github.jovalle.watchtower.tv.platform.DeepLinkResolver
import io.github.jovalle.watchtower.tv.platform.DeepLinkResult
import io.github.jovalle.watchtower.tv.platform.RoomInvite
import io.github.jovalle.watchtower.tv.rooms.ActiveRoomSummary
import io.github.jovalle.watchtower.tv.rooms.CreateMedia
import io.github.jovalle.watchtower.tv.rooms.RoomProtocol
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import io.github.jovalle.watchtower.tv.touch.TouchApp

private sealed interface LumaRoute {
    data class Root(val destination: LumaNavDestination) : LumaRoute
    data class Details(val ratingKey: String?, val fallback: MediaSummary?) : LumaRoute
    data class Collection(val summary: CollectionSummary) : LumaRoute
    data class Player(val route: PlayerRoute) : LumaRoute
}

/**
 * Top-level Watchtower Android TV Application wearing Plex 2026.23.0 Luma + Next Player from scratch.
 */
@Composable
fun LumaApp(graph: AppGraph) {
    val authState by graph.session.state.collectAsState()

    LaunchedEffect(Unit) {
        graph.session.start()
    }

    if (!graph.isTelevision) {
        TouchApp(graph, authState)
        return
    }

    when (val auth = authState) {
        AuthState.Starting -> {
            LumaTheme {
                Box(
                    modifier = Modifier.fillMaxSize().background(LumaColors.Black),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        LumaBrandWordmark(height = 36.dp)
                        Spacer(Modifier.height(22.dp))
                        LumaSpinner()
                    }
                }
            }
        }

        is AuthState.NeedsServer -> {
            LumaTheme {
                LumaServerSetupScreen(
                    initialAddress = auth.lastAddress,
                    message = auth.message,
                    sessionManager = graph.session,
                )
            }
        }

        is AuthState.ReadyToPair -> {
            LumaTheme {
                LumaPairingScreen(
                    ready = auth,
                    sessionManager = graph.session,
                )
            }
        }

        is AuthState.SignedIn -> {
            LumaSignedInShell(graph = graph, signedIn = auth)
        }
    }
}

@Composable
private fun LumaSignedInShell(
    graph: AppGraph,
    signedIn: AuthState.SignedIn,
) {
    val scope = rememberCoroutineScope()
    val session = signedIn.session
    val me = signedIn.me
    val serverName = LumaBrand.displayServerName(me?.server?.name)
    val serverMachineId = me?.server?.machineId ?: session.baseUrl.host
    val profileUserId = me?.profile?.userId ?: "default"
    val imageLoader = remember(session) { graph.imageLoader(session) }

    // Local preferences (reactive AMOLED Black + Spoiler-Free toggles!)
    var localPrefs by remember(serverMachineId, profileUserId) {
        mutableStateOf(graph.localPlaybackPrefs.get(serverMachineId, profileUserId))
    }

    // Core server state
    var libraries by remember(session.identityVersion) { mutableStateOf<List<LibrarySection>>(emptyList()) }
    var home by remember(session.identityVersion) { mutableStateOf<HomeResponse?>(null) }
    var homeLoading by remember(session.identityVersion) { mutableStateOf(true) }
    var homeError by remember(session.identityVersion) { mutableStateOf<String?>(null) }
    var homeReloadTick by remember { mutableIntStateOf(0) }
    var activeRooms by remember(session.identityVersion) { mutableStateOf<List<ActiveRoomSummary>>(emptyList()) }
    var notifications by remember(session.identityVersion) { mutableStateOf<List<NotificationItem>>(emptyList()) }
    var unreadNotifications by remember(session.identityVersion) { mutableIntStateOf(0) }
    var notificationsLoading by remember { mutableStateOf(false) }

    // Navigation stack
    val backStack = remember(session.identityVersion) {
        mutableStateListOf<LumaRoute>(LumaRoute.Root(LumaNavDestination.Home))
    }
    val saveableStateHolder = rememberSaveableStateHolder()
    var sidebarExpanded by remember { mutableStateOf(false) }
    var profilePickerOpen by remember { mutableStateOf(false) }
    var quickActionItem by remember { mutableStateOf<MediaSummary?>(null) }
    var pendingPlaylist by remember { mutableStateOf<PlaylistSummary?>(null) }
    var toastMessage by remember { mutableStateOf<String?>(null) }
    var roomBusy by remember(session.identityVersion) { mutableStateOf(false) }
    var pendingRoomSwitch by remember(session.identityVersion) { mutableStateOf<(() -> Unit)?>(null) }

    fun showToast(msg: String) {
        toastMessage = msg
    }

    LaunchedEffect(toastMessage) {
        if (toastMessage != null) {
            delay(2600L)
            toastMessage = null
        }
    }

    fun refreshRooms() {
        if (me?.features?.rooms != true) return
        scope.launch {
            runCatching { graph.rooms.listActive() }.onSuccess { activeRooms = it }
        }
    }

    fun refreshNotifications() {
        scope.launch {
            notificationsLoading = true
            runCatching { graph.api.notifications(session) }
                .onSuccess { resp ->
                    notifications = resp.items
                    unreadNotifications = resp.unreadCount
                }
            notificationsLoading = false
        }
    }

    // Load Libraries, Home, Active Rooms, and Notifications (+ refresh /me for fresh Plex avatar & features)
    LaunchedEffect(session.identityVersion, homeReloadTick) {
        homeLoading = true
        homeError = null
        launch { runCatching { graph.session.refreshMe() } }
        launch { runCatching { graph.api.libraries(session) }.onSuccess { libraries = it.items } }
        launch {
            runCatching { graph.api.home(session) }
                .onSuccess { home = it }
                .onFailure { homeError = it.message ?: "Unable to reach $serverName." }
            homeLoading = false
        }
        launch { refreshRooms() }
        launch { refreshNotifications() }
    }

    fun showRoomLobby() {
        sidebarExpanded = false
        backStack.clear()
        backStack.add(LumaRoute.Root(LumaNavDestination.WatchTogether))
        graph.rooms.activeSession()?.let { room -> scope.launch { room.setInLobby(true) } }
        refreshRooms()
    }

    fun openPlayer(route: PlayerRoute) {
        backStack.add(LumaRoute.Player(route))
    }

    fun enterRoomPlayer(route: PlayerRoute, start: Boolean) {
        val active = graph.rooms.activeSession(route.roomId) ?: return
        scope.launch {
            if (!active.enterPlayback(start)) {
                showToast(active.state.value.message ?: "Unable to start Watch Together. Try again.")
                return@launch
            }
            if (graph.rooms.activeSession(route.roomId) !== active) return@launch
            sidebarExpanded = false
            backStack.clear()
            backStack.add(LumaRoute.Root(LumaNavDestination.WatchTogether))
            openPlayer(route)
        }
    }

    fun roomAction(action: suspend () -> Unit) {
        if (roomBusy) return
        roomBusy = true
        scope.launch {
            try {
                action()
            } finally {
                roomBusy = false
            }
        }
    }

    fun joinRoom(invite: String, targetRoomId: String?) {
        val active = graph.rooms.activeSession()
        val activeInvite = active?.state?.value?.invitation
        if (active != null && (targetRoomId == active.roomId || invite == activeInvite?.secret ||
                RoomProtocol.isRoomCode(invite) && RoomProtocol.normalizeRoomCode(invite) == activeInvite?.shortCode)) {
            if ((backStack.lastOrNull() as? LumaRoute.Player)?.route?.roomId != active.roomId) showRoomLobby()
            return
        }
        val accept: () -> Unit = {
            roomAction {
                runCatching { graph.rooms.join(invite) }.onSuccess { joined ->
                    val snapshot = joined.state.value.snapshot
                    if (snapshot != null && snapshot.phase !in setOf("lobby", "ended")) {
                        enterRoomPlayer(PlayerRoute(snapshot.media.ratingKey, snapshot.media.mediaId, roomId = snapshot.roomId), start = false)
                    } else {
                        showRoomLobby()
                    }
                }.onFailure { showToast(it.message ?: "Unable to join room.") }
            }
        }
        if (active == null) accept() else pendingRoomSwitch = accept
    }

    fun startWatchTogetherImmediately(ratingKey: String, title: String, positionMs: Long? = null) {
        val active = graph.rooms.activeSession()
        if (active?.state?.value?.snapshot?.media?.ratingKey == ratingKey) {
            showRoomLobby()
            return
        }
        val accept: () -> Unit = {
            roomAction {
                showToast("Starting Watch Together…")
                runCatching {
                    val media = graph.api.media(session, ratingKey)
                    val version = media.versions.firstOrNull() ?: error("No playable stream found")
                    val part = version.parts.firstOrNull() ?: error("No media part found")
                    graph.rooms.create(
                        media = CreateMedia(ratingKey = ratingKey, mediaId = version.mediaId, partId = part.partId),
                        startPositionMs = positionMs ?: media.viewOffsetMs ?: 0L,
                        autoAdvance = false,
                    )
                }.onSuccess {
                    showRoomLobby()
                    showToast("Watch Together Lobby Ready")
                }.onFailure { err ->
                    showToast(err.message ?: "Unable to start Watch Together for $title")
                }
            }
        }
        if (active == null) accept() else pendingRoomSwitch = accept
    }

    // Handle watchtower:// deep links (Watch Next & Watch Together join links)
    val pendingDeepLink by graph.deepLinks.collectAsState()
    LaunchedEffect(pendingDeepLink, me?.server?.machineId, roomBusy) {
        val uri = pendingDeepLink ?: return@LaunchedEffect
        val machineId = me?.server?.machineId ?: return@LaunchedEffect
        if (roomBusy) return@LaunchedEffect
        graph.consumeDeepLink(uri)
        if (RoomInvite.isLink(uri.toString())) {
            val invite = RoomInvite.resolve(uri.toString(), session.baseUrl)
            if (invite != null) joinRoom(invite, null)
            else showToast("This Watch Together invitation is invalid or belongs to a different server.")
        } else {
            when (val resolved = DeepLinkResolver.resolve(uri.toString(), machineId)) {
                is DeepLinkResult.Allowed -> {
                    if ((backStack.lastOrNull() as? LumaRoute.Player)?.route?.roomId != null) showRoomLobby()
                    when (resolved.link.action) {
                        DeepLinkAction.PLAY -> backStack.add(LumaRoute.Player(PlayerRoute(resolved.link.ratingKey)))
                        DeepLinkAction.DETAILS -> backStack.add(LumaRoute.Details(resolved.link.ratingKey, null))
                    }
                }
                is DeepLinkResult.Rejected -> showToast(resolved.message)
            }
        }
    }

    val currentRoute = backStack.lastOrNull() ?: LumaRoute.Root(LumaNavDestination.Home)
    val activeRootDest = (backStack.firstOrNull() as? LumaRoute.Root)?.destination ?: LumaNavDestination.Home
    val isPlayer = currentRoute is LumaRoute.Player
    val anyOverlayOpen = sidebarExpanded || quickActionItem != null || pendingRoomSwitch != null || profilePickerOpen

    // Back from a root screen returns Home or opens the sidebar; pressing Back again on Home exits cleanly
    BackHandler(enabled = !isPlayer && backStack.size == 1 && !anyOverlayOpen) {
        if (activeRootDest != LumaNavDestination.Home) {
            backStack.clear()
            backStack.add(LumaRoute.Root(LumaNavDestination.Home))
        } else {
            sidebarExpanded = true
        }
    }

    fun navigateRoot(dest: LumaNavDestination) {
        sidebarExpanded = false
        if (dest != LumaNavDestination.Playlists) pendingPlaylist = null
        backStack.clear()
        backStack.add(LumaRoute.Root(dest))
        if (dest == LumaNavDestination.WatchTogether) refreshRooms()
        if (dest == LumaNavDestination.Notifications) refreshNotifications()
        if (dest == LumaNavDestination.Home) homeReloadTick++
    }

    fun openMedia(summary: MediaSummary) {
        backStack.add(LumaRoute.Details(summary.ratingKey, summary))
    }

    LumaTheme(amoledBlack = localPrefs.amoledBlack) {
        Box(modifier = Modifier.fillMaxSize().background(LumaColors.Black)) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .focusProperties { canFocus = !anyOverlayOpen },
            ) {
                when (val route = currentRoute) {
                is LumaRoute.Player -> {
                    LumaPlayerScreen(
                        graph = graph,
                        route = route.route,
                        imageLoader = imageLoader,
                        onExit = {
                            if (backStack.size > 1) backStack.removeAt(backStack.lastIndex)
                            homeReloadTick++
                            refreshRooms()
                        },
                        onOpenItem = { next ->
                            if (backStack.isNotEmpty()) backStack[backStack.lastIndex] = LumaRoute.Player(next)
                        },
                        onReturnToLobby = route.route.roomId?.let { ::showRoomLobby },
                        onStartWatchTogether = if (me?.features?.rooms == true) ::startWatchTogetherImmediately else null,
                    )
                }

                is LumaRoute.Details -> {
                    LumaDetailsScreen(
                        ratingKey = route.ratingKey,
                        externalFallback = route.fallback,
                        serverName = serverName,
                        serverMachineId = serverMachineId,
                        profileUserId = profileUserId,
                        session = session,
                        api = graph.api,
                        localPrefs = graph.localPlaybackPrefs,
                        imageLoader = imageLoader,
                        roomsEnabled = me?.features?.rooms == true,
                        requestsEnabled = me?.features?.requests == true,
                        hideUnwatchedSpoilers = localPrefs.hideUnwatchedSpoilers,
                        onPlay = ::openPlayer,
                        onStartWatchTogether = { key, title ->
                            startWatchTogetherImmediately(key, title)
                        },
                        onOpenMedia = ::openMedia,
                        onToast = ::showToast,
                        onOpenSidebar = { sidebarExpanded = true },
                        onBack = {
                            if (backStack.size > 1) backStack.removeAt(backStack.lastIndex)
                        },
                        upNext = home?.rows?.firstOrNull { it.kind == "continue_watching" }?.items?.firstOrNull {
                            it.type == "episode" && it.grandparentRatingKey == route.ratingKey
                        },
                    )
                }

                is LumaRoute.Collection -> {
                    LumaCollectionDetailScreen(
                        collection = route.summary,
                        session = session,
                        api = graph.api,
                        imageLoader = imageLoader,
                        onOpenMedia = ::openMedia,
                        onPlay = ::openPlayer,
                        onBack = { if (backStack.size > 1) backStack.removeAt(backStack.lastIndex) },
                    )
                }

                is LumaRoute.Root -> {
                    val rootStateKey = when (val dest = route.destination) {
                        is LumaNavDestination.Library -> "library:${dest.sectionId}"
                        else -> dest::class.simpleName ?: dest.toString()
                    }
                    saveableStateHolder.SaveableStateProvider(key = rootStateKey) {
                    when (val dest = route.destination) {
                        LumaNavDestination.Home -> {
                            LumaHomeScreen(
                                home = home,
                                loading = homeLoading,
                                error = homeError,
                                serverName = serverName,
                                activeRooms = activeRooms,
                                imageLoader = imageLoader,
                                onRetry = { homeReloadTick++ },
                                onOpenMedia = ::openMedia,
                                onLongPressMedia = { quickActionItem = it },
                                onJoinRoom = { room -> joinRoom(room.joinSecret, room.roomId) },
                                onOpenSidebar = { sidebarExpanded = true },
                            )
                        }

                        is LumaNavDestination.Library -> {
                            LumaLibraryScreen(
                                sectionId = dest.sectionId,
                                sectionTitle = dest.title,
                                sectionType = dest.type,
                                serverName = serverName,
                                session = session,
                                api = graph.api,
                                imageLoader = imageLoader,
                                onOpenMedia = ::openMedia,
                                onLongPressMedia = { quickActionItem = it },
                                onOpenCollection = { col -> backStack.add(LumaRoute.Collection(col)) },
                                onOpenPlaylist = { pl ->
                                    pendingPlaylist = pl
                                    navigateRoot(LumaNavDestination.Playlists)
                                },
                                onOpenSidebar = { sidebarExpanded = true },
                            )
                        }

                        LumaNavDestination.Search -> {
                            LumaSearchScreen(
                                serverName = serverName,
                                serverMachineId = serverMachineId,
                                profileUserId = profileUserId,
                                session = session,
                                api = graph.api,
                                imageLoader = imageLoader,
                                onOpenMedia = ::openMedia,
                                onLongPressMedia = { quickActionItem = it },
                                onOpenSidebar = { sidebarExpanded = true },
                            )
                        }

                        LumaNavDestination.Discover -> {
                            LumaDiscoverScreen(
                                session = session,
                                api = graph.api,
                                imageLoader = imageLoader,
                                onOpenDiscoverItem = ::openMedia,
                                onOpenSidebar = { sidebarExpanded = true },
                            )
                        }

                        LumaNavDestination.MyLists -> {
                            LumaListsScreen(
                                initialTab = 0,
                                session = session,
                                api = graph.api,
                                imageLoader = imageLoader,
                                onOpenMedia = ::openMedia,
                                onPlay = ::openPlayer,
                                onToast = ::showToast,
                                onOpenSidebar = { sidebarExpanded = true },
                            )
                        }

                        LumaNavDestination.Playlists -> {
                            LumaListsScreen(
                                initialTab = 2,
                                initialPlaylist = pendingPlaylist,
                                session = session,
                                api = graph.api,
                                imageLoader = imageLoader,
                                onOpenMedia = ::openMedia,
                                onPlay = ::openPlayer,
                                onToast = ::showToast,
                                onOpenSidebar = { sidebarExpanded = true },
                            )
                        }

                        LumaNavDestination.WatchTogether -> {
                            LumaWatchTogetherScreen(
                                serverName = serverName,
                                session = session,
                                api = graph.api,
                                rooms = graph.rooms,
                                activeRooms = activeRooms,
                                imageLoader = imageLoader,
                                onRefreshRooms = ::refreshRooms,
                                onEnterPlayer = ::enterRoomPlayer,
                                onJoinRoom = ::joinRoom,
                                roomBusy = roomBusy,
                                onToast = ::showToast,
                                onOpenSidebar = { sidebarExpanded = true },
                            )
                        }

                        LumaNavDestination.Requests -> {
                            LumaRequestsScreen(
                                session = session,
                                api = graph.api,
                                imageLoader = imageLoader,
                                onOpenMedia = ::openMedia,
                                onToast = ::showToast,
                                onOpenSidebar = { sidebarExpanded = true },
                            )
                        }

                        LumaNavDestination.Issues -> {
                            LumaIssuesScreen(
                                session = session,
                                api = graph.api,
                                imageLoader = imageLoader,
                                onOpenMedia = ::openMedia,
                                onToast = ::showToast,
                                onOpenSidebar = { sidebarExpanded = true },
                            )
                        }

                        LumaNavDestination.Notifications -> {
                            LumaNotificationsScreen(
                                items = notifications,
                                loading = notificationsLoading,
                                imageLoader = imageLoader,
                                onMarkAllRead = {
                                    scope.launch {
                                        runCatching { graph.api.markNotificationsRead(session, "all") }
                                            .onSuccess { resp ->
                                                notifications = resp.items
                                                unreadNotifications = resp.unreadCount
                                                showToast("All Notifications Marked Read")
                                            }
                                    }
                                },
                                onOpenNotification = { notif ->
                                    if (notif.ratingKey != null) {
                                        backStack.add(LumaRoute.Details(notif.ratingKey, null))
                                    } else {
                                        navigateRoot(LumaNavDestination.Requests)
                                    }
                                },
                                onOpenSidebar = { sidebarExpanded = true },
                            )
                        }

                        LumaNavDestination.Settings -> {
                            LumaSettingsScreen(
                                me = me,
                                session = session,
                                api = graph.api,
                                localPrefs = localPrefs,
                                imageLoader = imageLoader,
                                navigationBlocked = anyOverlayOpen,
                                onUpdateLocalPrefs = { updated ->
                                    val current = graph.localPlaybackPrefs.get(serverMachineId, profileUserId)
                                    val merged = updated.copy(
                                        defaultQuality = if (updated.defaultQuality == localPrefs.defaultQuality) current.defaultQuality else updated.defaultQuality,
                                        maxBitrateKbps = if (updated.maxBitrateKbps == localPrefs.maxBitrateKbps) current.maxBitrateKbps else updated.maxBitrateKbps,
                                        matchFrameRate = if (updated.matchFrameRate == localPrefs.matchFrameRate) current.matchFrameRate else updated.matchFrameRate,
                                    )
                                    graph.localPlaybackPrefs.set(serverMachineId, profileUserId, merged)
                                    localPrefs = merged
                                },
                                onSwitchProfile = if (me?.features?.profiles == true) {
                                    { profilePickerOpen = true }
                                } else {
                                    null
                                },
                                onChangeServer = {
                                    scope.launch {
                                        graph.session.signOut()
                                        graph.session.changeServer()
                                    }
                                },
                                onSignOut = {
                                    scope.launch { graph.session.signOut() }
                                },
                                onToast = ::showToast,
                                onOpenSidebar = { sidebarExpanded = true },
                            )
                        }
                    }
                    }
                }
            }
            }

            // Exact Plex Floating Collapsed Left Rail Capsule (hidden during full-screen playback)
            if (!isPlayer && !sidebarExpanded) {
                LumaCollapsedRailCapsule(
                    me = me,
                    imageLoader = imageLoader,
                    activeDestination = activeRootDest,
                    unreadNotifications = unreadNotifications,
                    activeRoomsCount = activeRooms.size,
                    modifier = Modifier.align(Alignment.CenterStart),
                )
            }

            // Exact Plex Expanded Pure-Black Sidebar Drawer + Profile Sub-Panel
            if (!isPlayer) {
                LumaExpandedSidebarOverlay(
                    visible = sidebarExpanded,
                    me = me,
                    imageLoader = imageLoader,
                    libraries = libraries,
                    activeDestination = activeRootDest,
                    unreadNotifications = unreadNotifications,
                    activeRoomsCount = activeRooms.size,
                    discoveryEnabled = me?.features?.discovery != false,
                    requestsEnabled = me?.features?.requests == true,
                    roomsEnabled = me?.features?.rooms == true,
                    onSelect = ::navigateRoot,
                    onSwitchProfile = if (me?.features?.profiles == true) {
                        { profilePickerOpen = true }
                    } else {
                        null
                    },
                    onChangeServer = {
                        scope.launch {
                            graph.session.signOut()
                            graph.session.changeServer()
                        }
                    },
                    onSignOut = {
                        scope.launch { graph.session.signOut() }
                    },
                    onDismiss = { sidebarExpanded = false },
                    allowSystemBackExit = activeRootDest == LumaNavDestination.Home,
                )
            }

            // Global Poster Long-Press Quick Action Sheet (Plex `libraryLongPressAction` parity!)
            quickActionItem?.let { item ->
                LumaFloatingSheet(
                    title = item.title,
                    subtitle = item.year?.toString(),
                    onDismiss = { quickActionItem = null },
                ) {
                    if (item.ratingKey != null) {
                        LumaSheetRow(
                            label = if ((item.viewOffsetMs ?: 0L) > 0L) "Resume Playback" else "Play Now",
                            iconRes = R.drawable.symbol_play_filled,
                            onClick = {
                                quickActionItem = null
                                openPlayer(PlayerRoute(ratingKey = item.ratingKey))
                            },
                        )
                        if (me?.features?.rooms == true) {
                            LumaSheetRow(
                                label = "Watch Together",
                                iconRes = R.drawable.symbol_group,
                                onClick = {
                                    quickActionItem = null
                                    startWatchTogetherImmediately(item.ratingKey, item.title)
                                },
                            )
                        }
                    }
                    LumaSheetRow(
                        label = "View Details",
                        iconRes = R.drawable.symbol_info,
                        onClick = {
                            quickActionItem = null
                            openMedia(item)
                        },
                    )
                    if (item.ratingKey != null) {
                        LumaSheetRow(
                            label = "Add to Watchlist",
                            iconRes = R.drawable.symbol_bookmark,
                            onClick = {
                                quickActionItem = null
                                scope.launch {
                                    runCatching { graph.api.addToWatchlist(session, WatchlistMutationRequest(item.ratingKey, null)) }
                                        .onSuccess { showToast("Added to Watchlist") }
                                }
                            },
                        )
                        val watched = item.viewCount > 0
                        LumaSheetRow(
                            label = if (watched) "Mark as Unwatched" else "Mark as Watched",
                            iconRes = R.drawable.symbol_check,
                            onClick = {
                                quickActionItem = null
                                scope.launch {
                                    runCatching { graph.api.setWatched(session, item.ratingKey, !watched) }
                                        .onSuccess {
                                            showToast(if (!watched) "Marked as Watched" else "Marked as Unwatched")
                                            homeReloadTick++
                                        }
                                }
                            },
                        )
                    }
                }
            }

            pendingRoomSwitch?.let { accept ->
                LumaFloatingSheet(
                    title = "Switch Watch Together Rooms?",
                    subtitle = "You can be in one room at a time. Continuing will leave your current room.",
                    onDismiss = { pendingRoomSwitch = null },
                    alignment = Alignment.Center,
                ) {
                    LumaPillButton("Stay in Current Room", onClick = { pendingRoomSwitch = null })
                    LumaPillButton("Leave and Continue", primary = true, onClick = { pendingRoomSwitch = null; accept() })
                }
            }

            // Plex Home Profile Switcher Overlay
            if (profilePickerOpen) {
                LumaProfilePickerOverlay(
                    session = session,
                    api = graph.api,
                    sessionManager = graph.session,
                    onDismiss = { profilePickerOpen = false },
                    onSwitched = {
                        profilePickerOpen = false
                        navigateRoot(LumaNavDestination.Home)
                        showToast("Profile Switched")
                    },
                )
            }

            // Global Top-Center Toast Banner
            LumaToastBanner(
                message = toastMessage,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 20.dp),
            )
        }
    }
}
