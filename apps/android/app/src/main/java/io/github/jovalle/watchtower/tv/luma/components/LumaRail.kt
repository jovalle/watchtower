package io.github.jovalle.watchtower.tv.luma.components

import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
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
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.ImageLoader
import io.github.jovalle.watchtower.tv.R
import io.github.jovalle.watchtower.tv.api.LibrarySection
import io.github.jovalle.watchtower.tv.api.MeResponse
import io.github.jovalle.watchtower.tv.luma.components.LumaDivider
import io.github.jovalle.watchtower.tv.luma.theme.LumaBrand
import io.github.jovalle.watchtower.tv.luma.theme.LumaColors
import io.github.jovalle.watchtower.tv.luma.theme.LumaDimens
import io.github.jovalle.watchtower.tv.luma.theme.LumaType
import kotlinx.coroutines.delay

sealed interface LumaNavDestination {
    data object Home : LumaNavDestination
    data object Search : LumaNavDestination
    data object Discover : LumaNavDestination
    data object WatchTogether : LumaNavDestination
    data object MyLists : LumaNavDestination
    data class Library(val sectionId: String, val title: String, val type: String) : LumaNavDestination
    data object Playlists : LumaNavDestination
    data object Requests : LumaNavDestination
    data object Issues : LumaNavDestination
    data object Notifications : LumaNavDestination
    data object Settings : LumaNavDestination
}

/**
 * Exact Plex 2026.23.0 collapsed vertically-centered floating pill rail (`home.png` / `movie-details.png`).
 * Pressing D-pad Left from the leftmost screen content opens the full sidebar drawer.
 */
@Composable
fun LumaCollapsedRailCapsule(
    me: MeResponse?,
    imageLoader: ImageLoader?,
    activeDestination: LumaNavDestination,
    unreadNotifications: Int,
    activeRoomsCount: Int,
    modifier: Modifier = Modifier,
) {
    val avatarUrl = me?.profile?.thumbUrl
    val username = me?.profile?.title ?: me?.account?.title ?: LumaBrand.appName
    val secondaryActiveIcon: Pair<Int, String>? = when (activeDestination) {
        LumaNavDestination.Discover -> R.drawable.symbol_grid to "Discover"
        LumaNavDestination.WatchTogether -> R.drawable.symbol_group to "Watch Together"
        LumaNavDestination.MyLists -> R.drawable.symbol_bookmark to "My Lists"
        LumaNavDestination.Playlists -> R.drawable.symbol_list to "Playlists"
        LumaNavDestination.Requests -> R.drawable.symbol_requests to "Requests"
        LumaNavDestination.Issues -> R.drawable.symbol_issues to "Issues"
        LumaNavDestination.Notifications -> R.drawable.symbol_bell to "Notifications"
        LumaNavDestination.Settings -> R.drawable.symbol_settings to "Settings"
        else -> null
    }

    // Pure visual rail capsule (never traps D-pad focus; pressing Left from any screen expands the sidebar directly)
    Column(
        modifier = modifier
            .padding(start = 20.dp)
            .width(LumaDimens.RailCapsuleWidth)
            .clip(RoundedCornerShape(19.dp))
            .background(LumaColors.RailCapsule)
            .border(1.dp, LumaColors.BorderHairline, RoundedCornerShape(19.dp))
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box {
            LumaAvatar(
                thumbUrl = avatarUrl,
                title = username,
                imageLoader = imageLoader,
                size = 26.dp,
            )
            if (unreadNotifications > 0 || activeRoomsCount > 0) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(LumaColors.Gold),
                )
            }
        }
        Icon(
            painter = painterResource(R.drawable.symbol_search),
            contentDescription = "Search",
            tint = if (activeDestination == LumaNavDestination.Search) LumaColors.White else LumaColors.TextSecondary,
            modifier = Modifier.size(16.dp),
        )
        Icon(
            painter = painterResource(R.drawable.symbol_home),
            contentDescription = "Home",
            tint = if (activeDestination == LumaNavDestination.Home) LumaColors.White else LumaColors.TextSecondary,
            modifier = Modifier.size(16.dp),
        )
        Icon(
            painter = painterResource(R.drawable.symbol_menu),
            contentDescription = "Libraries",
            tint = if (activeDestination is LumaNavDestination.Library) LumaColors.White else LumaColors.TextSecondary,
            modifier = Modifier.size(16.dp),
        )
        if (secondaryActiveIcon != null) {
            Box(
                modifier = Modifier
                    .size(26.dp)
                    .clip(CircleShape)
                    .background(Color(0x28FFFFFF))
                    .border(1.dp, LumaColors.BorderActive, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(secondaryActiveIcon.first),
                    contentDescription = secondaryActiveIcon.second,
                    tint = LumaColors.White,
                    modifier = Modifier.size(15.dp),
                )
            }
        }
    }
}

