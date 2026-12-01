package io.github.jovalle.watchtower.tv.luma.components

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import coil3.ImageLoader
import coil3.compose.AsyncImage
import io.github.jovalle.watchtower.tv.R
import io.github.jovalle.watchtower.tv.api.MediaSummary
import io.github.jovalle.watchtower.tv.api.Person
import io.github.jovalle.watchtower.tv.luma.theme.LumaColors
import io.github.jovalle.watchtower.tv.luma.theme.LumaDimens
import io.github.jovalle.watchtower.tv.luma.theme.LumaType

/**
 * Exact Plex 2026.23.0 2:3 Portrait Poster Card (`120dp x 180dp`).
 * Supports crisp 2dp white outer focus ring, subtle scale, top-right watched/unwatched/status badge,
 * bottom gold progress bar, optional caption below, and long-press / Menu key quick-actions.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LumaPosterCard(
    title: String,
    posterUrl: String?,
    imageLoader: ImageLoader?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    showCaption: Boolean = true,
    progressFraction: Float? = null,
    watched: Boolean = false,
    unwatchedCount: Int? = null,
    statusPill: String? = null,
    statusColor: Color = LumaColors.Gold,
    @androidx.annotation.DrawableRes symbolBadgeRes: Int? = null,
    symbolBadgeColor: Color = LumaColors.Positive,
    width: Dp = LumaDimens.PosterWidth,
    height: Dp = LumaDimens.PosterHeight,
    onFocused: (() -> Unit)? = null,
    onLongPress: (() -> Unit)? = null,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val scale by animateFloatAsState(if (focused) 1.05f else 1f, tween(130), label = "posterScale")

    LaunchedEffect(focused) {
        if (focused) onFocused?.invoke()
    }

    Column(
        modifier = modifier
            .width(width)
            .zIndex(if (focused) 1f else 0f),
        horizontalAlignment = Alignment.Start,
    ) {
        Box(
            modifier = Modifier
                .size(width, height)
                .onPreviewKeyEvent { event ->
                    if (onLongPress != null && event.type == KeyEventType.KeyUp && event.key == Key.Menu) {
                        onLongPress()
                        true
                    } else {
                        false
                    }
                }
                .combinedClickable(
                    interactionSource = interaction,
                    indication = null,
                    role = Role.Button,
                    onClick = onClick,
                    onLongClick = onLongPress,
                )
                .scale(scale)
                .border(
                    width = 2.dp,
                    color = if (focused) LumaColors.White else Color.Transparent,
                    shape = RoundedCornerShape(LumaDimens.CardRadius + 1.dp),
                )
                .clip(RoundedCornerShape(LumaDimens.CardRadius))
                .background(Color(0xFF17181C)),
        ) {
            if (!posterUrl.isNullOrBlank() && imageLoader != null) {
                AsyncImage(
                    model = posterUrl,
                    imageLoader = imageLoader,
                    contentDescription = title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(listOf(Color(0xFF23252C), Color(0xFF121317))),
                        )
                        .padding(10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = title,
                        style = LumaType.CardTitle,
                        textAlign = TextAlign.Center,
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            // Top-right Plex-exact watched checkmark, symbol badge, status pill, or unwatched count
            when {
                symbolBadgeRes != null -> {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(6.dp)
                            .size(22.dp)
                            .clip(CircleShape)
                            .background(Color(0xDC0B0C0F))
                            .border(1.dp, symbolBadgeColor.copy(alpha = 0.8f), CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            painter = painterResource(symbolBadgeRes),
                            contentDescription = null,
                            tint = symbolBadgeColor,
                            modifier = Modifier.size(12.dp),
                        )
                    }
                }
                statusPill != null -> {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(6.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(Color(0xCC000000))
                            .border(0.75.dp, statusColor.copy(alpha = 0.7f), RoundedCornerShape(4.dp))
                            .padding(horizontal = 5.dp, vertical = 2.dp),
                    ) {
                        Text(
                            text = statusPill,
                            style = LumaType.Micro.copy(color = statusColor, fontSize = 9.sp),
                            maxLines = 1,
                        )
                    }
                }
                unwatchedCount != null && unwatchedCount > 0 -> {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .clip(RoundedCornerShape(bottomStart = 6.dp))
                            .background(Color(0xCC0E0F12))
                            .padding(horizontal = 6.dp, vertical = 3.dp),
                    ) {
                        Text(
                            text = unwatchedCount.toString(),
                            style = LumaType.Micro.copy(fontSize = 9.5.sp),
                        )
                    }
                }
                watched -> {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .size(20.dp)
                            .clip(RoundedCornerShape(bottomStart = 6.dp))
                            .background(Color(0xCC0E0F12)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.symbol_check),
                            contentDescription = null,
                            tint = LumaColors.White,
                            modifier = Modifier.size(12.dp),
                        )
                    }
                }
            }

            // Bottom inside-poster gold progress bar (exact Plex Continue Watching bar)
            if (progressFraction != null && progressFraction > 0.01f) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(horizontal = 6.dp, vertical = 6.dp)
                        .height(3.dp)
                        .clip(CircleShape)
                        .background(Color(0x80000000)),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .fillMaxWidth(progressFraction.coerceIn(0.03f, 1f))
                            .clip(CircleShape)
                            .background(LumaColors.Gold),
                    )
                }
            }
        }

        if (showCaption) {
            Spacer(Modifier.height(6.dp))
            Text(
                text = title,
                style = LumaType.CardTitle.copy(
                    color = if (focused) LumaColors.White else LumaColors.TextPrimary.copy(alpha = 0.92f),
                ),
                textAlign = TextAlign.Start,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth(),
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = LumaType.CardSubtitle,
                    textAlign = TextAlign.Start,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

/** Convenience overload binding a [MediaSummary] directly to [LumaPosterCard]. */
@Composable
fun LumaMediaPoster(
    item: MediaSummary,
    imageLoader: ImageLoader?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    showCaption: Boolean = true,
    onFocused: (() -> Unit)? = null,
    onLongPress: (() -> Unit)? = null,
) {
    val progress = remember(item.viewOffsetMs, item.durationMs) {
        val offset = item.viewOffsetMs ?: 0L
        val dur = item.durationMs ?: 0L
        if (offset > 0L && dur > 0L) (offset.toFloat() / dur.toFloat()).coerceIn(0f, 1f) else null
    }
    val unwatched = remember(item.type, item.leafCount, item.viewedLeafCount) {
        if (item.type == "show" && item.leafCount != null && item.viewedLeafCount != null) {
            (item.leafCount - item.viewedLeafCount).coerceAtLeast(0).takeIf { it > 0 }
        } else {
            null
        }
    }
    val watched = item.viewCount > 0 && progress == null && unwatched == null
    val subtitle = when (item.type) {
        "episode" -> buildString {
            item.seasonNumber?.let { append("S$it") }
            item.episodeNumber?.let {
                if (isNotEmpty()) append(" ")
                append("E$it")
            }
        }.ifBlank { item.year?.toString() }
        "show" -> item.leafCount?.let { "$it Episodes" } ?: item.year?.toString()
        else -> item.year?.toString()
    }
    val displayTitle = if (item.type == "episode" && !item.showTitle.isNullOrBlank()) item.showTitle else item.title

    LumaPosterCard(
        title = displayTitle,
        subtitle = subtitle,
        posterUrl = item.posterUrl ?: item.thumbUrl,
        imageLoader = imageLoader,
        onClick = onClick,
        modifier = modifier,
        showCaption = showCaption,
        progressFraction = progress,
        watched = watched,
        unwatchedCount = unwatched,
        onFocused = onFocused,
        onLongPress = onLongPress,
    )
}

