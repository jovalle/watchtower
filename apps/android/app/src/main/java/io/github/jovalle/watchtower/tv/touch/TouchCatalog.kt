package io.github.jovalle.watchtower.tv.touch

import androidx.annotation.DrawableRes
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Slider
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import coil3.ImageLoader
import coil3.compose.AsyncImage
import io.github.jovalle.watchtower.tv.R
import io.github.jovalle.watchtower.tv.api.AddListItemBody
import io.github.jovalle.watchtower.tv.api.DiscoverItem
import io.github.jovalle.watchtower.tv.api.DiscoverResponse
import io.github.jovalle.watchtower.tv.api.HomeResponse
import io.github.jovalle.watchtower.tv.api.HomeRow
import io.github.jovalle.watchtower.tv.api.MediaDetail
import io.github.jovalle.watchtower.tv.api.MediaSummary
import io.github.jovalle.watchtower.tv.api.MediaVersion
import io.github.jovalle.watchtower.tv.api.Page
import io.github.jovalle.watchtower.tv.api.Person
import io.github.jovalle.watchtower.tv.api.SearchResponse
import io.github.jovalle.watchtower.tv.api.SessionSnapshot
import io.github.jovalle.watchtower.tv.api.WatchlistMutationRequest
import io.github.jovalle.watchtower.tv.api.WatchtowerApi
import io.github.jovalle.watchtower.tv.catalog.RecentSearches
import io.github.jovalle.watchtower.tv.catalog.orderSeasons
import io.github.jovalle.watchtower.tv.luma.screens.formatDurationShort
import io.github.jovalle.watchtower.tv.navigation.PlayerRoute
import io.github.jovalle.watchtower.tv.offline.OfflineDownload
import io.github.jovalle.watchtower.tv.offline.OfflineSeason
import io.github.jovalle.watchtower.tv.offline.OfflineTitle
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val ContinueWatchingKind = "continue_watching"
internal val TouchLandscapePosterWidth = 104.dp

private val MediaSummary.hasPlaybackProgress: Boolean
    get() {
        val offset = viewOffsetMs ?: 0L
        return offset > 0 && (durationMs == null || durationMs <= 0 || offset < durationMs)
    }

internal fun touchContinueWatching(rows: List<HomeRow>): List<MediaSummary> = rows
    .filter { it.kind == ContinueWatchingKind }
    .flatMap { it.items }
    .filter { media ->
        media.ratingKey != null && when (media.type) {
            "movie" -> media.hasPlaybackProgress
            "episode" -> media.hasPlaybackProgress || (media.viewCount == 0 && (media.viewOffsetMs ?: 0) == 0L)
            else -> false
        }
    }
    .distinctBy { it.ratingKey }

internal fun touchNextEpisode(items: List<MediaSummary>): MediaSummary? {
    val episodes = items.filter { it.type == "episode" && it.ratingKey != null }
        .sortedBy { it.episodeNumber ?: Int.MAX_VALUE }
    return episodes.firstOrNull { it.hasPlaybackProgress }
        ?: episodes.firstOrNull { it.viewCount <= 0 }
        ?: episodes.firstOrNull()
}

internal fun formatRemainingShort(remainingMs: Long): String {
    val totalMinutes = ((remainingMs + 30_000L) / 60_000L).coerceAtLeast(1L)
    val hours = totalMinutes / 60L
    val minutes = totalMinutes % 60L
    return when {
        hours > 0 && minutes > 0 -> "${hours}h ${minutes}m left"
        hours > 0 -> "${hours}h left"
        else -> "${minutes}m left"
    }
}

internal fun formatStarRating(ratingOutOfTen: Double): String {
    val stars = ((ratingOutOfTen / 2.0) * 2.0).roundToInt() / 2.0
    val display = if (stars % 1.0 == 0.0) stars.toInt().toString() else String.format(Locale.US, "%.1f", stars)
    return "$display / 5"
}

internal fun formatTechBadges(version: MediaVersion): List<String> {
    val badges = mutableListOf<String>()
    val labelTokens = version.label.trim().split(Regex("[\\s·/,]+")).filter(String::isNotBlank)

    val resolution = when {
        version.videoResolution.equals("4k", ignoreCase = true) || (version.width ?: 0) >= 3500 || (version.height ?: 0) >= 1800 -> "4K"
        version.videoResolution.equals("1080", ignoreCase = true) || version.videoResolution.equals("1080p", ignoreCase = true) ||
            (version.width ?: 0) in 1800..3499 || (version.height ?: 0) in 800..1799 -> "1080p"
        version.videoResolution.equals("720", ignoreCase = true) || version.videoResolution.equals("720p", ignoreCase = true) ||
            (version.width ?: 0) in 1100..1799 || (version.height ?: 0) in 580..799 -> "720p"
        version.videoResolution.equals("480", ignoreCase = true) || version.videoResolution.equals("480p", ignoreCase = true) ||
            version.videoResolution.equals("sd", ignoreCase = true) -> "SD"
        !version.videoResolution.isNullOrBlank() -> version.videoResolution.uppercase(Locale.ROOT).let {
            if (it.all(Char::isDigit)) "${it}p" else it
        }
        else -> labelTokens.firstOrNull { token ->
            token.equals("4K", ignoreCase = true) || Regex("^\\d{3,4}p$", RegexOption.IGNORE_CASE).matches(token)
        }?.let { token ->
            val numeric = token.dropLast(1).toIntOrNull()
            when {
                token.equals("4K", ignoreCase = true) -> "4K"
                numeric != null && numeric >= 1800 -> "4K"
                numeric != null && numeric in 800..1100 -> "1080p"
                else -> token.lowercase(Locale.ROOT)
            }
        }
    }
    resolution?.let(badges::add)

    val hdrRaw = version.hdr?.trim()?.lowercase(Locale.ROOT)
        ?: labelTokens.firstOrNull {
            val lower = it.lowercase(Locale.ROOT)
            "dolby" in lower || lower == "dv" || lower == "dovi" || lower.startsWith("hdr")
        }?.lowercase(Locale.ROOT)
    val hdr = when {
        version.dolbyVisionProfile != null || hdrRaw?.contains("dolby") == true || hdrRaw == "dovi" || hdrRaw == "dv" -> "Dolby Vision"
        hdrRaw?.contains("hdr10+") == true || hdrRaw?.contains("hdr10plus") == true -> "HDR10+"
        hdrRaw?.contains("hdr10") == true -> "HDR10"
        hdrRaw?.contains("hlg") == true -> "HLG"
        hdrRaw?.contains("hdr") == true -> "HDR"
        else -> null
    }
    hdr?.let(badges::add)

    val rawVideo = version.videoCodec?.trim()?.lowercase(Locale.ROOT)
        ?: labelTokens.firstOrNull {
            it.lowercase(Locale.ROOT) in setOf("hevc", "h265", "x265", "h264", "x264", "avc", "av1", "vp9", "mpeg4", "vc1")
        }?.lowercase(Locale.ROOT)
    val videoCodec = when (rawVideo) {
        "hevc", "h265", "h.265", "x265" -> "HEVC"
        "h264", "h.264", "x264", "avc" -> "H.264"
        "av1" -> "AV1"
        "vp9" -> "VP9"
        "mpeg4" -> "MPEG-4"
        "vc1" -> "VC-1"
        null, "" -> null
        else -> rawVideo.uppercase(Locale.ROOT)
    }
    videoCodec?.let(badges::add)

    val rawAudio = version.audioCodec?.trim()?.lowercase(Locale.ROOT)
        ?: labelTokens.firstOrNull { token ->
            val lower = token.lowercase(Locale.ROOT)
            lower in setOf("dca-ma", "dts-hd", "dtshd", "dts", "dca", "truehd", "eac3", "ec3", "ac3", "aac", "flac", "opus", "pcm", "mp3")
        }?.lowercase(Locale.ROOT)
    val audioName = when (rawAudio) {
        "dca-ma", "dts-hd", "dtshd", "dts-hd ma" -> "DTS-HD MA"
        "dca", "dts" -> "DTS"
        "truehd" -> "TrueHD"
        "eac3", "ec3", "e-ac-3" -> "DD+"
        "ac3", "ac-3" -> "DD"
        "aac" -> "AAC"
        "flac" -> "FLAC"
        "opus" -> "Opus"
        "pcm" -> "PCM"
        "mp3" -> "MP3"
        null, "" -> null
        else -> rawAudio.uppercase(Locale.ROOT)
    }
    val channels = version.audioChannels ?: labelTokens.lastOrNull()?.toIntOrNull()?.takeIf { it in 1..12 }
    val channelLayout = when (channels) {
        1 -> "Mono"
        2 -> "2.0"
        6 -> "5.1"
        8 -> "7.1"
        null -> null
        else -> "${channels}ch"
    }
    val audioBadge = listOfNotNull(audioName, channelLayout).joinToString(" ").ifBlank { null }
    audioBadge?.let(badges::add)

    return badges.distinct()
}

@Composable
internal fun rememberShimmerBrush(): Brush {
    val transition = rememberInfiniteTransition(label = "Shimmer")
    val offset by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1000f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "Shimmer Offset",
    )
    val base = MaterialTheme.colorScheme.surfaceContainer
    val highlight = MaterialTheme.colorScheme.surfaceContainerHighest
    return Brush.linearGradient(
        colors = listOf(base, highlight, base),
        start = Offset(offset - 350f, 0f),
        end = Offset(offset, 260f),
    )
}

