package io.github.jovalle.watchtower.tv.luma.screens

import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.SystemClock
import android.provider.Settings
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import coil3.ImageLoader
import io.github.jovalle.watchtower.tv.BuildConfig
import io.github.jovalle.watchtower.tv.R
import io.github.jovalle.watchtower.tv.api.MeResponse
import io.github.jovalle.watchtower.tv.api.Preferences
import io.github.jovalle.watchtower.tv.api.SessionSnapshot
import io.github.jovalle.watchtower.tv.api.WatchtowerApi
import io.github.jovalle.watchtower.tv.luma.components.LumaAvatar
import io.github.jovalle.watchtower.tv.luma.components.LumaBrandMark
import io.github.jovalle.watchtower.tv.luma.components.LumaClockPill
import io.github.jovalle.watchtower.tv.luma.components.LumaDivider
import io.github.jovalle.watchtower.tv.luma.components.LumaFilterPill
import io.github.jovalle.watchtower.tv.luma.components.LumaMetaChip
import io.github.jovalle.watchtower.tv.luma.components.LumaSheetRow
import io.github.jovalle.watchtower.tv.luma.components.LumaSwitchRow
import io.github.jovalle.watchtower.tv.luma.theme.LumaBrand
import io.github.jovalle.watchtower.tv.luma.theme.LumaColors
import io.github.jovalle.watchtower.tv.luma.theme.LumaDimens
import io.github.jovalle.watchtower.tv.luma.theme.LumaType
import io.github.jovalle.watchtower.tv.remote.shieldShortcutsEnabled
import io.github.jovalle.watchtower.tv.remote.supportsShieldShortcuts
import io.github.jovalle.watchtower.tv.settings.BITRATE_OPTIONS
import io.github.jovalle.watchtower.tv.settings.LANGUAGE_OPTIONS
import io.github.jovalle.watchtower.tv.settings.ProfilePlaybackPrefs
import io.github.jovalle.watchtower.tv.settings.QUALITY_OPTIONS
import io.github.jovalle.watchtower.tv.settings.SubtitleBackground
import io.github.jovalle.watchtower.tv.settings.SubtitleBrightness
import io.github.jovalle.watchtower.tv.settings.SubtitleMode
import io.github.jovalle.watchtower.tv.settings.SubtitleSize
import io.github.jovalle.watchtower.tv.settings.VideoDisplayMode
import io.github.jovalle.watchtower.tv.update.UpdateRow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

private enum class SettingsSection(val title: String) {
    ACCOUNT("My Account"),
    EXPERIENCE("General Experience"),
    PLAYER("Player Experience"),
    VIDEO_AUDIO("Video & Audio"),
    SUBTITLES("Subtitles"),
    REMOTE_SHORTCUTS("Remote Shortcuts"),
    ABOUT("About"),
}

/**
 * Exact Plex 2026.23.0 Pure-Black 2-Pane Floating Settings (`settings.png` & `settings-video-audio.png` parity).
 * Includes AMOLED Black toggle, Spoiler-Free Mode, Video/Audio/HDR Subtitles, and read-only Plex Account info.
 */
