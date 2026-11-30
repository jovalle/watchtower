package io.github.jovalle.watchtower.tv.touch

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.BoxWithConstraintsScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import io.github.jovalle.watchtower.tv.AppGraph
import io.github.jovalle.watchtower.tv.BuildConfig
import io.github.jovalle.watchtower.tv.R
import io.github.jovalle.watchtower.tv.api.DiscoverItem
import io.github.jovalle.watchtower.tv.api.DiscoverResponse
import io.github.jovalle.watchtower.tv.api.HomeResponse
import io.github.jovalle.watchtower.tv.api.MediaDetail
import io.github.jovalle.watchtower.tv.api.MediaSummary
import io.github.jovalle.watchtower.tv.api.Preferences
import io.github.jovalle.watchtower.tv.auth.AuthState
import io.github.jovalle.watchtower.tv.cast.CastRouteButton
import io.github.jovalle.watchtower.tv.luma.components.LumaBrandWordmark
import io.github.jovalle.watchtower.tv.luma.screens.LumaPairingScreen
import io.github.jovalle.watchtower.tv.luma.theme.LumaTheme
import io.github.jovalle.watchtower.tv.navigation.PlayerRoute
import io.github.jovalle.watchtower.tv.offline.OfflineSeason
import io.github.jovalle.watchtower.tv.platform.DeepLinkAction
import io.github.jovalle.watchtower.tv.platform.DeepLinkResolver
import io.github.jovalle.watchtower.tv.platform.DeepLinkResult
import io.github.jovalle.watchtower.tv.platform.RoomInvite
import io.github.jovalle.watchtower.tv.rooms.ActiveRoomSummary
import io.github.jovalle.watchtower.tv.rooms.RoomProtocol
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

private val touchColors = darkColorScheme(
    primary = Color(0xFFF5B544),
    onPrimary = Color(0xFF221500),
    primaryContainer = Color(0xFF50370C),
    onPrimaryContainer = Color(0xFFFFD994),
    secondaryContainer = Color(0xFF3B2D17),
    onSecondaryContainer = Color(0xFFFFCA6B),
    background = Color(0xFF100F0E),
    surface = Color(0xFF100F0E),
    surfaceContainerLowest = Color(0xFF0C0B0A),
    surfaceContainerLow = Color(0xFF191714),
    surfaceContainer = Color(0xFF23201C),
    surfaceContainerHigh = Color(0xFF2B2621),
    surfaceContainerHighest = Color(0xFF353028),
    onSurface = Color(0xFFF5F0E9),
    onSurfaceVariant = Color(0xFFC8BFB2),
    outline = Color(0xFF9B9084),
    outlineVariant = Color(0xFF4A4239),
)

internal enum class TouchNavigation { BottomBar, CompactRail, Rail }

internal fun touchNavigation(width: Dp, height: Dp): TouchNavigation = when {
    width < 600.dp -> TouchNavigation.BottomBar
    height < 600.dp -> TouchNavigation.CompactRail
    else -> TouchNavigation.Rail
}

@Composable
internal fun BoxWithConstraintsScope.touchWindowSize(): DpSize = with(LocalDensity.current) {
    DpSize(constraints.maxWidth.toDp(), constraints.maxHeight.toDp())
}

private enum class Destination(val label: String, val icon: Int, val primary: Boolean = true) {
    HOME("Home", R.drawable.symbol_home),
    LIBRARY("Library", R.drawable.symbol_grid),
    SEARCH("Search", R.drawable.symbol_search),
    ACTIVITY("Activity", R.drawable.symbol_requests),
    ROOMS("Watch Together", R.drawable.symbol_shows, primary = false),
    WATCHLIST("Watchlist", R.drawable.symbol_bookmark, primary = false),
    LISTS("Lists", R.drawable.symbol_list, primary = false),
    DOWNLOADS("Downloads", R.drawable.symbol_list, primary = false),
    SETTINGS("Settings", R.drawable.symbol_settings, primary = false),
    PROFILES("Switch Profile", R.drawable.symbol_profile, primary = false),
    AVATARS("Profile Picture", R.drawable.symbol_profile, primary = false);

