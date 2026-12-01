package io.github.jovalle.watchtower.tv.touch

import android.text.format.Formatter
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.ImageLoader
import io.github.jovalle.watchtower.tv.R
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
    modifier: Modifier = Modifier,
) {
    val ratingKey = media.ratingKey ?: return
    if (!media.playable || (media.type != "movie" && media.type != "episode")) return
    var choosing by rememberSaveable(ratingKey) { mutableStateOf(false) }

    val label = when (download?.status) {
        null -> "Download"
        OfflineStatus.Ready -> "Saved"
        OfflineStatus.Failed, OfflineStatus.Interrupted -> "Retry"
        OfflineStatus.Queued -> "Queued"
        OfflineStatus.Downloading -> {
            val total = download.totalBytes?.takeIf { it > 0 }
            if (total != null) "${((download.bytesDownloaded * 100L) / total).toInt().coerceIn(0, 99)}%" else "Saving…"
        }
    }
    val onClick: () -> Unit = when (download?.status) {
        null, OfflineStatus.Failed, OfflineStatus.Interrupted -> ({ choosing = true })
        OfflineStatus.Ready -> ({ onPlay(ratingKey) })
        OfflineStatus.Queued, OfflineStatus.Downloading -> onView
    }
    val active = download?.status == OfflineStatus.Ready
    val transferring = download?.status == OfflineStatus.Downloading || download?.status == OfflineStatus.Queued

    val accessibleLabel = when (download?.status) {
        null -> "Download"
        OfflineStatus.Ready -> "Play Download"
        OfflineStatus.Failed, OfflineStatus.Interrupted -> "Retry Download"
        OfflineStatus.Queued -> "Download Queued"
        OfflineStatus.Downloading -> "Downloading"
    }

    Column(
        modifier = modifier
            .defaultMinSize(minWidth = 48.dp, minHeight = 56.dp)
            .clip(RoundedCornerShape(12.dp))
            .semantics(mergeDescendants = true) { contentDescription = accessibleLabel }
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterVertically),
    ) {
        if (transferring) {
            val total = download.totalBytes?.takeIf { it > 0 }
            if (total != null) {
                CircularProgressIndicator(
                    progress = { (download.bytesDownloaded.toDouble() / total).toFloat().coerceIn(0f, 1f) },
                    modifier = Modifier.size(22.dp),
                    strokeWidth = 2.2.dp,
                    color = MaterialTheme.colorScheme.primary,
                )
            } else {
                CircularProgressIndicator(
                    modifier = Modifier.size(22.dp),
                    strokeWidth = 2.2.dp,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        } else {
            Icon(
                painterResource(if (active) R.drawable.symbol_check else R.drawable.symbol_download),
                contentDescription = null,
                modifier = Modifier.size(22.dp),
                tint = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            )
        }
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = if (active || transferring) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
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
                onStart(
                    OfflineTitle(
                        ratingKey, media.title, media.showTitle, media.posterUrl, season, media.episodeNumber,
                        thumbUrl = thumbnail,
                    ),
                    version,
                    quality,
                )
            },
        )
    }
}

