package io.github.jovalle.watchtower.tv.touch

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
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
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.ImageLoader
import io.github.jovalle.watchtower.tv.R
import io.github.jovalle.watchtower.tv.api.PlaybackDescriptor
import io.github.jovalle.watchtower.tv.cast.CastRouteButton
import io.github.jovalle.watchtower.tv.cast.CastUiState
import io.github.jovalle.watchtower.tv.cast.WatchtowerCast
import io.github.jovalle.watchtower.tv.navigation.PlayerRoute
import io.github.jovalle.watchtower.tv.playback.formatTime

internal fun castHandoffRoute(route: PlayerRoute, descriptor: PlaybackDescriptor, positionMs: Long): PlayerRoute =
    route.copy(
        mediaId = descriptor.media.mediaId,
        startPositionMs = positionMs,
        audioStreamId = descriptor.tracks.selectedAudioStreamId,
        subtitleStreamId = descriptor.tracks.selectedSubtitleStreamId,
        subtitlesOff = descriptor.tracks.selectedSubtitleStreamId == null,
        quality = descriptor.quality.requested,
    )

@Composable
internal fun TouchCastButton(
    caster: WatchtowerCast,
    modifier: Modifier = Modifier,
    tint: Color = LocalContentColor.current,
) {
    Box(
        modifier = modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
        contentAlignment = Alignment.Center,
    ) {
        CastRouteButton(caster, tint = tint)
    }
}

@Composable
internal fun TouchCastBar(caster: WatchtowerCast, state: CastUiState, imageLoader: ImageLoader) {
    val title = state.item?.title ?: if (state.isLoading) "Connecting to Playback…" else return
    var expanded by remember { mutableStateOf(false) }
    var scrub by remember(state.item?.ratingKey) { mutableStateOf<Float?>(null) }
    val chevronRotation by animateFloatAsState(if (expanded) 180f else 0f, label = "Cast Expand")
    val duration = state.durationMs.coerceAtLeast(1L)
    val progress = (state.positionMs.toDouble() / duration).toFloat().coerceIn(0f, 1f)
    val artwork = state.item?.posterUrl ?: state.item?.thumbUrl ?: state.item?.backdropUrl

    Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Column(Modifier.fillMaxWidth()) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(
                        enabled = state.item != null && !state.isLoading,
                        role = Role.Button,
                        onClickLabel = if (expanded) "Hide Cast Controls" else "Show Cast Controls",
                    ) { expanded = !expanded }
                    .padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (state.item != null) {
                    TouchArtwork(
                        model = artwork,
                        imageLoader = imageLoader,
                        modifier = Modifier.size(36.dp, 50.dp).clip(RoundedCornerShape(6.dp)),
                    )
                } else {
                    TouchCastButton(caster)
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        title,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    state.deviceName?.let { device ->
                        Text(
                            "Casting to $device",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (state.isLoading) {
                    CircularProgressIndicator(Modifier.padding(12.dp).size(20.dp), strokeWidth = 2.dp)
                } else {
                    IconButton(onClick = caster::togglePlayback) {
                        Icon(
                            painterResource(if (state.isPlaying) R.drawable.symbol_pause else R.drawable.symbol_play_filled),
                            if (state.isPlaying) "Pause Cast Playback" else "Resume Cast Playback",
                            Modifier.size(22.dp),
                        )
                    }
                    IconButton(onClick = { expanded = !expanded }) {
                        Icon(
                            painterResource(R.drawable.symbol_chevron_down),
                            if (expanded) "Hide Cast Controls" else "Show Cast Controls",
                            Modifier.size(20.dp).rotate(chevronRotation),
                        )
                    }
                }
            }
            if (!expanded && !state.isLoading && state.durationMs > 0L) {
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier.fillMaxWidth().height(2.5.dp),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    gapSize = 0.dp,
                    drawStopIndicator = {},
                )
            }
            AnimatedVisibility(
                visible = expanded && state.item != null,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut(),
            ) {
                val sliderPosition = scrub ?: progress
                Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 12.dp, bottom = 10.dp)) {
                    Slider(
                        value = sliderPosition,
                        onValueChange = { scrub = it },
                        onValueChangeFinished = {
                            scrub?.let { caster.seek((it * duration).toLong()) }
                            scrub = null
                        },
                        enabled = !state.isLoading && duration > 1L,
                        modifier = Modifier.semantics { contentDescription = "Cast Playback Position" },
                    )
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "${formatTime((sliderPosition * duration).toLong())} / ${formatTime(state.durationMs)}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            TouchCastButton(caster)
                            TextButton(onClick = { caster.stop(); expanded = false }) { Text("Stop Playback") }
                        }
                    }
                }
            }
        }
    }
}