@Composable
fun LumaSettingsScreen(
    me: MeResponse?,
    session: SessionSnapshot,
    api: WatchtowerApi,
    localPrefs: ProfilePlaybackPrefs,
    imageLoader: ImageLoader?,
    onUpdateLocalPrefs: (ProfilePlaybackPrefs) -> Unit,
    onSwitchProfile: (() -> Unit)?,
    onChangeServer: () -> Unit,
    onSignOut: () -> Unit,
    onToast: (String) -> Unit,
    onOpenSidebar: () -> Unit = {},
    navigationBlocked: Boolean = false,
) {
    val context = LocalContext.current
    val remoteShortcutsAvailable = remember(context) { supportsShieldShortcuts(context) }
    val scope = rememberCoroutineScope()
    var section by remember { mutableStateOf(SettingsSection.EXPERIENCE) }
    var serverPrefs by remember { mutableStateOf<Preferences?>(null) }
    var liveMe by remember(me) { mutableStateOf(me) }
    var hostLatencyMs by remember { mutableStateOf<Long?>(null) }
    var hostVersion by remember { mutableStateOf<String?>(null) }
    var pingTick by remember { mutableIntStateOf(0) }
    val categoryFocus = remember { SettingsSection.entries.associateWith { FocusRequester() } }
    val detailFocus = remember { FocusRequester() }
    val detailEntry = Modifier.focusRequester(detailFocus)
    val detailScroll = remember(section) { ScrollState(0) }

    fun Modifier.categoryNavigation(target: SettingsSection): Modifier =
        focusRequester(categoryFocus.getValue(target))
            .focusProperties { right = detailFocus }
            .onFocusChanged { if (it.isFocused && !navigationBlocked) section = target }

    fun selectCategory(target: SettingsSection) {
        if (section == target) detailFocus.requestFocus() else section = target
    }
    LaunchedEffect(navigationBlocked) {
        if (!navigationBlocked) categoryFocus.getValue(section).requestFocus()
    }

    LaunchedEffect(session.identityVersion) {
        runCatching { api.preferences(session) }.onSuccess { serverPrefs = it }
    }

    LaunchedEffect(section, pingTick) {
        if (section == SettingsSection.ABOUT) {
            val start = SystemClock.elapsedRealtime()
            runCatching { api.instance(session.baseUrl) }.onSuccess { inst ->
                hostLatencyMs = (SystemClock.elapsedRealtime() - start).coerceAtLeast(1L)
                hostVersion = inst.serverVersion
            }
            runCatching { api.me(session) }.onSuccess { freshMe -> liveMe = freshMe }
        }
    }

    fun toggleServerPref(key: String, newValue: Boolean) {
        scope.launch {
            runCatching {
                api.updatePreferences(session, buildJsonObject { put(key, JsonPrimitive(newValue)) })
            }.onSuccess { updated ->
                serverPrefs = updated
            }.onFailure {
                onToast("Couldn't save preference")
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(LumaColors.Black),
    ) {
        // Dedicated top bar so ambient clock never overlaps the 2-pane rounded card borders
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = LumaDimens.SafeStart, end = LumaDimens.SafeEnd, top = 20.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text("Settings", style = LumaType.ScreenTitle)
            LumaClockPill()
        }

        Row(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(start = LumaDimens.SafeStart, end = LumaDimens.SafeEnd, bottom = 22.dp),
            horizontalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            // Left Categories Pane (`settings.png` exact pure-black rounded card!)
            Column(
                modifier = Modifier
                    .width(248.dp)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(LumaDimens.PanelRadius))
                    .background(LumaColors.PanelBlack)
                    .border(1.dp, LumaColors.BorderHairline, RoundedCornerShape(LumaDimens.PanelRadius))
                    .onPreviewKeyEvent { ev ->
                        if (ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionLeft) {
                            onOpenSidebar()
                            true
                        } else {
                            false
                        }
                    }
                    .padding(horizontal = 16.dp, vertical = 18.dp)
                    .verticalScroll(rememberScrollState())
                    .focusGroup(),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                SettingsGroupHeader("Account")
                LumaSheetRow(
                    label = SettingsSection.ACCOUNT.title,
                    selected = section == SettingsSection.ACCOUNT,
                    modifier = Modifier
                        .padding(start = 10.dp)
                        .categoryNavigation(SettingsSection.ACCOUNT),
                    onClick = { selectCategory(SettingsSection.ACCOUNT) },
                )

                LumaDivider(modifier = Modifier.padding(vertical = 10.dp))
                SettingsGroupHeader("Experience")
                LumaSheetRow(
                    label = SettingsSection.EXPERIENCE.title,
                    selected = section == SettingsSection.EXPERIENCE,
                    modifier = Modifier
                        .padding(start = 10.dp)
                        .categoryNavigation(SettingsSection.EXPERIENCE),
                    onClick = { selectCategory(SettingsSection.EXPERIENCE) },
                )
                LumaSheetRow(
                    label = SettingsSection.PLAYER.title,
                    selected = section == SettingsSection.PLAYER,
                    modifier = Modifier
                        .padding(start = 10.dp)
                        .categoryNavigation(SettingsSection.PLAYER),
                    onClick = { selectCategory(SettingsSection.PLAYER) },
                )
                LumaSheetRow(
                    label = SettingsSection.VIDEO_AUDIO.title,
                    selected = section == SettingsSection.VIDEO_AUDIO,
                    modifier = Modifier
                        .padding(start = 10.dp)
                        .categoryNavigation(SettingsSection.VIDEO_AUDIO),
                    onClick = { selectCategory(SettingsSection.VIDEO_AUDIO) },
                )
                LumaSheetRow(
                    label = SettingsSection.SUBTITLES.title,
                    selected = section == SettingsSection.SUBTITLES,
                    modifier = Modifier
                        .padding(start = 10.dp)
                        .categoryNavigation(SettingsSection.SUBTITLES),
                    onClick = { selectCategory(SettingsSection.SUBTITLES) },
                )

                LumaDivider(modifier = Modifier.padding(vertical = 10.dp))
                SettingsGroupHeader("Advanced")
                if (remoteShortcutsAvailable) {
                    LumaSheetRow(
                        label = SettingsSection.REMOTE_SHORTCUTS.title,
                        selected = section == SettingsSection.REMOTE_SHORTCUTS,
                        modifier = Modifier
                            .padding(start = 10.dp)
                            .categoryNavigation(SettingsSection.REMOTE_SHORTCUTS),
                        onClick = { selectCategory(SettingsSection.REMOTE_SHORTCUTS) },
                    )
                }
                LumaSheetRow(
                    label = SettingsSection.ABOUT.title,
                    selected = section == SettingsSection.ABOUT,
                    modifier = Modifier
                        .padding(start = 10.dp)
                        .categoryNavigation(SettingsSection.ABOUT),
                    onClick = { selectCategory(SettingsSection.ABOUT) },
                )
            }

            // Right Detail Pane (`settings-video-audio.png` pure-black floating card!)
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(LumaDimens.PanelRadius))
                    .background(LumaColors.PanelBlack)
                    .border(1.dp, LumaColors.BorderHairline, RoundedCornerShape(LumaDimens.PanelRadius))
                    .onPreviewKeyEvent { event ->
                        if (event.type == KeyEventType.KeyDown && event.key == Key.DirectionLeft) {
                            categoryFocus.getValue(section).requestFocus()
                        } else {
                            false
                        }
                    }
                    .padding(horizontal = 24.dp, vertical = 22.dp)
                    .verticalScroll(detailScroll)
                    .focusGroup(),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(section.title, style = LumaType.ShelfTitle.copy(fontSize = 18.sp), modifier = Modifier.padding(start = 12.dp, bottom = 10.dp))

                when (section) {
                    SettingsSection.ACCOUNT -> {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            LumaAvatar(
                                thumbUrl = me?.profile?.thumbUrl,
                                title = me?.profile?.title ?: "User",
                                imageLoader = imageLoader,
                                size = 48.dp,
                            )
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(me?.profile?.title ?: me?.account?.title ?: "Plex Account", style = LumaType.ShelfTitle)
                                Text("Server: ${LumaBrand.displayServerName(me?.server?.name)}", style = LumaType.Meta)
                                Text(session.baseUrl.host, style = LumaType.Meta.copy(color = LumaColors.TextMuted))
                            }
                        }
                        Text(
                            text = "Profile picture and account settings come directly from Plex. Update them on plex.tv.",
                            style = LumaType.Meta,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                        )
                        LumaDivider(color = LumaColors.BorderHairline, modifier = Modifier.padding(vertical = 8.dp))
                        if (onSwitchProfile != null) {
                            LumaSheetRow(
                                label = "Switch Plex Home Profile",
                                iconRes = R.drawable.symbol_profile,
                                showChevron = true,
                                onClick = onSwitchProfile,
                            )
                        }
                        LumaSheetRow(
                            label = "Change Server",
                            modifier = detailEntry,
                            iconRes = R.drawable.symbol_link,
                            showChevron = true,
                            onClick = onChangeServer,
                        )
                        LumaSheetRow(
                            label = "Sign Out",
                            iconRes = R.drawable.symbol_logout,
                            onClick = onSignOut,
                        )
                    }

                    SettingsSection.EXPERIENCE -> {
                        LumaSwitchRow(
                            label = "AMOLED Black Canvas",
                            modifier = detailEntry,
                            subtitle = "Use pure #000000 everywhere without artwork ambient washes.",
                            checked = localPrefs.amoledBlack,
                            onToggle = { onUpdateLocalPrefs(localPrefs.copy(amoledBlack = !localPrefs.amoledBlack)) },
                        )
                        LumaSwitchRow(
                            label = "Hide Unwatched Episode Spoilers",
                            subtitle = "Blur thumbnails and hide descriptions for unwatched episodes.",
                            checked = localPrefs.hideUnwatchedSpoilers,
                            onToggle = { onUpdateLocalPrefs(localPrefs.copy(hideUnwatchedSpoilers = !localPrefs.hideUnwatchedSpoilers)) },
                        )
                        serverPrefs?.let { sp ->
                            LumaDivider(color = LumaColors.BorderHairline, modifier = Modifier.padding(vertical = 6.dp))
                            LumaSwitchRow(
                                label = "Show Continue Watching",
                                checked = sp.showContinueWatching,
                                onToggle = { toggleServerPref("showContinueWatching", !sp.showContinueWatching) },
                            )
                            LumaSwitchRow(
                                label = "Show Recently Added",
                                checked = sp.showRecentlyAdded,
                                onToggle = { toggleServerPref("showRecentlyAdded", !sp.showRecentlyAdded) },
                            )
                            LumaSwitchRow(
                                label = "Show Trending",
                                checked = sp.showTrending,
                                onToggle = { toggleServerPref("showTrending", !sp.showTrending) },
                            )
                            LumaSwitchRow(
                                label = "Show Collections",
                                checked = sp.showCollections,
                                onToggle = { toggleServerPref("showCollections", !sp.showCollections) },
                            )
                        }
                    }

                    SettingsSection.PLAYER -> {
                        serverPrefs?.let { sp ->
                            LumaSwitchRow(
                                label = "Auto Skip Intro",
                                checked = sp.autoSkipIntro,
                                onToggle = { toggleServerPref("autoSkipIntro", !sp.autoSkipIntro) },
                            )
                            LumaSwitchRow(
                                label = "Auto Play Next Episode",
                                checked = sp.autoPlayNextEpisode,
                                onToggle = { toggleServerPref("autoPlayNextEpisode", !sp.autoPlayNextEpisode) },
                            )
                        }
                        val modes = VideoDisplayMode.entries
                        LumaSheetRow(
                            label = "Display Mode",
                            modifier = detailEntry,
                            trailing = localPrefs.videoDisplayMode.name.lowercase().replaceFirstChar { it.uppercase() },
                            onClick = {
                                val next = modes[(modes.indexOf(localPrefs.videoDisplayMode) + 1) % modes.size]
                                onUpdateLocalPrefs(localPrefs.copy(videoDisplayMode = next))
                            },
                        )
                        val speeds = listOf(0.75f, 1.0f, 1.25f, 1.5f, 2.0f)
                        LumaSheetRow(
                            label = "Default Playback Speed",
                            trailing = if (localPrefs.playbackSpeed == 1f) "Normal" else "${localPrefs.playbackSpeed}x",
                            onClick = {
                                val cur = speeds.indexOfFirst { kotlin.math.abs(it - localPrefs.playbackSpeed) < 0.05f }.coerceAtLeast(0)
                                onUpdateLocalPrefs(localPrefs.copy(playbackSpeed = speeds[(cur + 1) % speeds.size]))
                            },
                        )
                    }

                    SettingsSection.VIDEO_AUDIO -> {
                        val curQualityIdx = QUALITY_OPTIONS.indexOfFirst { it.value == localPrefs.defaultQuality }.coerceAtLeast(0)
                        LumaSheetRow(
                            label = "Local Quality",
                            modifier = detailEntry,
                            trailing = stringResource(QUALITY_OPTIONS[curQualityIdx].label),
                            onClick = {
                                val next = QUALITY_OPTIONS[(curQualityIdx + 1) % QUALITY_OPTIONS.size]
                                onUpdateLocalPrefs(localPrefs.copy(defaultQuality = next.value ?: "original"))
                            },
                        )
                        val curBitrateIdx = BITRATE_OPTIONS.indexOfFirst { it.value?.toIntOrNull() == localPrefs.maxBitrateKbps }.coerceAtLeast(0)
                        LumaSheetRow(
                            label = "Maximum Bitrate",
                            trailing = stringResource(BITRATE_OPTIONS[curBitrateIdx].label),
                            onClick = {
                                val next = BITRATE_OPTIONS[(curBitrateIdx + 1) % BITRATE_OPTIONS.size]
                                onUpdateLocalPrefs(localPrefs.copy(maxBitrateKbps = next.value?.toIntOrNull()))
                            },
                        )
                        LumaSwitchRow(
                            label = "Refresh Rate Switching",
                            subtitle = "Match TV refresh rate to source frame rate.",
                            checked = localPrefs.matchFrameRate,
                            onToggle = { onUpdateLocalPrefs(localPrefs.copy(matchFrameRate = !localPrefs.matchFrameRate)) },
                        )
                        val curAudioIdx = LANGUAGE_OPTIONS.indexOfFirst { it.value == localPrefs.preferredAudioLanguage }.coerceAtLeast(0)
                        LumaSheetRow(
                            label = "Preferred Audio Language",
                            trailing = stringResource(LANGUAGE_OPTIONS[curAudioIdx].label),
                            onClick = {
                                val next = LANGUAGE_OPTIONS[(curAudioIdx + 1) % LANGUAGE_OPTIONS.size]
                                onUpdateLocalPrefs(localPrefs.copy(preferredAudioLanguage = next.value))
                            },
                        )
                        LumaSwitchRow(
                            label = "Prefer Audio Description",
                            checked = localPrefs.preferAudioDescription,
                            onToggle = { onUpdateLocalPrefs(localPrefs.copy(preferAudioDescription = !localPrefs.preferAudioDescription)) },
                        )
                    }

                    SettingsSection.SUBTITLES -> {
                        val subModes = SubtitleMode.entries
                        LumaSheetRow(
                            label = "Subtitle Mode",
                            modifier = detailEntry,
                            trailing = when (localPrefs.subtitleMode) {
                                SubtitleMode.AUTO -> "Auto"
                                SubtitleMode.ALWAYS -> "Always"
                                SubtitleMode.FORCED_ONLY -> "Forced Only"
                                SubtitleMode.OFF -> "Off"
                            },
                            onClick = {
                                val next = subModes[(subModes.indexOf(localPrefs.subtitleMode) + 1) % subModes.size]
                                onUpdateLocalPrefs(localPrefs.copy(subtitleMode = next))
                            },
                        )
                        val curSubLangIdx = LANGUAGE_OPTIONS.indexOfFirst { it.value == localPrefs.preferredSubtitleLanguage }.coerceAtLeast(0)
                        LumaSheetRow(
                            label = "Preferred Subtitle Language",
                            trailing = stringResource(LANGUAGE_OPTIONS[curSubLangIdx].label),
                            onClick = {
                                val next = LANGUAGE_OPTIONS[(curSubLangIdx + 1) % LANGUAGE_OPTIONS.size]
                                onUpdateLocalPrefs(localPrefs.copy(preferredSubtitleLanguage = next.value))
                            },
                        )
                        val sizes = SubtitleSize.entries
                        LumaSheetRow(
                            label = "Subtitle Size",
                            trailing = localPrefs.subtitleSize.name.lowercase().replaceFirstChar { it.uppercase() },
                            onClick = {
                                val next = sizes[(sizes.indexOf(localPrefs.subtitleSize) + 1) % sizes.size]
                                onUpdateLocalPrefs(localPrefs.copy(subtitleSize = next))
                            },
                        )
                        val brightnesses = SubtitleBrightness.entries
                        LumaSheetRow(
                            label = "HDR Subtitle Brightness",
                            subtitle = "Dim subtitles on OLED / HDR TVs to avoid glare.",
                            trailing = when (localPrefs.subtitleBrightness) {
                                SubtitleBrightness.FULL -> "100% (Full)"
                                SubtitleBrightness.DIM_75 -> "75% (Dimmed)"
                                SubtitleBrightness.DIM_55 -> "55% (OLED Safe)"
                            },
                            onClick = {
                                val next = brightnesses[(brightnesses.indexOf(localPrefs.subtitleBrightness) + 1) % brightnesses.size]
                                onUpdateLocalPrefs(localPrefs.copy(subtitleBrightness = next))
                            },
                        )
                        val bgs = SubtitleBackground.entries
                        LumaSheetRow(
                            label = "Subtitle Background",
                            trailing = localPrefs.subtitleBackground.name.lowercase().replaceFirstChar { it.uppercase() },
                            onClick = {
                                val next = bgs[(bgs.indexOf(localPrefs.subtitleBackground) + 1) % bgs.size]
                                onUpdateLocalPrefs(localPrefs.copy(subtitleBackground = next))
                            },
                        )
                    }

                    SettingsSection.REMOTE_SHORTCUTS -> RemoteShortcutSettings(onToast, detailEntry)

                    SettingsSection.ABOUT -> {
                        val srv = liveMe?.server
                        val plexServerName = LumaBrand.displayServerName(srv?.name)
                        val watchtowerConn = if (session.baseUrl.isHttps) "Direct (HTTPS)" else "Direct (LAN)"

                        // Card 1: Watchtower Client & Host Card
                        AboutTelemetryCard(
                            badge = { LumaBrandMark(size = 42.dp) },
                            title = LumaBrand.appName,
                            subtitle = "Version ${BuildConfig.VERSION_NAME}",
                            tag = LumaBrand.buildChannelLabel,
                            tagTint = if (LumaBrand.isOfficialRelease) LumaColors.Positive else LumaColors.Gold,
                            latencyMs = hostLatencyMs,
                            rows = listOf(
                                "Host" to session.baseUrl.toString().removeSuffix("/"),
                                "Server Version" to (hostVersion ?: srv?.watchtowerVersion ?: "—"),
                                "Connection" to watchtowerConn,
                            ),
                        )

                        Spacer(Modifier.height(10.dp))

                        LumaFilterPill(
                            label = "Refresh Live Latency",
                            modifier = detailEntry.padding(start = 4.dp),
                            iconRes = R.drawable.symbol_refresh,
                            onClick = { pingTick++ },
                        )

                        if (LumaBrand.isOfficialRelease) {
                            UpdateRow()
                            Spacer(Modifier.height(10.dp))
                        }

                        // Card 2: Plex Media Server Card
                        AboutTelemetryCard(
                            badge = { PlexEmblemBadge(size = 42.dp) },
                            title = plexServerName,
                            subtitle = "Plex Media Server",
                            tag = srv?.platform,
                            tagTint = LumaColors.TextSecondary,
                            latencyMs = srv?.latencyMs,
                            rows = listOf(
                                "Version" to (srv?.version ?: "Connected"),
                                "Server URL" to (srv?.url ?: "Managed via Watchtower"),
                                "Connection" to (srv?.connectionType ?: "Direct"),
                            ),
                        )


                    }
                }
            }
        }
    }
}

