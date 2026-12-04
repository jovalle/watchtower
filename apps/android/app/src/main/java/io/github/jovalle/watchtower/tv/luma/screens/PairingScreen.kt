package io.github.jovalle.watchtower.tv.luma.screens

import android.net.nsd.NsdManager
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.tv.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.jovalle.watchtower.tv.BuildConfig
import io.github.jovalle.watchtower.tv.R
import io.github.jovalle.watchtower.tv.api.HomeProfile
import io.github.jovalle.watchtower.tv.api.ServerAddress
import io.github.jovalle.watchtower.tv.api.SessionSnapshot
import io.github.jovalle.watchtower.tv.api.WatchtowerApi
import io.github.jovalle.watchtower.tv.auth.AuthState
import io.github.jovalle.watchtower.tv.auth.PairingState
import io.github.jovalle.watchtower.tv.auth.SessionManager
import io.github.jovalle.watchtower.tv.luma.components.LumaBrandWordmark
import io.github.jovalle.watchtower.tv.luma.components.LumaPillButton
import io.github.jovalle.watchtower.tv.luma.components.LumaQrCode
import io.github.jovalle.watchtower.tv.luma.components.LumaSheetRow
import io.github.jovalle.watchtower.tv.luma.components.LumaSpinner
import io.github.jovalle.watchtower.tv.luma.theme.LumaBrand
import io.github.jovalle.watchtower.tv.luma.theme.LumaColors
import io.github.jovalle.watchtower.tv.luma.theme.LumaDimens
import io.github.jovalle.watchtower.tv.luma.theme.LumaType
import io.github.jovalle.watchtower.tv.pairing.DiscoveredServer
import io.github.jovalle.watchtower.tv.pairing.discoverServers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** Clean Plex-style pure-black Server Setup screen with Watchtower / Watchtower* wordmark. */
@Composable
fun LumaServerSetupScreen(
    initialAddress: String?,
    message: String?,
    sessionManager: SessionManager,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var address by remember { mutableStateOf(initialAddress.orEmpty()) }
    var busy by remember { mutableStateOf(false) }
    var error by remember(message) { mutableStateOf(message) }
    var inputFocused by remember { mutableStateOf(false) }
    var discovered by remember { mutableStateOf<List<DiscoveredServer>>(emptyList()) }

    fun connectTo(target: String) {
        if (busy) return
        scope.launch {
            busy = true
            error = sessionManager.chooseServer(target)
            busy = false
        }
    }

    // Discover Watchtower servers on the local network (mDNS / NSD)
    LaunchedEffect(Unit) {
        val nsd = runCatching { context.getSystemService(NsdManager::class.java) }.getOrNull()
        runCatching {
            discoverServers(
                manager = nsd,
                allowCleartext = BuildConfig.ALLOW_CLEARTEXT,
                canPair = sessionManager::canPair,
                knownAddresses = listOfNotNull(BuildConfig.DISCOVERY_URL.takeIf { it.isNotBlank() }),
            ) { found ->
                if (discovered.none { it.origin == found.origin }) {
                    discovered = discovered + found
                }
            }
        }
    }

    Box(
        modifier = Modifier.fillMaxSize().background(LumaColors.Black),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .width(480.dp)
                .clip(RoundedCornerShape(LumaDimens.PanelRadius))
                .background(LumaColors.PanelBlack)
                .border(1.dp, LumaColors.BorderHairline, RoundedCornerShape(LumaDimens.PanelRadius))
                .verticalScroll(rememberScrollState())
                .padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            LumaBrandWordmark(height = 32.dp)
            Text("Connect to Your Server", style = LumaType.ShelfTitle)
            Text(
                text = "Enter your ${LumaBrand.appName} server address to link this TV.",
                style = LumaType.Meta,
            )

            if (discovered.isNotEmpty()) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = "Discovered on Local Network",
                        style = LumaType.Micro.copy(color = LumaColors.Gold),
                        modifier = Modifier.padding(start = 6.dp),
                    )
                    discovered.forEach { server ->
                        LumaSheetRow(
                            label = LumaBrand.displayServerName(server.name),
                            subtitle = server.origin.toString().removeSuffix("/"),
                            iconRes = R.drawable.symbol_link,
                            showChevron = true,
                            onClick = {
                                address = server.origin.toString().removeSuffix("/")
                                connectTo(address)
                            },
                        )
                    }
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(44.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color(0x1EFFFFFF))
                    .border(
                        width = if (inputFocused) 2.dp else 1.dp,
                        color = if (inputFocused) LumaColors.White else LumaColors.BorderActive,
                        shape = RoundedCornerShape(10.dp),
                    )
                    .padding(horizontal = 14.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                BasicTextField(
                    value = address,
                    onValueChange = { address = it },
                    singleLine = true,
                    textStyle = LumaType.NavLabel.copy(color = LumaColors.White, fontSize = 14.sp),
                    cursorBrush = SolidColor(LumaColors.Gold),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { connectTo(address) }),
                    modifier = Modifier
                        .fillMaxWidth()
                        .onFocusChanged { inputFocused = it.isFocused },
                )
            }

            if (!error.isNullOrBlank()) {
                Text(error.orEmpty(), style = LumaType.Meta.copy(color = LumaColors.Danger))
            }

            if (busy) {
                LumaSpinner(color = LumaColors.Gold, strokeWidth = 2.5.dp, modifier = Modifier.size(28.dp))
            } else {
                LumaPillButton(
                    label = "Continue",
                    primary = true,
                    onClick = { connectTo(address) },
                )
            }
        }
    }
}

