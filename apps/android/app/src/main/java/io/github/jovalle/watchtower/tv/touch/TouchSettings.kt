package io.github.jovalle.watchtower.tv.touch

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import coil3.ImageLoader
import coil3.compose.AsyncImage
import io.github.jovalle.watchtower.tv.AppGraph
import io.github.jovalle.watchtower.tv.BuildConfig
import io.github.jovalle.watchtower.tv.R
import io.github.jovalle.watchtower.tv.api.ApiException
import io.github.jovalle.watchtower.tv.api.HomeProfile
import io.github.jovalle.watchtower.tv.api.MeResponse
import io.github.jovalle.watchtower.tv.api.Preferences
import io.github.jovalle.watchtower.tv.api.SessionSnapshot
import io.github.jovalle.watchtower.tv.settings.LANGUAGE_OPTIONS
import io.github.jovalle.watchtower.tv.settings.ProfilePlaybackPrefs
import io.github.jovalle.watchtower.tv.settings.QUALITY_OPTIONS
import io.github.jovalle.watchtower.tv.settings.SubtitleMode
import io.github.jovalle.watchtower.tv.settings.VideoDisplayMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

@Composable
internal fun TouchAvatar(title: String?, url: String?, imageLoader: ImageLoader, modifier: Modifier = Modifier) {
    var failed by remember(url) { mutableStateOf(false) }
    var loaded by remember(url) { mutableStateOf(false) }
    Box(
        modifier.clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer),
        contentAlignment = Alignment.Center,
    ) {
        if (url == null || failed || !loaded) {
            val initials = title.orEmpty().trim().split(Regex("\\s+")).take(2)
                .mapNotNull { it.firstOrNull()?.uppercaseChar() }.joinToString("")
            if (initials.isEmpty()) {
                Icon(
                    painterResource(R.drawable.symbol_profile),
                    null,
                    Modifier.size(20.dp),
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            } else {
                Text(initials, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onPrimaryContainer)
            }
        }
        if (url != null && !failed) {
            AsyncImage(
                model = url,
                imageLoader = imageLoader,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
                onSuccess = { loaded = true },
                onError = { failed = true },
            )
        }
    }
}

