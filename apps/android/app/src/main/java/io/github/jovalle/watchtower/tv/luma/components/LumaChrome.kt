package io.github.jovalle.watchtower.tv.luma.components

import android.graphics.Bitmap
import android.os.SystemClock
import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil3.ImageLoader
import coil3.compose.AsyncImage
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import io.github.jovalle.watchtower.tv.R
import io.github.jovalle.watchtower.tv.luma.theme.LumaBrand
import io.github.jovalle.watchtower.tv.luma.theme.LumaColors
import io.github.jovalle.watchtower.tv.luma.theme.LumaDimens
import io.github.jovalle.watchtower.tv.luma.theme.LumaType
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first

/**
 * Sleek gold loading spinner driven by wall-clock uptime so it animates smoothly
 * even on Android TV devices with system animator_duration_scale = 0.0.
 */
@Composable
fun LumaSpinner(
    modifier: Modifier = Modifier,
    size: Dp = 34.dp,
    strokeWidth: Dp = 2.8.dp,
    color: Color = LumaColors.Gold,
) {
    var angle by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) {
        while (true) {
            angle = ((SystemClock.uptimeMillis() % 850L) / 850f) * 360f
            delay(16L)
        }
    }
    Canvas(modifier = modifier.size(size)) {
        drawArc(
            color = color.copy(alpha = 0.2f),
            startAngle = 0f,
            sweepAngle = 360f,
            useCenter = false,
            style = Stroke(width = strokeWidth.toPx(), cap = StrokeCap.Round),
        )
        drawArc(
            color = color,
            startAngle = angle,
            sweepAngle = 105f,
            useCenter = false,
            style = Stroke(width = strokeWidth.toPx(), cap = StrokeCap.Round),
        )
    }
}

/** Hairline horizontal rule matching Plex Luma panels. */
@Composable
fun LumaDivider(
    modifier: Modifier = Modifier,
    color: Color = LumaColors.BorderHairline,
    thickness: Dp = 0.75.dp,
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(thickness)
            .background(color),
    )
}

/** Subtle Plex top-right ambient clock pill (`9:40 PM`). */
@Composable
fun LumaClockPill(modifier: Modifier = Modifier) {
    var timeText by remember { mutableStateOf(formatCurrentTime()) }
    LaunchedEffect(Unit) {
        while (true) {
            timeText = formatCurrentTime()
            delay(15_000L)
        }
    }
    Box(
        modifier = modifier
            .height(24.dp)
            .clip(CircleShape)
            .background(Color(0x52000000))
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = timeText,
            style = LumaType.Meta.copy(color = LumaColors.TextPrimary.copy(alpha = 0.88f)),
            maxLines = 1,
        )
    }
}

private fun formatCurrentTime(): String =
    SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date())

/** Exact Plex 2026.23.0 top pill sub-tab strip (`Recommended | Browse | Collections | Playlists | Categories`). */
@Composable
fun LumaTopTabs(
    tabs: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    onLeftEdge: (() -> Unit)? = null,
) {
    Row(
        modifier = modifier
            .clip(CircleShape)
            .background(Color(0x66000000))
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 4.dp, vertical = 3.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        tabs.forEachIndexed { index, label ->
            val selected = index == selectedIndex
            val interaction = remember { MutableInteractionSource() }
            val focused by interaction.collectIsFocusedAsState()
            val bg by animateColorAsState(
                targetValue = when {
                    focused -> LumaColors.White
                    else -> Color.Transparent
                },
                animationSpec = tween(120),
                label = "tabBg",
            )
            val fg = if (focused) LumaColors.InkOnWhite else if (selected) LumaColors.White else LumaColors.TextSecondary
            val border = if (selected && !focused) BorderStroke(1.dp, LumaColors.BorderActive) else null

            Box(
                modifier = Modifier
                    .height(24.dp)
                    .clip(CircleShape)
                    .background(bg)
                    .then(if (border != null) Modifier.border(border, CircleShape) else Modifier)
                    .onPreviewKeyEvent { ev ->
                        if (index == 0 && onLeftEdge != null && ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionLeft) {
                            onLeftEdge()
                            true
                        } else {
                            false
                        }
                    }
                    .clickable(
                        interactionSource = interaction,
                        indication = null,
                        role = Role.Tab,
                        onClick = { onSelect(index) },
                    )
                    .padding(horizontal = 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label,
                    style = LumaType.Pill.copy(
                        color = fg,
                        fontWeight = if (selected || focused) FontWeight.SemiBold else FontWeight.Medium,
                    ),
                    maxLines = 1,
                )
            }
        }
    }
}