@Composable
fun LumaPairingScreen(
    ready: AuthState.ReadyToPair,
    sessionManager: SessionManager,
    touch: Boolean = false,
) {
    var attempt by remember { mutableIntStateOf(0) }
    var state by remember { mutableStateOf<PairingState>(PairingState.Requesting) }

    LaunchedEffect(ready.baseUrl, attempt) {
        sessionManager.pair().collect { state = it }
    }

    val uriHandler = LocalUriHandler.current
    val link = (state as? PairingState.Waiting)?.verificationUriComplete?.toHttpUrlOrNull()
        ?.takeIf { touch && ServerAddress.sameOrigin(it, ready.baseUrl) }

    LumaPairingPanel(
        state = state,
        serverHost = ready.baseUrl.host,
        message = ready.message,
        onRetry = { attempt++ },
        onChangeServer = sessionManager::changeServer,
        onOpenLink = link?.let { { runCatching { uriHandler.openUri(it.toString()) } } },
    )
}

@Composable
internal fun LumaPairingPanel(
    state: PairingState,
    serverHost: String,
    message: String?,
    onRetry: () -> Unit,
    onChangeServer: () -> Unit,
    onOpenLink: (() -> Unit)? = null,
) {
    val primaryActionFocus = remember { FocusRequester() }
    val changeServerFocus = remember { FocusRequester() }
    var expiresRemainingSec by remember(state) {
        mutableLongStateOf(
            (state as? PairingState.Waiting)?.let {
                ((it.expiresAtElapsedMs - SystemClock.elapsedRealtime()) / 1000L).coerceAtLeast(0L)
            } ?: 0L,
        )
    }

    LaunchedEffect(state) {
        if (state is PairingState.Waiting) {
            while (true) {
                val rem = ((state.expiresAtElapsedMs - SystemClock.elapsedRealtime()) / 1000L).coerceAtLeast(0L)
                expiresRemainingSec = rem
                if (rem <= 0L) break
                delay(1000L)
            }
        }
    }

    LaunchedEffect(state, onOpenLink != null) {
        delay(50L)
        when (state) {
            PairingState.Denied, PairingState.Expired, is PairingState.Failed -> {
                runCatching { primaryActionFocus.requestFocus() }
            }
            is PairingState.Waiting -> {
                if (onOpenLink != null) runCatching { primaryActionFocus.requestFocus() }
                else runCatching { changeServerFocus.requestFocus() }
            }
            else -> runCatching { changeServerFocus.requestFocus() }
        }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(LumaColors.Black)
            .safeDrawingPadding(),
    ) {
        val wide = maxWidth >= 560.dp
        val alignment = if (wide) Alignment.Start else Alignment.CenterHorizontally
        val textAlign = if (wide) TextAlign.Start else TextAlign.Center
        val buttonSize = Modifier.heightIn(min = 48.dp)
        val qrSize = when {
            !wide -> 192.dp
            maxHeight < 400.dp -> 144.dp
            else -> 208.dp
        }
        val horizontalInset = if (wide) LumaDimens.SafeStart else 24.dp
        val verticalInset = if (wide) 28.dp else 16.dp

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .heightIn(min = maxHeight)
                .padding(horizontal = horizontalInset, vertical = verticalInset),
            horizontalAlignment = alignment,
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            LumaBrandWordmark(height = 48.dp)

            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(24.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    horizontalAlignment = alignment,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text("Sign In with Plex", style = LumaType.ScreenTitle, textAlign = textAlign)
                    if (!message.isNullOrBlank()) {
                        Text(message, style = LumaType.Meta.copy(color = LumaColors.Gold), textAlign = textAlign)
                    }

                    when (state) {
                        PairingState.Requesting -> {
                            LumaSpinner(color = LumaColors.Gold, strokeWidth = 2.5.dp)
                            Text("Requesting Link Code…", style = LumaType.Meta, textAlign = textAlign)
                            Text(serverHost, style = LumaType.Meta, textAlign = textAlign)
                        }
                        is PairingState.Waiting -> {
                            Column(
                                horizontalAlignment = alignment,
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text("Enter this code in your browser at", style = LumaType.Meta, textAlign = textAlign)
                                Text(
                                    state.verificationUri,
                                    style = LumaType.NavLabel.copy(color = LumaColors.White),
                                    textAlign = textAlign,
                                )
                            }
                            BasicText(
                                text = state.userCode,
                                style = LumaType.Display.copy(
                                    color = LumaColors.Gold,
                                    letterSpacing = 2.sp,
                                    lineHeight = 40.sp,
                                    textDirection = TextDirection.Ltr,
                                ),
                                maxLines = 1,
                                softWrap = false,
                                autoSize = TextAutoSize.StepBased(minFontSize = 12.sp, maxFontSize = 34.sp),
                            )
                            if (expiresRemainingSec > 0L) {
                                val mins = expiresRemainingSec / 60L
                                val secs = expiresRemainingSec % 60L
                                Text(
                                    text = "Expires in %d:%02d".format(mins, secs),
                                    style = LumaType.Meta.copy(color = LumaColors.TextSecondary),
                                    textAlign = textAlign,
                                )
                            }
                            if (onOpenLink != null) {
                                LumaPillButton(
                                    "Open Pairing Page",
                                    primary = true,
                                    modifier = buttonSize.focusRequester(primaryActionFocus),
                                    onClick = onOpenLink,
                                )
                            }
                            if (!wide) PairingQrCode(state.verificationUriComplete, qrSize)
                        }
                        PairingState.Approved -> {
                            LumaSpinner(color = LumaColors.Gold, strokeWidth = 2.5.dp)
                            Text("Signing In…", style = LumaType.ShelfTitle)
                        }
                        PairingState.Denied -> {
                            Text("Sign-in request was declined.", style = LumaType.Meta.copy(color = LumaColors.Danger), textAlign = textAlign)
                            LumaPillButton("Try Again", primary = true, modifier = buttonSize.focusRequester(primaryActionFocus), onClick = onRetry)
                        }
                        PairingState.Expired -> {
                            Text("Link code expired.", style = LumaType.Meta.copy(color = LumaColors.Warning), textAlign = textAlign)
                            LumaPillButton("Get New Code", primary = true, modifier = buttonSize.focusRequester(primaryActionFocus), onClick = onRetry)
                        }
                        is PairingState.Failed -> {
                            Text(state.message, style = LumaType.Meta.copy(color = LumaColors.Danger), textAlign = textAlign)
                            LumaPillButton("Retry", primary = true, modifier = buttonSize.focusRequester(primaryActionFocus), onClick = onRetry)
                        }
                    }
                }

                if (wide && state is PairingState.Waiting) {
                    PairingQrCode(state.verificationUriComplete, qrSize, Modifier.weight(1f))
                }
            }

            LumaPillButton(
                "Use Another Watchtower",
                modifier = buttonSize.focusRequester(changeServerFocus),
                onClick = onChangeServer,
            )
        }
    }
}

