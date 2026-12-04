package io.github.jovalle.watchtower.tv.touch

import android.content.ClipData
import android.content.ClipboardManager
import android.net.nsd.NsdManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.BoxWithConstraintsScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
import io.github.jovalle.watchtower.tv.api.Preferences
import io.github.jovalle.watchtower.tv.api.ServerAddress
import io.github.jovalle.watchtower.tv.auth.AuthState
import io.github.jovalle.watchtower.tv.auth.PairingState
import io.github.jovalle.watchtower.tv.auth.SessionManager
import io.github.jovalle.watchtower.tv.luma.components.LumaBrandWordmark
import io.github.jovalle.watchtower.tv.luma.components.LumaQrCode
import io.github.jovalle.watchtower.tv.navigation.PlayerRoute
import io.github.jovalle.watchtower.tv.pairing.DiscoveredServer
import io.github.jovalle.watchtower.tv.pairing.discoverServers
import io.github.jovalle.watchtower.tv.platform.DeepLinkAction
import io.github.jovalle.watchtower.tv.platform.DeepLinkResolver
import io.github.jovalle.watchtower.tv.platform.DeepLinkResult
import io.github.jovalle.watchtower.tv.platform.RoomInvite
import io.github.jovalle.watchtower.tv.rooms.ActiveRoomSummary
import io.github.jovalle.watchtower.tv.rooms.RoomProtocol
import io.github.jovalle.watchtower.tv.settings.ProfilePlaybackPrefs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

private val touchFontFamily = FontFamily(Font(R.font.inter))

private val touchTypography = Typography(
    displaySmall = TextStyle(
        fontFamily = touchFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 34.sp,
        lineHeight = 40.sp,
        letterSpacing = (-0.5).sp,
        fontFeatureSettings = "tnum",
    ),
    headlineLarge = TextStyle(
        fontFamily = touchFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 28.sp,
        lineHeight = 34.sp,
        letterSpacing = (-0.4).sp,
    ),
    headlineMedium = TextStyle(
        fontFamily = touchFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 24.sp,
        lineHeight = 30.sp,
        letterSpacing = (-0.25).sp,
    ),
    headlineSmall = TextStyle(
        fontFamily = touchFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 20.sp,
        lineHeight = 26.sp,
        letterSpacing = (-0.15).sp,
    ),
    titleLarge = TextStyle(
        fontFamily = touchFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 19.sp,
        lineHeight = 24.sp,
        letterSpacing = (-0.1).sp,
    ),
    titleMedium = TextStyle(
        fontFamily = touchFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        lineHeight = 22.sp,
        letterSpacing = 0.sp,
    ),
    titleSmall = TextStyle(
        fontFamily = touchFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 14.sp,
        lineHeight = 19.sp,
        letterSpacing = 0.sp,
    ),
    bodyLarge = TextStyle(
        fontFamily = touchFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 16.sp,
        lineHeight = 23.sp,
        letterSpacing = 0.1.sp,
    ),
    bodyMedium = TextStyle(
        fontFamily = touchFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        letterSpacing = 0.1.sp,
    ),
    bodySmall = TextStyle(
        fontFamily = touchFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 17.sp,
        letterSpacing = 0.15.sp,
        fontFeatureSettings = "tnum",
    ),
    labelLarge = TextStyle(
        fontFamily = touchFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 14.sp,
        lineHeight = 18.sp,
        letterSpacing = 0.1.sp,
        fontFeatureSettings = "tnum",
    ),
    labelMedium = TextStyle(
        fontFamily = touchFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.2.sp,
        fontFeatureSettings = "tnum",
    ),
    labelSmall = TextStyle(
        fontFamily = touchFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 14.sp,
        letterSpacing = 0.25.sp,
        fontFeatureSettings = "tnum",
    ),
)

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