    val tab: Destination
        get() = when (this) {
            ROOMS -> ACTIVITY
            WATCHLIST, LISTS, DOWNLOADS -> LIBRARY
            else -> this
        }

    val isSettings: Boolean
        get() = this == SETTINGS || this == PROFILES || this == AVATARS
}

@Composable
internal fun TouchApp(graph: AppGraph, auth: AuthState) {
    MaterialTheme(colorScheme = touchColors) {
        Surface(Modifier.fillMaxSize()) {
            when (auth) {
                AuthState.Starting -> Box(contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                is AuthState.NeedsServer -> TouchServer(graph, auth)
                is AuthState.ReadyToPair -> LumaTheme { LumaPairingScreen(auth, graph.session, touch = true) }
                is AuthState.SignedIn -> key(auth.session.deviceSessionId, auth.session.identityVersion) {
                    TouchSignedIn(graph, auth)
                }
            }
        }
    }
}

@Composable
private fun TouchServer(graph: AppGraph, auth: AuthState.NeedsServer) {
    val scope = rememberCoroutineScope()
    val discovery = BuildConfig.DISCOVERY_URL.takeIf(String::isNotBlank)
    var address by remember { mutableStateOf(auth.lastAddress ?: discovery ?: "https://watchtower.zip") }
    var busy by remember { mutableStateOf(false) }
    var error by remember(auth.message) { mutableStateOf(auth.message) }
    fun connect() {
        if (busy || address.isBlank()) return
        busy = true
        scope.launch {
            error = graph.session.chooseServer(address)
            busy = false
        }
    }
    LaunchedEffect(Unit) {
        if (auth.lastAddress == null && auth.message == null && discovery != null) connect()
    }
    Box(Modifier.fillMaxSize().safeDrawingPadding().imePadding(), contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier.widthIn(max = 520.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            LumaBrandWordmark(height = 48.dp)
            Text("Connect to Watchtower", style = MaterialTheme.typography.headlineMedium)
            OutlinedTextField(
                value = address,
                onValueChange = { address = it; error = null },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Server Address") },
                singleLine = true,
                isError = error != null,
                supportingText = error?.let { message -> { Text(message) } },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { connect() }),
            )
            Button(onClick = ::connect, enabled = !busy && address.isNotBlank()) {
                Text(if (busy) "Connecting…" else "Continue")
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TouchSignedIn(graph: AppGraph, signedIn: AuthState.SignedIn) {
    val scope = rememberCoroutineScope()
    val session = signedIn.session
    val me = signedIn.me
    val loader = remember(session) { graph.imageLoader(session) }
    val caster = graph.caster
    val casting by caster.state.collectAsState()
    val downloads by graph.downloads.items.collectAsState()
    val room by graph.rooms.state.collectAsState()
    val roomsEnabled = me?.features?.rooms == true
    val activeRoomId = room.snapshot?.roomId?.takeIf { room.isActive }
    var availableRooms by remember(session, roomsEnabled) { mutableStateOf<Result<List<ActiveRoomSummary>>?>(null) }
    var roomsRevision by remember { mutableStateOf(0) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var destination by rememberSaveable { mutableStateOf(Destination.HOME) }
    var settingsBack by rememberSaveable { mutableStateOf(Destination.HOME) }
    var roomsBack by rememberSaveable { mutableStateOf(Destination.ACTIVITY) }
    var openJoinByCode by remember { mutableStateOf(false) }
    var selectedList by rememberSaveable { mutableStateOf<String?>(null) }
    val details = remember { mutableStateListOf<String>() }
    var player by remember { mutableStateOf<PlayerRoute?>(null) }
    var trailer by remember { mutableStateOf<Pair<String, String>?>(null) }
    var external by remember { mutableStateOf<DiscoverItem?>(null) }
    var homeRevision by remember { mutableStateOf(0) }
    var libraryRevision by remember { mutableStateOf(0) }
    var detailsRevision by remember { mutableStateOf(0) }
    var discoveryRevision by remember { mutableStateOf(0) }
    var preferencesRevision by remember { mutableStateOf(0) }
    var preferencesStarted by rememberSaveable { mutableStateOf(false) }
    var preferences by remember(session) { mutableStateOf<Result<Preferences>?>(null) }
    var savingPreference by remember { mutableStateOf(false) }
    var preferenceError by remember { mutableStateOf<String?>(null) }
    val home by produceState<Result<HomeResponse>?>(null, session, homeRevision) {
        value = touchResult { graph.api.home(session) }
    }
    val discovery by produceState<Result<DiscoverResponse>?>(null, session, discoveryRevision) {
        value = touchResult { graph.api.discover(session, expanded = true) }
    }
    var pendingSwitch by remember { mutableStateOf<(() -> Unit)?>(null) }
    var roomError by remember { mutableStateOf<String?>(null) }
    var roomBusy by remember { mutableStateOf(false) }
    var joinedInvite by remember { mutableStateOf<Pair<String, String>?>(null) }
    val screenState = rememberSaveableStateHolder()

    LaunchedEffect(session) {
        if (graph.session.current() == session) touchResult { graph.session.refreshMe() }
    }
    LaunchedEffect(lifecycle, session, roomsEnabled, activeRoomId, roomsRevision) {
        if (roomsEnabled) lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                availableRooms = touchResult { graph.rooms.listActive() }
                delay(15_000)
            }
        }
    }
    LaunchedEffect(session, preferencesStarted, preferencesRevision) {
        if (preferencesStarted) {
            preferences = null
            preferences = touchResult { graph.api.preferences(session) }
        }
    }

    fun openDetails(key: String) {
        if (details.lastOrNull() != key) details.add(key)
    }
    fun select(tab: Destination) {
        openJoinByCode = false
        external = null
        if (tab == Destination.ROOMS) {
            val origin = if (destination.isSettings) settingsBack else destination
            if (origin != Destination.ROOMS) roomsBack = origin
            destination = tab
            return
        }
        destination = tab
        details.clear()
        if (tab != Destination.LISTS) selectedList = null
    }
    fun openSettings() {
        settingsBack = destination
        destination = Destination.SETTINGS
        preferencesStarted = true
    }
    fun back() {
        when {
            destination == Destination.AVATARS || destination == Destination.PROFILES -> destination = Destination.SETTINGS
            destination == Destination.SETTINGS -> destination = settingsBack
            destination == Destination.ROOMS && room.isActive && room.chatOpen -> graph.rooms.setChatOpen(false)
            destination == Destination.ROOMS -> destination = roomsBack
            details.isNotEmpty() -> details.removeAt(details.lastIndex)
            destination == Destination.LISTS && selectedList != null -> selectedList = null
            destination.tab == Destination.LIBRARY && destination != Destination.LIBRARY -> select(Destination.LIBRARY)
            else -> select(Destination.HOME)
        }
    }
    fun updatePreference(key: String, value: Boolean) {
        if (savingPreference) return
        savingPreference = true
        preferenceError = null
        scope.launch {
            try {
                touchResult { graph.api.updatePreferences(session, buildJsonObject { put(key, JsonPrimitive(value)) }) }
                    .onSuccess { next ->
                        preferences = Result.success(next)
                        when (key) {
                            "discoveryDisabled", "showTrending" -> {
                                homeRevision++
                                discoveryRevision++
                            }
                            "showContinueWatching", "showRecentlyAdded", "showCollections" -> homeRevision++
                        }
                    }
                    .onFailure { preferenceError = it.message ?: "Unable to save your settings." }
            } finally {
                savingPreference = false
            }
        }
    }

    val browse = remember(discovery, preferences) {
        val prefs = preferences?.getOrNull()
        when {
            prefs?.discoveryDisabled == true -> Result.success(DiscoverResponse())
            prefs?.showTrending == false -> discovery?.map { data -> data.copy(rows = data.rows.filter { it.id != "trending" }) }
            else -> discovery
        }
    }
    fun retryBrowse() {
        homeRevision++
        discoveryRevision++
    }
    fun refreshViewingState() {
        homeRevision++
        libraryRevision++
    }
    fun roomAction(action: suspend () -> Unit) {
        if (roomBusy) return
        roomBusy = true
        roomError = null
        scope.launch {
            try {
                touchResult { action() }.onFailure { roomError = it.message ?: "Watch Together is temporarily unavailable." }
            } finally {
                roomBusy = false
            }
        }
    }
    fun play(route: PlayerRoute) {
        if (route.roomId == null && !route.offline && caster.state.value.isConnected) {
            scope.launch { caster.play(route) }
        } else player = route
    }
    val downloadsByKey = remember(downloads) { downloads.associateBy { it.title.ratingKey } }
    val downloadAction: @Composable (MediaDetail) -> Unit = { media ->
        TouchTitleDownloadAction(
            media, media.ratingKey?.let(downloadsByKey::get),
            onStart = { title, version, quality -> graph.downloads.start(session, title, version, quality) },
            onPlay = { play(PlayerRoute(it, offline = true)) },
            onView = { select(Destination.DOWNLOADS) },
        )
    }
    val seasonDownloadAction: @Composable (OfflineSeason, List<MediaSummary>) -> Unit = { season, episodes ->
        TouchSeasonDownloadAction(
            season, episodes, downloadsByKey,
            onStart = { titles, quality -> graph.downloads.startSeason(session, titles, quality) },
            onView = { select(Destination.DOWNLOADS) },
        )
    }
    fun showTrailer(title: String, trailerId: String) { trailer = title to trailerId }
    fun enterRoom(route: PlayerRoute, startPlayback: Boolean = false) {
        val active = graph.rooms.activeSession(route.roomId) ?: return
        scope.launch {
            if (!active.enterPlayback(startPlayback)) {
                roomError = active.state.value.message ?: "Unable to start Watch Together. Try again."
                return@launch
            }
            roomError = null
            player = route
        }
    }
    fun showLobby(roomId: String) {
        player = null
        select(Destination.ROOMS)
        scope.launch { graph.rooms.activeSession(roomId)?.setInLobby(true) }
    }
    fun join(value: String, targetRoomId: String?) {
        val active = graph.rooms.activeSession()
        val state = active?.state?.value
        val normalized = if (RoomProtocol.isRoomCode(value)) RoomProtocol.normalizeRoomCode(value) else value.trim()
        val sameRoom = active != null && (targetRoomId == active.roomId ||
            joinedInvite == (active.roomId to normalized) ||
            normalized == state?.invitation?.secret || normalized == state?.invitation?.shortCode)
        if (active != null && sameRoom) {
            if (player?.roomId != active.roomId) select(Destination.ROOMS)
            return
        }
        val action = {
            roomAction {
                val joined = graph.rooms.join(normalized)
                joinedInvite = joined.roomId to normalized
                val snapshot = joined.state.value.snapshot
                select(Destination.ROOMS)
                trailer = null
                if (snapshot != null && snapshot.phase != "lobby" && snapshot.phase != "ended") {
                    enterRoom(PlayerRoute(snapshot.media.ratingKey, snapshot.media.mediaId, roomId = snapshot.roomId))
                } else {
                    player = null
                    joined.setInLobby(true)
                }
            }
        }
        if (active == null) action() else pendingSwitch = action
    }
    fun createRoom(media: MediaDetail) {
        val active = graph.rooms.activeSession()
        if (active != null && active.state.value.snapshot?.media?.ratingKey == media.ratingKey) {
            select(Destination.ROOMS)
            return
        }
        val action = {
            roomAction {
                createTouchRoom(graph, media).setInLobby(true)
                select(Destination.ROOMS)
            }
        }
        if (active == null) action() else pendingSwitch = action
    }

    val pendingLink by graph.deepLinks.collectAsState()
    LaunchedEffect(pendingLink, me?.server?.machineId, roomBusy) {
        val link = pendingLink ?: return@LaunchedEffect
        val machineId = me?.server?.machineId ?: return@LaunchedEffect
        if (roomBusy) return@LaunchedEffect
        graph.consumeDeepLink(link)
        if (RoomInvite.isLink(link.toString())) {
            val invite = RoomInvite.resolve(link.toString(), session.baseUrl)
            if (invite == null) {
                select(Destination.ROOMS)
                roomError = "This Watch Together invitation is invalid or belongs to a different server."
            } else join(invite, null)
        } else {
            when (val resolved = DeepLinkResolver.resolve(link.toString(), machineId)) {
                is DeepLinkResult.Allowed -> {
                    player?.roomId?.let(::showLobby)
                    trailer = null
                    player = null
                    if (destination.isSettings) destination = settingsBack
                    if (destination == Destination.ROOMS) destination = roomsBack
                    when (resolved.link.action) {
                        DeepLinkAction.PLAY -> player = PlayerRoute(resolved.link.ratingKey)
                        DeepLinkAction.DETAILS -> openDetails(resolved.link.ratingKey)
                    }
                }
                is DeepLinkResult.Rejected -> roomError = resolved.message
            }
        }
    }

    pendingSwitch?.let { accept ->
        AlertDialog(
            onDismissRequest = { pendingSwitch = null },
            title = { Text("Switch Watch Together Rooms?") },
            text = { Text("You can be in one room at a time. Joining will leave your current room.") },
            confirmButton = { TextButton(onClick = { pendingSwitch = null; accept() }) { Text("Leave and Join") } },
            dismissButton = { TextButton(onClick = { pendingSwitch = null }) { Text("Stay in Current Room") } },
        )
    }

    val playbackError = roomError?.takeIf { player != null || trailer != null }
    if (playbackError != null) AlertDialog(
        onDismissRequest = { roomError = null },
        title = { Text("Watch Together") },
        text = { Text(playbackError) },
        confirmButton = { TextButton(onClick = { roomError = null }) { Text("OK") } },
    )

    val trailerRoute = trailer
    if (trailerRoute != null) {
        TouchTrailer(trailerRoute.first, trailerRoute.second, onExit = { trailer = null })
        return
    }

    val route = player
    if (route != null) {
        val roomId = route.roomId
        key(roomId, route.ratingKey, route.mediaId) {
            TouchPlayer(
                graph, route,
                onExit = {
                    if (roomId != null) showLobby(roomId) else {
                        player = null
                        refreshViewingState()
                        detailsRevision++
                    }
                },
                onOpenItem = ::play,
                onReturnToLobby = roomId?.let { { showLobby(it) } },
            )
        }
        return
    }

    casting.error?.let { message ->
        AlertDialog(
            onDismissRequest = caster::clearError,
            title = { Text("Casting") },
            text = { Text(message) },
            confirmButton = { TextButton(onClick = caster::clearError) { Text("OK") } },
        )
    }

    BackHandler(enabled = details.isNotEmpty() || destination != Destination.HOME, onBack = ::back)
    val tabs = Destination.entries.filter { it.primary }
    val currentTab = when (destination) {
        Destination.ROOMS -> roomsBack.tab
        Destination.SETTINGS, Destination.PROFILES, Destination.AVATARS ->
            if (settingsBack == Destination.ROOMS) roomsBack.tab else settingsBack.tab
        else -> destination.tab
    }
    val inviteCount = availableRooms?.getOrNull().orEmpty().count { it.invited && it.roomId != activeRoomId }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val size = touchWindowSize()
        val navigation = touchNavigation(size.width, size.height)
        val compact = navigation == TouchNavigation.CompactRail
        val splitLibrary = navigation == TouchNavigation.Rail
        val detail = details.lastOrNull().takeUnless { destination.isSettings || destination == Destination.ROOMS }
        val showDetail = detail != null && (destination != Destination.LIBRARY || !splitLibrary)
        val activeRoomStage = destination == Destination.ROOMS && room.isActive && room.snapshot != null
        val showLibrarySections = !showDetail && destination.tab == Destination.LIBRARY && selectedList == null
        val searchInToolbar = compact && !showDetail && destination == Destination.SEARCH
        val titleClearance = if (showDetail) WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 56.dp else 0.dp
        val profileAction: @Composable () -> Unit = {
            if (casting.isAvailable || casting.isConnected) CastRouteButton(caster)
            IconButton(
                onClick = ::openSettings,
                modifier = Modifier.semantics { contentDescription = "Settings" },
            ) {
                TouchAvatar(me?.profile?.title, me?.profile?.thumbUrl, loader, Modifier.size(34.dp))
            }
        }
        val librarySections: @Composable () -> Unit = {
            listOf(Destination.LIBRARY, Destination.WATCHLIST, Destination.LISTS, Destination.DOWNLOADS).forEach { section ->
                FilterChip(
                    selected = section == destination,
                    onClick = { select(section) },
                    label = { Text(if (section == Destination.LIBRARY) "Browse" else section.label) },
                )
            }
            if (roomsEnabled) {
                TextButton(onClick = { select(Destination.ROOMS) }) { Text("Watch Together", maxLines = 1) }
            }
        }
        val railItems: @Composable () -> Unit = {
            tabs.forEach { tab ->
                NavigationRailItem(
                    selected = tab == currentTab,
                    onClick = { select(tab) },
                    icon = { TouchTabIcon(tab, inviteCount) },
                    label = { Text(tab.label) },
                )
            }
        }
        Row(Modifier.fillMaxSize()) {
            if (compact) {
                Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
                    Column(
                        modifier = Modifier.fillMaxHeight()
                            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Start + WindowInsetsSides.Vertical))
                            .width(72.dp).verticalScroll(rememberScrollState()).padding(vertical = 4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
                    ) { railItems() }
                }
            }
            Scaffold(
                modifier = Modifier.weight(1f).fillMaxHeight().then(
                    if (compact) Modifier.consumeWindowInsets(WindowInsets.safeDrawing.only(WindowInsetsSides.Start)) else Modifier,
                ),
                contentWindowInsets = when {
                    showDetail && compact -> WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)
                    showDetail -> WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)
                    else -> ScaffoldDefaults.contentWindowInsets
                },
                topBar = {
                    if (!showDetail && !searchInToolbar) TopAppBar(
                        colors = if (activeRoomStage) TopAppBarDefaults.topAppBarColors(containerColor = Color.Black) else TopAppBarDefaults.topAppBarColors(),
                        title = {
                            when {
                                destination == Destination.HOME -> LumaBrandWordmark(height = if (compact) 30.dp else 38.dp)
                                compact && showLibrarySections -> Row(
                                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) { librarySections() }
                                else -> Text(
                                    if (destination.tab == Destination.LIBRARY) Destination.LIBRARY.label else destination.label,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        },
                        navigationIcon = {
                            if (details.isNotEmpty() || !destination.primary) {
                                IconButton(onClick = ::back) {
                                    Icon(painterResource(R.drawable.symbol_back), "Back")
                                }
                            }
                        },
                        actions = {
                            if (destination.tab.primary) profileAction()
                        },
                        expandedHeight = if (compact) 52.dp else TopAppBarDefaults.TopAppBarExpandedHeight,
                    )
                },
                bottomBar = {
                    Column {
                        if (casting.isConnected && (casting.item != null || casting.isLoading)) {
                            TouchCastBar(caster, casting)
                        }
                        if (navigation == TouchNavigation.BottomBar) NavigationBar(
                            containerColor = if (activeRoomStage) Color.Black else MaterialTheme.colorScheme.surfaceContainer,
                        ) {
                            tabs.forEach { tab ->
                                NavigationBarItem(
                                    selected = tab == currentTab,
                                    onClick = { select(tab) },
                                    icon = { TouchTabIcon(tab, inviteCount) },
                                    label = { Text(tab.label) },
                                )
                            }
                        }
                    }
                },
            ) { padding ->
                Row(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding)) {
                    if (splitLibrary) NavigationRail { railItems() }
                    Box(Modifier.weight(1f).fillMaxSize()) {
                        Column(Modifier.fillMaxSize()) {
                            if (showLibrarySections && !compact) {
                                FlowRow(
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    itemVerticalAlignment = Alignment.CenterVertically,
                                ) { librarySections() }
                            }
                            Box(Modifier.weight(1f).fillMaxWidth()) {
                                when {
                                    destination == Destination.LIBRARY -> screenState.SaveableStateProvider("library") { TouchLibrary(
                                        api = graph.api, session = session, imageLoader = loader,
                                        selection = detail, onOpen = ::openDetails,
                                        wide = splitLibrary, compact = compact, reloadKey = libraryRevision, details = {
                                            if (detail != null) screenState.SaveableStateProvider("details:$detail") {
                                                TouchDetails(graph.api, session, loader, detail, roomsEnabled, roomBusy, roomError,
                                                    onOpen = ::openDetails, onPlay = ::play, onCreateRoom = ::createRoom,
                                                    onTrailer = ::showTrailer, reloadKey = detailsRevision, titleClearance = titleClearance,
                                                    onWatchedChanged = ::refreshViewingState,
                                                    downloadAction = downloadAction,
                                                    seasonDownloadAction = seasonDownloadAction,
                                                    home = home?.getOrNull(),
                                                    compact = compact)
                                            }
                                        },
                                    ) }
                                    detail != null -> screenState.SaveableStateProvider("details:$detail") {
                                        TouchDetails(graph.api, session, loader, detail, roomsEnabled, roomBusy, roomError,
                                            onOpen = ::openDetails, onPlay = ::play, onCreateRoom = ::createRoom,
                                            onTrailer = ::showTrailer, reloadKey = detailsRevision, titleClearance = titleClearance,
                                            onWatchedChanged = ::refreshViewingState,
                                            downloadAction = downloadAction,
                                            seasonDownloadAction = seasonDownloadAction,
                                            home = home?.getOrNull(),
                                            compact = compact)
                                    }
                                    destination == Destination.SEARCH -> screenState.SaveableStateProvider("search") {
                                        TouchSearch(graph.api, session, loader, home, browse, ::retryBrowse, ::openDetails,
                                            onExternal = { external = it }, toolbarAction = if (searchInToolbar) profileAction else null)
                                    }
                                    destination == Destination.ROOMS -> screenState.SaveableStateProvider("rooms") {
                                        TouchRooms(
                                            graph, session, room, loader, roomBusy, roomError, onJoin = ::join,
                                            availableRooms = availableRooms,
                                            onRoomsRetry = { roomsRevision++ },
                                            openJoinByCode = openJoinByCode,
                                            onEnter = { enterRoom(it, startPlayback = room.isHost && room.snapshot?.phase == "lobby") },
                                            onLeave = { roomAction { graph.rooms.leave() } },
                                            onEnd = { roomAction { graph.rooms.endRoom() } },
                                            onPolicy = { advance, control, open ->
                                                roomAction {
                                                    if (!graph.rooms.sendPolicy(advance, control, open)) {
                                                        roomError = graph.rooms.state.value.message ?: "Unable to update room options. Try again."
                                                    }
                                                }
                                            },
                                        )
                                    }
                                    destination == Destination.ACTIVITY -> screenState.SaveableStateProvider("activity") {
                                        TouchActivity(
                                            graph.api, session, loader,
                                            roomsEnabled = roomsEnabled,
                                            currentRoom = room.snapshot?.takeIf { room.isActive },
                                            rooms = availableRooms,
                                            roomBusy = roomBusy,
                                            roomError = roomError,
                                            requestsEnabled = me?.features?.requests == true,
                                            onRooms = { select(Destination.ROOMS) },
                                            onJoinByCode = {
                                                select(Destination.ROOMS)
                                                openJoinByCode = true
                                            },
                                            onRoomsRetry = { roomsRevision++ },
                                            onJoin = ::join,
                                            onOpen = ::openDetails,
                                            onExternal = { external = it },
                                            compact = compact,
                                        )
                                    }
                                    destination == Destination.WATCHLIST -> screenState.SaveableStateProvider("watchlist") {
                                        TouchWatchlist(graph.api, session, loader, ::openDetails, onExternal = { external = it })
                                    }
                                    destination == Destination.DOWNLOADS -> screenState.SaveableStateProvider("downloads") {
                                        TouchDownloads(
                                            downloads,
                                            imageLoader = loader,
                                            loadArtwork = graph.downloads::artwork,
                                            onPlay = { play(PlayerRoute(it, offline = true)) },
                                            onCancel = graph.downloads::cancel,
                                            onRetry = { graph.downloads.retry(session, it) },
                                            onRemove = graph.downloads::remove,
                                        )
                                    }
                                    destination == Destination.LISTS -> screenState.SaveableStateProvider("lists") {
                                        TouchLists(
                                            graph.api, session, loader, selectedList, me?.profile?.userId,
                                            onSelect = { selectedList = it },
                                            onBack = { selectedList = null },
                                            onOpen = ::openDetails, onExternal = { external = it },
                                        )
                                    }
                                    destination == Destination.SETTINGS -> screenState.SaveableStateProvider("settings") {
                                        TouchSettings(
                                            graph, me, loader, preferences, savingPreference, preferenceError,
                                            onReload = { preferencesRevision++ }, onPreferenceChanged = ::updatePreference,
                                            onProfiles = { destination = Destination.PROFILES },
                                            onAvatars = { destination = Destination.AVATARS },
                                        )
                                    }
                                    destination == Destination.PROFILES -> TouchProfiles(graph, session, me, loader, scope, ::back)
                                    destination == Destination.AVATARS -> TouchAvatarPicker(graph, session, me, loader, scope)
                                    else -> screenState.SaveableStateProvider("home") {
                                        TouchHome(
                                            graph.api, session, loader, onOpen = ::openDetails, homeResult = home, onHomeRetry = { homeRevision++ },
                                            onPlay = ::play, onTrailer = ::showTrailer, discovery = browse,
                                            onDiscoveryRetry = { discoveryRevision++ },
                                            onExternal = { external = it },
                                            compact = compact,
                                        )
                                    }
                                }
                            }
                        }
                        if (showDetail) {
                            Surface(
                                modifier = Modifier.align(Alignment.TopStart).statusBarsPadding().padding(8.dp),
                                shape = MaterialTheme.shapes.extraLarge,
                                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
                            ) {
                                IconButton(onClick = { details.removeAt(details.lastIndex) }) {
                                    Icon(painterResource(R.drawable.symbol_back), "Back")
                                }
                            }
                            if (casting.isAvailable || casting.isConnected) {
                                Surface(
                                    modifier = Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(8.dp),
                                    shape = MaterialTheme.shapes.extraLarge,
                                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
                                ) {
                                    CastRouteButton(caster)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    external?.let { title ->
        TouchDiscoveryDetails(title, graph.api, session, loader, me?.features?.requests == true,
            onDismiss = { external = null },
            onOpen = { external = null; openDetails(it) },
        )
    }
}

@Composable
private fun TouchTabIcon(tab: Destination, inviteCount: Int) {
    BadgedBox(badge = {
        if (tab == Destination.ACTIVITY && inviteCount > 0) Badge(
            modifier = Modifier.semantics {
                contentDescription = if (inviteCount == 1) "1 room invite" else "$inviteCount room invites"
            },
        ) { Text(inviteCount.toString()) }
    }) { Icon(painterResource(tab.icon), null) }
}

internal suspend fun <T> touchResult(action: suspend () -> T): Result<T> = try {
    Result.success(action())
} catch (error: CancellationException) {
    throw error
} catch (error: Exception) {
    Result.failure(error)
}

@Composable
internal fun <T> TouchLoad(vararg keys: Any?, load: suspend () -> T, content: @Composable (T) -> Unit) {
    var retry by remember { mutableStateOf(0) }
    val result by produceState<Result<T>?>(null, *keys, retry) {
        value = null
        value = touchResult(load)
    }
    TouchLoaded(result, onRetry = { retry++ }, content = content)
}

@Composable
internal fun <T> TouchLoaded(current: Result<T>?, onRetry: () -> Unit, content: @Composable (T) -> Unit) {
    when {
        current == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        current.isSuccess -> content(current.getOrThrow())
        else -> Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(current.exceptionOrNull()?.message ?: "Unable to load this screen.")
            Button(onClick = onRetry) { Text("Try Again") }
        }
    }
}