@Composable
private fun PairingQrCode(uri: String, size: Dp, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        LumaQrCode(
            value = uri,
            contentDescription = "QR code for the Watchtower pairing page",
            size = size,
        )
        Text("Scan with another device", style = LumaType.Meta, textAlign = TextAlign.Center)
    }
}

/** Plex Home Profile Picker Overlay. */
@Composable
fun LumaProfilePickerOverlay(
    session: SessionSnapshot,
    api: WatchtowerApi,
    sessionManager: SessionManager,
    onDismiss: () -> Unit,
    onSwitched: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var profiles by remember { mutableStateOf<List<HomeProfile>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var pinTarget by remember { mutableStateOf<HomeProfile?>(null) }
    var pin by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    val firstProfileFocus = remember { FocusRequester() }
    val firstPinFocus = remember { FocusRequester() }

    BackHandler {
        if (pinTarget != null) {
            pinTarget = null
            pin = ""
            error = null
        } else {
            onDismiss()
        }
    }

    LaunchedEffect(Unit) {
        loading = true
        runCatching { api.profiles(session) }.onSuccess { profiles = it.items }
        loading = false
    }

    LaunchedEffect(loading, pinTarget, profiles.isNotEmpty()) {
        if (loading) return@LaunchedEffect
        delay(50L)
        if (pinTarget != null) {
            runCatching { firstPinFocus.requestFocus() }
        } else if (profiles.isNotEmpty()) {
            runCatching { firstProfileFocus.requestFocus() }
        }
    }

    Box(
        modifier = Modifier.fillMaxSize().background(Color(0xD8000000)),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .width(380.dp)
                .clip(RoundedCornerShape(LumaDimens.PanelRadius))
                .background(LumaColors.PanelBlack)
                .border(1.dp, LumaColors.BorderHairline, RoundedCornerShape(LumaDimens.PanelRadius))
                .focusGroup()
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(if (pinTarget != null) "Enter PIN for ${pinTarget!!.title}" else "Switch Profile", style = LumaType.ShelfTitle)
            if (error != null) {
                Text(error.orEmpty(), style = LumaType.Meta.copy(color = LumaColors.Danger))
            }
            if (loading) {
                LumaSpinner(color = LumaColors.Gold, strokeWidth = 2.dp, modifier = Modifier.size(24.dp))
            } else if (pinTarget != null) {
                Text(
                    text = "●".repeat(pin.length) + "○".repeat((4 - pin.length).coerceAtLeast(0)),
                    style = LumaType.Display.copy(color = LumaColors.Gold, letterSpacing = 8.sp),
                )
                val rows = listOf(listOf("1", "2", "3"), listOf("4", "5", "6"), listOf("7", "8", "9"), listOf("Clear", "0", "OK"))
                rows.forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        row.forEach { digit ->
                            LumaPillButton(
                                label = digit,
                                primary = digit == "OK",
                                modifier = if (digit == "1") Modifier.focusRequester(firstPinFocus) else Modifier,
                                onClick = {
                                    when (digit) {
                                        "Clear" -> pin = ""
                                        "OK" -> {
                                            val target = pinTarget ?: return@LumaPillButton
                                            scope.launch {
                                                error = null
                                                runCatching { sessionManager.switchProfile(target.profileId, pin) }
                                                    .onSuccess { onSwitched() }
                                                    .onFailure {
                                                        error = it.message ?: "Incorrect PIN."
                                                        pin = ""
                                                    }
                                            }
                                        }
                                        else -> if (pin.length < 4) pin += digit
                                    }
                                },
                            )
                        }
                    }
                }
            } else {
                profiles.forEachIndexed { idx, prof ->
                    LumaSheetRow(
                        label = prof.title,
                        subtitle = if (prof.protected) "PIN Protected" else if (prof.admin) "Admin" else null,
                        checked = prof.current,
                        iconRes = R.drawable.symbol_profile,
                        modifier = if (idx == 0) Modifier.focusRequester(firstProfileFocus) else Modifier,
                        onClick = {
                            if (prof.current) {
                                onDismiss()
                            } else if (prof.protected) {
                                pinTarget = prof
                                pin = ""
                            } else {
                                scope.launch {
                                    runCatching { sessionManager.switchProfile(prof.profileId, null) }
                                        .onSuccess { onSwitched() }
                                        .onFailure { error = it.message }
                                }
                            }
                        },
                    )
                }
            }
            Spacer(Modifier.height(4.dp))
            LumaPillButton("Cancel", onClick = onDismiss)
        }
    }
}