@Composable
internal fun TouchHomeSkeleton(compact: Boolean) {
    val shimmer = rememberShimmerBrush()
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(24.dp),
        userScrollEnabled = false,
    ) {
        item("hero-skeleton") {
            Box(
                Modifier.fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .height(if (compact) 168.dp else 256.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(shimmer),
            )
        }
        items(2) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(
                    Modifier.padding(horizontal = 20.dp)
                        .size(width = 148.dp, height = 20.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(shimmer),
                )
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    repeat(3) {
                        Column(Modifier.width(if (compact) TouchLandscapePosterWidth else 118.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Box(Modifier.fillMaxWidth().aspectRatio(2f / 3f).clip(RoundedCornerShape(12.dp)).background(shimmer))
                            Box(Modifier.fillMaxWidth(0.75f).height(12.dp).clip(RoundedCornerShape(4.dp)).background(shimmer))
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun TouchGridSkeleton(compact: Boolean) {
    val shimmer = rememberShimmerBrush()
    LazyVerticalGrid(
        columns = GridCells.Adaptive(if (compact) TouchLandscapePosterWidth else 104.dp),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        userScrollEnabled = false,
    ) {
        items(12) {
            Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Box(Modifier.fillMaxWidth().aspectRatio(2f / 3f).clip(RoundedCornerShape(12.dp)).background(shimmer))
                Box(Modifier.fillMaxWidth(0.8f).height(12.dp).clip(RoundedCornerShape(4.dp)).background(shimmer))
                Box(Modifier.fillMaxWidth(0.4f).height(10.dp).clip(RoundedCornerShape(4.dp)).background(shimmer))
            }
        }
    }
}

@Composable
internal fun TouchDetailsSkeleton() {
    val shimmer = rememberShimmerBrush()
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 10f).background(shimmer))
        Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.fillMaxWidth(0.72f).height(28.dp).clip(RoundedCornerShape(6.dp)).background(shimmer))
            Box(Modifier.fillMaxWidth(0.48f).height(16.dp).clip(RoundedCornerShape(4.dp)).background(shimmer))
            Box(Modifier.fillMaxWidth().height(48.dp).clip(CircleShape).background(shimmer))
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                repeat(5) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Box(Modifier.size(28.dp).clip(CircleShape).background(shimmer))
                        Box(Modifier.size(40.dp, 10.dp).clip(RoundedCornerShape(4.dp)).background(shimmer))
                    }
                }
            }
            repeat(3) { index ->
                Box(
                    Modifier.fillMaxWidth(if (index == 2) 0.65f else 1f)
                        .height(14.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(shimmer),
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TouchHome(
    api: WatchtowerApi,
    session: SessionSnapshot,
    imageLoader: ImageLoader,
    onOpen: (String) -> Unit,
    homeResult: Result<HomeResponse>?,
    onHomeRetry: () -> Unit,
    onPlay: (PlayerRoute) -> Unit = {},
    onTrailer: (String, String) -> Unit = { _, _ -> },
    discovery: Result<DiscoverResponse>? = null,
    onDiscoveryRetry: () -> Unit = {},
    onExternal: (DiscoverItem) -> Unit = {},
    onMessage: (String) -> Unit = {},
    compact: Boolean = false,
) {
    val scope = rememberCoroutineScope()
    val scroll = rememberLazyListState()
    var isRefreshing by remember { mutableStateOf(false) }
    val heroVisible by remember(scroll) {
        derivedStateOf { scroll.firstVisibleItemIndex == 0 && !scroll.isScrollInProgress }
    }
    LaunchedEffect(homeResult) {
        if (isRefreshing && homeResult != null) isRefreshing = false
    }

    PullToRefreshBox(
        isRefreshing = isRefreshing,
        onRefresh = {
            if (!isRefreshing) {
                isRefreshing = true
                onHomeRetry()
                onDiscoveryRetry()
                scope.launch {
                    delay(1_200)
                    isRefreshing = false
                }
            }
        },
        modifier = Modifier.fillMaxSize(),
    ) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            when {
                homeResult == null -> TouchHomeSkeleton(compact)
                homeResult.isFailure -> Column(
                    Modifier.fillMaxSize().padding(24.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterVertically),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        homeResult.exceptionOrNull()?.message ?: "Unable to load Home.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                    Button(onClick = onHomeRetry) { Text("Try Again") }
                }
                else -> {
                    val home = homeResult.getOrThrow()
                    val resumable = remember(home) { touchContinueWatching(home.rows) }
                    val shelves = remember(home) {
                        home.rows.filter { it.kind != ContinueWatchingKind && it.kind != "trending" && it.items.any { title -> title.ratingKey != null } }
                    }
                    val featured = remember(home) {
                        val candidates = home.hero.filter { it.ratingKey != null }.ifEmpty {
                            shelves.flatMap { it.items }.filter { it.ratingKey != null && it.type in setOf("movie", "show") }
                        }
                        candidates.distinctBy { it.ratingKey }.let { titles ->
                            titles.filter { it.backdropUrl != null }.takeIf { it.isNotEmpty() } ?: titles
                        }.take(10)
                    }
                    val discoverRows = remember(home, discovery) { touchBrowseRows(home, discovery?.getOrNull()?.rows.orEmpty()) }
                    val showResumeBesideHero = compact && maxWidth >= 720.dp && featured.isNotEmpty() && resumable.isNotEmpty()
                    LazyColumn(
                        state = scroll,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(top = 4.dp, bottom = 28.dp),
                        verticalArrangement = Arrangement.spacedBy(if (compact) 16.dp else 26.dp),
                    ) {
                        if (featured.isNotEmpty()) item("feature") {
                            Row {
                                Box(Modifier.weight(1f)) {
                                    TouchHero(featured, api, session, imageLoader, heroVisible, onOpen, onPlay, onTrailer, compact)
                                }
                                if (showResumeBesideHero) {
                                    ContinueWatchingShelf(
                                        items = resumable,
                                        api = api,
                                        session = session,
                                        imageLoader = imageLoader,
                                        onOpen = onOpen,
                                        onPlay = onPlay,
                                        onDismissed = onHomeRetry,
                                        onMessage = onMessage,
                                        compact = compact,
                                        modifier = Modifier.width(220.dp),
                                        besideHero = true,
                                    )
                                }
                            }
                        }
                        if (resumable.isNotEmpty() && !showResumeBesideHero) item("continue") {
                            ContinueWatchingShelf(
                                items = resumable,
                                api = api,
                                session = session,
                                imageLoader = imageLoader,
                                onOpen = onOpen,
                                onPlay = onPlay,
                                onDismissed = onHomeRetry,
                                onMessage = onMessage,
                                compact = compact,
                            )
                        }
                        if (featured.isEmpty() && resumable.isEmpty() && shelves.isEmpty() && discoverRows.isEmpty()) {
                            item("empty") { Text("There are no titles to show yet.", Modifier.padding(20.dp)) }
                        }
                        items(shelves, key = { "row:${it.id}" }) { row -> TouchShelf(row.title, row.items, imageLoader, onOpen, compact) }
                        items(discoverRows, key = { "discover:${it.id}" }) { row ->
                            TouchDiscoveryShelf(row, imageLoader, onOpen, onExternal, compact)
                        }
                        if (discovery?.isFailure == true || discovery?.getOrNull()?.errors?.isNotEmpty() == true) item("discovery-error") {
                            Column(Modifier.padding(horizontal = 20.dp)) {
                                Text(
                                    discovery.getOrNull()?.errors?.firstOrNull() ?: "Discovery is temporarily unavailable.",
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                TextButton(onClick = onDiscoveryRetry) { Text("Retry Discovery") }
                            }
                        }
                        items(home.errors) { Text(it, Modifier.padding(horizontal = 20.dp), color = MaterialTheme.colorScheme.error) }
                    }
                }
            }
        }
    }
}

@Composable
private fun TouchHero(
    titles: List<MediaSummary>,
    api: WatchtowerApi,
    session: SessionSnapshot,
    imageLoader: ImageLoader,
    visible: Boolean,
    onOpen: (String) -> Unit,
    onPlay: (PlayerRoute) -> Unit,
    onTrailer: (String, String) -> Unit,
    compact: Boolean,
) {
    val pager = rememberPagerState { titles.size }
    val dragged by pager.interactionSource.collectIsDraggedAsState()
    var paused by rememberSaveable { mutableStateOf(false) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle, pager, titles, visible, paused, pager.settledPage, dragged) {
        if (!visible || paused || dragged || titles.size < 2) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            delay(7_000)
            val next = (pager.settledPage + 1) % titles.size
            if (next == 0) pager.scrollToPage(next) else pager.animateScrollToPage(next)
        }
    }
    Box(Modifier.fillMaxWidth().then(if (compact) Modifier.padding(horizontal = 20.dp).clipToBounds() else Modifier)) {
        HorizontalPager(
            state = pager,
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = if (compact) 0.dp else 16.dp),
            pageSpacing = 12.dp,
            verticalAlignment = Alignment.Top,
            key = { requireNotNull(titles[it].ratingKey) },
        ) { page ->
            val title = titles[page]
            val id = requireNotNull(title.ratingKey)
            val trailer = if (pager.settledPage == page) rememberTouchTrailer(api, session, id) else null
            val directlyPlayable = title.type == "movie" || title.type == "episode"
            val typeBadge = if (title.type == "show") "Series" else "Movie"
            val meta = listOfNotNull(
                title.year?.toString(),
                title.contentRating,
                title.genres.firstOrNull(),
            ).joinToString(" · ").ifBlank { null }

            TouchTitleBanner(
                title = title.title,
                metadata = meta,
                artwork = title.backdropUrl ?: title.posterUrl,
                imageLoader = imageLoader,
                featured = true,
                compact = compact,
                badge = typeBadge,
                bottomExtraPadding = if (titles.size > 1) 40.dp else 16.dp,
                modifier = Modifier
                    .clip(RoundedCornerShape(18.dp))
                    .clickable(role = Role.Button, onClickLabel = "View Details for ${title.title}") { onOpen(id) },
            ) {
                if (directlyPlayable) {
                    TouchMangoPrimaryButton(
                        label = if (title.hasPlaybackProgress) "Resume" else "Play",
                        onClick = { onPlay(PlayerRoute(id)) },
                        playIcon = true,
                    )
                    TouchOutlineButton("Details", onClick = { onOpen(id) })
                } else {
                    TouchMangoPrimaryButton(
                        label = "View Details",
                        onClick = { onOpen(id) },
                        playIcon = false,
                    )
                }
                trailer?.let { trailerId ->
                    TouchOutlineButton("Watch Trailer", onClick = { onTrailer(title.title, trailerId) })
                }
            }
        }
        if (titles.size > 1) {
            Row(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(
                        start = if (compact) 14.dp else 32.dp,
                        end = if (compact) 12.dp else 28.dp,
                        bottom = 10.dp,
                    ),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    titles.indices.forEach { index ->
                        val active = index == pager.currentPage
                        val dotWidth by animateDpAsState(if (active) 20.dp else 6.dp, label = "Hero Dot")
                        Box(
                            Modifier
                                .height(6.dp)
                                .width(dotWidth)
                                .clip(CircleShape)
                                .background(
                                    if (active) MaterialTheme.colorScheme.primary
                                    else Color.White.copy(alpha = 0.36f),
                                ),
                        )
                    }
                }
                Surface(
                    shape = CircleShape,
                    color = Color.Black.copy(alpha = 0.56f),
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable(
                            role = Role.Button,
                            onClickLabel = if (paused) "Play Slideshow" else "Pause Slideshow",
                        ) { paused = !paused },
                ) {
                    Row(
                        Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            painterResource(if (paused) R.drawable.symbol_play_filled else R.drawable.symbol_pause),
                            contentDescription = if (paused) "Play Slideshow" else "Pause Slideshow",
                            modifier = Modifier.size(12.dp),
                            tint = Color.White,
                        )
                        Text(
                            if (paused) "Paused" else "${pager.currentPage + 1} / ${titles.size}",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ContinueWatchingShelf(
    items: List<MediaSummary>,
    api: WatchtowerApi,
    session: SessionSnapshot,
    imageLoader: ImageLoader,
    onOpen: (String) -> Unit,
    onPlay: (PlayerRoute) -> Unit,
    onDismissed: () -> Unit,
    onMessage: (String) -> Unit,
    compact: Boolean,
    modifier: Modifier = Modifier,
    besideHero: Boolean = false,
) {
    val scope = rememberCoroutineScope()
    var dismissedIds by remember(items) { mutableStateOf(emptySet<String>()) }
    val visibleItems = remember(items, dismissedIds) { items.filter { it.ratingKey !in dismissedIds } }
    if (visibleItems.isEmpty()) return

    Column(modifier, verticalArrangement = Arrangement.spacedBy(if (besideHero) 6.dp else 10.dp)) {
        if (besideHero) {
            Text(
                "Continue Watching",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.semantics { heading() },
            )
        } else ShelfHeading("Continue Watching")
        LazyRow(
            contentPadding = PaddingValues(start = if (besideHero) 0.dp else 20.dp, end = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            items(visibleItems, key = { requireNotNull(it.ratingKey) }) { media ->
                val id = requireNotNull(media.ratingKey)
                var menu by remember { mutableStateOf(false) }
                val artwork = media.thumbUrl ?: media.backdropUrl
                val resumable = media.hasPlaybackProgress
                val duration = media.durationMs?.takeIf { it > 0 }
                val remaining = if (resumable && duration != null) {
                    formatRemainingShort((duration - (media.viewOffsetMs ?: 0L)).coerceAtLeast(0L))
                } else null
                val cardWidth = when {
                    besideHero && visibleItems.size == 1 -> 200.dp
                    compact -> 182.dp
                    else -> 212.dp
                }
                Column(Modifier.width(cardWidth)) {
                    Box(
                        Modifier.fillMaxWidth().aspectRatio(if (besideHero) 2.15f else 16f / 9f)
                            .clip(RoundedCornerShape(12.dp))
                            .semantics { contentDescription = media.showTitle ?: media.title }
                            .clickable(role = Role.Button, onClickLabel = if (resumable) "Resume" else "Play Next Episode") {
                                onPlay(PlayerRoute(id))
                            },
                    ) {
                        TouchArtwork(artwork ?: media.posterUrl, imageLoader, Modifier.fillMaxSize())
                        Box(
                            Modifier.matchParentSize().background(
                                Brush.verticalGradient(0.5f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.65f)),
                            ),
                        )
                        Box(
                            modifier = Modifier
                                .align(Alignment.Center)
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(Color.Black.copy(alpha = 0.54f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                painterResource(R.drawable.symbol_play_filled),
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                        if (resumable && duration != null) {
                            val progress = ((media.viewOffsetMs ?: 0L).toDouble() / duration).toFloat().coerceIn(0f, 1f)
                            LinearProgressIndicator(
                                progress = { progress },
                                modifier = Modifier.fillMaxWidth().height(3.5.dp).align(Alignment.BottomCenter),
                                color = MaterialTheme.colorScheme.primary,
                                trackColor = Color.White.copy(alpha = 0.28f),
                                gapSize = 0.dp,
                                drawStopIndicator = {},
                            )
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f).padding(top = 6.dp, bottom = 2.dp)) {
                            Text(
                                media.showTitle ?: media.title,
                                style = MaterialTheme.typography.titleSmall,
                                minLines = 1,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            val subtitle = when {
                                media.type == "episode" && remaining != null ->
                                    listOfNotNull(episodeNumber(media), remaining).joinToString(" · ")
                                media.type == "episode" ->
                                    listOfNotNull(episodeNumber(media), media.title).joinToString(" · ")
                                else -> remaining
                            }
                            Text(
                                subtitle.orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                minLines = 1,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Box {
                            IconButton(onClick = { menu = true }) {
                                Icon(
                                    painterResource(R.drawable.symbol_more),
                                    contentDescription = "More Options for ${media.title}",
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                DropdownMenuItem(text = { Text("View Details") }, onClick = {
                                    menu = false
                                    onOpen(id)
                                })
                                if (resumable) DropdownMenuItem(text = { Text("Start Over") }, onClick = {
                                    menu = false
                                    onPlay(PlayerRoute(id, startPositionMs = 0))
                                })
                                DropdownMenuItem(text = { Text("Remove from Continue Watching") }, onClick = {
                                    menu = false
                                    dismissedIds = dismissedIds + id
                                    scope.launch {
                                        touchResult { api.dismissContinueWatching(session, id) }
                                            .onSuccess {
                                                onMessage("Removed from Continue Watching.")
                                                onDismissed()
                                            }
                                            .onFailure {
                                                dismissedIds = dismissedIds - id
                                                onMessage("Unable to remove title from Continue Watching.")
                                            }
                                    }
                                })
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun TouchWatchlist(
    api: WatchtowerApi,
    session: SessionSnapshot,
    imageLoader: ImageLoader,
    onOpen: (String) -> Unit,
    onExternal: (DiscoverItem) -> Unit,
) {
    var retry by remember { mutableIntStateOf(0) }
    val result by produceState<Result<io.github.jovalle.watchtower.tv.api.WatchlistResponse>?>(null, session, retry) {
        value = null
        value = touchResult { api.watchlist(session) }
    }
    when {
        result == null -> TouchGridSkeleton(compact = false)
        result?.isFailure == true -> Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(result?.exceptionOrNull()?.message ?: "Unable to load your watchlist.")
            Button(onClick = { retry++ }) { Text("Try Again") }
        }
        else -> {
            val watchlist = result!!.getOrThrow()
            if (watchlist.items.isEmpty() && watchlist.errors.isEmpty()) {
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
                                painterResource(R.drawable.symbol_bookmark),
                                contentDescription = null,
                                modifier = Modifier.size(28.dp),
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        }
                        Text("Your Watchlist Is Empty", style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
                        Text(
                            "Save movies and series from any title page to find them here.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(104.dp),
                    contentPadding = PaddingValues(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    watchlist.errors.forEach { message ->
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            Text(message, color = MaterialTheme.colorScheme.error)
                        }
                    }
                    items(watchlist.items, key = { it.id }) { item ->
                        val local = item.ratingKey
                        val external = item.external?.takeIf { it.provider == "tmdb" }?.id?.toIntOrNull()?.takeIf { it > 0 }
                        val open: (() -> Unit)? = when {
                            local != null -> ({ onOpen(local) })
                            external != null -> ({ onExternal(DiscoverItem(external, item.type, item.title, item.year, item.posterUrl)) })
                            else -> null
                        }
                        TouchPoster(
                            item.title,
                            item.posterUrl,
                            imageLoader,
                            open,
                            note = if (local == null) "Outside Library" else item.year?.toString(),
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun ShelfHeading(title: String) {
    Text(
        title,
        Modifier.padding(horizontal = 20.dp).semantics { heading() },
        style = MaterialTheme.typography.titleLarge,
        fontWeight = FontWeight.SemiBold,
    )
}

@Composable
internal fun TouchShelf(title: String, items: List<MediaSummary>, imageLoader: ImageLoader, onOpen: (String) -> Unit, compact: Boolean = false) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        ShelfHeading(title)
        LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(items.filter { it.ratingKey != null }.distinctBy { it.ratingKey }, key = { requireNotNull(it.ratingKey) }) { media ->
                TouchPoster(media, imageLoader, onOpen, Modifier.width(if (compact) TouchLandscapePosterWidth else 118.dp))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TouchLibrary(
    api: WatchtowerApi,
    session: SessionSnapshot,
    imageLoader: ImageLoader,
    selection: String?,
    onOpen: (String) -> Unit,
    wide: Boolean,
    compact: Boolean,
    reloadKey: Int,
    details: @Composable () -> Unit,
) {
    var sectionId by rememberSaveable { mutableStateOf<String?>(null) }
    val sectionState = rememberSaveableStateHolder()
    TouchLoad(session, load = { api.libraries(session).items }) { sections ->
        val selected = sections.firstOrNull { it.sectionId == sectionId } ?: sections.firstOrNull()
        if (selected == null) {
            Text("There are no libraries available.", Modifier.padding(20.dp))
        } else {
            sectionState.SaveableStateProvider(selected.sectionId) {
                var filter by rememberSaveable { mutableStateOf("all") }
                var genre by rememberSaveable { mutableStateOf<String?>(null) }
                var sort by rememberSaveable { mutableStateOf("titleSort:asc") }
                val filterInfo by produceState<List<String>>(emptyList(), session, selected.sectionId) {
                    value = touchResult { api.libraryFilters(session, selected.sectionId).genres }.getOrDefault(emptyList())
                }
                val grid = rememberLazyGridState()
                var retry by remember { mutableIntStateOf(0) }
                var isRefreshing by remember { mutableStateOf(false) }
                val watchingRevision = if (filter == "all") 0 else reloadKey
                val scope = key(session, filter, genre, sort, retry, watchingRevision) { rememberCoroutineScope() }
                val result by key(session, filter, genre, sort, retry, watchingRevision) {
                    produceState<Result<Page<MediaSummary>>?>(null) {
                        value = touchResult {
                            api.libraryItems(session, selected.sectionId, sort = sort, filter = filter, genre = genre, limit = 100)
                        }
                    }
                }
                LaunchedEffect(result) {
                    if (isRefreshing && result != null) isRefreshing = false
                }
                val page = result?.getOrNull()
                var titles by remember(page) { mutableStateOf(page?.items.orEmpty()) }
                var cursor by remember(page) { mutableStateOf(page?.nextCursor) }
                var error by remember(page) { mutableStateOf<String?>(null) }
                var loading by remember(page) { mutableStateOf(false) }
                val seen = remember(page) { mutableSetOf<String>() }
                val nearEnd by remember(grid) {
                    derivedStateOf {
                        val layout = grid.layoutInfo
                        val last = layout.visibleItemsInfo.lastOrNull()?.index
                        last != null && last >= layout.totalItemsCount - 9
                    }
                }
                fun loadNext() {
                    val next = cursor ?: return
                    if (loading) return
                    loading = true
                    error = null
                    scope.launch {
                        try {
                            touchResult {
                                api.libraryItems(session, selected.sectionId, sort = sort, filter = filter, genre = genre, limit = 100, cursor = next)
                            }.onSuccess {
                                titles = titles + it.items
                                seen.add(next)
                                cursor = it.nextCursor?.takeUnless(seen::contains)
                            }.onFailure {
                                error = "Unable to load more titles."
                            }
                        } finally {
                            loading = false
                        }
                    }
                }
                val browsing = wide || selection == null
                LaunchedEffect(cursor, nearEnd, loading, error, browsing) {
                    if (nearEnd && !loading && error == null && browsing) loadNext()
                }
                Row(Modifier.fillMaxSize()) {
                    val split = wide && selection != null
                    Box(Modifier.weight(if (split) 0.85f else 1f).fillMaxHeight()) {
                        if (!browsing) details()
                        else Column {
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 2.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                if (sections.size > 1) {
                                    item("section-picker") {
                                        TouchChoice(
                                            label = selected.title,
                                            options = sections.map { it.sectionId to it.title },
                                            onSelect = { sectionId = it },
                                            active = true,
                                            icon = if (selected.type == "show") R.drawable.symbol_shows else R.drawable.symbol_movies,
                                        )
                                    }
                                }
                                item("filter") {
                                    val filters = listOf("all" to "All Titles", "unwatched" to "Unwatched", "in_progress" to "In Progress")
                                    TouchChoice(
                                        label = filters.first { it.first == filter }.second,
                                        options = filters,
                                        active = filter != "all",
                                        onSelect = { value -> filter = value; grid.requestScrollToItem(0) },
                                    )
                                }
                                if (filterInfo.isNotEmpty()) item("genre") {
                                    TouchChoice(
                                        label = genre ?: "Genre",
                                        options = listOf(null to "All Genres") + filterInfo.map { it to it },
                                        active = genre != null,
                                        icon = R.drawable.symbol_filter,
                                        onSelect = { value -> genre = value; grid.requestScrollToItem(0) },
                                    )
                                }
                                item("sort") {
                                    val sorts = listOf("titleSort:asc" to "Title", "addedAt:desc" to "Date Added", "originallyAvailableAt:desc" to "Release Date")
                                    TouchChoice(
                                        label = sorts.first { it.first == sort }.second,
                                        options = sorts,
                                        icon = R.drawable.symbol_sort,
                                        onSelect = { value -> sort = value; grid.requestScrollToItem(0) },
                                    )
                                }
                            }
                            PullToRefreshBox(
                                isRefreshing = isRefreshing,
                                onRefresh = {
                                    if (!isRefreshing) {
                                        isRefreshing = true
                                        retry++
                                    }
                                },
                                modifier = Modifier.weight(1f).fillMaxWidth(),
                            ) {
                                when {
                                    result == null -> TouchGridSkeleton(compact)
                                    result?.isFailure == true -> Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Text(result?.exceptionOrNull()?.message ?: "Unable to load this library.")
                                        Button(onClick = { retry++ }) { Text("Try Again") }
                                    }
                                    else -> {
                                        val visibleTitles = remember(titles) { titles.filter { it.ratingKey != null }.distinctBy { it.ratingKey } }
                                        LazyVerticalGrid(
                                            state = grid,
                                            columns = if (split) GridCells.Fixed(1) else GridCells.Adaptive(if (compact) TouchLandscapePosterWidth else 104.dp),
                                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = if (compact) 10.dp else 14.dp),
                                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                                            verticalArrangement = Arrangement.spacedBy(if (split) 4.dp else 16.dp),
                                        ) {
                                            items(visibleTitles, key = { requireNotNull(it.ratingKey) }) { media ->
                                                if (split) TouchLibraryItem(media, imageLoader, selection, onOpen)
                                                else TouchPoster(media, imageLoader, onOpen)
                                            }
                                            if (visibleTitles.isEmpty() && cursor == null) item(span = { GridItemSpan(maxLineSpan) }) {
                                                Text(
                                                    "No titles match these filters.",
                                                    Modifier.padding(vertical = 24.dp),
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                            }
                                            if (cursor != null) item(span = { GridItemSpan(maxLineSpan) }, key = "paging") {
                                                val message = error
                                                if (message == null) Text(
                                                    "Loading More Titles…",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                                else Column {
                                                    Text(message, color = MaterialTheme.colorScheme.error)
                                                    TextButton(onClick = ::loadNext) { Text("Try Again") }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    if (split) {
                        Box(Modifier.fillMaxHeight().width(1.dp).background(MaterialTheme.colorScheme.outlineVariant))
                        Box(Modifier.weight(1.15f).fillMaxHeight()) { details() }
                    }
                }
            }
        }
    }
}

@Composable
internal fun <T> TouchChoice(
    label: String,
    options: List<Pair<T, String>>,
    onSelect: (T) -> Unit,
    active: Boolean = false,
    @DrawableRes icon: Int? = null,
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        FilterChip(
            selected = active,
            onClick = { expanded = true },
            label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            leadingIcon = icon?.let { res -> { Icon(painterResource(res), null, Modifier.size(16.dp)) } },
            trailingIcon = { Icon(painterResource(R.drawable.symbol_chevron_down), null, Modifier.size(16.dp)) },
        )
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }, modifier = Modifier.heightIn(max = 340.dp)) {
            options.forEach { (value, title) ->
                DropdownMenuItem(text = { Text(title) }, onClick = { expanded = false; onSelect(value) })
            }
        }
    }
}

@Composable
private fun TouchLibraryItem(media: MediaSummary, imageLoader: ImageLoader, selection: String?, onOpen: (String) -> Unit) {
    val key = media.ratingKey ?: return
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
            .background(if (selection == key) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
            .clickable(role = Role.Button) { onOpen(key) }.padding(8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TouchArtwork(media.posterUrl ?: media.thumbUrl, imageLoader, Modifier.size(42.dp, 60.dp).clip(RoundedCornerShape(6.dp)))
        Column {
            Text(media.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            media.year?.let { Text(it.toString(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
}

@Composable
internal fun TouchSearch(
    api: WatchtowerApi,
    session: SessionSnapshot,
    imageLoader: ImageLoader,
    home: Result<HomeResponse>?,
    discovery: Result<DiscoverResponse>?,
    onBrowseRetry: () -> Unit,
    onOpen: (String) -> Unit,
    onExternal: (DiscoverItem) -> Unit,
    serverMachineId: String? = null,
    profileUserId: String? = null,
    toolbarAction: (@Composable () -> Unit)? = null,
) {
    val context = LocalContext.current
    val recentStore = remember(context) { RecentSearches(context) }
    var recentVersion by remember { mutableIntStateOf(0) }
    val recentQueries = remember(serverMachineId, profileUserId, recentVersion) {
        if (serverMachineId != null && profileUserId != null) recentStore.get(serverMachineId, profileUserId)
        else emptyList()
    }
    fun rememberSearch(term: String) {
        if (serverMachineId != null && profileUserId != null && term.length >= 2) {
            recentStore.remember(serverMachineId, profileUserId, term)
            recentVersion++
        }
    }

    var query by rememberSaveable { mutableStateOf("") }
    val grid = rememberLazyGridState()
    val browseScroll = rememberLazyListState()
    val keyboard = LocalSoftwareKeyboardController.current
    val compact = toolbarAction != null
    val term = query.trim()

    var searching by remember { mutableStateOf(false) }
    var lastResults by remember(session) { mutableStateOf<SearchResponse?>(null) }
    var searchError by remember(session) { mutableStateOf<String?>(null) }
    var retry by remember { mutableIntStateOf(0) }

    val scrolling = if (term.length >= 2) grid.isScrollInProgress else browseScroll.isScrollInProgress
    LaunchedEffect(scrolling) {
        if (scrolling) keyboard?.hide()
    }

    LaunchedEffect(session, term, retry) {
        if (term.length < 2) {
            searching = false
            searchError = null
            lastResults = null
            return@LaunchedEffect
        }
        searching = true
        searchError = null
        delay(250)
        touchResult { api.search(session, term) }
            .onSuccess {
                lastResults = it
                searchError = null
            }
            .onFailure {
                searchError = it.message ?: "Unable to search right now."
            }
        searching = false
    }

    Column(Modifier.fillMaxSize().imePadding()) {
        Row(
            Modifier.fillMaxWidth().padding(
                start = 16.dp,
                end = if (compact) 4.dp else 16.dp,
                top = if (compact) 4.dp else 4.dp,
                bottom = 6.dp,
            ),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextField(
                value = query,
                onValueChange = {
                    query = it
                    grid.requestScrollToItem(0)
                },
                modifier = Modifier.weight(1f),
                placeholder = { Text("Search Movies and Series") },
                leadingIcon = {
                    Icon(
                        painterResource(R.drawable.symbol_search),
                        null,
                        Modifier.size(20.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                },
                trailingIcon = if (query.isNotEmpty()) ({
                    IconButton(onClick = {
                        query = ""
                        grid.requestScrollToItem(0)
                    }) { Icon(painterResource(R.drawable.symbol_close), "Clear Search") }
                }) else null,
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                    disabledIndicatorColor = Color.Transparent,
                ),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = {
                    rememberSearch(term)
                    keyboard?.hide()
                }),
            )
            toolbarAction?.invoke()
        }
        if (searching) {
            LinearProgressIndicator(
                modifier = Modifier.fillMaxWidth().height(2.5.dp),
                color = MaterialTheme.colorScheme.primary,
                trackColor = Color.Transparent,
            )
        }
        if (term.length >= 2) {
            val results = lastResults
            when {
                searchError != null && results == null -> Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(searchError.orEmpty(), color = MaterialTheme.colorScheme.error)
                    Button(onClick = { retry++ }) { Text("Try Again") }
                }
                results == null -> TouchGridSkeleton(compact)
                else -> {
                    val titles = results.library
                    val movies = titles.filter { it.type == "movie" && it.ratingKey != null }.distinctBy { it.ratingKey }
                    val series = titles.filter { it.type in listOf("show", "season", "episode") && it.ratingKey != null }.distinctBy { it.ratingKey }
                    val external = results.external.mapNotNull(MediaSummary::toTouchDiscovery).distinctBy { it.type to it.tmdbId }
                    if (movies.isEmpty() && series.isEmpty() && external.isEmpty()) {
                        Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("No Results", style = MaterialTheme.typography.titleMedium)
                            Text("No titles match “$term”.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    } else LazyVerticalGrid(
                        state = grid,
                        columns = GridCells.Adaptive(if (compact) TouchLandscapePosterWidth else 104.dp),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = if (compact) 10.dp else 14.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        if (searchError != null) item("search-err", span = { GridItemSpan(maxLineSpan) }) {
                            Text(searchError.orEmpty(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                        }
                        listOf("Movies" to movies, "Series" to series).forEach { (label, entries) ->
                            if (entries.isNotEmpty()) {
                                item(label, span = { GridItemSpan(maxLineSpan) }) {
                                    Text(label, style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
                                }
                                items(entries, key = { "$label:${it.ratingKey}" }) { media ->
                                    TouchPoster(media, imageLoader, { key ->
                                        rememberSearch(term)
                                        onOpen(key)
                                    })
                                }
                            }
                        }
                        if (external.isNotEmpty()) {
                            item("discover", span = { GridItemSpan(maxLineSpan) }) {
                                Text("Outside Your Library", style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
                            }
                            items(external, key = { "discover:${it.type}:${it.tmdbId}" }) { media ->
                                val note = listOfNotNull(media.year?.toString(), if (media.type == "show") "Series" else "Movie")
                                    .joinToString(" · ")
                                TouchPoster(media.title, media.posterUrl, imageLoader, {
                                    rememberSearch(term)
                                    onExternal(media)
                                }, note = note)
                            }
                        }
                    }
                }
            }
        } else {
            val recentHeader: (@Composable () -> Unit)? = if (recentQueries.isNotEmpty()) ({
                Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "Recent Searches",
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.semantics { heading() },
                        )
                        TextButton(onClick = {
                            if (serverMachineId != null && profileUserId != null) {
                                recentStore.clear(serverMachineId, profileUserId)
                                recentVersion++
                            }
                        }) { Text("Clear") }
                    }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        recentQueries.forEach { past ->
                            SuggestionChip(
                                onClick = { query = past },
                                icon = { Icon(painterResource(R.drawable.symbol_search_history), null, Modifier.size(16.dp)) },
                                label = { Text(past, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            )
                        }
                    }
                }
            }) else null
            TouchSearchBrowse(home, discovery, imageLoader, onBrowseRetry, onOpen, onExternal, compact, browseScroll, header = recentHeader)
        }
    }
}

@Composable
private fun TouchPoster(media: MediaSummary, imageLoader: ImageLoader, onOpen: (String) -> Unit, modifier: Modifier = Modifier) {
    val key = media.ratingKey ?: return
    val note = if (media.type == "episode") {
        listOfNotNull(media.showTitle, episodeNumber(media)).joinToString(" · ").ifBlank { null }
    } else media.year?.toString()
    val duration = media.durationMs?.takeIf { it > 0 }
    val progress = if (media.hasPlaybackProgress && duration != null) {
        ((media.viewOffsetMs ?: 0L).toDouble() / duration).toFloat().coerceIn(0f, 1f)
    } else null
    val watched = media.type == "movie" && media.viewCount > 0 && progress == null
    val unwatchedCount = if (media.type == "show" && media.leafCount != null) {
        (media.leafCount - (media.viewedLeafCount ?: 0)).takeIf { it > 0 }
    } else null
    TouchPoster(
        title = media.title,
        url = media.posterUrl ?: media.thumbUrl,
        imageLoader = imageLoader,
        onClick = { onOpen(key) },
        modifier = modifier,
        note = note,
        progress = progress,
        watched = watched,
        unwatchedCount = unwatchedCount,
    )
}

@Composable
internal fun TouchPoster(
    title: String,
    url: String?,
    imageLoader: ImageLoader,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    note: String? = null,
    progress: Float? = null,
    watched: Boolean = false,
    unwatchedCount: Int? = null,
) {
    val click = if (onClick == null) Modifier else Modifier.clickable(role = Role.Button, onClick = onClick)
    Column(modifier.clip(RoundedCornerShape(12.dp)).then(click)) {
        Box(Modifier.fillMaxWidth().aspectRatio(2f / 3f).clip(RoundedCornerShape(12.dp))) {
            TouchArtwork(url, imageLoader, Modifier.fillMaxSize(), fallbackTitle = title)
            if (watched) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                        .size(22.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.72f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painterResource(R.drawable.symbol_check),
                        contentDescription = "Watched",
                        modifier = Modifier.size(13.dp),
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }
            } else if (unwatchedCount != null) {
                Surface(
                    modifier = Modifier.align(Alignment.TopEnd).padding(6.dp),
                    shape = CircleShape,
                    color = Color.Black.copy(alpha = 0.76f),
                ) {
                    Text(
                        unwatchedCount.toString(),
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
            if (progress != null) {
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier.fillMaxWidth().height(3.dp).align(Alignment.BottomCenter),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = Color.Black.copy(alpha = 0.55f),
                    gapSize = 0.dp,
                    drawStopIndicator = {},
                )
            }
        }
        Text(
            title,
            Modifier.padding(top = 7.dp),
            style = MaterialTheme.typography.titleSmall,
            minLines = 2,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            note.orEmpty(),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            minLines = 1,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
internal fun TouchArtwork(
    model: Any?,
    imageLoader: ImageLoader,
    modifier: Modifier,
    fallbackTitle: String? = null,
) {
    var failed by remember(model) { mutableStateOf(false) }
    var loaded by remember(model) { mutableStateOf(false) }
    val showPlaceholder = model == null || failed
    val bgModifier = if (!showPlaceholder && !loaded) {
        modifier.background(rememberShimmerBrush())
    } else {
        modifier.background(MaterialTheme.colorScheme.surfaceContainer)
    }
    Box(bgModifier, contentAlignment = Alignment.Center) {
        if (showPlaceholder) {
            Column(
                modifier = Modifier.padding(4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(
                    painterResource(R.drawable.symbol_movies),
                    null,
                    Modifier.sizeIn(maxWidth = 22.dp, maxHeight = 22.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                )
                if (!fallbackTitle.isNullOrBlank()) {
                    Text(
                        fallbackTitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        } else {
            AsyncImage(
                model = model,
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
private fun TouchMangoPrimaryButton(
    label: String,
    onClick: () -> Unit,
    playIcon: Boolean = true,
    modifier: Modifier = Modifier,
) {
    Button(
        onClick = onClick,
        modifier = modifier.heightIn(min = 46.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
        ),
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp),
    ) {
        if (playIcon) {
            Icon(painterResource(R.drawable.symbol_play_filled), null, Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
        }
        Text(label, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun TouchOutlineButton(label: String, onClick: () -> Unit, enabled: Boolean = true) {
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.heightIn(min = 46.dp),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
    ) {
        Text(label)
    }
}

@Composable
private fun TouchTitleBanner(
    title: String,
    metadata: String?,
    artwork: String?,
    imageLoader: ImageLoader,
    featured: Boolean = false,
    compact: Boolean = false,
    titleClearance: Dp = 0.dp,
    badge: String? = null,
    bottomExtraPadding: Dp = 12.dp,
    modifier: Modifier = Modifier,
    actions: @Composable () -> Unit,
) {
    var artworkFailed by remember(artwork) { mutableStateOf(false) }
    val hasArtwork = artwork != null && !artworkFailed
    val surface = MaterialTheme.colorScheme.surface
    val shortWindow = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() < 500.dp }
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val landscape = compact || (shortWindow && maxWidth >= 500.dp)
        val artworkSpace = (maxWidth * if (featured) 0.40f else 0.44f).coerceIn(144.dp, if (featured) 244.dp else 280.dp)
        if (hasArtwork) {
            Box(Modifier.matchParentSize(), contentAlignment = Alignment.CenterEnd) {
                AsyncImage(
                    model = artwork,
                    imageLoader = imageLoader,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    alignment = if (landscape && !compact) Alignment.Center else Alignment.TopCenter,
                    modifier = Modifier.fillMaxHeight().fillMaxWidth(if (compact) 0.62f else if (landscape) 0.70f else 1f),
                    onError = { artworkFailed = true },
                )
            }
            val gradient = if (landscape) Brush.horizontalGradient(
                0f to surface,
                (if (compact) 0.40f else 0.36f) to surface,
                (if (compact) 0.52f else 0.54f) to surface.copy(alpha = 0.86f),
                0.86f to surface.copy(alpha = 0.16f),
                1f to Color.Transparent,
            ) else Brush.verticalGradient(
                0f to Color.Black.copy(alpha = 0.36f),
                0.28f to Color.Black.copy(alpha = 0.10f),
                0.56f to surface.copy(alpha = 0.84f),
                0.82f to surface.copy(alpha = 0.97f),
                1f to surface,
            )
            Box(Modifier.matchParentSize().background(gradient))
        }
        val top = maxOf(titleClearance, if (hasArtwork && !landscape) artworkSpace else if (compact) 12.dp else 20.dp)
        val featuredHeight = if (featured) {
            if (compact) 216.dp else if (landscape) 232.dp else 368.dp
        } else null
        Column(
            Modifier.fillMaxWidth(if (compact || (landscape && hasArtwork)) 0.64f else 1f)
                .heightIn(min = featuredHeight ?: if (compact) 160.dp else if (landscape && hasArtwork) 174.dp else 0.dp)
                .padding(
                    start = if (compact && featured) 16.dp else 20.dp,
                    end = 20.dp,
                    top = if (featuredHeight != null) 16.dp else top,
                    bottom = bottomExtraPadding,
                ),
            verticalArrangement = when {
                featuredHeight != null -> Arrangement.spacedBy(if (compact) 5.dp else 8.dp, Alignment.Bottom)
                compact -> Arrangement.spacedBy(5.dp, Alignment.CenterVertically)
                else -> Arrangement.spacedBy(8.dp)
            },
        ) {
            if (!badge.isNullOrBlank()) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.88f),
                ) {
                    Text(
                        badge,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
            }
            Text(
                title,
                style = if (compact) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.headlineLarge,
                fontWeight = FontWeight.Bold,
                maxLines = if (featured) 2 else Int.MAX_VALUE,
                overflow = TextOverflow.Ellipsis,
            )
            if (featured) {
                Text(
                    metadata.orEmpty(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium,
                    minLines = 1,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            } else {
                metadata?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium) }
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) { actions() }
        }
    }
}

@Composable
private fun rememberTouchTrailer(api: WatchtowerApi, session: SessionSnapshot, ratingKey: String?): String? {
    return key(session, ratingKey) {
        val trailer by produceState<String?>(null) {
            value = ratingKey?.let { selected ->
                val region = Locale.getDefault().country.takeIf { it.length == 2 } ?: "US"
                touchResult { api.mediaExtras(session, selected, region).trailerId }.getOrNull()
            }
        }
        trailer
    }
}

internal fun touchSeasonDownloadEpisodes(episodes: List<MediaSummary>): List<MediaSummary> = episodes
    .filter { it.type == "episode" && !it.ratingKey.isNullOrBlank() }
    .distinctBy { it.ratingKey }
    .sortedBy { it.episodeNumber ?: Int.MAX_VALUE }

private fun episodeNumber(media: MediaSummary): String? {
    val season = media.seasonNumber ?: return null
    val episode = media.episodeNumber ?: return null
    return "S$season E$episode"
}

@Composable
internal fun TouchDetails(
    api: WatchtowerApi,
    session: SessionSnapshot,
    imageLoader: ImageLoader,
    ratingKey: String,
    roomsEnabled: Boolean,
    roomBusy: Boolean,
    roomError: String?,
    onOpen: (String) -> Unit,
    onPlay: (PlayerRoute) -> Unit,
    onCreateRoom: (MediaDetail) -> Unit,
    onTrailer: (String, String) -> Unit = { _, _ -> },
    reloadKey: Int = 0,
    compact: Boolean = false,
    onWatchedChanged: () -> Unit = {},
    home: HomeResponse? = null,
    downloadsByKey: Map<String, OfflineDownload> = emptyMap(),
    onStartDownload: (OfflineTitle, String?, String) -> Unit = { _, _, _ -> },
    onStartSeasonDownload: (List<OfflineTitle>, String) -> Unit = { _, _ -> },
    onViewDownloads: () -> Unit = {},
    hideUnwatchedSpoilers: Boolean = false,
    onBack: (() -> Unit)? = null,
    castAction: (@Composable () -> Unit)? = null,
    onMessage: (String) -> Unit = {},
) {
    val scroll = rememberLazyListState()
    var selectedSeason by rememberSaveable(ratingKey) { mutableStateOf<String?>(null) }
    var retry by remember(ratingKey) { mutableIntStateOf(0) }
    val loaded by produceState<Result<MediaDetail>?>(null, session, ratingKey, reloadKey, retry) {
        value = null
        value = touchResult { api.media(session, ratingKey) }
    }
    val topSafeClearance = if (onBack != null) {
        WindowInsets.safeDrawing.asPaddingValues().calculateTopPadding() + 56.dp
    } else 0.dp
    val collapsed by remember(scroll) {
        derivedStateOf { scroll.firstVisibleItemIndex > 0 || scroll.firstVisibleItemScrollOffset > 140 }
    }

    Box(Modifier.fillMaxSize()) {
        when {
            loaded == null -> TouchDetailsSkeleton()
            loaded?.isFailure == true -> Column(
                Modifier.fillMaxSize().padding(top = topSafeClearance + 24.dp, start = 24.dp, end = 24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(loaded?.exceptionOrNull()?.message ?: "Unable to load this title.")
                Button(onClick = { retry++ }) { Text("Try Again") }
            }
            else -> {
                val media = loaded!!.getOrThrow()
                if (media.type in listOf("show", "season", "episode")) {
                    val showKey = when (media.type) {
                        "season" -> media.parentRatingKey
                        "episode" -> media.grandparentRatingKey
                        else -> media.ratingKey
                    }
                    var seriesRetry by remember { mutableIntStateOf(0) }
                    val seriesResult by key(session, showKey, reloadKey, seriesRetry) {
                        produceState<Result<List<MediaSummary>>?>(null) {
                            value = touchResult { showKey?.let { orderSeasons(api.allChildren(session, it)) }.orEmpty() }
                        }
                    }
                    val seasons = seriesResult?.getOrNull().orEmpty()
                    val onDeck = remember(home, showKey, media.type) {
                        if (media.type == "show" && showKey != null) {
                            touchContinueWatching(home?.rows.orEmpty()).firstOrNull { it.grandparentRatingKey == showKey }
                        } else null
                    }
                    val defaultSeason = when (media.type) {
                        "season" -> media.ratingKey
                        "episode" -> media.parentRatingKey
                        else -> onDeck?.parentRatingKey ?: seasons.firstOrNull {
                            it.seasonNumber != 0 && (it.leafCount ?: 1) > (it.viewedLeafCount ?: 0)
                        }?.ratingKey ?: seasons.firstOrNull()?.ratingKey
                    }
                    val season = selectedSeason ?: defaultSeason
                    var epRetry by remember(season) { mutableIntStateOf(0) }
                    val episodes by key(session, season, reloadKey, epRetry) {
                        produceState<Result<List<MediaSummary>>?>(null) {
                            if (season != null) value = touchResult {
                                touchSeasonDownloadEpisodes(api.allChildren(session, season))
                            }
                        }
                    }
                    val currentEpisodes = episodes?.getOrNull().orEmpty()
                    val showTitle = media.title.takeIf { media.type == "show" } ?: media.showTitle
                        ?: currentEpisodes.firstNotNullOfOrNull { it.showTitle }
                    val seasonTitle = seasons.firstOrNull { it.ratingKey == season }?.title
                        ?: media.title.takeIf { media.type == "season" && media.ratingKey == season }
                        ?: touchSeasonDownloadName(currentEpisodes.firstOrNull()?.seasonNumber)
                    val offlineSeason = if (season != null && showTitle != null) OfflineSeason(season, showTitle, seasonTitle) else null
                    val currentEpisode = when {
                        media.type == "episode" && selectedSeason == null -> media.toSummary()
                        onDeck != null && onDeck.parentRatingKey == season ->
                            currentEpisodes.firstOrNull { it.ratingKey == onDeck.ratingKey } ?: onDeck
                        else -> touchNextEpisode(currentEpisodes)
                    }
                    TouchDetailsContent(
                        api = api,
                        session = session,
                        imageLoader = imageLoader,
                        media = media,
                        episode = currentEpisode,
                        roomsEnabled = roomsEnabled,
                        roomBusy = roomBusy,
                        roomError = roomError,
                        onOpen = onOpen,
                        onPlay = onPlay,
                        onCreateRoom = onCreateRoom,
                        onTrailer = onTrailer,
                        scroll = scroll,
                        seasons = seasons,
                        selectedSeason = season,
                        onSeason = { selectedSeason = it },
                        episodes = currentEpisodes,
                        offlineSeason = offlineSeason,
                        loadingEpisodes = seriesResult == null || (episodes == null && season != null),
                        episodesError = seriesResult?.exceptionOrNull() ?: episodes?.exceptionOrNull(),
                        onRetryEpisodes = { if (seriesResult?.isFailure == true) seriesRetry++ else epRetry++ },
                        titleClearance = topSafeClearance,
                        compact = compact,
                        onWatchedChanged = onWatchedChanged,
                        downloadsByKey = downloadsByKey,
                        onStartDownload = onStartDownload,
                        onStartSeasonDownload = onStartSeasonDownload,
                        onViewDownloads = onViewDownloads,
                        hideUnwatchedSpoilers = hideUnwatchedSpoilers,
                        onMessage = onMessage,
                    )
                } else {
                    TouchDetailsContent(
                        api = api,
                        session = session,
                        imageLoader = imageLoader,
                        media = media,
                        episode = null,
                        roomsEnabled = roomsEnabled,
                        roomBusy = roomBusy,
                        roomError = roomError,
                        onOpen = onOpen,
                        onPlay = onPlay,
                        onCreateRoom = onCreateRoom,
                        onTrailer = onTrailer,
                        scroll = scroll,
                        titleClearance = topSafeClearance,
                        compact = compact,
                        onWatchedChanged = onWatchedChanged,
                        downloadsByKey = downloadsByKey,
                        onStartDownload = onStartDownload,
                        onStartSeasonDownload = onStartSeasonDownload,
                        onViewDownloads = onViewDownloads,
                        hideUnwatchedSpoilers = hideUnwatchedSpoilers,
                        onMessage = onMessage,
                    )
                }
            }
        }

        if (onBack != null) {
            TouchCollapsingDetailsBar(
                title = loaded?.getOrNull()?.title.orEmpty(),
                collapsed = collapsed,
                onBack = onBack,
                castAction = castAction,
                modifier = Modifier.align(Alignment.TopCenter),
            )
        }
    }
}

@Composable
private fun TouchCollapsingDetailsBar(
    title: String,
    collapsed: Boolean,
    onBack: () -> Unit,
    castAction: (@Composable () -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val barAlpha by animateFloatAsState(if (collapsed) 0.94f else 0f, tween(200), label = "Details Bar Scrim")
    val titleAlpha by animateFloatAsState(if (collapsed) 1f else 0f, tween(200), label = "Details Bar Title")
    val pillAlpha = (1f - barAlpha).coerceIn(0f, 1f) * 0.62f

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = barAlpha))
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier.clip(CircleShape).background(Color.Black.copy(alpha = pillAlpha)),
            ) {
                IconButton(onClick = onBack) {
                    Icon(painterResource(R.drawable.symbol_back), "Back", tint = Color.White)
                }
            }
            Text(
                text = title,
                modifier = Modifier.weight(1f).graphicsLayer { alpha = titleAlpha },
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (castAction != null) {
                Box(
                    modifier = Modifier.clip(CircleShape).background(Color.Black.copy(alpha = pillAlpha)),
                ) {
                    castAction()
                }
            }
        }
        if (barAlpha > 0.05f) {
            HorizontalDivider(
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f * barAlpha),
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TouchDetailsContent(
    api: WatchtowerApi,
    session: SessionSnapshot,
    imageLoader: ImageLoader,
    media: MediaDetail,
    episode: MediaSummary?,
    roomsEnabled: Boolean,
    roomBusy: Boolean,
    roomError: String?,
    onOpen: (String) -> Unit,
    onPlay: (PlayerRoute) -> Unit,
    onCreateRoom: (MediaDetail) -> Unit,
    onTrailer: (String, String) -> Unit,
    scroll: androidx.compose.foundation.lazy.LazyListState,
    seasons: List<MediaSummary> = emptyList(),
    selectedSeason: String? = null,
    onSeason: (String) -> Unit = {},
    episodes: List<MediaSummary> = emptyList(),
    offlineSeason: OfflineSeason? = null,
    loadingEpisodes: Boolean = false,
    episodesError: Throwable? = null,
    onRetryEpisodes: () -> Unit = {},
    titleClearance: Dp = 0.dp,
    compact: Boolean = false,
    onWatchedChanged: () -> Unit = {},
    downloadsByKey: Map<String, OfflineDownload> = emptyMap(),
    onStartDownload: (OfflineTitle, String?, String) -> Unit = { _, _, _ -> },
    onStartSeasonDownload: (List<OfflineTitle>, String) -> Unit = { _, _ -> },
    onViewDownloads: () -> Unit = {},
    hideUnwatchedSpoilers: Boolean = false,
    onMessage: (String) -> Unit = {},
) {
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val mediaKey = media.ratingKey
    val canWatchlist = mediaKey != null && media.type in setOf("movie", "show")
    var watchlist by remember(media) { mutableStateOf(media.onWatchlist) }
    var watchlistFailed by remember(media) { mutableStateOf(false) }
    var watchlistRetry by remember(media) { mutableIntStateOf(0) }
    LaunchedEffect(session, media, watchlistRetry) {
        if (canWatchlist && watchlist == null) {
            watchlistFailed = false
            touchResult { api.watchlistStatus(session, mediaKey) }
                .onSuccess { watchlist = it.onWatchlist }
                .onFailure { watchlistFailed = true }
        }
    }
    var watched by remember(media) { mutableStateOf(media.viewCount > 0) }
    var watchedChanged by remember(media) { mutableStateOf(false) }
    var rating by remember(media) { mutableStateOf(media.userRating) }
    var draftRating by remember(media) { mutableStateOf<Float?>(null) }
    var person by remember(media) { mutableStateOf<Person?>(null) }
    var chooseList by remember(media) { mutableStateOf(false) }
    var showMoreSheet by remember(media) { mutableStateOf(false) }
    var showVersionSheet by remember(media) { mutableStateOf(false) }
    var saving by remember(media) { mutableStateOf(false) }

    fun update(error: String, mutate: suspend () -> String) {
        if (saving) return
        saving = true
        scope.launch {
            try {
                touchResult(mutate)
                    .onSuccess { onMessage(it) }
                    .onFailure { onMessage(error) }
            } finally {
                saving = false
            }
        }
    }

    val title = media.title
    val trailerKey = when (media.type) {
        "episode" -> media.grandparentRatingKey
        "season" -> media.parentRatingKey
        else -> media.ratingKey
    }
    val trailer = rememberTouchTrailer(api, session, trailerKey)
    val metadata = listOfNotNull(
        media.year?.toString(),
        media.showTitle?.takeIf { media.type == "episode" || media.type == "season" },
        episodeNumber(media.toSummary())?.takeIf { media.type == "episode" },
        media.durationMs?.takeIf { media.playable && it > 0 }?.let(::formatDurationShort),
        media.contentRating,
        media.genres.take(2).joinToString(", ").ifBlank { null },
    ).joinToString(" · ").ifBlank { null }
    val target = episode ?: media.toSummary().takeIf { media.playable }
    val targetKey = target?.ratingKey
    val resumable = target?.hasPlaybackProgress == true && !(watchedChanged && targetKey == mediaKey)
    val label = when {
        resumable -> "Resume"
        media.type == "episode" || episode == null -> "Play"
        episode.viewCount > 0 -> "Play Again"
        (episode.episodeNumber ?: 1) == 1 && (episode.seasonNumber ?: 1) == 1 -> "Play First Episode"
        else -> "Play Next Episode"
    }
    var episodeBusy by remember(targetKey) { mutableStateOf(false) }
    var episodeError by remember(targetKey) { mutableStateOf<String?>(null) }
    val canDownloadTitle = mediaKey != null && media.playable && (media.type == "movie" || media.type == "episode")
    val hasMoreOptions = (mediaKey != null && media.playable) ||
        trailer != null ||
        (mediaKey != null && media.type in setOf("movie", "show", "episode")) ||
        (media.playable && mediaKey != null && media.versions.size > 1) ||
        watchlistFailed

    LazyColumn(
        state = scroll,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item("title") {
            TouchTitleBanner(
                title = title,
                metadata = metadata,
                artwork = media.backdropUrl ?: media.thumbUrl ?: media.posterUrl,
                imageLoader = imageLoader,
                titleClearance = titleClearance,
                compact = compact,
                bottomExtraPadding = 4.dp,
            ) {
                if (targetKey != null) {
                    Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TouchMangoPrimaryButton(
                            label = label,
                            onClick = { onPlay(PlayerRoute(targetKey)) },
                            playIcon = true,
                            modifier = Modifier.weight(1f),
                        )
                        if (resumable) TouchOutlineButton("Restart", onClick = {
                            onPlay(PlayerRoute(targetKey, startPositionMs = 0))
                        })
                    }
                }
            }
        }
        item("actions") {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val inWatchlist = watchlist
                if (inWatchlist != null) {
                    TouchDetailActionTile(
                        icon = if (inWatchlist) R.drawable.symbol_bookmark_filled else R.drawable.symbol_bookmark,
                        label = if (inWatchlist) "Saved" else "Watchlist",
                        contentDescription = if (inWatchlist) "Remove from Watchlist" else "Add to Watchlist",
                        active = inWatchlist,
                        enabled = !saving,
                        modifier = Modifier.weight(1f),
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            update("Unable to update your watchlist. Try again.") {
                                val request = WatchlistMutationRequest(ratingKey = mediaKey, plexGuid = null)
                                if (inWatchlist) api.removeFromWatchlist(session, request) else api.addToWatchlist(session, request)
                                watchlist = !inWatchlist
                                if (inWatchlist) "Removed from Watchlist." else "Added to Watchlist."
                            }
                        },
                    )
                }
                if (canDownloadTitle) {
                    TouchTitleDownloadAction(
                        media = media,
                        download = downloadsByKey[mediaKey],
                        onStart = { offlineTitle, version, quality ->
                            onStartDownload(offlineTitle, version, quality)
                            onMessage("Download started for “${offlineTitle.title}”.")
                        },
                        onPlay = { onPlay(PlayerRoute(it, offline = true)) },
                        onView = onViewDownloads,
                        modifier = Modifier.weight(1f),
                    )
                }
                if (targetKey != null && roomsEnabled) {
                    TouchDetailActionTile(
                        icon = R.drawable.symbol_group,
                        label = if (roomBusy || episodeBusy) "Creating…" else "Party",
                        enabled = !roomBusy && !episodeBusy,
                        modifier = Modifier.weight(1f),
                        onClick = {
                            episodeError = null
                            if (targetKey == media.ratingKey && media.playable) onCreateRoom(media)
                            else {
                                episodeBusy = true
                                scope.launch {
                                    touchResult { api.media(session, targetKey) }
                                        .onSuccess { chosen ->
                                            if (chosen.playable) onCreateRoom(chosen)
                                            else episodeError = "This episode is unavailable for playback."
                                        }
                                        .onFailure { episodeError = it.message ?: "Unable to open the episode." }
                                    episodeBusy = false
                                }
                            }
                        },
                    )
                }
                if (mediaKey != null && media.type != "season") {
                    TouchDetailActionTile(
                        icon = if (rating != null) R.drawable.symbol_star_filled else R.drawable.symbol_star,
                        label = rating?.let(::formatStarRating) ?: "Rate",
                        active = rating != null,
                        enabled = !saving,
                        modifier = Modifier.weight(1f),
                        onClick = {
                            draftRating = (rating?.div(2)?.toFloat() ?: 3f).coerceIn(0.5f, 5f)
                        },
                    )
                }
                if (hasMoreOptions) {
                    TouchDetailActionTile(
                        icon = R.drawable.symbol_more,
                        label = "More",
                        enabled = !saving,
                        modifier = Modifier.weight(1f),
                        onClick = { showMoreSheet = true },
                    )
                }
            }
        }
        val error = episodeError ?: roomError
        if (error != null) item("room-error") {
            Text(error, Modifier.padding(horizontal = 20.dp), color = MaterialTheme.colorScheme.error)
        }
        if (episode != null && episode.ratingKey != mediaKey) item("current-episode") {
            Text(
                listOfNotNull(episodeNumber(episode), episode.title).joinToString(" · "),
                Modifier.padding(horizontal = 20.dp),
                style = MaterialTheme.typography.titleMedium,
            )
        }
        media.summary?.takeIf(String::isNotBlank)?.let { summary ->
            item("synopsis") {
                val hidePlot = hideUnwatchedSpoilers && media.type == "episode" && !watched
                if (hidePlot) {
                    Text(
                        "Episode description hidden to avoid spoilers.",
                        Modifier.padding(horizontal = 20.dp),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    var expanded by rememberSaveable(summary) { mutableStateOf(false) }
                    var overflows by remember(summary) { mutableStateOf(false) }
                    Column(Modifier.then(if (compact) Modifier.widthIn(max = 620.dp) else Modifier).padding(horizontal = 20.dp)) {
                        Text(
                            summary,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = if (expanded) Int.MAX_VALUE else 4,
                            overflow = TextOverflow.Ellipsis,
                            onTextLayout = { if (!expanded) overflows = it.hasVisualOverflow },
                        )
                        if (expanded || overflows) TextButton(
                            onClick = { expanded = !expanded },
                            contentPadding = PaddingValues(horizontal = 0.dp, vertical = 4.dp),
                        ) {
                            Text(if (expanded) "Show Less" else "Read More")
                        }
                    }
                }
            }
        }
        if (media.directors.isNotEmpty()) item("directors") {
            Text(
                "Directed by ${media.directors.joinToString(", ")}",
                Modifier.padding(horizontal = 20.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        media.versions.firstOrNull()?.let { version ->
            val badges = formatTechBadges(version)
            val selectedAudio = version.audioTracks.firstOrNull { it.selected } ?: version.audioTracks.firstOrNull()
            val selectedSubtitle = version.subtitleTracks.firstOrNull { it.selected }
            val trackSummary = listOfNotNull(
                selectedAudio?.language?.takeIf(String::isNotBlank)?.let { "Audio: $it" }
                    ?: selectedAudio?.title?.takeIf(String::isNotBlank)?.let { "Audio: $it" },
                selectedSubtitle?.language?.takeIf(String::isNotBlank)?.let { "Subtitles: $it" }
                    ?: selectedSubtitle?.title?.takeIf(String::isNotBlank)?.let { "Subtitles: $it" },
            ).joinToString(" · ").ifBlank { null }
            if (badges.isNotEmpty() || trackSummary != null) item("technical") {
                Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (badges.isNotEmpty()) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            badges.forEach { badge ->
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    modifier = Modifier.border(
                                        1.dp,
                                        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                                        RoundedCornerShape(8.dp),
                                    ),
                                ) {
                                    Text(
                                        badge,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                }
                            }
                        }
                    }
                    trackSummary?.let {
                        Text(
                            it,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
        if (seasons.isNotEmpty() || episodes.isNotEmpty() || loadingEpisodes || episodesError != null) {
            item("season") {
                Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    HorizontalDivider(Modifier.padding(bottom = 10.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text("Episodes", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, modifier = Modifier.semantics { heading() })
                        if (seasons.isNotEmpty()) TouchChoice(
                            label = seasons.firstOrNull { it.ratingKey == selectedSeason }?.title ?: "Choose Season",
                            options = seasons.mapNotNull { season -> season.ratingKey?.let { it to season.title } },
                            onSelect = onSeason,
                        )
                    }
                    if (!loadingEpisodes && episodesError == null && episodes.isNotEmpty() && offlineSeason != null) {
                        TouchSeasonDownloadAction(
                            season = offlineSeason,
                            episodes = episodes,
                            downloads = downloadsByKey,
                            onStart = { titles, quality ->
                                onStartSeasonDownload(titles, quality)
                                onMessage("Started downloading ${offlineSeason.title}.")
                            },
                            onView = onViewDownloads,
                        )
                    }
                }
            }
            when {
                loadingEpisodes -> item("episodes-loading") {
                    Text(
                        "Loading Episodes…",
                        Modifier.padding(horizontal = 20.dp),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                episodesError != null -> item("episodes-error") {
                    Column(Modifier.padding(horizontal = 20.dp)) {
                        Text(episodesError.message ?: "Unable to load episodes.", color = MaterialTheme.colorScheme.error)
                        TextButton(onClick = onRetryEpisodes) { Text("Try Again") }
                    }
                }
                episodes.isEmpty() -> item("episodes-empty") {
                    Text(
                        "This season has no episodes available.",
                        Modifier.padding(horizontal = 20.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                else -> items(episodes, key = { "ep:${requireNotNull(it.ratingKey)}" }) { entry ->
                    val entryKey = requireNotNull(entry.ratingKey)
                    val epDuration = entry.durationMs?.takeIf { it > 0 }
                    val epProgress = if (entry.hasPlaybackProgress && epDuration != null) {
                        ((entry.viewOffsetMs ?: 0L).toDouble() / epDuration).toFloat().coerceIn(0f, 1f)
                    } else null
                    val epWatched = entry.viewCount > 0
                    val epMeta = listOfNotNull(
                        episodeNumber(entry),
                        epDuration?.let(::formatDurationShort),
                    ).joinToString(" · ")

                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .clickable(role = Role.Button) { onOpen(entryKey) },
                    ) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .width(132.dp)
                                        .aspectRatio(16f / 9f)
                                        .clip(RoundedCornerShape(10.dp))
                                        .clickable(role = Role.Button, onClickLabel = "Play ${entry.title}") {
                                            onPlay(PlayerRoute(entryKey))
                                        },
                                ) {
                                    TouchArtwork(entry.thumbUrl ?: entry.backdropUrl, imageLoader, Modifier.fillMaxSize())
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.Center)
                                            .size(34.dp)
                                            .clip(CircleShape)
                                            .background(Color.Black.copy(alpha = 0.6f)),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(
                                            painterResource(R.drawable.symbol_play_filled),
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp),
                                            tint = Color.White,
                                        )
                                    }
                                    if (epWatched && epProgress == null) {
                                        Box(
                                            modifier = Modifier
                                                .align(Alignment.TopEnd)
                                                .padding(5.dp)
                                                .size(20.dp)
                                                .clip(CircleShape)
                                                .background(Color.Black.copy(alpha = 0.72f)),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Icon(
                                                painterResource(R.drawable.symbol_check),
                                                contentDescription = "Watched",
                                                modifier = Modifier.size(12.dp),
                                                tint = MaterialTheme.colorScheme.primary,
                                            )
                                        }
                                    }
                                    if (epProgress != null) {
                                        LinearProgressIndicator(
                                            progress = { epProgress },
                                            modifier = Modifier.fillMaxWidth().height(3.dp).align(Alignment.BottomCenter),
                                            color = MaterialTheme.colorScheme.primary,
                                            trackColor = Color.White.copy(alpha = 0.28f),
                                            gapSize = 0.dp,
                                            drawStopIndicator = {},
                                        )
                                    }
                                }
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Text(
                                        entry.title,
                                        style = MaterialTheme.typography.titleSmall,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    if (epMeta.isNotEmpty()) {
                                        Text(
                                            epMeta,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                                TouchEpisodeDownloadButton(
                                    episode = entry,
                                    season = offlineSeason,
                                    download = downloadsByKey[entryKey],
                                    onStart = { offlineTitle, ver, qual ->
                                        onStartDownload(offlineTitle, ver, qual)
                                        onMessage("Download started for “${offlineTitle.title}”.")
                                    },
                                    onPlay = { onPlay(PlayerRoute(it, offline = true)) },
                                    onView = onViewDownloads,
                                )
                            }
                            val epSummary = entry.summary?.takeIf(String::isNotBlank)
                            if (epSummary != null) {
                                Text(
                                    if (hideUnwatchedSpoilers && !epWatched) "Description hidden to avoid spoilers." else epSummary,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        }
        if (media.cast.isNotEmpty()) item("cast") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                ShelfHeading("Cast & Crew")
                LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    items(media.cast) { actor ->
                        Column(
                            modifier = Modifier
                                .width(92.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .then(
                                    if (actor.id != null && mediaKey != null) Modifier.clickable(role = Role.Button) { person = actor }
                                    else Modifier,
                                ),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            TouchAvatar(actor.name, actor.thumbUrl, imageLoader, Modifier.size(80.dp))
                            Text(
                                actor.name,
                                Modifier.padding(top = 7.dp),
                                style = MaterialTheme.typography.titleSmall,
                                textAlign = TextAlign.Center,
                                minLines = 2,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                actor.role.orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                                minLines = 1,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }

    if (showMoreSheet) {
        ModalBottomSheet(
            onDismissRequest = { showMoreSheet = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
            Text(
                "More Options",
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp).semantics { heading() },
                style = MaterialTheme.typography.titleLarge,
            )
            Column(Modifier.fillMaxWidth().padding(bottom = 24.dp)) {
                if (mediaKey != null && media.playable) {
                    ListItem(
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        leadingContent = { Icon(painterResource(R.drawable.symbol_check), null, Modifier.size(22.dp)) },
                        headlineContent = { Text(if (watched) "Mark as Unwatched" else "Mark as Watched") },
                        modifier = Modifier.clickable(enabled = !saving, role = Role.Button) {
                            showMoreSheet = false
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            val next = !watched
                            update("Unable to update watched status. Try again.") {
                                api.setWatched(session, mediaKey, next)
                                watched = next
                                watchedChanged = true
                                onWatchedChanged()
                                if (next) "Marked as watched." else "Marked as unwatched."
                            }
                        },
                    )
                }
                trailer?.let { trailerId ->
                    ListItem(
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        leadingContent = { Icon(painterResource(R.drawable.symbol_play_filled), null, Modifier.size(22.dp)) },
                        headlineContent = { Text("Watch Trailer") },
                        modifier = Modifier.clickable(role = Role.Button) {
                            showMoreSheet = false
                            onTrailer(title, trailerId)
                        },
                    )
                }
                if (mediaKey != null && media.type in setOf("movie", "show", "episode")) {
                    ListItem(
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        leadingContent = { Icon(painterResource(R.drawable.symbol_list), null, Modifier.size(22.dp)) },
                        headlineContent = { Text("Add to List") },
                        modifier = Modifier.clickable(enabled = !saving, role = Role.Button) {
                            showMoreSheet = false
                            chooseList = true
                        },
                    )
                }
                if (media.playable && mediaKey != null && media.versions.size > 1) {
                    ListItem(
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        leadingContent = { Icon(painterResource(R.drawable.symbol_movies), null, Modifier.size(22.dp)) },
                        headlineContent = { Text("Choose Version") },
                        supportingContent = { Text("${media.versions.size} versions available") },
                        modifier = Modifier.clickable(role = Role.Button) {
                            showMoreSheet = false
                            showVersionSheet = true
                        },
                    )
                }
                if (watchlistFailed) {
                    ListItem(
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        leadingContent = { Icon(painterResource(R.drawable.symbol_refresh), null, Modifier.size(22.dp)) },
                        headlineContent = { Text("Retry Watchlist") },
                        modifier = Modifier.clickable(role = Role.Button) {
                            showMoreSheet = false
                            watchlistRetry++
                        },
                    )
                }
            }
        }
    }

    if (showVersionSheet && mediaKey != null) {
        ModalBottomSheet(
            onDismissRequest = { showVersionSheet = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
            Text(
                "Choose Version",
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp).semantics { heading() },
                style = MaterialTheme.typography.titleLarge,
            )
            Column(Modifier.fillMaxWidth().padding(bottom = 24.dp)) {
                media.versions.forEach { version ->
                    val chips = formatTechBadges(version).joinToString(" · ").ifBlank { version.label }
                    ListItem(
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        headlineContent = { Text(chips) },
                        supportingContent = version.label.takeIf { it != chips }?.let { { Text(it) } },
                        leadingContent = { Icon(painterResource(R.drawable.symbol_play_filled), null, Modifier.size(20.dp)) },
                        modifier = Modifier.clickable(role = Role.Button) {
                            showVersionSheet = false
                            onPlay(PlayerRoute(mediaKey, mediaId = version.mediaId))
                        },
                    )
                }
            }
        }
    }

    if (mediaKey != null) {
        if (chooseList) TouchListChooser(
            api, session, mediaKey,
            onDismiss = { chooseList = false },
            onSaved = { name ->
                chooseList = false
                onMessage("Added to $name.")
            },
        )
        draftRating?.let { draft ->
            val displayStars = (draft * 2).roundToInt() / 2f
            fun saveRating(value: Double?) {
                draftRating = null
                update("Unable to save your rating. Try again.") {
                    api.setRating(session, mediaKey, value)
                    rating = value
                    if (value == null) "Rating removed." else "Rating saved."
                }
            }
            AlertDialog(
                onDismissRequest = { draftRating = null },
                title = { Text("Rate $title") },
                text = {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(
                            formatStarRating(draft * 2.0),
                            style = MaterialTheme.typography.headlineSmall,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Row(
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            for (star in 1..5) {
                                val fill = (displayStars - (star - 1)).coerceIn(0f, 1f)
                                IconButton(
                                    onClick = {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        draftRating = star.toFloat()
                                    },
                                ) {
                                    Box {
                                        Icon(
                                            painterResource(R.drawable.symbol_star),
                                            contentDescription = if (star == 1) "1 Star" else "$star Stars",
                                            modifier = Modifier.size(30.dp),
                                            tint = MaterialTheme.colorScheme.outline,
                                        )
                                        if (fill > 0f) {
                                            Icon(
                                                painterResource(R.drawable.symbol_star_filled),
                                                contentDescription = null,
                                                modifier = Modifier.matchParentSize().drawWithContent {
                                                    val rtl = layoutDirection == LayoutDirection.Rtl
                                                    clipRect(
                                                        left = if (rtl) size.width * (1f - fill) else 0f,
                                                        right = if (rtl) size.width else size.width * fill,
                                                    ) { this@drawWithContent.drawContent() }
                                                },
                                                tint = MaterialTheme.colorScheme.primary,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        Slider(
                            value = draft,
                            onValueChange = { draftRating = (it * 2).roundToInt() / 2f },
                            valueRange = 0.5f..5f,
                            steps = 8,
                            modifier = Modifier.semantics { contentDescription = "Rating in Half-Star Increments" },
                        )
                        if (rating != null) TextButton(onClick = { saveRating(null) }) { Text("Remove Rating") }
                    }
                },
                confirmButton = { Button(onClick = { saveRating(draft * 2.0) }) { Text("Save Rating") } },
                dismissButton = { TextButton(onClick = { draftRating = null }) { Text("Cancel") } },
            )
        }
        person?.let { actor ->
            TouchPerson(actor, mediaKey, api, session, imageLoader, onDismiss = { person = null }, onOpen = {
                person = null
                onOpen(it)
            })
        }
    }
}

@Composable
private fun TouchDetailActionTile(
    @DrawableRes icon: Int,
    label: String,
    contentDescription: String? = null,
    active: Boolean = false,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Column(
        modifier = modifier
            .defaultMinSize(minWidth = 48.dp, minHeight = 56.dp)
            .clip(RoundedCornerShape(12.dp))
            .semantics(mergeDescendants = true) {
                if (contentDescription != null) this.contentDescription = contentDescription
            }
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterVertically),
    ) {
        Icon(
            painterResource(icon),
            contentDescription = null,
            modifier = Modifier.size(22.dp),
            tint = when {
                !enabled -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
                active -> MaterialTheme.colorScheme.primary
                else -> MaterialTheme.colorScheme.onSurface
            },
        )
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = when {
                !enabled -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
                active -> MaterialTheme.colorScheme.primary
                else -> MaterialTheme.colorScheme.onSurfaceVariant
            },
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TouchListChooser(
    api: WatchtowerApi,
    session: SessionSnapshot,
    mediaKey: String,
    onDismiss: () -> Unit,
    onSaved: (String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var pending by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val sheet = rememberModalBottomSheetState(confirmValueChange = { next -> !pending || next != SheetValue.Hidden })
    ModalBottomSheet(
        onDismissRequest = { if (!pending) onDismiss() },
        sheetState = sheet,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Text("Add to List", Modifier.padding(horizontal = 20.dp, vertical = 8.dp), style = MaterialTheme.typography.headlineSmall)
        error?.let { Text(it, Modifier.padding(horizontal = 20.dp), color = MaterialTheme.colorScheme.error) }
        Box(Modifier.fillMaxWidth().heightIn(min = 120.dp, max = 440.dp)) {
            TouchLoad(session, load = { api.lists(session).items.filter { it.canContribute } }) { lists ->
                if (lists.isEmpty()) {
                    Text("Create a list from Library to save titles here.", Modifier.padding(20.dp))
                } else LazyColumn(contentPadding = PaddingValues(bottom = 20.dp)) {
                    items(lists, key = { it.listId }) { list ->
                        ListItem(
                            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                            headlineContent = { Text(list.title) },
                            modifier = Modifier.clickable(enabled = !pending, role = Role.Button) {
                                if (pending) return@clickable
                                pending = true
                                error = null
                                scope.launch {
                                    try {
                                        touchResult { api.addListItem(session, list.listId, AddListItemBody(ratingKey = mediaKey)) }
                                            .onSuccess { onSaved(list.title) }
                                            .onFailure { error = it.message ?: "Unable to add this title. Try again." }
                                    } finally {
                                        pending = false
                                    }
                                }
                            },
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TouchPerson(
    actor: Person,
    mediaKey: String,
    api: WatchtowerApi,
    session: SessionSnapshot,
    imageLoader: ImageLoader,
    onDismiss: () -> Unit,
    onOpen: (String) -> Unit,
) {
    val id = actor.id ?: return
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Row(
            Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            TouchAvatar(actor.name, actor.thumbUrl, imageLoader, Modifier.size(56.dp))
            Column {
                Text(actor.name, style = MaterialTheme.typography.headlineSmall)
                actor.role?.let {
                    Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        Box(Modifier.fillMaxWidth().heightIn(min = 160.dp, max = 520.dp)) {
            TouchLoad(session, mediaKey, id, load = { api.person(session, mediaKey, id) }) { profile ->
                LazyColumn(contentPadding = PaddingValues(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    val dept = profile.knownForDepartment?.takeIf { actor.role == null }
                    dept?.let {
                        item("role") { Text(it, Modifier.padding(horizontal = 20.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    }
                    profile.biography?.takeIf(String::isNotBlank)?.let {
                        item("biography") { Text(it, Modifier.padding(horizontal = 20.dp), style = MaterialTheme.typography.bodyMedium) }
                    }
                    val titles = profile.library.filter { it.ratingKey != null && it.ratingKey != mediaKey }
                    if (titles.isNotEmpty()) item("library") {
                        TouchShelf("In Your Library", titles, imageLoader, onOpen)
                    } else if (profile.biography.isNullOrBlank()) item("empty") {
                        Text("There’s no additional information available.", Modifier.padding(horizontal = 20.dp))
                    }
                }
            }
        }
    }
}