private val touchAmoledColors = touchColors.copy(
    background = Color(0xFF000000),
    surface = Color(0xFF000000),
    surfaceContainerLowest = Color(0xFF000000),
    surfaceContainerLow = Color(0xFF11100E),
    surfaceContainer = Color(0xFF181614),
    surfaceContainerHigh = Color(0xFF221F1B),
    surfaceContainerHighest = Color(0xFF2C2822),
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
    ACTIVITY("Activity", R.drawable.symbol_bell),
    ROOMS("Watch Together", R.drawable.symbol_group, primary = false),
    ISSUES("Issues", R.drawable.symbol_issues, primary = false),
    WATCHLIST("Watchlist", R.drawable.symbol_bookmark, primary = false),
    LISTS("Lists", R.drawable.symbol_list, primary = false),
    DOWNLOADS("Downloads", R.drawable.symbol_download, primary = false),
    SETTINGS("Settings", R.drawable.symbol_settings, primary = false),
    PROFILES("Switch Profile", R.drawable.symbol_group, primary = false),
    AVATARS("Profile Picture", R.drawable.symbol_profile, primary = false);

    val tab: Destination
        get() = when (this) {
            ROOMS, ISSUES -> ACTIVITY
            WATCHLIST, LISTS, DOWNLOADS -> LIBRARY
            else -> this
        }

    val isSettings: Boolean
        get() = this == SETTINGS || this == PROFILES || this == AVATARS

    val isPushedSecondary: Boolean
        get() = isSettings || this == ROOMS || this == ISSUES
}