@Composable
internal fun TouchSettings(
    graph: AppGraph,
    me: MeResponse?,
    imageLoader: ImageLoader,
    preferences: Result<Preferences>?,
    saving: Boolean,
    error: String?,
    onReload: () -> Unit,
    onPreferenceChanged: (String, Boolean) -> Unit,
    onLocalPrefsChanged: (ProfilePlaybackPrefs) -> Unit = {},
    onProfiles: () -> Unit,
    onAvatars: () -> Unit,
) {
    var accountAction by remember { mutableStateOf<String?>(null) }
    val serverId = me?.server?.machineId
    val userId = me?.profile?.userId
    var local by remember(serverId, userId) {
        mutableStateOf(if (serverId != null && userId != null) graph.localPlaybackPrefs.get(serverId, userId) else null)
    }
    val listState = rememberLazyListState()
    val scrolled by remember(listState) {
        derivedStateOf { listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0 }
    }

    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item("account") {
                TouchSettingsSection("Account") {
                    ListItem(
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        leadingContent = { TouchAvatar(me?.profile?.title, me?.profile?.thumbUrl, imageLoader, Modifier.size(54.dp)) },
                        headlineContent = { Text(me?.profile?.title ?: "Account", style = MaterialTheme.typography.titleMedium) },
                        supportingContent = me?.server?.name?.let { name -> { Text(name) } },
                    )
                    SettingsRowDivider()
                    TouchSettingsLink("Change Profile Picture", R.drawable.symbol_profile, enabled = me != null, onClick = onAvatars)
                    if (me?.features?.profiles == true) {
                        SettingsRowDivider()
                        TouchSettingsLink("Switch Plex Home Profile", R.drawable.symbol_group, onClick = onProfiles)
                    }
                }
            }
            val prefs = preferences?.getOrNull()
            if (prefs == null) item("preferences-status") {
                Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainerLow, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (preferences == null) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                        else {
                            Text("Unable to load your preferences.", style = MaterialTheme.typography.bodyMedium)
                            TextButton(onClick = onReload) { Text("Try Again") }
                        }
                    }
                }
            }
            if (error != null || saving) item("save-status") {
                Text(
                    error ?: "Saving…",
                    Modifier.padding(horizontal = 4.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (prefs != null) item("home") {
                TouchSettingsSection("Home & Discovery") {
                    TouchSettingsSwitch("Show Continue Watching", prefs.showContinueWatching, !saving) { onPreferenceChanged("showContinueWatching", it) }
                    SettingsRowDivider()
                    TouchSettingsSwitch("Show Recently Added", prefs.showRecentlyAdded, !saving) { onPreferenceChanged("showRecentlyAdded", it) }
                    SettingsRowDivider()
                    TouchSettingsSwitch("Show Trending", prefs.showTrending, !saving && !prefs.discoveryDisabled) { onPreferenceChanged("showTrending", it) }
                    SettingsRowDivider()
                    TouchSettingsSwitch("Show Collections", prefs.showCollections, !saving) { onPreferenceChanged("showCollections", it) }
                    SettingsRowDivider()
                    TouchSettingsSwitch("Enable Discovery", !prefs.discoveryDisabled, !saving) { onPreferenceChanged("discoveryDisabled", !it) }
                }
            }
            val current = local
            if (current != null && serverId != null && userId != null) {
                fun save(next: ProfilePlaybackPrefs) {
                    graph.localPlaybackPrefs.set(serverId, userId, next)
                    local = next
                    onLocalPrefsChanged(next)
                }
                item("appearance") {
                    TouchSettingsSection("Appearance & Viewing") {
                        TouchSettingsSwitch(
                            label = "AMOLED Black",
                            checked = current.amoledBlack,
                            enabled = true,
                            description = "Use pure black backgrounds on OLED screens.",
                        ) { save(current.copy(amoledBlack = it)) }
                        SettingsRowDivider()
                        TouchSettingsSwitch(
                            label = "Hide Unwatched Spoilers",
                            checked = current.hideUnwatchedSpoilers,
                            enabled = true,
                            description = "Hide plot descriptions for unwatched episodes.",
                        ) { save(current.copy(hideUnwatchedSpoilers = it)) }
                    }
                }
            }
            item("playback") {
                TouchSettingsSection("Playback") {
                    var hasAbove = false
                    if (prefs != null) {
                        TouchSettingsSwitch("Auto Skip Intro", prefs.autoSkipIntro, !saving) { onPreferenceChanged("autoSkipIntro", it) }
                        SettingsRowDivider()
                        TouchSettingsSwitch("Autoplay Next Episode", prefs.autoPlayNextEpisode, !saving) { onPreferenceChanged("autoPlayNextEpisode", it) }
                        hasAbove = true
                    }
                    val activeLocal = local
                    if (activeLocal != null && serverId != null && userId != null) {
                        fun save(next: ProfilePlaybackPrefs) {
                            graph.localPlaybackPrefs.set(serverId, userId, next)
                            local = next
                            onLocalPrefsChanged(next)
                        }
                        if (hasAbove) SettingsRowDivider()
                        val qualityOptions = QUALITY_OPTIONS.map { it.value to stringResource(it.label) }
                        val languageOptions = LANGUAGE_OPTIONS.map { it.value to stringResource(it.label) }
                        TouchSettingsChoice("Video Quality", activeLocal.defaultQuality, qualityOptions) { save(activeLocal.copy(defaultQuality = it ?: "original")) }
                        SettingsRowDivider()
                        TouchSettingsChoice("Audio Language", activeLocal.preferredAudioLanguage, languageOptions) { save(activeLocal.copy(preferredAudioLanguage = it)) }
                        SettingsRowDivider()
                        TouchSettingsChoice("Subtitle Language", activeLocal.preferredSubtitleLanguage, languageOptions) { save(activeLocal.copy(preferredSubtitleLanguage = it)) }
                        SettingsRowDivider()
                        TouchSettingsChoice(
                            "Subtitle Mode", activeLocal.subtitleMode,
                            listOf(SubtitleMode.AUTO to "Automatic", SubtitleMode.ALWAYS to "Always On", SubtitleMode.FORCED_ONLY to "Forced Only", SubtitleMode.OFF to "Off"),
                        ) { save(activeLocal.copy(subtitleMode = it)) }
                        SettingsRowDivider()
                        TouchSettingsChoice(
                            "Display Mode", activeLocal.videoDisplayMode,
                            listOf(VideoDisplayMode.LETTERBOX to "Fit", VideoDisplayMode.STRETCH to "Stretch", VideoDisplayMode.ZOOM to "Zoom"),
                        ) { save(activeLocal.copy(videoDisplayMode = it)) }
                        SettingsRowDivider()
                        TouchSettingsSwitch("Prefer Audio Description", activeLocal.preferAudioDescription, true) { save(activeLocal.copy(preferAudioDescription = it)) }
                    }
                }
            }
            item("server") {
                TouchSettingsSection("Server & App") {
                    ListItem(
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        headlineContent = { Text("App Version") },
                        supportingContent = { Text(BuildConfig.VERSION_NAME) },
                    )
                    SettingsRowDivider()
                    TouchSettingsLink("Change Server", R.drawable.symbol_link) { accountAction = "Change Server" }
                    SettingsRowDivider()
                    TouchSettingsLink("Sign Out", R.drawable.symbol_logout) { accountAction = "Sign Out" }
                }
            }
        }
        AnimatedVisibility(
            visible = scrolled,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.TopCenter).fillMaxWidth(),
        ) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
        }
    }

    accountAction?.let { action ->
        AlertDialog(
            onDismissRequest = { accountAction = null },
            title = { Text("$action?") },
            text = { Text(if (action == "Change Server") "You’ll sign out before connecting to a different Watchtower server." else "This device will be unlinked from Watchtower.") },
            confirmButton = {
                TextButton(onClick = {
                    accountAction = null
                    // Sign-out removes this composition. Finish the server change in the app scope.
                    graph.appScope.launch {
                        graph.session.signOut()
                        if (action == "Change Server") graph.session.changeServer()
                    }
                }) { Text(action) }
            },
            dismissButton = { TextButton(onClick = { accountAction = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun TouchSettingsSection(label: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            label,
            modifier = Modifier.padding(horizontal = 4.dp).semantics { heading() },
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
        )
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(Modifier.fillMaxWidth()) { content() }
        }
    }
}

@Composable
private fun SettingsRowDivider() {
    HorizontalDivider(
        modifier = Modifier.padding(horizontal = 16.dp),
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
    )
}

@Composable
private fun TouchSettingsLink(label: String, icon: Int, enabled: Boolean = true, onClick: () -> Unit) {
    ListItem(
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        headlineContent = { Text(label) },
        leadingContent = { Icon(painterResource(icon), null, Modifier.size(22.dp)) },
        trailingContent = { Icon(painterResource(R.drawable.symbol_chevron), null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant) },
    )
}

@Composable
private fun TouchSettingsSwitch(
    label: String,
    checked: Boolean,
    enabled: Boolean,
    description: String? = null,
    onChange: (Boolean) -> Unit,
) {
    ListItem(
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.toggleable(checked, enabled = enabled, role = Role.Switch, onValueChange = onChange),
        headlineContent = { Text(label) },
        supportingContent = description?.let { { Text(it) } },
        trailingContent = { Switch(checked, onCheckedChange = null, enabled = enabled) },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun <T> TouchSettingsChoice(label: String, value: T, options: List<Pair<T, String>>, onChange: (T) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    ListItem(
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.clickable(role = Role.Button) { expanded = true },
        headlineContent = { Text(label) },
        supportingContent = { Text(options.firstOrNull { it.first == value }?.second ?: "Default") },
        trailingContent = { Icon(painterResource(R.drawable.symbol_chevron), null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant) },
    )
    if (expanded) {
        ModalBottomSheet(
            onDismissRequest = { expanded = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
            Text(
                label,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp).semantics { heading() },
                style = MaterialTheme.typography.titleLarge,
            )
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
                options.forEach { (option, title) ->
                    val selected = option == value
                    ListItem(
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        headlineContent = {
                            Text(
                                title,
                                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                            )
                        },
                        trailingContent = if (selected) ({
                            Icon(painterResource(R.drawable.symbol_check), "Selected", tint = MaterialTheme.colorScheme.primary)
                        }) else null,
                        modifier = Modifier.selectable(selected, role = Role.RadioButton) {
                            expanded = false
                            onChange(option)
                        },
                    )
                }
            }
        }
    }
}

@Composable
internal fun TouchProfiles(
    graph: AppGraph, session: SessionSnapshot, me: MeResponse?, imageLoader: ImageLoader,
    scope: CoroutineScope, onBack: () -> Unit,
) {
    var pinTarget by remember { mutableStateOf<HomeProfile?>(null) }
    var pin by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    fun switch(profile: HomeProfile, enteredPin: String?) {
        if (busy) return
        busy = true
        error = null
        scope.launch {
            try {
                touchResult { graph.session.switchProfile(profile.profileId, enteredPin) }
                    .onFailure {
                        if ((it as? ApiException)?.code == "pin_required") pinTarget = profile
                        else error = it.message ?: "Unable to switch profiles."
                        pin = ""
                    }
            } finally {
                busy = false
            }
        }
    }
    TouchLoad(session, load = { graph.api.profiles(session).items }) { profiles ->
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (profiles.isEmpty()) item { Text("No Plex Home profiles are available.", Modifier.padding(8.dp)) }
            if (error != null && pinTarget == null) item { Text(error.orEmpty(), Modifier.padding(8.dp), color = MaterialTheme.colorScheme.error) }
            items(profiles, key = { it.profileId }) { profile ->
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)),
                ) {
                    ListItem(
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        modifier = Modifier.clickable(enabled = !busy, role = Role.Button) {
                            when {
                                profile.current -> onBack()
                                profile.protected -> { error = null; pinTarget = profile }
                                else -> switch(profile, null)
                            }
                        },
                        leadingContent = {
                            val url = if (profile.current) me?.profile?.thumbUrl ?: profile.thumbUrl else profile.thumbUrl
                            TouchAvatar(profile.title, url, imageLoader, Modifier.size(48.dp))
                        },
                        headlineContent = { Text(profile.title) },
                        supportingContent = {
                            val subtitle = if (profile.current) "Current Profile" else if (profile.protected) "PIN Protected" else null
                            subtitle?.let { Text(it) }
                        },
                        trailingContent = {
                            if (profile.current) Icon(painterResource(R.drawable.symbol_check), "Selected", tint = MaterialTheme.colorScheme.primary)
                            else Icon(painterResource(R.drawable.symbol_chevron), null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        },
                    )
                }
            }
        }
    }
    pinTarget?.let { target ->
        fun dismiss() { if (!busy) { pinTarget = null; pin = ""; error = null } }
        AlertDialog(
            onDismissRequest = ::dismiss,
            title = { Text("Enter Plex Home PIN") },
            text = {
                OutlinedTextField(
                    value = pin,
                    onValueChange = { if (it.length <= 4 && it.all { digit -> digit in '0'..'9' }) { pin = it; error = null } },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("PIN for ${target.title}") },
                    supportingText = error?.let { message -> { Text(message) } },
                    isError = error != null,
                    enabled = !busy,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { if (pin.length == 4) switch(target, pin) }),
                    visualTransformation = PasswordVisualTransformation(),
                )
            },
            confirmButton = { Button(enabled = !busy && pin.length == 4, onClick = { switch(target, pin) }) { Text("Switch Profile") } },
            dismissButton = { TextButton(enabled = !busy, onClick = ::dismiss) { Text("Cancel") } },
        )
    }
}