@Composable
private fun RemoteShortcutSettings(onToast: (String) -> Unit, modifier: Modifier) {
    val context = LocalContext.current
    var enabled by remember(context) { mutableStateOf(shieldShortcutsEnabled(context)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        enabled = shieldShortcutsEnabled(context)
    }

    LumaSheetRow(
        label = "Open Accessibility Settings",
        modifier = modifier,
        subtitle = stringResource(R.string.remote_shortcuts_description),
        trailing = if (enabled) "On" else "Off",
        showChevron = true,
        onClick = {
            try {
                context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            } catch (_: ActivityNotFoundException) {
                onToast("Couldn’t open accessibility settings.")
            } catch (_: SecurityException) {
                onToast("Couldn’t open accessibility settings.")
            }
        },
    )
}

@Composable
private fun SettingsGroupHeader(title: String) {
    Text(
        text = title,
        style = LumaType.Meta.copy(
            color = LumaColors.Gold,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.SemiBold,
        ),
        modifier = Modifier.padding(start = 6.dp, top = 4.dp, bottom = 6.dp),
    )
}

@Composable
private fun AboutTelemetryCard(
    badge: @Composable () -> Unit,
    title: String,
    subtitle: String,
    tag: String? = null,
    tagTint: Color = LumaColors.TextSecondary,
    latencyMs: Long?,
    rows: List<Pair<String, String>>,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(Color(0xFF101115))
            .border(1.dp, LumaColors.BorderHairline, RoundedCornerShape(12.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            badge()
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(title, style = LumaType.ShelfTitle, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (!tag.isNullOrBlank()) {
                        LumaMetaChip(label = tag, tint = tagTint)
                    }
                }
                Text(subtitle, style = LumaType.Meta, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (latencyMs != null) {
                val latColor = when {
                    latencyMs <= 50L -> LumaColors.Positive
                    latencyMs <= 150L -> LumaColors.Gold
                    else -> LumaColors.Warning
                }
                Row(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(latColor.copy(alpha = 0.16f))
                        .border(0.75.dp, latColor.copy(alpha = 0.55f), CircleShape)
                        .padding(horizontal = 9.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Box(Modifier.size(6.dp).clip(CircleShape).background(latColor))
                    Text("${latencyMs} ms", style = LumaType.Micro.copy(color = latColor))
                }
            }
        }
        LumaDivider()
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            rows.forEach { (label, value) ->
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(label, style = LumaType.Micro.copy(color = LumaColors.TextMuted, fontSize = 9.5.sp))
                    Text(value, style = LumaType.Meta.copy(color = LumaColors.TextPrimary), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

/** Crisp Plex Media Server gold chevron badge drawn natively with Canvas. */
@Composable
private fun PlexEmblemBadge(size: androidx.compose.ui.unit.Dp) {
    Box(
        modifier = Modifier
            .size(size)
            .clip(RoundedCornerShape(8.dp))
            .background(Color(0xFF1D1E22))
            .border(1.dp, LumaColors.Gold.copy(alpha = 0.35f), RoundedCornerShape(8.dp)),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.size(size * 0.52f)) {
            val w = this.size.width
            val h = this.size.height
            val path = Path().apply {
                moveTo(w * 0.20f, 0f)
                lineTo(w * 0.54f, 0f)
                lineTo(w * 0.88f, h * 0.50f)
                lineTo(w * 0.54f, h)
                lineTo(w * 0.20f, h)
                lineTo(w * 0.54f, h * 0.50f)
                close()
            }
            drawPath(path, color = LumaColors.Gold)
        }
    }
}
