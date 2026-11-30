package io.github.jovalle.watchtower.tv.touch

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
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
internal fun TouchCastBar(caster: WatchtowerCast, state: CastUiState) {
    val title = state.item?.title ?: if (state.isLoading) "Connecting to Playback…" else return
    var expanded by remember { mutableStateOf(false) }
    var scrub by remember(state.item?.ratingKey) { mutableStateOf<Float?>(null) }
    Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CastRouteButton(caster)
                Column(Modifier.weight(1f).padding(start = 8.dp)) {
                    Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    state.deviceName?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                if (state.isLoading) CircularProgressIndicator(Modifier.padding(12.dp).size(20.dp), strokeWidth = 2.dp)
                else {
                    IconButton(onClick = caster::togglePlayback) {
                        Icon(painterResource(if (state.isPlaying) R.drawable.symbol_pause else R.drawable.symbol_play),
                            if (state.isPlaying) "Pause Cast Playback" else "Resume Cast Playback")
                    }
                    IconButton(onClick = { expanded = !expanded }) {
                        Icon(painterResource(R.drawable.symbol_more), if (expanded) "Hide Cast Controls" else "Show Cast Controls")
                    }
                }
            }
            if (expanded && state.item != null) {
                val duration = state.durationMs.coerceAtLeast(1)
                val position = scrub ?: (state.positionMs.toDouble() / duration).toFloat().coerceIn(0f, 1f)
                Slider(
                    value = position, onValueChange = { scrub = it },
                    onValueChangeFinished = { scrub?.let { caster.seek((it * duration).toLong()) }; scrub = null },
                    enabled = !state.isLoading && duration > 1,
                    modifier = Modifier.semantics { contentDescription = "Cast Playback Position" },
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("${formatTime((position * duration).toLong())} / ${formatTime(state.durationMs)}")
                    TextButton(onClick = { caster.stop(); expanded = false }) { Text("Stop Playback") }
                }
            }
        }
    }
}