@Composable
internal fun TouchEpisodeDownloadButton(
    episode: MediaSummary,
    season: OfflineSeason?,
    download: OfflineDownload?,
    onStart: (OfflineTitle, String?, String) -> Unit,
    onPlay: (String) -> Unit,
    onView: () -> Unit,
) {
    val ratingKey = episode.ratingKey ?: return
    var choosing by rememberSaveable(ratingKey) { mutableStateOf(false) }
    val status = download?.status
    IconButton(
        onClick = {
            when (status) {
                null, OfflineStatus.Failed, OfflineStatus.Interrupted -> choosing = true
                OfflineStatus.Ready -> onPlay(ratingKey)
                OfflineStatus.Queued, OfflineStatus.Downloading -> onView()
            }
        },
    ) {
        when (status) {
            OfflineStatus.Downloading, OfflineStatus.Queued -> {
                val total = download.totalBytes?.takeIf { it > 0 }
                if (total != null) {
                    CircularProgressIndicator(
                        progress = { (download.bytesDownloaded.toDouble() / total).toFloat().coerceIn(0f, 1f) },
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.primary,
                    )
                } else {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
            OfflineStatus.Ready -> Icon(
                painterResource(R.drawable.symbol_check),
                contentDescription = "Play Downloaded Episode",
                modifier = Modifier.size(20.dp),
                tint = MaterialTheme.colorScheme.primary,
            )
            else -> Icon(
                painterResource(R.drawable.symbol_download),
                contentDescription = "Download ${episode.title}",
                modifier = Modifier.size(20.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    if (choosing) {
        TouchDownloadOptions(
            heading = if (download == null) "Download Episode" else "Retry Download",
            description = episode.title,
            previousQuality = download?.quality,
            onDismiss = { choosing = false },
            onConfirm = { version, quality ->
                choosing = false
                onStart(
                    OfflineTitle(
                        ratingKey = ratingKey,
                        title = episode.title,
                        subtitle = season?.showTitle ?: episode.showTitle,
                        posterUrl = episode.posterUrl,
                        season = season,
                        episodeNumber = episode.episodeNumber,
                        thumbUrl = episode.thumbUrl ?: episode.backdropUrl,
                    ),
                    version,
                    quality,
                )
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
            OfflineTitle(
                key, episode.title, season.showTitle, episode.posterUrl, season, episode.episodeNumber,
                thumbUrl = episode.thumbUrl ?: episode.backdropUrl,
            )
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
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (remaining.isEmpty()) {
            TextButton(onClick = onView, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)) {
                Icon(painterResource(R.drawable.symbol_check), null, Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("View Season Downloads")
            }
        } else {
            TextButton(onClick = { choosing = true }, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)) {
                Icon(painterResource(R.drawable.symbol_download), null, Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(if (remaining.size == titles.size) "Download Season" else "Download Remaining Episodes")
            }
        }
        if (remaining.size < titles.size) {
            Text(
                "$ready of ${titles.size} saved",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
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
                Text(
                    if (quality == "original") "Uses the source quality when compatible with this device."
                    else "Prepares a smaller copy for offline viewing.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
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
    if (downloads.isEmpty()) {
        Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    modifier = Modifier.size(64.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHigh),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painterResource(R.drawable.symbol_download),
                        contentDescription = null,
                        modifier = Modifier.size(28.dp),
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }
                Text("No Downloads", style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
                Text(
                    "Download a movie, episode, or season from its title page to watch offline.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
        }
    } else {
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            for ((seasonKey, group) in groups) {
                if (seasonKey != null) item("season:$seasonKey") {
                    val season = requireNotNull(group.first().title.season)
                    val ready = group.count { it.status == OfflineStatus.Ready }
                    val saved = if (ready == 1) "1 episode saved" else "$ready episodes saved"
                    Column(
                        Modifier.padding(top = 6.dp, start = 4.dp, end = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(season.showTitle, style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
                        Text("${season.title} · $saved", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                val entries = if (seasonKey != null) group.sortedBy { it.title.episodeNumber ?: Int.MAX_VALUE } else group
                items(entries, key = { "download:${it.title.ratingKey}" }) { download ->
                    TouchDownloadItem(download, imageLoader, loadArtwork, onPlay, onCancel, onRetry) { pendingRemoval = download }
                }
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
    val ready = download.status == OfflineStatus.Ready
    val transferring = download.status == OfflineStatus.Downloading
    val queued = download.status == OfflineStatus.Queued
    val size = Formatter.formatShortFileSize(context, download.bytesDownloaded)
    val total = download.totalBytes?.takeIf { it > 0 }
    val quality = QUALITY_OPTIONS.firstOrNull { it.value == download.quality && it.value != "original" }
        ?.let { stringResource(it.label) }
    val label = when (download.status) {
        OfflineStatus.Ready -> if (quality != null) "Available offline · $quality · $size" else "Available offline · $size"
        OfflineStatus.Queued -> "Waiting to Download…"
        OfflineStatus.Downloading -> if (total != null) {
            val pct = ((download.bytesDownloaded * 100L) / total).toInt().coerceIn(0, 100)
            val totalSize = Formatter.formatShortFileSize(context, total)
            "$pct% · $size of $totalSize"
        } else "Downloaded $size"
        OfflineStatus.Interrupted -> download.error ?: "The download was interrupted."
        OfflineStatus.Failed -> download.error ?: "Unable to download this title."
    }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .then(
                if (ready) Modifier.clickable(role = Role.Button, onClickLabel = "Play Download") { onPlay(ratingKey) }
                else Modifier,
            ),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .width(if (wideArtwork) 118.dp else 72.dp)
                        .aspectRatio(if (wideArtwork) 16f / 9f else 2f / 3f)
                        .clip(RoundedCornerShape(10.dp)),
                ) {
                    TouchArtwork(artwork, imageLoader, Modifier.fillMaxSize())
                    if (ready) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.Center)
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(Color.Black.copy(alpha = 0.68f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                painterResource(R.drawable.symbol_play_filled),
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        download.title.title,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val subtitle = if (download.title.season != null) download.title.episodeNumber?.let { "Episode $it" }
                        else download.title.subtitle
                    subtitle?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    Text(
                        label,
                        Modifier.semantics { if (!transferring) liveRegion = LiveRegionMode.Polite },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (download.status == OfflineStatus.Failed || download.status == OfflineStatus.Interrupted) {
                            MaterialTheme.colorScheme.error
                        } else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (transferring) {
                        if (total == null) {
                            LinearProgressIndicator(
                                Modifier.fillMaxWidth().padding(top = 2.dp).height(4.dp).clip(CircleShape),
                            )
                        } else {
                            LinearProgressIndicator(
                                progress = { (download.bytesDownloaded.toDouble() / total).toFloat().coerceIn(0f, 1f) },
                                modifier = Modifier.fillMaxWidth().padding(top = 2.dp).height(4.dp).clip(CircleShape),
                                color = MaterialTheme.colorScheme.primary,
                                trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                                gapSize = 0.dp,
                                drawStopIndicator = {},
                            )
                        }
                    }
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                when (download.status) {
                    OfflineStatus.Ready -> Button(onClick = { onPlay(ratingKey) }) {
                        Icon(painterResource(R.drawable.symbol_play_filled), null, Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Play Download")
                    }
                    OfflineStatus.Queued, OfflineStatus.Downloading ->
                        OutlinedButton(onClick = { onCancel(ratingKey) }) { Text("Cancel Download") }
                    OfflineStatus.Failed, OfflineStatus.Interrupted ->
                        OutlinedButton(onClick = { onRetry(ratingKey) }) { Text("Retry Download") }
                }
                if (!transferring && !queued) TextButton(onClick = onRemove) { Text("Delete Download") }
            }
        }
    }
}