/**
 * Exact Plex 2026.23.0 expanded floating pure-black sidebar (`sidebar.png` + `profile-menu.png`).
 */
@Composable
fun LumaExpandedSidebarOverlay(
    visible: Boolean,
    me: MeResponse?,
    imageLoader: ImageLoader?,
    libraries: List<LibrarySection>,
    activeDestination: LumaNavDestination,
    unreadNotifications: Int,
    activeRoomsCount: Int,
    discoveryEnabled: Boolean,
    requestsEnabled: Boolean,
    roomsEnabled: Boolean,
    onSelect: (LumaNavDestination) -> Unit,
    onSwitchProfile: (() -> Unit)?,
    onChangeServer: () -> Unit,
    onSignOut: () -> Unit,
    onDismiss: () -> Unit,
    allowSystemBackExit: Boolean = false,
) {
    var profileMenuOpen by remember(visible) { mutableStateOf(false) }
    var accountInfoOpen by remember(visible) { mutableStateOf(false) }
    var profileRowFocused by remember(visible) { mutableStateOf(false) }
    val activeFocusRequester = remember { FocusRequester() }
    val fallbackFocusRequester = remember { FocusRequester() }
    val profileRowFocusRequester = remember { FocusRequester() }
    val profileFirstFocus = remember { FocusRequester() }

    BackHandler(enabled = visible && (accountInfoOpen || profileMenuOpen || !allowSystemBackExit)) {
        when {
            accountInfoOpen -> accountInfoOpen = false
            profileMenuOpen -> {
                profileMenuOpen = false
                runCatching { profileRowFocusRequester.requestFocus() }
            }
            else -> onDismiss()
        }
    }

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(150)),
        exit = fadeOut(tween(140)),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0x9A000000))
                .onPreviewKeyEvent { event ->
                    if (event.type == KeyEventType.KeyDown && event.key == Key.DirectionRight && !profileMenuOpen && !accountInfoOpen) {
                        if (profileRowFocused) {
                            profileMenuOpen = true
                        } else {
                            onDismiss()
                        }
                        true
                    } else {
                        false
                    }
                },
        ) {
            Row(
                modifier = Modifier
                    .fillMaxHeight()
                    .padding(LumaDimens.PanelInset),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                // Primary Plex Sidebar Panel (exact 196dp pure black rounded card)
                AnimatedVisibility(
                    visible = visible,
                    enter = slideInHorizontally(tween(160)) { -it / 2 },
                    exit = slideOutHorizontally(tween(130)) { -it / 2 },
                ) {
                    val username = me?.profile?.title ?: me?.account?.title ?: "User"
                    val serverName = LumaBrand.displayServerName(me?.server?.name)

                    Column(
                        modifier = Modifier
                            .width(LumaDimens.RailWidthExpanded)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(LumaDimens.PanelRadius))
                            .background(LumaColors.PanelBlack)
                            .border(1.dp, LumaColors.BorderHairline, RoundedCornerShape(LumaDimens.PanelRadius))
                            .padding(horizontal = 12.dp, vertical = 14.dp),
                    ) {
                        // Top Plex Profile Header (`[Avatar] jayroglyph   >`)
                        SidebarProfileRow(
                            username = username,
                            avatarUrl = me?.profile?.thumbUrl,
                            imageLoader = imageLoader,
                            active = profileMenuOpen,
                            focusRequester = profileRowFocusRequester,
                            onFocusChanged = { profileRowFocused = it },
                            onClick = { profileMenuOpen = !profileMenuOpen },
                        )

                        Spacer(Modifier.height(6.dp))

                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            SidebarNavItem(
                                label = "My Lists",
                                iconRes = R.drawable.symbol_bookmark,
                                selected = activeDestination == LumaNavDestination.MyLists,
                                focusRequester = if (activeDestination == LumaNavDestination.MyLists) activeFocusRequester else null,
                                onClick = { onSelect(LumaNavDestination.MyLists) },
                            )
                            SidebarNavItem(
                                label = "Search",
                                iconRes = R.drawable.symbol_search,
                                selected = activeDestination == LumaNavDestination.Search,
                                focusRequester = if (activeDestination == LumaNavDestination.Search) activeFocusRequester else null,
                                onClick = { onSelect(LumaNavDestination.Search) },
                            )
                            SidebarNavItem(
                                label = "Home",
                                iconRes = R.drawable.symbol_home,
                                selected = activeDestination == LumaNavDestination.Home,
                                focusRequester = if (activeDestination == LumaNavDestination.Home) activeFocusRequester else fallbackFocusRequester,
                                onClick = { onSelect(LumaNavDestination.Home) },
                            )
                            if (discoveryEnabled) {
                                SidebarNavItem(
                                    label = "Discover",
                                    iconRes = R.drawable.symbol_grid,
                                    selected = activeDestination == LumaNavDestination.Discover,
                                    focusRequester = if (activeDestination == LumaNavDestination.Discover) activeFocusRequester else null,
                                    onClick = { onSelect(LumaNavDestination.Discover) },
                                )
                            }
                            if (roomsEnabled) {
                                SidebarNavItem(
                                    label = "Watch Together",
                                    iconRes = R.drawable.symbol_group,
                                    selected = activeDestination == LumaNavDestination.WatchTogether,
                                    badge = activeRoomsCount.takeIf { it > 0 }?.toString(),
                                    focusRequester = if (activeDestination == LumaNavDestination.WatchTogether) activeFocusRequester else null,
                                    onClick = { onSelect(LumaNavDestination.WatchTogether) },
                                )
                            }

                            // Libraries Section Divider (exact Plex style!)
                            SidebarSectionDivider(label = "Libraries")

                            libraries.forEach { section ->
                                val dest = LumaNavDestination.Library(section.sectionId, section.title, section.type)
                                val icon = if (section.type == "show") R.drawable.symbol_shows else R.drawable.symbol_movies
                                val isSelected = (activeDestination as? LumaNavDestination.Library)?.sectionId == section.sectionId
                                SidebarNavItem(
                                    label = section.title,
                                    iconRes = icon,
                                    selected = isSelected,
                                    focusRequester = if (isSelected) activeFocusRequester else null,
                                    onClick = { onSelect(dest) },
                                )
                            }
                            SidebarNavItem(
                                label = "Playlists",
                                iconRes = R.drawable.symbol_list,
                                selected = activeDestination == LumaNavDestination.Playlists,
                                focusRequester = if (activeDestination == LumaNavDestination.Playlists) activeFocusRequester else null,
                                onClick = { onSelect(LumaNavDestination.Playlists) },
                            )

                            // More Section Divider
                            SidebarSectionDivider(label = "More")

                            if (requestsEnabled) {
                                SidebarNavItem(
                                    label = "Requests",
                                    iconRes = R.drawable.symbol_requests,
                                    selected = activeDestination == LumaNavDestination.Requests,
                                    focusRequester = if (activeDestination == LumaNavDestination.Requests) activeFocusRequester else null,
                                    onClick = { onSelect(LumaNavDestination.Requests) },
                                )
                                SidebarNavItem(
                                    label = "Issues",
                                    iconRes = R.drawable.symbol_issues,
                                    selected = activeDestination == LumaNavDestination.Issues,
                                    focusRequester = if (activeDestination == LumaNavDestination.Issues) activeFocusRequester else null,
                                    onClick = { onSelect(LumaNavDestination.Issues) },
                                )
                            }
                            SidebarNavItem(
                                label = "Notifications",
                                iconRes = R.drawable.symbol_bell,
                                selected = activeDestination == LumaNavDestination.Notifications,
                                badge = unreadNotifications.takeIf { it > 0 }?.toString(),
                                focusRequester = if (activeDestination == LumaNavDestination.Notifications) activeFocusRequester else null,
                                onClick = { onSelect(LumaNavDestination.Notifications) },
                            )
                            SidebarNavItem(
                                label = "Settings",
                                iconRes = R.drawable.symbol_settings,
                                selected = activeDestination == LumaNavDestination.Settings,
                                focusRequester = if (activeDestination == LumaNavDestination.Settings) activeFocusRequester else null,
                                onClick = { onSelect(LumaNavDestination.Settings) },
                            )
                        }

                        // Subtle Brand Footer (`W* Watchtower*` / `Watchtower`)
                        LumaDivider(
                            color = LumaColors.BorderHairline,
                            thickness = 0.75.dp,
                            modifier = Modifier.padding(vertical = 8.dp),
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            LumaBrandMark(size = 20.dp)
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = LumaBrand.appName,
                                    style = LumaType.Micro.copy(color = LumaColors.TextPrimary, fontWeight = FontWeight.Bold),
                                    maxLines = 1,
                                )
                                Text(
                                    text = serverName,
                                    style = LumaType.Micro.copy(color = LumaColors.TextMuted, fontSize = 9.sp),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }

                // Adjacent Plex Profile Sub-Panel (exact `profile-menu.png` parity!)
                AnimatedVisibility(
                    visible = profileMenuOpen,
                    enter = fadeIn(tween(130)) + slideInHorizontally(tween(150)) { -24 },
                    exit = fadeOut(tween(110)),
                ) {
                    Column(
                        modifier = Modifier
                            .width(210.dp)
                            .clip(RoundedCornerShape(LumaDimens.PanelRadius))
                            .background(LumaColors.PanelBlack)
                            .border(1.dp, LumaColors.BorderHairline, RoundedCornerShape(LumaDimens.PanelRadius))
                            .onPreviewKeyEvent { ev ->
                                if (ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionLeft) {
                                    accountInfoOpen = false
                                    profileMenuOpen = false
                                    runCatching { profileRowFocusRequester.requestFocus() }
                                    true
                                } else {
                                    false
                                }
                            }
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        if (onSwitchProfile != null) {
                            LumaSheetRow(
                                label = "Switch Profile",
                                iconRes = R.drawable.symbol_profile,
                                modifier = Modifier.focusRequester(profileFirstFocus),
                                onClick = {
                                    profileMenuOpen = false
                                    onDismiss()
                                    onSwitchProfile()
                                },
                            )
                        }
                        LumaSheetRow(
                            label = "Account Info",
                            iconRes = R.drawable.symbol_info,
                            modifier = if (onSwitchProfile == null) Modifier.focusRequester(profileFirstFocus) else Modifier,
                            onClick = { accountInfoOpen = !accountInfoOpen },
                        )
                        LumaSheetRow(
                            label = "Notifications",
                            iconRes = R.drawable.symbol_bell,
                            trailing = unreadNotifications.takeIf { it > 0 }?.toString(),
                            onClick = {
                                profileMenuOpen = false
                                onSelect(LumaNavDestination.Notifications)
                            },
                        )
                        LumaSheetRow(
                            label = "Settings",
                            iconRes = R.drawable.symbol_settings,
                            onClick = {
                                profileMenuOpen = false
                                onSelect(LumaNavDestination.Settings)
                            },
                        )
                        LumaSheetRow(
                            label = "Change Server",
                            iconRes = R.drawable.symbol_link,
                            onClick = {
                                profileMenuOpen = false
                                onDismiss()
                                onChangeServer()
                            },
                        )
                        LumaSheetRow(
                            label = "Sign Out",
                            iconRes = R.drawable.symbol_logout,
                            onClick = {
                                profileMenuOpen = false
                                onDismiss()
                                onSignOut()
                            },
                        )
                    }
                }

                // Read-only Plex Account Card (no Edit Profile — managed on Plex)
                AnimatedVisibility(
                    visible = profileMenuOpen && accountInfoOpen,
                    enter = fadeIn(tween(130)),
                    exit = fadeOut(tween(110)),
                ) {
                    Column(
                        modifier = Modifier
                            .width(240.dp)
                            .clip(RoundedCornerShape(LumaDimens.PanelRadius))
                            .background(LumaColors.PanelBlack)
                            .border(1.dp, LumaColors.BorderHairline, RoundedCornerShape(LumaDimens.PanelRadius))
                            .padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            LumaAvatar(
                                thumbUrl = me?.profile?.thumbUrl,
                                title = me?.profile?.title ?: "User",
                                imageLoader = imageLoader,
                                size = 36.dp,
                            )
                            Column {
                                Text(
                                    text = me?.profile?.title ?: me?.account?.title ?: "Plex Account",
                                    style = LumaType.ShelfTitle,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = LumaBrand.displayServerName(me?.server?.name),
                                    style = LumaType.Meta,
                                    maxLines = 1,
                                )
                            }
                        }
                        Text(
                            text = "Profile photo and account details sync directly from your Plex account. Manage them in Plex.",
                            style = LumaType.Meta.copy(lineHeight = 16.sp),
                        )
                    }
                }
            }

            LaunchedEffect(visible) {
                if (visible) {
                    delay(45L)
                    runCatching { activeFocusRequester.requestFocus() }
                        .onFailure { runCatching { fallbackFocusRequester.requestFocus() } }
                }
            }
            LaunchedEffect(profileMenuOpen) {
                if (profileMenuOpen) {
                    delay(45L)
                    runCatching { profileFirstFocus.requestFocus() }
                }
            }
        }
    }
}