/** Exact Plex 2026.23.0 16:9 Episode Card (`256dp x 144dp`) with optional Spoiler-Free blur. */
@Composable
fun LumaEpisodeCard(
    episode: MediaSummary,
    imageLoader: ImageLoader?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    hideSpoiler: Boolean = false,
    onFocused: (() -> Unit)? = null,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val scale by animateFloatAsState(if (focused) 1.05f else 1f, tween(130), label = "epScale")
    LaunchedEffect(focused) { if (focused) onFocused?.invoke() }

    val isUnwatched = episode.viewCount == 0 && (episode.viewOffsetMs ?: 0L) == 0L
    val shouldBlur = hideSpoiler && isUnwatched
    val progress = remember(episode.viewOffsetMs, episode.durationMs) {
        val offset = episode.viewOffsetMs ?: 0L
        val dur = episode.durationMs ?: 0L
        if (offset > 0L && dur > 0L) (offset.toFloat() / dur.toFloat()).coerceIn(0f, 1f) else null
    }
    val badgeText = episode.episodeNumber?.let { "E$it" } ?: episode.title

    Box(
        modifier = modifier
            .zIndex(if (focused) 1f else 0f)
            .size(LumaDimens.EpisodeWidth, LumaDimens.EpisodeHeight)
            .semantics { contentDescription = episode.title }
            .combinedClickable(
                interactionSource = interaction,
                indication = null,
                role = Role.Button,
                onClick = onClick,
            )
            .scale(scale)
            .border(
                width = 2.dp,
                color = if (focused) LumaColors.White else Color.Transparent,
                shape = RoundedCornerShape(LumaDimens.CardRadius + 1.dp),
            )
            .clip(RoundedCornerShape(LumaDimens.CardRadius))
            .background(Color(0xFF17181C)),
    ) {
        val imageUrl = episode.thumbUrl ?: episode.backdropUrl ?: episode.posterUrl
        if (!imageUrl.isNullOrBlank() && imageLoader != null) {
            AsyncImage(
                model = imageUrl,
                imageLoader = imageLoader,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .then(if (shouldBlur) Modifier.blur(18.dp).alpha(0.55f) else Modifier),
            )
        }
        if (shouldBlur) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "Unwatched Episode",
                    style = LumaType.Meta.copy(color = LumaColors.White),
                )
            }
        }

        // Top-right `✓ E8` badge (exact Plex details.png!)
        Row(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .clip(RoundedCornerShape(bottomStart = 6.dp))
                .background(Color(0xC80C0D10))
                .padding(horizontal = 7.dp, vertical = 3.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (episode.viewCount > 0) {
                Icon(
                    painter = painterResource(R.drawable.symbol_check),
                    contentDescription = null,
                    tint = LumaColors.White,
                    modifier = Modifier.size(11.dp),
                )
            }
            Text(
                text = badgeText,
                style = LumaType.Micro,
                maxLines = 1,
            )
        }

        if (progress != null && progress > 0.01f) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 6.dp)
                    .height(3.dp)
                    .clip(CircleShape)
                    .background(Color(0x80000000)),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .fillMaxWidth(progress.coerceIn(0.03f, 1f))
                        .clip(CircleShape)
                        .background(LumaColors.Gold),
                )
            }
        }
    }
}

