package io.github.jovalle.watchtower.tv.touch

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
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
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
    Box(
        modifier.clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer),
        contentAlignment = Alignment.Center,
    ) {
        if (url != null && !failed) {
            AsyncImage(
                model = url,
                imageLoader = imageLoader,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
                onError = { failed = true },
            )
        } else {
            val initials = title.orEmpty().trim().split(Regex("\\s+")).take(2)
                .mapNotNull { it.firstOrNull()?.uppercaseChar() }.joinToString("")
            if (initials.isEmpty()) Icon(painterResource(R.drawable.symbol_profile), null, Modifier.size(20.dp))
            else Text(initials, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onPrimaryContainer)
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
    onProfiles: () -> Unit,
    onAvatars: () -> Unit,
) {
    var accountAction by remember { mutableStateOf<String?>(null) }
    val serverId = me?.server?.machineId
    val userId = me?.profile?.userId
    var local by remember(serverId, userId) {
        mutableStateOf(if (serverId != null && userId != null) graph.localPlaybackPrefs.get(serverId, userId) else null)
    }
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp),
    ) {
        item("account") {
            Column {
                ListItem(
                    leadingContent = { TouchAvatar(me?.profile?.title, me?.profile?.thumbUrl, imageLoader, Modifier.size(54.dp)) },
                    headlineContent = { Text(me?.profile?.title ?: "Account") },
                    supportingContent = me?.server?.name?.let { name -> { Text(name) } },
                )
                TouchSettingsLink("Change Profile Picture", R.drawable.symbol_profile, enabled = me != null, onClick = onAvatars)
                if (me?.features?.profiles == true) TouchSettingsLink("Switch Plex Home Profile", R.drawable.symbol_profile, onClick = onProfiles)
            }
        }
        val prefs = preferences?.getOrNull()
        if (prefs == null) item("preferences-status") {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (preferences == null) CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                else {
                    Text("Unable to load your preferences.")
                    TextButton(onClick = onReload) { Text("Try Again") }
                }
            }
        }
        if (error != null || saving) item("save-status") {
            if (error != null) Text(error, Modifier.padding(20.dp), color = MaterialTheme.colorScheme.error)
            else Text("Saving…", Modifier.padding(20.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (prefs != null) item("home") {
            Column {
                TouchSettingsHeading("Home & Discovery")
                TouchSettingsSwitch("Show Continue Watching", prefs.showContinueWatching, !saving) { onPreferenceChanged("showContinueWatching", it) }
                TouchSettingsSwitch("Show Recently Added", prefs.showRecentlyAdded, !saving) { onPreferenceChanged("showRecentlyAdded", it) }
                TouchSettingsSwitch("Show Trending", prefs.showTrending, !saving && !prefs.discoveryDisabled) { onPreferenceChanged("showTrending", it) }
                TouchSettingsSwitch("Show Collections", prefs.showCollections, !saving) { onPreferenceChanged("showCollections", it) }
                TouchSettingsSwitch("Enable Discovery", !prefs.discoveryDisabled, !saving) { onPreferenceChanged("discoveryDisabled", !it) }
            }
        }
        item("playback") {
            Column {
                TouchSettingsHeading("Playback")
                if (prefs != null) {
                    TouchSettingsSwitch("Auto Skip Intro", prefs.autoSkipIntro, !saving) { onPreferenceChanged("autoSkipIntro", it) }
                    TouchSettingsSwitch("Autoplay Next Episode", prefs.autoPlayNextEpisode, !saving) { onPreferenceChanged("autoPlayNextEpisode", it) }
                }
                val current = local
                if (current != null && serverId != null && userId != null) {
                    fun save(next: ProfilePlaybackPrefs) {
                        graph.localPlaybackPrefs.set(serverId, userId, next)
                        local = next
                    }
                    val qualityOptions = QUALITY_OPTIONS.map { it.value to stringResource(it.label) }
                    val languageOptions = LANGUAGE_OPTIONS.map { it.value to stringResource(it.label) }
                    TouchSettingsChoice("Video Quality", current.defaultQuality, qualityOptions) { save(current.copy(defaultQuality = it ?: "original")) }
                    TouchSettingsChoice("Audio Language", current.preferredAudioLanguage, languageOptions) { save(current.copy(preferredAudioLanguage = it)) }
                    TouchSettingsChoice("Subtitle Language", current.preferredSubtitleLanguage, languageOptions) { save(current.copy(preferredSubtitleLanguage = it)) }
                    TouchSettingsChoice(
                        "Subtitle Mode", current.subtitleMode,
                        listOf(SubtitleMode.AUTO to "Automatic", SubtitleMode.ALWAYS to "Always On", SubtitleMode.FORCED_ONLY to "Forced Only", SubtitleMode.OFF to "Off"),
                    ) { save(current.copy(subtitleMode = it)) }
                    TouchSettingsChoice(
                        "Display Mode", current.videoDisplayMode,
                        listOf(VideoDisplayMode.LETTERBOX to "Fit", VideoDisplayMode.STRETCH to "Stretch", VideoDisplayMode.ZOOM to "Zoom"),
                    ) { save(current.copy(videoDisplayMode = it)) }
                    TouchSettingsSwitch("Prefer Audio Description", current.preferAudioDescription, true) { save(current.copy(preferAudioDescription = it)) }
                }
            }
        }
        item("server") {
            Column {
                TouchSettingsHeading("Server & App")
                ListItem(headlineContent = { Text("App Version") }, supportingContent = { Text(BuildConfig.VERSION_NAME) })
                TouchSettingsLink("Change Server", R.drawable.symbol_link) { accountAction = "Change Server" }
                TouchSettingsLink("Sign Out", R.drawable.symbol_logout) { accountAction = "Sign Out" }
            }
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
private fun TouchSettingsHeading(label: String) {
    HorizontalDivider()
    Text(label, Modifier.padding(start = 16.dp, top = 16.dp, bottom = 4.dp), style = MaterialTheme.typography.titleMedium)
}

@Composable
private fun TouchSettingsLink(label: String, icon: Int, enabled: Boolean = true, onClick: () -> Unit) {
    ListItem(
        modifier = Modifier.clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        headlineContent = { Text(label) },
        leadingContent = { Icon(painterResource(icon), null) },
        trailingContent = { Icon(painterResource(R.drawable.symbol_chevron), null) },
    )
}

@Composable
private fun TouchSettingsSwitch(label: String, checked: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
    ListItem(
        modifier = Modifier.toggleable(checked, enabled = enabled, role = Role.Switch, onValueChange = onChange),
        headlineContent = { Text(label) },
        trailingContent = { Switch(checked, onCheckedChange = null, enabled = enabled) },
    )
}

@Composable
private fun <T> TouchSettingsChoice(label: String, value: T, options: List<Pair<T, String>>, onChange: (T) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        ListItem(
            modifier = Modifier.clickable(role = Role.Button) { expanded = true },
            headlineContent = { Text(label) },
            supportingContent = { Text(options.firstOrNull { it.first == value }?.second ?: "Default") },
            trailingContent = { Icon(painterResource(R.drawable.symbol_chevron), null) },
        )
        DropdownMenu(expanded, onDismissRequest = { expanded = false }) {
            options.forEach { (option, label) ->
                DropdownMenuItem(text = { Text(label) }, onClick = { expanded = false; onChange(option) })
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
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 8.dp)) {
            if (profiles.isEmpty()) item { Text("No Plex Home profiles are available.", Modifier.padding(20.dp)) }
            if (error != null && pinTarget == null) item { Text(error.orEmpty(), Modifier.padding(20.dp), color = MaterialTheme.colorScheme.error) }
            items(profiles, key = { it.profileId }) { profile ->
                ListItem(
                    modifier = Modifier.clickable(enabled = !busy, role = Role.Button) {
                        when {
                            profile.current -> onBack()
                            profile.protected -> { error = null; pinTarget = profile }
                            else -> switch(profile, null)
                        }
                    },
                    leadingContent = {
                        val url = if (profile.current) me?.profile?.thumbUrl ?: profile.thumbUrl else profile.thumbUrl
                        TouchAvatar(profile.title, url, imageLoader, Modifier.size(52.dp))
                    },
                    headlineContent = { Text(profile.title) },
                    supportingContent = {
                        val subtitle = if (profile.current) "Current Profile" else if (profile.protected) "PIN Protected" else null
                        subtitle?.let { Text(it) }
                    },
                    trailingContent = {
                        if (profile.current) Icon(painterResource(R.drawable.symbol_check), null)
                        else Icon(painterResource(R.drawable.symbol_chevron), null)
                    },
                )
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

        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
            item("plex") {
                ListItem(
                    modifier = Modifier.clickable(enabled = !pending, role = Role.Button) { choose(null) },
                    leadingContent = { TouchAvatar(me?.profile?.title, settings.plexThumbUrl, imageLoader, Modifier.size(56.dp)) },
                    headlineContent = { Text("Use Plex Profile Picture") },
                    trailingContent = { if (settings.avatarId == null) Icon(painterResource(R.drawable.symbol_check), "Selected") },
                )
            }
            item("presets") {
                Text("Watchtower Presets", Modifier.padding(16.dp), style = MaterialTheme.typography.titleMedium)
                FlowRow(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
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
                            if (settings.avatarId == preset.id) Icon(painterResource(R.drawable.symbol_check), "Selected", Modifier.size(16.dp))
                        }
                    }
                }
            }
            if (pending || error != null) item("avatar-status") {
                Text(error ?: "Saving…", Modifier.padding(16.dp), color = if (error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