@Composable
private fun SidebarProfileRow(
    username: String,
    avatarUrl: String?,
    imageLoader: ImageLoader?,
    active: Boolean,
    focusRequester: FocusRequester,
    onFocusChanged: (Boolean) -> Unit,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val bg = when {
        focused -> LumaColors.White
        active -> Color(0x20FFFFFF)
        else -> Color.Transparent
    }
    val fg = if (focused) LumaColors.InkOnWhite else LumaColors.TextPrimary

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(38.dp)
            .focusRequester(focusRequester)
            .onFocusChanged { onFocusChanged(it.isFocused) }
            .clip(CircleShape)
            .background(bg)
            .clickable(
                interactionSource = interaction,
                indication = null,
                role = Role.Button,
                onClick = onClick,
            )
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        LumaAvatar(
            thumbUrl = avatarUrl,
            title = username,
            imageLoader = imageLoader,
            size = 26.dp,
        )
        Text(
            text = username,
            style = LumaType.NavLabel.copy(color = fg, fontWeight = FontWeight.SemiBold),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Icon(
            painter = painterResource(R.drawable.symbol_chevron),
            contentDescription = null,
            tint = if (focused) LumaColors.InkOnWhite else LumaColors.TextMuted,
            modifier = Modifier.size(13.dp),
        )
    }
}