@Composable
internal fun TouchApp(graph: AppGraph, auth: AuthState) {
    val signedIn = auth as? AuthState.SignedIn
    val serverId = signedIn?.me?.server?.machineId
    val userId = signedIn?.me?.profile?.userId
    var localPrefs by remember(serverId, userId) {
        mutableStateOf(
            if (serverId != null && userId != null) graph.localPlaybackPrefs.get(serverId, userId)
            else ProfilePlaybackPrefs(),
        )
    }
    val colors = if (localPrefs.amoledBlack) touchAmoledColors else touchColors

    MaterialTheme(colorScheme = colors, typography = touchTypography) {
        Surface(Modifier.fillMaxSize()) {
            AnimatedContent(
                targetState = auth,
                contentKey = { stage ->
                    when (stage) {
                        AuthState.Starting -> "starting"
                        is AuthState.NeedsServer -> "server"
                        is AuthState.ReadyToPair -> "pair"
                        is AuthState.SignedIn -> "signed:${stage.session.deviceSessionId}:${stage.session.identityVersion}"
                    }
                },
                transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(160)) },
                label = "Touch Auth Stage",
            ) { currentAuth ->
                when (currentAuth) {
                    AuthState.Starting -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(24.dp),
                        ) {
                            LumaBrandWordmark(height = 46.dp)
                            CircularProgressIndicator(
                                modifier = Modifier.size(28.dp),
                                strokeWidth = 2.5.dp,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                    is AuthState.NeedsServer -> TouchServer(graph, currentAuth)
                    is AuthState.ReadyToPair -> TouchPairingScreen(currentAuth, graph.session)
                    is AuthState.SignedIn -> key(currentAuth.session.deviceSessionId, currentAuth.session.identityVersion) {
                        TouchSignedIn(
                            graph = graph,
                            signedIn = currentAuth,
                            localPrefs = localPrefs,
                            onLocalPrefsChanged = { localPrefs = it },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TouchServer(graph: AppGraph, auth: AuthState.NeedsServer) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var address by remember { mutableStateOf(auth.lastAddress.orEmpty()) }
    var busy by remember { mutableStateOf(false) }
    var error by remember(auth.message) { mutableStateOf(auth.message) }
    var discovered by remember { mutableStateOf(emptyList<DiscoveredServer>()) }
    var scan by remember { mutableIntStateOf(0) }
    var scanning by remember { mutableStateOf(true) }
    fun connect(target: String = address) {
        if (busy || target.isBlank()) return
        busy = true
        scope.launch {
            error = graph.session.chooseServer(target)
            busy = false
        }
    }
    LaunchedEffect(graph.session, scan) {
        scanning = true
        discovered = emptyList()
        try {
            discoverServers(
                manager = context.getSystemService(NsdManager::class.java),
                allowCleartext = BuildConfig.ALLOW_CLEARTEXT,
                canPair = graph.session::canPair,
                knownAddresses = listOfNotNull(BuildConfig.DISCOVERY_URL.takeIf { it.isNotBlank() }),
            ) { found -> discovered = discovered + found }
        } finally {
            scanning = false
        }
    }

    Box(Modifier.fillMaxSize().safeDrawingPadding().imePadding(), contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier.widthIn(max = 520.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            Spacer(Modifier.height(12.dp))
            LumaBrandWordmark(height = 44.dp)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Connect to Watchtower", style = MaterialTheme.typography.headlineMedium)
                Text(
                    "Enter your Watchtower server address to sign in.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (discovered.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Discovered on Local Network", style = MaterialTheme.typography.titleSmall)
                    discovered.forEach { server ->
                        val target = server.origin.toString().removeSuffix("/")
                        OutlinedButton(
                            onClick = { address = target; connect(target) },
                            enabled = !busy,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp),
                        ) {
                            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(server.name, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                Text(target, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            }
            TextButton(onClick = { scan++ }, enabled = !busy && !scanning) {
                Text(if (scanning) "Scanning Local Network…" else "Scan Local Network")
            }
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
            Button(
                onClick = { connect() },
                enabled = !busy && address.isNotBlank(),
                modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp),
            ) {
                Text(if (busy) "Connecting…" else "Continue")
            }
        }
    }
}

@Composable
private fun TouchPairingScreen(
    ready: AuthState.ReadyToPair,
    sessionManager: SessionManager,
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val uriHandler = LocalUriHandler.current
    var attempt by remember { mutableIntStateOf(0) }
    var state by remember { mutableStateOf<PairingState>(PairingState.Requesting) }
    var showQr by rememberSaveable { mutableStateOf(false) }
    var copied by remember { mutableStateOf(false) }
    val qrChevron by animateFloatAsState(if (showQr) 180f else 0f, label = "Pairing QR Chevron")

    LaunchedEffect(ready.baseUrl, attempt) {
        sessionManager.pair().collect { state = it }
    }
    LaunchedEffect(copied) {
        if (copied) {
            delay(2_000)
            copied = false
        }
    }

    val link = (state as? PairingState.Waiting)?.verificationUriComplete?.toHttpUrlOrNull()
        ?.takeIf { ServerAddress.sameOrigin(it, ready.baseUrl) }

    Box(Modifier.fillMaxSize().safeDrawingPadding(), contentAlignment = Alignment.TopCenter) {
        Column(
            modifier = Modifier
                .widthIn(max = 520.dp)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            LumaBrandWordmark(height = 42.dp)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Link This Device", style = MaterialTheme.typography.headlineMedium)
                Text(
                    ready.baseUrl.host,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (!ready.message.isNullOrBlank()) {
                    Text(
                        ready.message,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }

            when (val current = state) {
                PairingState.Requesting -> Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        Modifier.padding(20.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.5.dp)
                        Text("Requesting Link Code…", style = MaterialTheme.typography.titleMedium)
                    }
                }
                is PairingState.Waiting -> {
                    if (link != null) {
                        Button(
                            onClick = { runCatching { uriHandler.openUri(link.toString()) } },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                        ) {
                            Icon(painterResource(R.drawable.symbol_link), null, Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Sign In in Browser", fontWeight = FontWeight.SemiBold)
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(18.dp))
                            .clickable(role = Role.Button, onClickLabel = "Copy Link Code") {
                                val clipboard = context.getSystemService(ClipboardManager::class.java)
                                clipboard?.setPrimaryClip(ClipData.newPlainText("Watchtower Link Code", current.userCode))
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                copied = true
                            },
                    ) {
                        Column(
                            Modifier.fillMaxWidth().padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text(
                                "Or enter this code at ${current.verificationUri}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                            )
                            Text(
                                text = current.userCode,
                                style = MaterialTheme.typography.displaySmall.copy(
                                    letterSpacing = 3.sp,
                                    textDirection = TextDirection.Ltr,
                                ),
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                            )
                            Text(
                                if (copied) "Copied to Clipboard" else "Tap to Copy Code",
                                style = MaterialTheme.typography.labelMedium,
                                color = if (copied) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    Column(
                        Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        OutlinedButton(
                            onClick = { showQr = !showQr },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        ) {
                            Text(if (showQr) "Hide QR Code" else "Show QR Code")
                            Spacer(Modifier.width(8.dp))
                            Icon(
                                painterResource(R.drawable.symbol_chevron_down),
                                contentDescription = null,
                                modifier = Modifier.size(18.dp).rotate(qrChevron),
                            )
                        }
                        AnimatedVisibility(
                            visible = showQr,
                            enter = expandVertically() + fadeIn(),
                            exit = shrinkVertically() + fadeOut(),
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.padding(top = 4.dp),
                            ) {
                                LumaQrCode(
                                    value = current.verificationUriComplete,
                                    contentDescription = "Scan to Link This Device",
                                    size = 196.dp,
                                )
                                Text(
                                    "Scan from another signed-in device to approve.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center,
                                )
                            }
                        }
                    }
                }
                PairingState.Approved -> Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        Modifier.padding(20.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.5.dp)
                        Text("Signing In…", style = MaterialTheme.typography.titleMedium)
                    }
                }
                PairingState.Denied -> Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Sign-in request was declined.", color = MaterialTheme.colorScheme.error)
                    Button(onClick = { attempt++ }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Try Again") }
                }
                PairingState.Expired -> Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Link code expired.", color = MaterialTheme.colorScheme.primary)
                    Button(onClick = { attempt++ }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Get New Code") }
                }
                is PairingState.Failed -> Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(current.message, color = MaterialTheme.colorScheme.error)
                    Button(onClick = { attempt++ }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Retry") }
                }
            }

            Spacer(Modifier.height(4.dp))
            TextButton(
                onClick = sessionManager::changeServer,
                modifier = Modifier.align(Alignment.CenterHorizontally),
            ) {
                Text("Change Server")
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TouchSignedIn(
    graph: AppGraph,
    signedIn: AuthState.SignedIn,
    localPrefs: ProfilePlaybackPrefs,
    onLocalPrefsChanged: (ProfilePlaybackPrefs) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    fun showMessage(message: String) {
        scope.launch {
            snackbar.currentSnackbarData?.dismiss()
            snackbar.showSnackbar(message = message, duration = SnackbarDuration.Short)
        }
    }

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
    var roomsRevision by remember { mutableIntStateOf(0) }
    var unreadNotifications by remember(session) { mutableIntStateOf(0) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var destination by rememberSaveable { mutableStateOf(Destination.HOME) }
    var settingsBack by rememberSaveable { mutableStateOf(Destination.HOME) }
    var roomsBack by rememberSaveable { mutableStateOf(Destination.ACTIVITY) }
    var openJoinByCode by remember { mutableStateOf(false) }
    var selectedList by rememberSaveable { mutableStateOf<String?>(null) }
    var selectedListTitle by rememberSaveable { mutableStateOf<String?>(null) }
    val details = remember { mutableStateListOf<String>() }
    var player by remember { mutableStateOf<PlayerRoute?>(null) }
    var trailer by remember { mutableStateOf<Pair<String, String>?>(null) }
    var external by remember { mutableStateOf<DiscoverItem?>(null) }
    var homeRevision by remember { mutableIntStateOf(0) }
    var libraryRevision by remember { mutableIntStateOf(0) }
    var detailsRevision by remember { mutableIntStateOf(0) }
    var discoveryRevision by remember { mutableIntStateOf(0) }
    var preferencesRevision by remember { mutableIntStateOf(0) }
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
        if (graph.session.current() == session) {
            touchResult { graph.session.refreshMe() }
            touchResult { graph.api.notifications(session) }.onSuccess { unreadNotifications = it.unreadCount }
        }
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
        if (tab != Destination.LISTS) {
            selectedList = null
            selectedListTitle = null
        }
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
            destination == Destination.ISSUES -> select(Destination.ACTIVITY)
            details.isNotEmpty() -> details.removeAt(details.lastIndex)
            destination == Destination.LISTS && selectedList != null -> {
                selectedList = null
                selectedListTitle = null
            }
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
                        DeepLinkAction.PLAY -> play(PlayerRoute(resolved.link.ratingKey))
                        DeepLinkAction.DETAILS -> openDetails(resolved.link.ratingKey)
                    }
                }
                is DeepLinkResult.Rejected -> showMessage(resolved.message)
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
    val currentTab: Destination? = if (destination.isPushedSecondary) null else destination.tab
    val inviteCount = availableRooms?.getOrNull().orEmpty().count { it.invited && it.roomId != activeRoomId }
    val activityBadgeCount = inviteCount + unreadNotifications

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val size = touchWindowSize()
        val navigation = touchNavigation(size.width, size.height)
        val compact = navigation == TouchNavigation.CompactRail
        val splitLibrary = navigation == TouchNavigation.Rail
        val detail = details.lastOrNull().takeUnless { destination.isPushedSecondary }
        val showDetail = detail != null && (destination != Destination.LIBRARY || !splitLibrary)
        val showLibrarySections = !showDetail && destination.tab == Destination.LIBRARY && selectedList == null
        val searchInToolbar = compact && !showDetail && destination == Destination.SEARCH
        val showBackInToolbar = details.isNotEmpty() || selectedList != null || destination.isPushedSecondary
        val profileAction: @Composable () -> Unit = {
            if (casting.isAvailable || casting.isConnected) TouchCastButton(caster)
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
                    leadingIcon = { Icon(painterResource(section.icon), null, Modifier.size(16.dp)) },
                    label = { Text(if (section == Destination.LIBRARY) "Browse" else section.label) },
                )
            }
        }
        val railItems: @Composable () -> Unit = {
            tabs.forEach { tab ->
                NavigationRailItem(
                    selected = tab == currentTab,
                    onClick = { select(tab) },
                    icon = { TouchTabIcon(tab, activityBadgeCount) },
                    label = { Text(tab.label) },
                )
            }
        }
        val castDetailAction: (@Composable () -> Unit)? = if (casting.isAvailable || casting.isConnected) {
            { TouchCastButton(caster, tint = Color.White) }
        } else null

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
                snackbarHost = { SnackbarHost(snackbar) },
                contentWindowInsets = when {
                    showDetail && compact -> WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)
                    showDetail -> WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)
                    else -> ScaffoldDefaults.contentWindowInsets
                },
                topBar = {
                    if (!showDetail && !searchInToolbar) TopAppBar(
                        colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface),
                        title = {
                            when {
                                destination == Destination.HOME -> LumaBrandWordmark(height = if (compact) 30.dp else 36.dp)
                                compact && showLibrarySections -> Row(
                                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) { librarySections() }
                                destination == Destination.LISTS && selectedList != null -> Text(
                                    selectedListTitle ?: "List",
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                else -> Text(
                                    if (destination.tab == Destination.LIBRARY) Destination.LIBRARY.label else destination.label,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        },
                        navigationIcon = {
                            if (showBackInToolbar) {
                                IconButton(onClick = ::back) {
                                    Icon(painterResource(R.drawable.symbol_back), "Back")
                                }
                            }
                        },
                        actions = {
                            if (!destination.isSettings) profileAction()
                        },
                        expandedHeight = if (compact) 52.dp else TopAppBarDefaults.TopAppBarExpandedHeight,
                    )
                },
                bottomBar = {
                    Column {
                        if (casting.isConnected && (casting.item != null || casting.isLoading)) {
                            TouchCastBar(caster, casting, loader)
                        }
                        if (navigation == TouchNavigation.BottomBar && !destination.isPushedSecondary) NavigationBar(
                            containerColor = MaterialTheme.colorScheme.surfaceContainer,
                        ) {
                            tabs.forEach { tab ->
                                NavigationBarItem(
                                    selected = tab == currentTab,
                                    onClick = { select(tab) },
                                    icon = { TouchTabIcon(tab, activityBadgeCount) },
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
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState())
                                        .padding(horizontal = 16.dp, vertical = 2.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) { librarySections() }
                            }
                            Box(Modifier.weight(1f).fillMaxWidth()) {
                                AnimatedContent(
                                    targetState = Triple(destination, detail, selectedList),
                                    contentKey = { (dest, det, list) ->
                                        when {
                                            dest == Destination.LIBRARY -> "library"
                                            det != null -> "details:$det"
                                            dest == Destination.LISTS && list != null -> "list:$list"
                                            else -> dest.name
                                        }
                                    },
                                    transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(120)) },
                                    label = "Touch Screen Transition",
                                ) { (currentDest, currentDetail, currentList) ->
                                    when {
                                        currentDest == Destination.LIBRARY -> screenState.SaveableStateProvider("library") {
                                            TouchLibrary(
                                                api = graph.api,
                                                session = session,
                                                imageLoader = loader,
                                                selection = currentDetail,
                                                onOpen = ::openDetails,
                                                wide = splitLibrary,
                                                compact = compact,
                                                reloadKey = libraryRevision,
                                                details = {
                                                    if (currentDetail != null) screenState.SaveableStateProvider("library:details:$currentDetail") {
                                                        TouchDetails(
                                                            api = graph.api,
                                                            session = session,
                                                            imageLoader = loader,
                                                            ratingKey = currentDetail,
                                                            roomsEnabled = roomsEnabled,
                                                            roomBusy = roomBusy,
                                                            roomError = roomError,
                                                            onOpen = ::openDetails,
                                                            onPlay = ::play,
                                                            onCreateRoom = ::createRoom,
                                                            onTrailer = ::showTrailer,
                                                            reloadKey = detailsRevision,
                                                            compact = compact,
                                                            onWatchedChanged = ::refreshViewingState,
                                                            home = home?.getOrNull(),
                                                            downloadsByKey = downloadsByKey,
                                                            onStartDownload = { title, version, quality -> graph.downloads.start(session, title, version, quality) },
                                                            onStartSeasonDownload = { titles, quality -> graph.downloads.startSeason(session, titles, quality) },
                                                            onViewDownloads = { select(Destination.DOWNLOADS) },
                                                            hideUnwatchedSpoilers = localPrefs.hideUnwatchedSpoilers,
                                                            onBack = if (!splitLibrary) ({ details.removeAt(details.lastIndex) }) else null,
                                                            castAction = if (!splitLibrary) castDetailAction else null,
                                                            onMessage = ::showMessage,
                                                        )
                                                    }
                                                },
                                            )
                                        }
                                        currentDetail != null -> screenState.SaveableStateProvider("details:$currentDetail") {
                                            TouchDetails(
                                                api = graph.api,
                                                session = session,
                                                imageLoader = loader,
                                                ratingKey = currentDetail,
                                                roomsEnabled = roomsEnabled,
                                                roomBusy = roomBusy,
                                                roomError = roomError,
                                                onOpen = ::openDetails,
                                                onPlay = ::play,
                                                onCreateRoom = ::createRoom,
                                                onTrailer = ::showTrailer,
                                                reloadKey = detailsRevision,
                                                compact = compact,
                                                onWatchedChanged = ::refreshViewingState,
                                                home = home?.getOrNull(),
                                                downloadsByKey = downloadsByKey,
                                                onStartDownload = { title, version, quality -> graph.downloads.start(session, title, version, quality) },
                                                onStartSeasonDownload = { titles, quality -> graph.downloads.startSeason(session, titles, quality) },
                                                onViewDownloads = { select(Destination.DOWNLOADS) },
                                                hideUnwatchedSpoilers = localPrefs.hideUnwatchedSpoilers,
                                                onBack = { details.removeAt(details.lastIndex) },
                                                castAction = castDetailAction,
                                                onMessage = ::showMessage,
                                            )
                                        }
                                        currentDest == Destination.SEARCH -> screenState.SaveableStateProvider("search") {
                                            TouchSearch(
                                                api = graph.api,
                                                session = session,
                                                imageLoader = loader,
                                                home = home,
                                                discovery = browse,
                                                onBrowseRetry = ::retryBrowse,
                                                onOpen = ::openDetails,
                                                onExternal = { external = it },
                                                serverMachineId = me?.server?.machineId,
                                                profileUserId = me?.profile?.userId,
                                                toolbarAction = if (searchInToolbar) profileAction else null,
                                            )
                                        }
                                        currentDest == Destination.ROOMS -> screenState.SaveableStateProvider("rooms") {
                                            TouchRooms(
                                                graph = graph,
                                                session = session,
                                                room = room,
                                                imageLoader = loader,
                                                busy = roomBusy,
                                                error = roomError,
                                                availableRooms = availableRooms,
                                                onRoomsRetry = { roomsRevision++ },
                                                openJoinByCode = openJoinByCode,
                                                onJoin = ::join,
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
                                                onMessage = ::showMessage,
                                            )
                                        }
                                        currentDest == Destination.ACTIVITY -> screenState.SaveableStateProvider("activity") {
                                            TouchActivity(
                                                api = graph.api,
                                                session = session,
                                                imageLoader = loader,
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
                                                onIssues = { select(Destination.ISSUES) },
                                                onOpen = ::openDetails,
                                                onExternal = { external = it },
                                                onUnreadCountChanged = { unreadNotifications = it },
                                                compact = compact,
                                            )
                                        }
                                        currentDest == Destination.ISSUES -> screenState.SaveableStateProvider("issues") {
                                            TouchIssues(graph.api, session, loader)
                                        }
                                        currentDest == Destination.WATCHLIST -> screenState.SaveableStateProvider("watchlist") {
                                            TouchWatchlist(graph.api, session, loader, ::openDetails, onExternal = { external = it })
                                        }
                                        currentDest == Destination.DOWNLOADS -> screenState.SaveableStateProvider("downloads") {
                                            TouchDownloads(
                                                downloads = downloads,
                                                imageLoader = loader,
                                                loadArtwork = graph.downloads::artwork,
                                                onPlay = { play(PlayerRoute(it, offline = true)) },
                                                onCancel = graph.downloads::cancel,
                                                onRetry = { graph.downloads.retry(session, it) },
                                                onRemove = graph.downloads::remove,
                                            )
                                        }
                                        currentDest == Destination.LISTS -> screenState.SaveableStateProvider(
                                            if (currentList != null) "list:$currentList" else "lists",
                                        ) {
                                            TouchLists(
                                                api = graph.api,
                                                session = session,
                                                imageLoader = loader,
                                                id = currentList,
                                                viewerUserId = me?.profile?.userId,
                                                onSelect = { id, title ->
                                                    selectedList = id
                                                    selectedListTitle = title
                                                },
                                                onTitleChanged = { selectedListTitle = it },
                                                onBack = {
                                                    selectedList = null
                                                    selectedListTitle = null
                                                },
                                                onOpen = ::openDetails,
                                                onExternal = { external = it },
                                                onMessage = ::showMessage,
                                            )
                                        }
                                        currentDest == Destination.SETTINGS -> screenState.SaveableStateProvider("settings") {
                                            TouchSettings(
                                                graph = graph,
                                                me = me,
                                                imageLoader = loader,
                                                preferences = preferences,
                                                saving = savingPreference,
                                                error = preferenceError,
                                                onReload = { preferencesRevision++ },
                                                onPreferenceChanged = ::updatePreference,
                                                onLocalPrefsChanged = onLocalPrefsChanged,
                                                onProfiles = { destination = Destination.PROFILES },
                                                onAvatars = { destination = Destination.AVATARS },
                                            )
                                        }
                                        currentDest == Destination.PROFILES -> TouchProfiles(graph, session, me, loader, scope, ::back)
                                        currentDest == Destination.AVATARS -> TouchAvatarPicker(graph, session, me, loader, scope)
                                        else -> screenState.SaveableStateProvider("home") {
                                            TouchHome(
                                                api = graph.api,
                                                session = session,
                                                imageLoader = loader,
                                                onOpen = ::openDetails,
                                                homeResult = home,
                                                onHomeRetry = { homeRevision++ },
                                                onPlay = ::play,
                                                onTrailer = ::showTrailer,
                                                discovery = browse,
                                                onDiscoveryRetry = { discoveryRevision++ },
                                                onExternal = { external = it },
                                                onMessage = ::showMessage,
                                                compact = compact,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    external?.let { title ->
        TouchDiscoveryDetails(
            media = title,
            api = graph.api,
            session = session,
            imageLoader = loader,
            requestsEnabled = me?.features?.requests == true,
            onDismiss = { external = null },
            onOpen = { external = null; openDetails(it) },
            onMessage = ::showMessage,
        )
    }
}

@Composable
private fun TouchTabIcon(tab: Destination, badgeCount: Int) {
    BadgedBox(badge = {
        if (tab == Destination.ACTIVITY && badgeCount > 0) Badge(
            modifier = Modifier.semantics {
                contentDescription = if (badgeCount == 1) "1 unread update" else "$badgeCount unread updates"
            },
        ) { Text(if (badgeCount > 99) "99+" else badgeCount.toString()) }
    }) { Icon(painterResource(tab.icon), null, Modifier.size(22.dp)) }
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
    var retry by remember { mutableIntStateOf(0) }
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
