package io.github.jovalle.watchtower.tv.touch

import android.text.format.Formatter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.ImageLoader
import io.github.jovalle.watchtower.tv.api.MediaDetail
import io.github.jovalle.watchtower.tv.api.MediaSummary
import io.github.jovalle.watchtower.tv.offline.OfflineDownload
import io.github.jovalle.watchtower.tv.offline.OfflineSeason
import io.github.jovalle.watchtower.tv.offline.OfflineStatus
import io.github.jovalle.watchtower.tv.offline.OfflineTitle
import io.github.jovalle.watchtower.tv.settings.QUALITY_OPTIONS
import java.io.File

internal fun touchSeasonDownloadName(seasonNumber: Int?): String = when (seasonNumber) {
    null -> "Season"
    0 -> "Specials"
    else -> "Season $seasonNumber"
}

@Composable
internal fun TouchTitleDownloadAction(
    media: MediaDetail,
    download: OfflineDownload?,
    onStart: (OfflineTitle, String?, String) -> Unit,
    onPlay: (String) -> Unit,
    onView: () -> Unit,
) {
    val ratingKey = media.ratingKey ?: return
    if (!media.playable || (media.type != "movie" && media.type != "episode")) return
    var choosing by rememberSaveable(ratingKey) { mutableStateOf(false) }
    when (download?.status) {
        null -> TextButton(onClick = { choosing = true }) { Text("Download") }
        OfflineStatus.Ready -> TextButton(onClick = { onPlay(ratingKey) }) { Text("Play Download") }
        OfflineStatus.Failed, OfflineStatus.Interrupted ->
            TextButton(onClick = { choosing = true }) { Text("Retry Download") }
        OfflineStatus.Queued, OfflineStatus.Downloading -> TextButton(onClick = onView) { Text("View Download") }
    }
    if (choosing) {
        val season = media.parentRatingKey?.takeIf { media.type == "episode" }?.let { seasonKey ->
            media.showTitle?.let { show -> OfflineSeason(seasonKey, show, touchSeasonDownloadName(media.seasonNumber)) }
        }
        TouchDownloadOptions(
            heading = if (download == null) "Download" else "Retry Download",
            description = media.title,
            versions = media.versions.map { it.mediaId to it.label },
            previousQuality = download?.quality,
            previousVersion = download?.mediaId,
            onDismiss = { choosing = false },
            onConfirm = { version, quality ->
                choosing = false
                val thumbnail = if (media.type == "episode") media.thumbUrl ?: media.backdropUrl else null
                onStart(OfflineTitle(ratingKey, media.title, media.showTitle, media.posterUrl, season, media.episodeNumber,
                    thumbUrl = thumbnail), version, quality)
            },
        )
    }
}