@Composable
private fun SidebarNavItem(
    label: String,
    @DrawableRes iconRes: Int,
    selected: Boolean,
    onClick: () -> Unit,
    badge: String? = null,
    focusRequester: FocusRequester? = null,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val bg = if (focused) LumaColors.White else Color.Transparent
    val fg = if (focused) LumaColors.InkOnWhite else if (selected) LumaColors.White else LumaColors.TextPrimary.copy(alpha = 0.88f)
    val border = if (selected && !focused) BorderStroke(1.dp, LumaColors.BorderActive) else null

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(32.dp)
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .clip(CircleShape)
            .background(bg)
            .then(if (border != null) Modifier.border(border, CircleShape) else Modifier)
            .clickable(
                interactionSource = interaction,
                indication = null,
                role = Role.Button,
                onClick = onClick,
            )
            .padding(horizontal = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(
            painter = painterResource(iconRes),
            contentDescription = null,
            tint = fg,
            modifier = Modifier.size(16.dp),
        )
        Text(
            text = label,
            style = LumaType.NavLabel.copy(
                color = fg,
                fontWeight = if (focused || selected) FontWeight.SemiBold else FontWeight.Medium,
            ),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (!badge.isNullOrBlank()) {
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(if (focused) LumaColors.InkOnWhite else LumaColors.Gold)
                    .padding(horizontal = 6.dp, vertical = 1.dp),
            ) {
                Text(
                    text = badge,
                    style = LumaType.Micro.copy(
                        color = if (focused) LumaColors.White else LumaColors.InkOnWhite,
                        fontSize = 9.sp,
                    ),
                )
            }
        }
    }
}

@Composable
private fun SidebarSectionDivider(label: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 10.dp, end = 6.dp, top = 8.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = label,
            style = LumaType.Micro.copy(color = LumaColors.TextMuted, fontSize = 9.5.sp),
        )
        LumaDivider(
            color = LumaColors.BorderHairline,
            thickness = 0.75.dp,
            modifier = Modifier.weight(1f),
        )
    }
}
