package io.github.jovalle.watchtower.tv.luma.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.tv.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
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
import kotlinx.coroutines.launch
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** Clean Plex-style pure-black Server Setup screen with Watchtower / Watchtower* wordmark. */
@Composable
fun LumaServerSetupScreen(
    initialAddress: String?,
    message: String?,
    sessionManager: SessionManager,
) {
    val scope = rememberCoroutineScope()
    var address by remember {
        mutableStateOf(
            initialAddress?.takeIf { it.isNotBlank() }
                ?: BuildConfig.DISCOVERY_URL.takeIf { it.isNotBlank() }
                ?: "https://watchtower.zip",
        )
    }
    var busy by remember { mutableStateOf(false) }
    var error by remember(message) { mutableStateOf(message) }

    // Auto-connect if pre-configured discovery URL exists and no prior error
    LaunchedEffect(Unit) {
        if (initialAddress == null && message == null && BuildConfig.DISCOVERY_URL.isNotBlank()) {
            busy = true
            error = sessionManager.chooseServer(BuildConfig.DISCOVERY_URL)
            busy = false
        }
    }

    Box(
        modifier = Modifier.fillMaxSize().background(LumaColors.Black),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .width(460.dp)
                .clip(RoundedCornerShape(LumaDimens.PanelRadius))
                .background(LumaColors.PanelBlack)
                .border(1.dp, LumaColors.BorderHairline, RoundedCornerShape(LumaDimens.PanelRadius))
                .padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            LumaBrandWordmark(height = 32.dp)
            Text("Connect to Your Server", style = LumaType.ShelfTitle)
            Text(
                text = "Enter your ${LumaBrand.appName} server address to link this TV.",
                style = LumaType.Meta,
            )

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(44.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color(0x1EFFFFFF))
                    .border(1.dp, LumaColors.BorderActive, RoundedCornerShape(10.dp))
                    .padding(horizontal = 14.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                BasicTextField(
                    value = address,
                    onValueChange = { address = it },
                    singleLine = true,
                    textStyle = LumaType.NavLabel.copy(color = LumaColors.White, fontSize = 14.sp),
                    cursorBrush = SolidColor(LumaColors.Gold),
                    modifier = Modifier.fillMaxWidth(),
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
                    onClick = {
                        scope.launch {
                            busy = true
                            error = sessionManager.chooseServer(address)
                            busy = false
                        }
                    },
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
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(LumaColors.Black)
            .safeDrawingPadding()
            .padding(horizontal = 24.dp),
    ) {
        val wide = maxWidth >= 560.dp
        val alignment = if (wide) Alignment.Start else Alignment.CenterHorizontally
        val textAlign = if (wide) TextAlign.Start else TextAlign.Center
        val buttonSize = Modifier.heightIn(min = 48.dp)
        val qrSize = when {
            !wide -> 192.dp
            maxHeight < 360.dp -> 144.dp
            else -> 176.dp
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .heightIn(min = maxHeight)
                .padding(top = 20.dp, bottom = 16.dp),
            horizontalAlignment = alignment,
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            LumaBrandWordmark(height = 48.dp)

            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(24.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    horizontalAlignment = alignment,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text("Link This Device", style = LumaType.ScreenTitle, textAlign = textAlign)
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
                            if (onOpenLink != null) {
                                LumaPillButton("Open Pairing Page", primary = true, modifier = buttonSize, onClick = onOpenLink)
                            }
                            if (!wide) PairingQrCode(state.verificationUriComplete, qrSize)
                        }
                        PairingState.Approved -> {
                            LumaSpinner(color = LumaColors.Gold, strokeWidth = 2.5.dp)
                            Text("Signing In…", style = LumaType.ShelfTitle)
                        }
                        PairingState.Denied -> {
                            Text("Sign-in request was declined.", style = LumaType.Meta.copy(color = LumaColors.Danger), textAlign = textAlign)
                            LumaPillButton("Try Again", primary = true, modifier = buttonSize, onClick = onRetry)
                        }
                        PairingState.Expired -> {
                            Text("Link code expired.", style = LumaType.Meta.copy(color = LumaColors.Warning), textAlign = textAlign)
                            LumaPillButton("Get New Code", primary = true, modifier = buttonSize, onClick = onRetry)
                        }
                        is PairingState.Failed -> {
                            Text(state.message, style = LumaType.Meta.copy(color = LumaColors.Danger), textAlign = textAlign)
                            LumaPillButton("Retry", primary = true, modifier = buttonSize, onClick = onRetry)
                        }
                    }
                }

                if (wide && state is PairingState.Waiting) {
                    PairingQrCode(state.verificationUriComplete, qrSize, Modifier.weight(1f))
                }
            }

            LumaPillButton("Change Server", modifier = buttonSize, onClick = onChangeServer)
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

    LaunchedEffect(Unit) {
        loading = true
        runCatching { api.profiles(session) }.onSuccess { profiles = it.items }
        loading = false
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
                                                        error = it.message ?: "Incorrect PIN"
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
                profiles.forEach { prof ->
                    LumaSheetRow(
                        label = prof.title,
                        subtitle = if (prof.protected) "PIN Protected" else if (prof.admin) "Admin" else null,
                        checked = prof.current,
                        iconRes = R.drawable.symbol_profile,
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