@Composable
internal fun TouchSeasonDownloadAction(
    season: OfflineSeason,
    episodes: List<MediaSummary>,
    downloads: Map<String, OfflineDownload>,
    onStart: (List<OfflineTitle>, String) -> Unit,
    onView: () -> Unit,
) {
    val titles = remember(season, episodes) {
        episodes.mapNotNull { episode ->
            val key = episode.ratingKey ?: return@mapNotNull null
            OfflineTitle(key, episode.title, season.showTitle, episode.posterUrl, season, episode.episodeNumber,
                thumbUrl = episode.thumbUrl ?: episode.backdropUrl)
        }
    }
    if (titles.isEmpty()) return
    val remaining = titles.filter { title ->
        when (downloads[title.ratingKey]?.status) {
            OfflineStatus.Ready, OfflineStatus.Queued, OfflineStatus.Downloading -> false
            else -> true
        }
    }
    val ready = titles.count { downloads[it.ratingKey]?.status == OfflineStatus.Ready }
    var choosing by rememberSaveable(season.ratingKey) { mutableStateOf(false) }
    FlowRow(itemVerticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (remaining.isEmpty()) {
            TextButton(onClick = onView) { Text("View Season Downloads") }
        } else {
            TextButton(onClick = { choosing = true }) {
                Text(if (remaining.size == titles.size) "Download Season" else "Download Remaining Episodes")
            }
        }
        if (remaining.size < titles.size) Text("$ready of ${titles.size} saved", style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (choosing && remaining.isNotEmpty()) {
        val count = if (remaining.size == 1) "1 episode" else "${remaining.size} episodes"
        TouchDownloadOptions(
            heading = "Download Season",
            description = "Save $count from ${season.title} to watch offline.",
            onDismiss = { choosing = false },
            onConfirm = { _, quality ->
                choosing = false
                onStart(remaining, quality)
            },
        )
    }
}

@Composable
private fun TouchDownloadOptions(
    heading: String,
    description: String,
    versions: List<Pair<String, String>> = emptyList(),
    previousQuality: String? = null,
    previousVersion: String? = null,
    onDismiss: () -> Unit,
    onConfirm: (String?, String) -> Unit,
) {
    val qualities = QUALITY_OPTIONS.mapNotNull { option -> option.value?.let { it to stringResource(option.label) } }
    var quality by rememberSaveable { mutableStateOf(qualities.firstOrNull { it.first == previousQuality }?.first ?: "original") }
    var version by rememberSaveable {
        mutableStateOf(versions.firstOrNull { it.first == previousVersion }?.first ?: versions.firstOrNull()?.first)
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(heading) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(description)
                if (versions.size > 1) {
                    Text("Version", style = MaterialTheme.typography.labelLarge)
                    TouchChoice(versions.firstOrNull { it.first == version }?.second.orEmpty(), versions, { version = it })
                }
                Text("Download Quality", style = MaterialTheme.typography.labelLarge)
                TouchChoice(qualities.first { it.first == quality }.second, qualities, { quality = it })
                Text(if (quality == "original") "Uses the source quality when compatible with this device."
                    else "Prepares a smaller copy for offline viewing.")
            }
        },
        confirmButton = { TextButton(onClick = { onConfirm(version, quality) }) { Text("Start Download") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
internal fun TouchDownloads(
    downloads: List<OfflineDownload>,
    imageLoader: ImageLoader,
    loadArtwork: suspend (String) -> File?,
    onPlay: (String) -> Unit,
    onCancel: (String) -> Unit,
    onRetry: (String) -> Unit,
    onRemove: (String) -> Unit,
) {
    var pendingRemoval by remember { mutableStateOf<OfflineDownload?>(null) }
    val groups = remember(downloads) { downloads.groupBy { it.title.season?.ratingKey } }
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(24.dp),
    ) {
        if (downloads.isEmpty()) item("empty") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("No Downloads", style = MaterialTheme.typography.titleLarge)
                Text("Download a movie, episode, or season from its title page.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        for ((index, entry) in groups.entries.withIndex()) {
            val (seasonKey, group) = entry
            if (index > 0) item("divider:$seasonKey") { HorizontalDivider() }
            if (seasonKey != null) item("season:$seasonKey") {
                val season = requireNotNull(group.first().title.season)
                val ready = group.count { it.status == OfflineStatus.Ready }
                val saved = if (ready == 1) "1 episode saved" else "$ready episodes saved"
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(season.showTitle, style = MaterialTheme.typography.titleLarge)
                    Text("${season.title} · $saved", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            val entries = if (seasonKey != null) group.sortedBy { it.title.episodeNumber ?: Int.MAX_VALUE } else group
            items(entries, key = { "download:${it.title.ratingKey}" }) { download ->
                TouchDownloadItem(download, imageLoader, loadArtwork, onPlay, onCancel, onRetry) { pendingRemoval = download }
            }
        }
    }
    pendingRemoval?.let { download ->
        AlertDialog(
            onDismissRequest = { pendingRemoval = null },
            title = { Text("Delete Download?") },
            text = { Text("${download.title.title} will be removed from this device.") },
            confirmButton = {
                TextButton(onClick = {
                    pendingRemoval = null
                    onRemove(download.title.ratingKey)
                }) { Text("Delete Download") }
            },
            dismissButton = { TextButton(onClick = { pendingRemoval = null }) { Text("Keep Download") } },
        )
    }
}

@Composable
private fun TouchDownloadItem(
    download: OfflineDownload,
    imageLoader: ImageLoader,
    loadArtwork: suspend (String) -> File?,
    onPlay: (String) -> Unit,
    onCancel: (String) -> Unit,
    onRetry: (String) -> Unit,
    onRemove: () -> Unit,
) {
    val context = LocalContext.current
    val ratingKey = download.title.ratingKey
    val artwork by key(imageLoader, download.transferId) {
        produceState<File?>(null, download.title, download.status) { value = loadArtwork(ratingKey) }
    }
    val wideArtwork = download.title.thumbUrl != null
    val transferring = download.status == OfflineStatus.Downloading
    val queued = download.status == OfflineStatus.Queued
    val size = Formatter.formatShortFileSize(context, download.bytesDownloaded)
    val quality = QUALITY_OPTIONS.firstOrNull { it.value == download.quality && it.value != "original" }
        ?.let { stringResource(it.label) }
    val label = when (download.status) {
        OfflineStatus.Ready -> if (quality != null) "Available offline · $quality · $size" else "Available offline · $size"
        OfflineStatus.Queued -> "Waiting to download."
        OfflineStatus.Downloading -> "Downloaded $size"
        OfflineStatus.Interrupted -> download.error ?: "The download was interrupted."
        OfflineStatus.Failed -> download.error ?: "Unable to download this title."
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            TouchArtwork(
                artwork, imageLoader,
                Modifier.width(if (wideArtwork) 112.dp else 76.dp)
                    .aspectRatio(if (wideArtwork) 16f / 9f else 2f / 3f)
                    .clip(RoundedCornerShape(8.dp)),
            )
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(download.title.title, style = MaterialTheme.typography.titleMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
                val subtitle = if (download.title.season != null) download.title.episodeNumber?.let { "Episode $it" }
                    else download.title.subtitle
                subtitle?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                Text(label, Modifier.semantics {
                    if (!transferring) liveRegion = LiveRegionMode.Polite
                }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (transferring) {
                    val total = download.totalBytes?.takeIf { it > 0 }
                    if (total == null) LinearProgressIndicator(Modifier.fillMaxWidth())
                    else LinearProgressIndicator(
                        progress = { (download.bytesDownloaded.toDouble() / total).toFloat().coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            when (download.status) {
                OfflineStatus.Ready -> Button(onClick = { onPlay(ratingKey) }) { Text("Play Download") }
                OfflineStatus.Queued, OfflineStatus.Downloading ->
                    OutlinedButton(onClick = { onCancel(ratingKey) }) { Text("Cancel Download") }
                OfflineStatus.Failed, OfflineStatus.Interrupted -> OutlinedButton(onClick = { onRetry(ratingKey) }) { Text("Retry Download") }
            }
            if (!transferring && !queued) TextButton(onClick = onRemove) { Text("Delete Download") }
        }
    }
}