@Composable
internal fun TouchAvatarPicker(
    graph: AppGraph, session: SessionSnapshot, me: MeResponse?, imageLoader: ImageLoader, scope: CoroutineScope,
) {
    TouchLoad(session, load = { graph.api.avatarSettings(session) }) { initial ->
        var settings by remember { mutableStateOf(initial) }
        var pending by remember { mutableStateOf(false) }
        var error by remember { mutableStateOf<String?>(null) }
        fun choose(id: String?) {
            if (pending || id == settings.avatarId) return
            pending = true
            error = null
            scope.launch {
                try {
                    touchResult { graph.api.selectAvatar(session, id) }
                        .onSuccess { settings = it }
                        .onFailure { error = it.message ?: "Unable to save your profile picture." }
                    if (error == null && graph.session.current() == session) touchResult { graph.session.refreshMe() }
                } finally {
                    pending = false
                }
            }
        }

        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item("plex") {
                Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainerLow) {
                    ListItem(
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        modifier = Modifier.clickable(enabled = !pending, role = Role.Button) { choose(null) },
                        leadingContent = { TouchAvatar(me?.profile?.title, settings.plexThumbUrl, imageLoader, Modifier.size(54.dp)) },
                        headlineContent = { Text("Use Plex Profile Picture") },
                        trailingContent = {
                            if (settings.avatarId == null) Icon(painterResource(R.drawable.symbol_check), "Selected", tint = MaterialTheme.colorScheme.primary)
                        },
                    )
                }
            }
            item("presets") {
                TouchSettingsSection("Watchtower Presets") {
                    FlowRow(
                        modifier = Modifier.fillMaxWidth().padding(14.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        settings.presets.forEach { preset ->
                            OutlinedButton(
                                onClick = { choose(preset.id) },
                                enabled = !pending,
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                            ) {
                                TouchAvatar(preset.label, preset.src, imageLoader, Modifier.size(28.dp))
                                Text(preset.label, Modifier.padding(start = 6.dp, end = 4.dp))
                                if (settings.avatarId == preset.id) {
                                    Icon(painterResource(R.drawable.symbol_check), "Selected", Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
                                }
                            }
                        }
                    }
                }
            }
            if (pending || error != null) item("avatar-status") {
                Text(
                    error ?: "Saving…",
                    Modifier.padding(horizontal = 4.dp),
                    color = if (error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