/** Exact Plex Browse filter/sort pill (`All`, `Movies`, `by Title`, `450 Items`). */
@Composable
fun LumaFilterPill(
    label: String,
    modifier: Modifier = Modifier,
    @DrawableRes iconRes: Int? = null,
    selected: Boolean = false,
    onClick: (() -> Unit)? = null,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val bg = when {
        focused -> LumaColors.White
        selected -> Color(0x36FFFFFF)
        else -> Color(0x24FFFFFF)
    }
    val fg = if (focused) LumaColors.InkOnWhite else LumaColors.TextPrimary

    Row(
        modifier = modifier
            .height(26.dp)
            .clip(CircleShape)
            .background(bg)
            .then(
                if (onClick != null) {
                    Modifier
                        .clickable(
                            interactionSource = interaction,
                            indication = null,
                            role = Role.Button,
                            onClick = onClick,
                        )
                } else {
                    Modifier
                },
            )
            .padding(horizontal = 11.dp),
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (iconRes != null) {
            Icon(
                painter = painterResource(iconRes),
                contentDescription = null,
                tint = fg,
                modifier = Modifier.size(13.dp),
            )
        }
        Text(
            text = label,
            style = LumaType.Pill.copy(color = fg, fontSize = 11.sp),
            maxLines = 1,
        )
    }
}

/** Primary pill button for dialogs, Watch Together lobby, and pairing CTAs. */
@Composable
fun LumaPillButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    @DrawableRes iconRes: Int? = null,
    primary: Boolean = false,
    enabled: Boolean = true,
    shape: Shape = CircleShape,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val bg = when {
        !enabled -> Color(0x18FFFFFF)
        focused -> LumaColors.White
        primary -> LumaColors.Gold
        else -> LumaColors.PillTranslucent
    }
    val fg = when {
        !enabled -> LumaColors.TextMuted
        focused || primary -> LumaColors.InkOnWhite
        else -> LumaColors.TextPrimary
    }
    Row(
        modifier = modifier
            .attachSheetFirstFocus()
            .height(34.dp)
            .clip(shape)
            .background(bg)
            .clickable(
                enabled = enabled,
                interactionSource = interaction,
                indication = null,
                role = Role.Button,
                onClick = onClick,
            )
            .padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (iconRes != null) {
            Icon(
                painter = painterResource(iconRes),
                contentDescription = null,
                tint = fg,
                modifier = Modifier.size(15.dp),
            )
        }
        Text(
            text = label,
            style = LumaType.NavLabel.copy(color = fg, fontWeight = FontWeight.SemiBold),
            maxLines = 1,
        )
    }
}

/** Exact Plex Details circular icon button (`36dp` circle, white fill on focus). */
@Composable
fun LumaCircleAction(
    @DrawableRes iconRes: Int,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    active: Boolean = false,
    activeBadge: Boolean = false,
    size: Dp = LumaDimens.ActionCircle,
    onFocusedChange: ((Boolean) -> Unit)? = null,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    LaunchedEffect(focused) { onFocusedChange?.invoke(focused) }

    val bg by animateColorAsState(
        targetValue = when {
            focused -> LumaColors.White
            active -> Color(0x38FFFFFF)
            else -> Color(0x28FFFFFF)
        },
        animationSpec = tween(110),
        label = "circleBg",
    )
    val iconTint = when {
        focused -> LumaColors.InkOnWhite
        active -> LumaColors.GoldBright
        else -> LumaColors.White
    }

    Box(modifier = modifier) {
        Box(
            modifier = Modifier
                .size(size)
                .clip(CircleShape)
                .background(bg)
                .clickable(
                    interactionSource = interaction,
                    indication = null,
                    role = Role.Button,
                    onClick = onClick,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = painterResource(iconRes),
                contentDescription = contentDescription,
                tint = iconTint,
                modifier = Modifier.size(size * 0.48f),
            )
        }
        if (activeBadge) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(LumaColors.Gold),
            )
        }
    }
}