/** Exact Plex 2026.23.0 circular Cast & Crew card (`120dp` width, `96dp` circle portrait). */
@Composable
fun LumaCastCircle(
    person: Person,
    imageLoader: ImageLoader?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val scale by animateFloatAsState(if (focused) 1.05f else 1f, tween(130), label = "castScale")

    Column(
        modifier = modifier
            .zIndex(if (focused) 1f else 0f)
            .width(LumaDimens.CastWidth)
            .scale(scale),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .size(LumaDimens.CastAvatar)
                .border(
                    width = 2.dp,
                    color = if (focused) LumaColors.White else Color.Transparent,
                    shape = CircleShape,
                )
                .clip(CircleShape)
                .background(Color(0xFF1E2026))
                .combinedClickable(
                    interactionSource = interaction,
                    indication = null,
                    role = Role.Button,
                    onClick = onClick,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = person.name.split(" ").take(2).mapNotNull { it.firstOrNull()?.uppercaseChar() }.joinToString(""),
                style = LumaType.ShelfTitle.copy(color = LumaColors.TextSecondary),
            )
            if (!person.thumbUrl.isNullOrBlank() && imageLoader != null) {
                AsyncImage(
                    model = person.thumbUrl,
                    imageLoader = imageLoader,
                    contentDescription = person.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize().clip(CircleShape),
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = person.name,
            style = LumaType.CardTitle.copy(
                color = if (focused) LumaColors.White else LumaColors.TextPrimary,
            ),
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (!person.role.isNullOrBlank()) {
            Text(
                text = person.role,
                style = LumaType.CardSubtitle,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * Full-bleed right-biased hero backdrop matching Plex `home.png` and `movie-details.png`.
 */
@Composable
fun LumaHeroBackdrop(
    backdropUrl: String?,
    imageLoader: ImageLoader?,
    modifier: Modifier = Modifier,
    fullBleed: Boolean = false,
) {
    Box(modifier = modifier.fillMaxSize()) {
        Crossfade(
            targetState = backdropUrl,
            animationSpec = tween(280),
            label = "lumaHeroBackdrop",
            modifier = Modifier.fillMaxSize(),
        ) { currentUrl ->
            if (!currentUrl.isNullOrBlank() && imageLoader != null) {
                AsyncImage(
                    model = currentUrl,
                    imageLoader = imageLoader,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    alignment = Alignment.TopEnd,
                    modifier = Modifier
                        .fillMaxWidth()
                        .fillMaxHeight(if (fullBleed) 1f else 0.78f),
                )
            }
        }
        // Left-to-right theatrical melt so typography is always razor-legible with zero vertical seam
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.horizontalGradient(
                        colorStops = arrayOf(
                            0.0f to LumaColors.Black.copy(alpha = 0.96f),
                            0.28f to LumaColors.Black.copy(alpha = 0.85f),
                            0.52f to LumaColors.Black.copy(alpha = 0.35f),
                            0.85f to LumaColors.Black.copy(alpha = 0.08f),
                            1.0f to Color.Transparent,
                        ),
                    ),
                ),
        )
        // Bottom-to-top melt into the poster shelf area
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colorStops = arrayOf(
                            0.0f to Color(0x18000000),
                            0.45f to Color(0x28000000),
                            0.72f to Color(0xDC000000),
                            1.0f to LumaColors.Black,
                        ),
                    ),
                ),
        )
    }
}

/** Clearlogo + bold title fallback used on Home hero, Details hero, and Next Player HUD. */
@Composable
fun LumaHeroLogoOrTitle(
    title: String,
    clearLogoUrl: String?,
    imageLoader: ImageLoader?,
    modifier: Modifier = Modifier,
    maxHeight: Dp = 52.dp,
    maxWidth: Dp = 310.dp,
) {
    if (!clearLogoUrl.isNullOrBlank() && imageLoader != null) {
        AsyncImage(
            model = clearLogoUrl,
            imageLoader = imageLoader,
            contentDescription = title,
            contentScale = ContentScale.Fit,
            alignment = Alignment.CenterStart,
            modifier = modifier
                .widthIn(max = maxWidth)
                .height(maxHeight),
        )
    } else {
        Text(
            text = title,
            style = LumaType.Display,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = modifier.widthIn(max = maxWidth + 80.dp),
        )
    }
}

/** Bordered content rating pill (`TV-MA`, `R`, `PG-13`). */
@Composable
fun LumaRatingBadge(rating: String, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(3.dp))
            .border(0.75.dp, Color(0x55FFFFFF), RoundedCornerShape(3.dp))
            .padding(horizontal = 5.dp, vertical = 1.dp),
    ) {
        Text(
            text = rating,
            style = LumaType.Micro.copy(fontSize = 9.5.sp, color = LumaColors.TextPrimary),
        )
    }
}