/** Exact Plex Details right-aligned sleek codec pill (`4K DoVi (HEVC Main 10)`). */
@Composable
fun LumaCodecPill(
    text: String,
    modifier: Modifier = Modifier,
    @DrawableRes iconRes: Int? = null,
    onClick: (() -> Unit)? = null,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val bg = if (focused) LumaColors.White else LumaColors.PillDark
    val fg = if (focused) LumaColors.InkOnWhite else LumaColors.TextPrimary.copy(alpha = 0.92f)

    Row(
        modifier = modifier
            .height(22.dp)
            .clip(RoundedCornerShape(5.dp))
            .background(bg)
            .border(0.75.dp, if (focused) LumaColors.White else Color(0x28FFFFFF), RoundedCornerShape(5.dp))
            .then(
                if (onClick != null) {
                    Modifier
                        .clickable(
                            interactionSource = interaction,
                            indication = null,
                            role = Role.Button,
                            onClick = onClick,
                        )
                } else {
                    Modifier
                },
            )
            .padding(horizontal = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (iconRes != null) {
            Icon(
                painter = painterResource(iconRes),
                contentDescription = null,
                tint = fg,
                modifier = Modifier.size(11.dp),
            )
        }
        Text(
            text = text,
            style = LumaType.Micro.copy(color = fg, fontWeight = FontWeight.Medium),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Plex real user avatar with clean monogram fallback. */
@Composable
fun LumaAvatar(
    thumbUrl: String?,
    title: String,
    imageLoader: ImageLoader?,
    modifier: Modifier = Modifier,
    size: Dp = 28.dp,
    borderColor: Color = Color.Transparent,
    backgroundColor: Color = LumaColors.Gold,
) {
    val initial = title.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "W"
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(backgroundColor)
            .then(if (borderColor != Color.Transparent) Modifier.border(1.5.dp, borderColor, CircleShape) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = initial,
            style = LumaType.NavLabel.copy(
                color = LumaColors.InkOnWhite,
                fontWeight = FontWeight.Bold,
                fontSize = (size.value * 0.44f).sp,
            ),
        )
        if (!thumbUrl.isNullOrBlank() && imageLoader != null) {
            AsyncImage(
                model = thumbUrl,
                imageLoader = imageLoader,
                contentDescription = title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().clip(CircleShape),
            )
        }
    }
}

/** Brand mark (`W` or `W*`) rendered from the variant-aware drawable resource. */
@Composable
fun LumaBrandMark(modifier: Modifier = Modifier, size: Dp = 22.dp) {
    Image(
        painter = painterResource(R.drawable.watchtower_mark),
        contentDescription = LumaBrand.appName,
        contentScale = ContentScale.Fit,
        modifier = modifier.size(size).clip(RoundedCornerShape(5.dp)),
    )
}

/** Brand wordmark (`WATCHTOWER` or `WATCHTOWER*`) rendered from the variant-aware drawable resource. */
@Composable
fun LumaBrandWordmark(modifier: Modifier = Modifier, height: Dp = 26.dp) {
    Image(
        painter = painterResource(R.drawable.watchtower_wordmark),
        contentDescription = LumaBrand.appName,
        contentScale = ContentScale.Fit,
        modifier = modifier.height(height),
    )
}

/**
 * Minimal-scroll BringIntoViewSpec: never scrolls if the focused element is already completely
 * visible inside the viewport (prevents Compose TV from center-locking episodes and cutting off
 * the Hero / Season tabs on Details screens).
 */
@OptIn(ExperimentalFoundationApi::class)
val LumaMinimalBringIntoViewSpec = object : BringIntoViewSpec {
    override fun calculateScrollDistance(
        offset: Float,
        size: Float,
        containerSize: Float,
    ): Float {
        val trailingEdge = offset + size
        val pad = 16f
        return when {
            offset >= pad && trailingEdge <= containerSize - pad -> 0f
            offset < pad -> offset - pad
            else -> (trailingEdge - (containerSize - pad)).coerceAtMost(offset - pad)
        }
    }
}

/**
 * Top-anchored BringIntoViewSpec for vertical shelves below a static Hero: aligns the focused shelf
 * cleanly right under the Hero without center-locking or leaving clipped bottoms of previous rows.
 */
@OptIn(ExperimentalFoundationApi::class)
val LumaTopAnchorBringIntoViewSpec = object : BringIntoViewSpec {
    override fun calculateScrollDistance(
        offset: Float,
        size: Float,
        containerSize: Float,
    ): Float {
        val targetTop = 10f
        return offset - targetTop
    }
}

/**
 * Tracks the first interactive control composed inside a [LumaFloatingSheet] so opening any sheet
 * moves D-pad focus straight onto its first interactive row or button.
 */
private class LumaSheetFocusCoordinator {
    val firstTarget = FocusRequester()
    var hasFirstTarget = false
}

private val LocalLumaSheetFocus = compositionLocalOf<LumaSheetFocusCoordinator?> { null }

@Composable
fun Modifier.attachSheetFirstFocus(): Modifier {
    val coordinator = LocalLumaSheetFocus.current ?: return this
    val isFirst = remember(coordinator) {
        (!coordinator.hasFirstTarget).also { coordinator.hasFirstTarget = true }
    }
    if (!isFirst) return this

    val windowInfo = LocalWindowInfo.current
    LaunchedEffect(coordinator, windowInfo) {
        snapshotFlow { windowInfo.isWindowFocused }.first { it }
        coordinator.firstTarget.requestFocus()
    }
    return focusRequester(coordinator.firstTarget)
}

/**
 * Compact pill badge for structured attributes (status, channel, platform, codec flags, room codes).
 * Replaces bullet/interpunct dividers across Watchtower.
 */
@Composable
fun LumaMetaChip(
    label: String,
    modifier: Modifier = Modifier,
    tint: Color = LumaColors.TextPrimary,
    fill: Color = tint.copy(alpha = 0.14f),
    border: Color = tint.copy(alpha = 0.34f),
) {
    Box(
        modifier = modifier
            .clip(CircleShape)
            .background(fill)
            .border(0.75.dp, border, CircleShape)
            .padding(horizontal = 8.dp, vertical = 2.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = LumaType.Micro.copy(
                color = tint,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
            ),
            maxLines = 1,
        )
    }
}

/**
 * Exact Plex pure-black right-side floating panel (More Actions, File Info, More Ways, Track Pickers, Issue/Request Details, Watch Together Picker).
 * Automatically captures D-pad focus on open onto its first interactive item so the user can interact immediately.
 */
@Composable
fun LumaFloatingSheet(
    title: String,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    badges: List<Pair<String, Color>> = emptyList(),
    width: Dp = 320.dp,
    alignment: Alignment = Alignment.CenterEnd,
    shape: Shape = RoundedCornerShape(LumaDimens.PanelRadius),
    inset: Dp = LumaDimens.PanelInset,
    content: @Composable ColumnScope.() -> Unit,
) {
    val coordinator = remember(title) { LumaSheetFocusCoordinator() }
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            dismissOnClickOutside = false,
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
            scrimAlpha = LumaColors.ScrimDark.alpha,
        ),
    ) {
        Box(
            modifier = Modifier.fillMaxSize().padding(inset),
            contentAlignment = alignment,
        ) {
            Column(
                modifier = modifier
                    .width(width)
                    .then(
                        if (alignment == Alignment.Center) {
                            Modifier.wrapContentHeight()
                        } else {
                            Modifier.fillMaxHeight()
                        },
                    )
                    .clip(shape)
                    .background(LumaColors.PanelBlack)
                    .border(1.dp, LumaColors.BorderHairline, shape)
                    .focusGroup()
                    .padding(horizontal = 20.dp, vertical = if (alignment == Alignment.Center) 24.dp else 22.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = title,
                    style = LumaType.ShelfTitle.copy(fontSize = 17.sp),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!subtitle.isNullOrBlank() || badges.isNotEmpty()) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (!subtitle.isNullOrBlank()) {
                            Text(
                                text = subtitle,
                                style = LumaType.Meta,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                        }
                        badges.forEach { (badgeLabel, badgeTint) ->
                            LumaMetaChip(label = badgeLabel, tint = badgeTint)
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                CompositionLocalProvider(LocalLumaSheetFocus provides coordinator) {
                    content()
                }
            }
        }
    }
}

/** Exact Plex pill-focused row inside Sidebar, Settings, Profile, and More Actions sheets. */
@Composable
fun LumaSheetRow(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    trailing: String? = null,
    badges: List<String> = emptyList(),
    @DrawableRes iconRes: Int? = null,
    checked: Boolean = false,
    selected: Boolean = false,
    showChevron: Boolean = false,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val bg = if (focused) LumaColors.White else Color.Transparent
    val fg = if (focused) LumaColors.InkOnWhite else LumaColors.TextPrimary
    val subFg = if (focused) Color(0xB8000000) else LumaColors.TextSecondary
    val border = if (selected && !focused) BorderStroke(1.dp, LumaColors.BorderActive) else null

    Row(
        modifier = modifier
            .attachSheetFirstFocus()
            .fillMaxWidth()
            .height(if (subtitle != null) 44.dp else 36.dp)
            .clip(CircleShape)
            .background(bg)
            .then(if (border != null) Modifier.border(border, CircleShape) else Modifier)
            .clickable(
                interactionSource = interaction,
                indication = null,
                role = Role.Button,
                onClick = onClick,
            )
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (iconRes != null) {
            Icon(
                painter = painterResource(iconRes),
                contentDescription = null,
                tint = fg,
                modifier = Modifier.size(16.dp),
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = label,
                style = LumaType.NavLabel.copy(
                    color = fg,
                    fontWeight = if (focused || selected) FontWeight.SemiBold else FontWeight.Medium,
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (subtitle != null) {
                Text(
                    text = subtitle,
                    style = LumaType.CardSubtitle.copy(color = subFg),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        badges.forEach { chip ->
            LumaMetaChip(
                label = chip,
                tint = if (focused) LumaColors.InkOnWhite else LumaColors.TextSecondary,
                fill = if (focused) Color(0x18000000) else Color(0x1CFFFFFF),
                border = if (focused) Color(0x38000000) else Color(0x30FFFFFF),
            )
        }
        if (trailing != null) {
            Text(
                text = trailing,
                style = LumaType.Meta.copy(color = subFg),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 220.dp),
            )
        }
        if (checked) {
            Icon(
                painter = painterResource(R.drawable.symbol_check),
                contentDescription = null,
                tint = if (focused) LumaColors.InkOnWhite else LumaColors.Gold,
                modifier = Modifier.size(15.dp),
            )
        }
        if (showChevron) {
            Icon(
                painter = painterResource(R.drawable.symbol_chevron),
                contentDescription = null,
                tint = subFg,
                modifier = Modifier.size(13.dp),
            )
        }
    }
}

/** Exact Plex Settings toggle row with amber/gold pill switch. */
@Composable
fun LumaSwitchRow(
    label: String,
    checked: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val bg = if (focused) LumaColors.White else Color.Transparent
    val fg = if (focused) LumaColors.InkOnWhite else LumaColors.TextPrimary
    val subFg = if (focused) Color(0xB8000000) else LumaColors.TextSecondary

    Row(
        modifier = modifier
            .attachSheetFirstFocus()
            .fillMaxWidth()
            .height(if (subtitle != null) 46.dp else 36.dp)
            .clip(CircleShape)
            .background(bg)
            .toggleable(
                value = checked,
                interactionSource = interaction,
                indication = null,
                role = Role.Switch,
                onValueChange = { onToggle() },
            )
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = label,
                style = LumaType.NavLabel.copy(
                    color = fg,
                    fontWeight = if (focused) FontWeight.SemiBold else FontWeight.Medium,
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (subtitle != null) {
                Text(
                    text = subtitle,
                    style = LumaType.CardSubtitle.copy(color = subFg),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        // Plex-exact gold/slate compact switch
        val trackColor = when {
            checked -> LumaColors.Gold
            focused -> Color(0x38000000)
            else -> Color(0x36FFFFFF)
        }
        val thumbColor = if (checked) LumaColors.White else Color(0xFFD0D0D8)
        Box(
            modifier = Modifier
                .width(34.dp)
                .height(18.dp)
                .clip(CircleShape)
                .background(trackColor)
                .padding(2.dp),
            contentAlignment = if (checked) Alignment.CenterEnd else Alignment.CenterStart,
        ) {
            Box(
                modifier = Modifier
                    .size(14.dp)
                    .clip(CircleShape)
                    .background(thumbColor),
            )
        }
    }
}

/** Exact Plex right-edge A-Z jump index for Browse libraries. */
@Composable
fun LumaAlphaIndex(
    letters: List<String>,
    activeLetter: String?,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val columns = remember(letters) {
        if (letters.size > 14) {
            val split = (letters.size + 1) / 2
            listOf(letters.subList(0, split), letters.subList(split, letters.size))
        } else {
            listOf(letters)
        }
    }
    Row(
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .clip(RoundedCornerShape(14.dp))
            .background(Color(0x52000000))
            .padding(horizontal = 4.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.Top,
    ) {
        columns.forEach { columnLetters ->
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                columnLetters.forEach { letter ->
                    val interaction = remember { MutableInteractionSource() }
                    val focused by interaction.collectIsFocusedAsState()
                    val selected = letter == activeLetter
                    Box(
                        modifier = Modifier
                            .size(20.dp)
                            .clip(CircleShape)
                            .background(if (focused) LumaColors.White else Color.Transparent)
                            .then(
                                if (selected && !focused) Modifier.border(1.dp, LumaColors.BorderActive, CircleShape)
                                else Modifier,
                            )
                            .clickable(
                                interactionSource = interaction,
                                indication = null,
                                role = Role.Button,
                                onClick = { onSelect(letter) },
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = letter,
                            style = LumaType.Micro.copy(
                                fontSize = 10.5.sp,
                                color = if (focused) LumaColors.InkOnWhite else if (selected) LumaColors.White else LumaColors.TextSecondary,
                            ),
                        )
                    }
                }
            }
        }
    }
}

/** Clean ZXing QR code rendered on a crisp white card for Pairing and Watch Together lobbies. */
@Composable
fun LumaQrCode(
    value: String,
    contentDescription: String,
    modifier: Modifier = Modifier,
    size: Dp = 156.dp,
) {
    val bitmap = remember(value) {
        val matrix = QRCodeWriter().encode(value, BarcodeFormat.QR_CODE, 280, 280)
        val pixels = IntArray(matrix.width * matrix.height) { idx ->
            if (matrix[idx % matrix.width, idx / matrix.width]) android.graphics.Color.BLACK else android.graphics.Color.WHITE
        }
        Bitmap.createBitmap(matrix.width, matrix.height, Bitmap.Config.RGB_565).apply {
            setPixels(pixels, 0, matrix.width, 0, 0, matrix.width, matrix.height)
        }.asImageBitmap()
    }
    Box(
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(12.dp))
            .background(LumaColors.White)
            .padding(8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Image(
            bitmap = bitmap,
            contentDescription = contentDescription,
            modifier = Modifier.fillMaxSize(),
        )
    }
}

/** Subtle Plex-style top-center toast notification (Watch Together events, Watchlist/Rating updates). */
@Composable
fun LumaToastBanner(
    message: String?,
    modifier: Modifier = Modifier,
) {
    AnimatedVisibility(
        visible = !message.isNullOrBlank(),
        enter = fadeIn(tween(180)),
        exit = fadeOut(tween(240)),
        modifier = modifier,
    ) {
        Box(
            modifier = Modifier
                .clip(CircleShape)
                .background(Color(0xE8121316))
                .border(1.dp, LumaColors.BorderHairline, CircleShape)
                .padding(horizontal = 18.dp, vertical = 8.dp),
        ) {
            Text(
                text = message.orEmpty(),
                style = LumaType.NavLabel.copy(color = LumaColors.White),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
