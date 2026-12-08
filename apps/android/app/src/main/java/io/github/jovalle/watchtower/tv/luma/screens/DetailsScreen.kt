package io.github.jovalle.watchtower.tv.luma.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.tv.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.ImageLoader
import io.github.jovalle.watchtower.tv.R
import io.github.jovalle.watchtower.tv.api.AddListItemBody
import io.github.jovalle.watchtower.tv.api.CreateIssueBody
import io.github.jovalle.watchtower.tv.api.CreateRequestBody
import io.github.jovalle.watchtower.tv.api.ExternalId
import io.github.jovalle.watchtower.tv.api.MediaDetail
import io.github.jovalle.watchtower.tv.api.MediaExtras
import io.github.jovalle.watchtower.tv.api.MediaRatingsResponse
import io.github.jovalle.watchtower.tv.api.MediaSummary
import io.github.jovalle.watchtower.tv.api.Person
import io.github.jovalle.watchtower.tv.api.PersonProfile
import io.github.jovalle.watchtower.tv.api.PlaylistSummary
import io.github.jovalle.watchtower.tv.api.ProviderRating
import io.github.jovalle.watchtower.tv.api.RequestAvailability
import io.github.jovalle.watchtower.tv.api.SessionSnapshot
import io.github.jovalle.watchtower.tv.api.WatchlistMutationRequest
import io.github.jovalle.watchtower.tv.api.WatchtowerApi
import io.github.jovalle.watchtower.tv.api.WatchtowerListSummary
import io.github.jovalle.watchtower.tv.catalog.orderSeasons
import io.github.jovalle.watchtower.tv.luma.components.LumaCastCircle
import io.github.jovalle.watchtower.tv.luma.components.LumaCircleAction
import io.github.jovalle.watchtower.tv.luma.components.LumaClockPill
import io.github.jovalle.watchtower.tv.luma.components.LumaCodecPill
import io.github.jovalle.watchtower.tv.luma.components.LumaEpisodeCard
import io.github.jovalle.watchtower.tv.luma.components.LumaFloatingSheet
import io.github.jovalle.watchtower.tv.luma.components.LumaHeroBackdrop
import io.github.jovalle.watchtower.tv.luma.components.LumaHeroLogoOrTitle
import io.github.jovalle.watchtower.tv.luma.components.LumaMediaPoster
import io.github.jovalle.watchtower.tv.luma.components.LumaMinimalBringIntoViewSpec
import io.github.jovalle.watchtower.tv.luma.components.LumaPillButton
import io.github.jovalle.watchtower.tv.luma.components.LumaRatingBadge
import io.github.jovalle.watchtower.tv.luma.components.LumaSheetRow
import io.github.jovalle.watchtower.tv.luma.components.LumaSwitchRow
import io.github.jovalle.watchtower.tv.luma.components.LumaTopTabs
import io.github.jovalle.watchtower.tv.luma.components.LumaSpinner
import io.github.jovalle.watchtower.tv.luma.components.LumaDivider
import io.github.jovalle.watchtower.tv.luma.components.attachSheetFirstFocus
import io.github.jovalle.watchtower.tv.luma.theme.LumaAmbientCanvas
import io.github.jovalle.watchtower.tv.luma.theme.LumaColors
import io.github.jovalle.watchtower.tv.luma.theme.LumaDimens
import io.github.jovalle.watchtower.tv.luma.theme.LumaType
import io.github.jovalle.watchtower.tv.navigation.PlayerRoute
import io.github.jovalle.watchtower.tv.settings.LocalPlaybackPreferences
import io.github.jovalle.watchtower.tv.settings.QUALITY_OPTIONS
import io.github.jovalle.watchtower.tv.settings.SUBTITLES_OFF
import io.github.jovalle.watchtower.tv.settings.TitlePlaybackChoices
import java.util.Locale
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

private enum class DetailsSheet {
    MORE_ACTIONS,
    AUDIO_PICKER,
    SUBTITLE_PICKER,
    QUALITY_PICKER,
    RATE,
    FILE_INFO,
    MORE_WAYS,
    ADD_TO_LIST,
    ADD_TO_PLAYLIST,
    REPORT_ISSUE,
    REQUEST_OPTIONS,
    PERSON,
}

/**
 * Exact Plex 2026.23.0 Movie, Series, Episode & External Details Screen (`movie-details.png` + `details.png` parity).
 * - Full-bleed artwork wash + right-biased hero backdrop.
 * - Single horizontal plane for Circular Action Buttons (left) & Sleek Codec Pills (right), keeping Cast & Crew above the fold!
 * - Integrated classic Watch Together launch button, Watchtower Server Member Ratings, Seerr Requests & Issues, and Watchtower Lists.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LumaDetailsScreen(
    ratingKey: String?,
    externalFallback: MediaSummary?,
    serverName: String,
    serverMachineId: String,
    profileUserId: String,
    session: SessionSnapshot,
    api: WatchtowerApi,
    localPrefs: LocalPlaybackPreferences,
    imageLoader: ImageLoader?,
    roomsEnabled: Boolean,
    requestsEnabled: Boolean,
    hideUnwatchedSpoilers: Boolean,
    onPlay: (PlayerRoute) -> Unit,
    onStartWatchTogether: (ratingKey: String, title: String) -> Unit,
    onOpenMedia: (MediaSummary) -> Unit,
    onToast: (String) -> Unit,
    onOpenSidebar: () -> Unit,
    onBack: () -> Unit,
    upNext: MediaSummary? = null,
) {
    val scope = rememberCoroutineScope()
    val lookupKey = remember(ratingKey, externalFallback) { ratingKey ?: externalFallback?.ratingKey }

    var detail by remember(lookupKey) { mutableStateOf<MediaDetail?>(null) }
    var loading by remember(lookupKey) { mutableStateOf(lookupKey != null) }
    var error by remember(lookupKey) { mutableStateOf<String?>(null) }

    // Ratings (including Watchtower synced member ratings!), Extras, Watchlist, Availability
    var ratingsResp by remember(lookupKey) { mutableStateOf<MediaRatingsResponse?>(null) }
    var extras by remember(lookupKey) { mutableStateOf<MediaExtras?>(null) }
    var onWatchlist by remember(lookupKey) { mutableStateOf<Boolean?>(null) }
    var availability by remember(lookupKey, externalFallback) { mutableStateOf<RequestAvailability?>(null) }

    // Series Seasons + Episodes state
    var seasons by remember(lookupKey) { mutableStateOf<List<MediaSummary>>(emptyList()) }
    var selectedSeasonKey by remember(lookupKey) { mutableStateOf<String?>(null) }
    var episodes by remember(lookupKey) { mutableStateOf<List<MediaSummary>>(emptyList()) }
    var episodeFocusIndex by remember(lookupKey) { mutableIntStateOf(0) }
    var focusedEpisode by remember(lookupKey) { mutableStateOf<MediaSummary?>(null) }
    var activeEpisodeDetail by remember(lookupKey) { mutableStateOf<MediaDetail?>(null) }
    val episodeRow = rememberLazyListState()

    // Title-level track/quality overrides
    var titleChoices by remember(lookupKey) { mutableStateOf(TitlePlaybackChoices()) }
    var activeSheet by remember(lookupKey) { mutableStateOf<DetailsSheet?>(null) }
    var activeActionLabel by remember(lookupKey) { mutableStateOf<String?>(null) }

    // Lists / Playlists / Person sheets
    var watchtowerLists by remember { mutableStateOf<List<WatchtowerListSummary>>(emptyList()) }
    var plexPlaylists by remember { mutableStateOf<List<PlaylistSummary>>(emptyList()) }
    var selectedPerson by remember { mutableStateOf<Person?>(null) }
    var personProfile by remember { mutableStateOf<PersonProfile?>(null) }
    var requestIs4k by remember { mutableStateOf(false) }
    var selectedSeasonsForRequest by remember { mutableStateOf<Set<Int>>(emptySet()) }

    val primaryActionFocus = remember { FocusRequester() }

    // Load MediaDetail + ancillary metadata
    LaunchedEffect(lookupKey) {
        if (lookupKey == null) {
            loading = false
            return@LaunchedEffect
        }
        loading = true
        error = null
        val loaded = runCatching { api.media(session, lookupKey) }.getOrElse { err ->
            ensureActive()
            error = err.message ?: "Unable to load title details."
            loading = false
            return@LaunchedEffect
        }
        val showKey = when (loaded.type) {
            "show" -> loaded.ratingKey
            "episode" -> loaded.grandparentRatingKey
            else -> null
        }
        val showSeasons = showKey?.let { key ->
            runCatching { orderSeasons(api.allChildren(session, key).filter { it.type == "season" }) }.getOrDefault(emptyList())
        }.orEmpty()
        ensureActive()
        seasons = showSeasons
        selectedSeasonKey = when (loaded.type) {
            "episode" -> loaded.parentRatingKey
            "show" -> upNext?.parentRatingKey ?: showSeasons.firstOrNull {
                it.seasonNumber != 0 && (it.viewedLeafCount ?: 0) < (it.leafCount ?: 1)
            }?.ratingKey ?: showSeasons.firstOrNull()?.ratingKey
            else -> null
        }
        if (loaded.type == "episode") focusedEpisode = loaded.toSummary()
        onWatchlist = loaded.onWatchlist
        titleChoices = localPrefs.titleForPlayback(serverMachineId, profileUserId, loaded)
        detail = loaded
        loading = false
    }

    LaunchedEffect(lookupKey, selectedSeasonKey) {
        val key = selectedSeasonKey ?: return@LaunchedEffect
        val preferredEpisode = detail?.takeIf { it.type == "episode" && it.parentRatingKey == key }?.toSummary()
            ?: upNext?.takeIf { it.parentRatingKey == key }
        val items = runCatching { api.allChildren(session, key) }.getOrDefault(emptyList())
        ensureActive()
        val seasonEpisodes = (items + listOfNotNull(preferredEpisode))
            .filter { it.type == "episode" && it.ratingKey != null }
            .distinctBy { it.ratingKey }
            .sortedBy { it.episodeNumber ?: Int.MAX_VALUE }
        val selected = seasonEpisodes.firstOrNull { it.ratingKey == preferredEpisode?.ratingKey }
            ?: seasonEpisodes.firstOrNull { (it.viewOffsetMs ?: 0L) > 0L }
            ?: seasonEpisodes.firstOrNull { it.viewCount == 0 }
            ?: seasonEpisodes.firstOrNull()
        episodeFocusIndex = seasonEpisodes.indexOf(selected).coerceAtLeast(0)
        focusedEpisode = selected
        episodes = seasonEpisodes
    }

    // Fetch focused episode full streams/markers for codec pills
    LaunchedEffect(focusedEpisode?.ratingKey) {
        val epKey = focusedEpisode?.ratingKey
        val loaded = when (epKey) {
            null -> null
            detail?.ratingKey -> detail
            else -> runCatching { api.media(session, epKey) }.getOrNull()
        }
        ensureActive()
        activeEpisodeDetail = loaded
        if (loaded != null) titleChoices = localPrefs.titleForPlayback(serverMachineId, profileUserId, loaded)
    }

    // Fetch ratings (including member ratings), extras, watchlist, and Seerr availability in parallel
    LaunchedEffect(detail?.ratingKey, externalFallback?.external?.id) {
        val key = detail?.ratingKey
        if (key != null) {
            launch { runCatching { api.mediaRatings(session, key) }.onSuccess { ratingsResp = it } }
            launch {
                val region = Locale.getDefault().country.ifBlank { "US" }
                runCatching { api.mediaExtras(session, key, region) }.onSuccess { extras = it }
            }
            launch { runCatching { api.watchlistStatus(session, key) }.onSuccess { it.onWatchlist?.let { w -> onWatchlist = w } } }
        }
        val tmdbId = detail?.guids?.tmdb?.toIntOrNull() ?: externalFallback?.external?.id?.toIntOrNull()
        val mediaType = when (detail?.type ?: externalFallback?.type) {
            "show", "tv", "series" -> "tv"
            else -> "movie"
        }
        if (requestsEnabled && tmdbId != null) {
            launch {
                runCatching { api.requestAvailability(session, mediaType, tmdbId) }
                    .onSuccess { avail ->
                        availability = avail
                        selectedSeasonsForRequest = avail.seasons.filter { it.status == "unknown" }.map { it.number }.toSet()
                    }
            }
        }
    }

    BackHandler(enabled = activeSheet == null) {
        onBack()
    }

    val isSeriesView = detail?.type == "show" || detail?.type == "episode"
    val episodeKeyboardFocus = isSeriesView && LocalInputModeManager.current.inputMode == InputMode.Keyboard
    val episodeDetail = activeEpisodeDetail?.takeIf { it.ratingKey == focusedEpisode?.ratingKey }
    val playableTarget = if (isSeriesView) episodeDetail else detail
    val playableKey = if (isSeriesView) focusedEpisode?.ratingKey else playableTarget?.ratingKey ?: availability?.ratingKey
    val viewOffset = playableTarget?.viewOffsetMs ?: focusedEpisode?.viewOffsetMs ?: 0L
    val primaryVersion = playableTarget?.versions?.firstOrNull()

    val effectiveTitle = detail?.title ?: externalFallback?.title ?: ""
    val effectiveSummary = when {
        isSeriesView && focusedEpisode != null -> {
            val ep = focusedEpisode!!
            val unwatched = ep.viewCount == 0 && (ep.viewOffsetMs ?: 0L) == 0L
            if (hideUnwatchedSpoilers && unwatched) "Episode synopsis hidden in Spoiler-Free mode."
            else episodeDetail?.summary ?: ep.summary ?: detail?.summary
        }
        else -> detail?.summary ?: externalFallback?.summary
    }
    val effectiveBackdrop = when {
        isSeriesView -> detail?.backdropUrl ?: focusedEpisode?.backdropUrl ?: focusedEpisode?.thumbUrl
        else -> detail?.backdropUrl ?: externalFallback?.backdropUrl
    }
    val effectiveRatings = remember(ratingsResp, detail) {
        ratingsResp?.ratings?.takeIf { it.isNotEmpty() } ?: detail?.ratings.orEmpty()
    }
    val memberRatings = ratingsResp?.memberRatings.orEmpty()

    // Format exact Plex codec pills
    val videoCodecPill = remember(primaryVersion) {
        primaryVersion?.let { v ->
            val parts = buildList {
                v.videoResolution?.uppercase()?.let { add(if (it == "4K") "4K" else "${it}p") }
                when {
                    v.dolbyVisionProfile != null -> add("DoVi")
                    !v.hdr.isNullOrBlank() -> add(v.hdr.uppercase())
                }
                v.videoCodec?.uppercase()?.let { codec ->
                    val suffix = if (v.bitDepth == 10) "$codec Main 10" else codec
                    add("($suffix)")
                }
            }
            parts.joinToString(" ").ifBlank { v.label }
        }
    }
    val selectedAudio = remember(primaryVersion, titleChoices) {
        val tracks = primaryVersion?.audioTracks.orEmpty()
        tracks.firstOrNull { it.streamId == titleChoices.audio }
            ?: tracks.firstOrNull { it.selected }
            ?: tracks.firstOrNull()
    }
    val audioCodecPill = remember(selectedAudio) {
        selectedAudio?.let { a ->
            val codec = a.codec?.uppercase()?.takeIf { it.isNotBlank() }
            val ch = when (a.channels) {
                8 -> "7.1"
                6 -> "5.1"
                2 -> "Stereo"
                else -> null
            }
            val tech = listOfNotNull(codec, ch).joinToString(" ")
            val rawBase = a.language?.trim()?.takeIf { it.isNotBlank() } ?: a.title.trim()
            val isUnknown = rawBase.equals("unknown", ignoreCase = true) ||
                rawBase.startsWith("unknown (", ignoreCase = true)
            when {
                isUnknown && tech.isNotBlank() -> tech
                rawBase.isBlank() -> tech.ifBlank { "Audio" }
                tech.isBlank() -> rawBase
                rawBase.contains(tech, ignoreCase = true) -> rawBase
                codec != null && rawBase.contains("($codec", ignoreCase = true) -> rawBase
                else -> "$rawBase ($tech)"
            }
        }
    }
    val selectedSubtitle = remember(primaryVersion, titleChoices) {
        if (titleChoices.subtitles == SUBTITLES_OFF) null
        else {
            val tracks = primaryVersion?.subtitleTracks.orEmpty()
            tracks.firstOrNull { it.streamId == titleChoices.subtitles }
                ?: tracks.firstOrNull { it.selected }
        }
    }
    val subtitleCodecPill = remember(selectedSubtitle, titleChoices) {
        when {
            titleChoices.subtitles == SUBTITLES_OFF -> "Subtitles Off"
            selectedSubtitle != null -> {
                val rawBase = selectedSubtitle.language?.trim()?.takeIf { it.isNotBlank() } ?: selectedSubtitle.title.trim()
                val codec = selectedSubtitle.codec?.uppercase()?.takeIf { it.isNotBlank() }
                when {
                    codec == null -> rawBase
                    rawBase.equals("unknown", ignoreCase = true) || rawBase.startsWith("unknown (", ignoreCase = true) -> codec
                    rawBase.contains("($codec", ignoreCase = true) || rawBase.contains(codec, ignoreCase = true) -> rawBase
                    else -> "$rawBase ($codec)"
                }
            }
            primaryVersion?.subtitleTracks?.isNotEmpty() == true -> "Subtitles Off"
            else -> null
        }
    }

    fun launchPlayback(startPositionMs: Long? = null, key: String? = playableKey) {
        if (key == null) return
        val target = playableTarget?.takeIf { it.ratingKey == key }
        val choices = target?.let { titleChoices } ?: localPrefs.title(serverMachineId, profileUserId, key)
        val base = PlayerRoute(
            ratingKey = key,
            mediaId = target?.versions?.firstOrNull()?.mediaId,
            startPositionMs = startPositionMs,
        )
        val route = target?.let { choices.apply(base, it) } ?: base.copy(
            audioStreamId = choices.audio,
            subtitleStreamId = choices.subtitles?.takeUnless { it == SUBTITLES_OFF },
            subtitlesOff = choices.subtitles == SUBTITLES_OFF,
            quality = choices.quality,
        )
        onPlay(route)
    }

    LumaAmbientCanvas(colors = detail?.artworkColors ?: externalFallback?.artworkColors) {
        LumaHeroBackdrop(backdropUrl = effectiveBackdrop, imageLoader = imageLoader)

        if (loading && detail == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                LumaSpinner(color = LumaColors.Gold, strokeWidth = 2.5.dp)
            }
        } else if (error != null && detail == null && externalFallback == null) {
            Column(
                modifier = Modifier.align(Alignment.Center),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text("Unable to Load Title", style = LumaType.ScreenTitle)
                Text(error.orEmpty(), style = LumaType.Meta)
                LumaPillButton("Go Back", onClick = onBack, primary = true)
            }
        } else {
            val detailScroll = rememberScrollState()
            CompositionLocalProvider(LocalBringIntoViewSpec provides LumaMinimalBringIntoViewSpec) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .focusProperties { canFocus = activeSheet == null }
                    .verticalScroll(detailScroll)
                    .padding(bottom = 40.dp),
            ) {
                // Top band: Season switcher for series, or clean 40dp top breath for movies
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(if (seasons.isNotEmpty()) 54.dp else 40.dp)
                        .padding(start = LumaDimens.SafeStart, end = LumaDimens.SafeEnd),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Box(
                        modifier = Modifier.weight(1f),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        if (seasons.isNotEmpty()) {
                            LumaTopTabs(
                                tabs = seasons.map { it.title },
                                selectedIndex = seasons.indexOfFirst { it.ratingKey == selectedSeasonKey },
                                onSelect = { index ->
                                    val key = seasons[index].ratingKey
                                    if (key != selectedSeasonKey) {
                                        selectedSeasonKey = key
                                        episodes = emptyList()
                                        focusedEpisode = null
                                    }
                                },
                                onLeftEdge = onOpenSidebar,
                            )
                        }
                    }
                    LumaClockPill()
                }

                // Fixed-Height Hero Metadata Block (NEVER shifts vertically when switching episodes!)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = LumaDimens.SafeStart, end = LumaDimens.SafeEnd),
                ) {
                    Box(
                        modifier = Modifier.height(if (isSeriesView) 48.dp else 56.dp),
                        contentAlignment = Alignment.BottomStart,
                    ) {
                        LumaHeroLogoOrTitle(
                            title = if (detail?.type == "episode" && !detail?.showTitle.isNullOrBlank()) detail!!.showTitle!! else effectiveTitle,
                            clearLogoUrl = detail?.clearLogoUrl ?: externalFallback?.clearLogoUrl,
                            imageLoader = imageLoader,
                            maxHeight = if (isSeriesView) 46.dp else 54.dp,
                            maxWidth = 340.dp,
                        )
                    }
                    if (isSeriesView) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = focusedEpisode?.title.orEmpty(),
                            style = LumaType.HeroSubtitle,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.height(20.dp),
                        )
                    }
                    Spacer(Modifier.height(5.dp))

                    // Metadata line (`2025  2h 17m  Drama, Horror  [R]`)
                    Row(
                        modifier = Modifier.height(18.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (isSeriesView && focusedEpisode != null) {
                            val s = focusedEpisode!!.seasonNumber
                            val e = focusedEpisode!!.episodeNumber
                            if (s != null && e != null) Text("S$s E$e", style = LumaType.Meta)
                        }
                        (detail?.year ?: externalFallback?.year)?.let {
                            Text(it.toString(), style = LumaType.Meta)
                        }
                        (playableTarget?.durationMs ?: focusedEpisode?.durationMs ?: detail?.durationMs)?.takeIf { it > 0 }?.let {
                            Text(formatDurationShort(it), style = LumaType.Meta)
                        }
                        val genres = detail?.genres?.takeIf { it.isNotEmpty() } ?: externalFallback?.genres.orEmpty()
                        if (genres.isNotEmpty()) {
                            Text(genres.take(3).joinToString(", "), style = LumaType.Meta)
                        }
                        (detail?.contentRating ?: externalFallback?.contentRating)?.takeIf { it.isNotBlank() }?.let {
                            LumaRatingBadge(it)
                        }
                        detail?.editionTitle?.takeIf { it.isNotBlank() }?.let {
                            LumaRatingBadge(it)
                        }
                    }

                    // Ratings Strip (Fixed height so switching episodes never shifts rows below!)
                    Box(
                        modifier = Modifier.padding(top = 5.dp).height(18.dp),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        if (effectiveRatings.isNotEmpty() || detail?.userRating != null || memberRatings.isNotEmpty()) {
                            LumaRatingsStrip(
                                providerRatings = effectiveRatings,
                                userRating = detail?.userRating,
                                memberRatings = memberRatings,
                            )
                        }
                    }

                    // Fixed-Height 3-Line Synopsis (ZERO layout shift across episodes of varying description length!)
                    Box(
                        modifier = Modifier
                            .padding(top = 6.dp)
                            .widthIn(max = 460.dp)
                            .height(if (isSeriesView) 36.dp else 52.dp),
                        contentAlignment = Alignment.TopStart,
                    ) {
                        Text(
                            text = effectiveSummary.orEmpty(),
                            style = LumaType.Body.copy(color = LumaColors.TextPrimary.copy(alpha = 0.90f)),
                            maxLines = if (isSeriesView) 2 else 3,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }

                    // Director + Codec Pills on Series View (exact `details.png` placement above episodes)
                    Spacer(Modifier.height(4.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth().height(24.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        val directors = (playableTarget?.directors?.takeIf { it.isNotEmpty() } ?: detail?.directors.orEmpty())
                        Text(
                            text = if (directors.isNotEmpty()) "Directed by ${directors.take(2).joinToString(", ")}" else "",
                            style = LumaType.Meta.copy(color = LumaColors.TextSecondary),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (isSeriesView && primaryVersion != null) {
                            LumaCodecPillRow(
                                videoPill = videoCodecPill,
                                audioPill = audioCodecPill,
                                subtitlePill = subtitleCodecPill,
                                onVideoClick = { activeSheet = DetailsSheet.QUALITY_PICKER },
                                onAudioClick = { activeSheet = DetailsSheet.AUDIO_PICKER },
                                onSubtitleClick = { activeSheet = DetailsSheet.SUBTITLE_PICKER },
                            )
                        }
                    }
                }

                // Series 16:9 Episode Strip (generous vertical padding so focus ring never clips, Hero stays pinned at top!)
                if (isSeriesView) {
                    Spacer(Modifier.height(4.dp))
                    LazyRow(
                        state = episodeRow,
                        modifier = Modifier.height(LumaDimens.EpisodeHeight + 12.dp).focusProperties { canFocus = false },
                        contentPadding = PaddingValues(start = LumaDimens.SafeStart, end = LumaDimens.SafeEnd, top = 6.dp, bottom = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(LumaDimens.CardGap),
                    ) {
                        itemsIndexed(episodes, key = { idx, ep -> ep.ratingKey ?: "ep-$idx" }) { idx, ep ->
                            LumaEpisodeCard(
                                episode = ep,
                                imageLoader = imageLoader,
                                hideSpoiler = hideUnwatchedSpoilers,
                                onFocused = {
                                    focusedEpisode = ep
                                    episodeFocusIndex = idx
                                    if (detailScroll.value > 0) {
                                        scope.launch { detailScroll.animateScrollTo(0) }
                                    }
                                },
                                onClick = { launchPlayback(key = ep.ratingKey) },
                                modifier = Modifier
                                    .then(if (idx == episodeFocusIndex) Modifier.focusRequester(primaryActionFocus) else Modifier)
                                    .onPreviewKeyEvent { ev ->
                                        if (idx == 0 && ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionLeft) {
                                            onOpenSidebar()
                                            true
                                        } else {
                                            false
                                        }
                                    },
                            )
                        }
                    }
                }

                // Exact Plex Action Row (Circular buttons left, Codec Pills right for Movies!)
                Spacer(Modifier.height(if (isSeriesView) 8.dp else 12.dp))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = LumaDimens.SafeStart, end = LumaDimens.SafeEnd),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(LumaDimens.ActionGap),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            val canPlay = playableKey != null && (playableTarget?.playable ?: true)
                            val showRequest = !canPlay && requestsEnabled
                            val showWatchlist = detail?.ratingKey != null || detail?.guids?.plex != null
                            val showRate = detail?.ratingKey != null
                            val showWatched = playableKey != null
                            val firstActionId = when {
                                canPlay -> "play"
                                showRequest -> "request"
                                showWatchlist -> "watchlist"
                                showRate -> "rate"
                                showWatched -> "watched"
                                else -> "more"
                            }
                            fun firstActionModifier(id: String): Modifier = Modifier
                                .then(if (!isSeriesView && firstActionId == id) Modifier.focusRequester(primaryActionFocus) else Modifier)
                                .then(
                                    if (firstActionId == id) {
                                        Modifier.onPreviewKeyEvent { ev ->
                                            if (ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionLeft) {
                                                onOpenSidebar()
                                                true
                                            } else {
                                                false
                                            }
                                        }
                                    } else {
                                        Modifier
                                    },
                                )

                            if (canPlay) {
                                LumaCircleAction(
                                    iconRes = R.drawable.symbol_play_filled,
                                    contentDescription = if (viewOffset > 0L) "Resume" else "Play",
                                    modifier = firstActionModifier("play"),
                                    onFocusedChange = { if (it) activeActionLabel = if (viewOffset > 0L) "Resume" else "Play" },
                                    onClick = { launchPlayback(startPositionMs = null) },
                                )
                                if (viewOffset > 0L) {
                                    LumaCircleAction(
                                        iconRes = R.drawable.symbol_restart,
                                        contentDescription = "Play from Beginning",
                                        onFocusedChange = { if (it) activeActionLabel = "Play from Beginning" },
                                        onClick = { launchPlayback(startPositionMs = 0L) },
                                    )
                                }
                                if (roomsEnabled) {
                                    LumaCircleAction(
                                        iconRes = R.drawable.symbol_group,
                                        contentDescription = "Watch Together",
                                        onFocusedChange = { if (it) activeActionLabel = "Watch Together" },
                                        onClick = {
                                            playableKey?.let { key ->
                                                val label = playableTarget?.title ?: effectiveTitle
                                                onStartWatchTogether(key, label)
                                            }
                                        },
                                    )
                                }
                            } else if (showRequest) {
                                val availStatus = availability?.status
                                val requestLabel = when (availStatus) {
                                    "available" -> "Available"
                                    "pending", "processing" -> "Requested"
                                    else -> "Request"
                                }
                                LumaPillButton(
                                    label = requestLabel,
                                    iconRes = R.drawable.symbol_requests,
                                    primary = availStatus != "pending" && availStatus != "processing",
                                    modifier = firstActionModifier("request"),
                                    onClick = { activeSheet = DetailsSheet.REQUEST_OPTIONS },
                                )
                            }

                            // Watchlist toggle
                            if (showWatchlist) {
                                val inWatchlist = onWatchlist == true
                                val watchlistLabel = if (inWatchlist) "Remove from Watchlist" else "Add to Watchlist"
                                LumaCircleAction(
                                    iconRes = if (inWatchlist) R.drawable.symbol_bookmark_filled else R.drawable.symbol_bookmark,
                                    contentDescription = watchlistLabel,
                                    active = inWatchlist,
                                    modifier = firstActionModifier("watchlist"),
                                    onFocusedChange = { if (it) activeActionLabel = watchlistLabel },
                                    onClick = {
                                        val req = WatchlistMutationRequest(detail?.ratingKey, detail?.guids?.plex)
                                        scope.launch {
                                            val target = !inWatchlist
                                            runCatching {
                                                if (target) api.addToWatchlist(session, req) else api.removeFromWatchlist(session, req)
                                            }.onSuccess {
                                                onWatchlist = target
                                                onToast(if (target) "Added to watchlist" else "Removed from watchlist")
                                            }.onFailure {
                                                onToast("Couldn't update Watchlist.")
                                            }
                                        }
                                    },
                                )
                            }

                            // Rate (0.5 - 5.0 stars synced to Plex & Watchtower)
                            if (showRate) {
                                LumaCircleAction(
                                    iconRes = if (detail?.userRating != null) R.drawable.symbol_star_filled else R.drawable.symbol_star,
                                    contentDescription = "Rate",
                                    active = detail?.userRating != null,
                                    modifier = firstActionModifier("rate"),
                                    onFocusedChange = {
                                        if (it) {
                                            val stars = detail?.userRating?.let { r -> "${r / 2.0}★" }
                                            activeActionLabel = if (stars != null) "Rated $stars" else "Rate"
                                        }
                                    },
                                    onClick = { activeSheet = DetailsSheet.RATE },
                                )
                            }

                            // Mark Watched / Unwatched
                            if (showWatched) {
                                val watched = (playableTarget?.viewCount ?: focusedEpisode?.viewCount ?: 0) > 0
                                val watchedLabel = if (watched) "Mark as Unwatched" else "Mark as Watched"
                                LumaCircleAction(
                                    iconRes = R.drawable.symbol_check,
                                    contentDescription = watchedLabel,
                                    active = watched,
                                    modifier = firstActionModifier("watched"),
                                    onFocusedChange = { if (it) activeActionLabel = watchedLabel },
                                    onClick = {
                                        scope.launch {
                                            val target = !watched
                                            runCatching { api.setWatched(session, playableKey, target) }
                                                .onSuccess {
                                                    val newCount = if (target) 1 else 0
                                                    if (isSeriesView) {
                                                        activeEpisodeDetail = activeEpisodeDetail?.let { ep ->
                                                            if (ep.ratingKey == playableKey) ep.copy(viewCount = newCount, viewOffsetMs = if (target) null else ep.viewOffsetMs) else ep
                                                        }
                                                        focusedEpisode = focusedEpisode?.let { ep ->
                                                            if (ep.ratingKey == playableKey) ep.copy(viewCount = newCount, viewOffsetMs = if (target) null else ep.viewOffsetMs) else ep
                                                        }
                                                        episodes = episodes.map { ep ->
                                                            if (ep.ratingKey == playableKey) ep.copy(viewCount = newCount, viewOffsetMs = if (target) null else ep.viewOffsetMs) else ep
                                                        }
                                                        if (detail?.ratingKey == playableKey) {
                                                            detail = detail?.copy(viewCount = newCount)
                                                        }
                                                    } else {
                                                        detail = detail?.copy(viewCount = newCount)
                                                    }
                                                    onToast(if (target) "Marked as Watched" else "Marked as Unwatched")
                                                }
                                        }
                                    },
                                )
                            }

                            // More Actions (`⋮`)
                            LumaCircleAction(
                                iconRes = R.drawable.symbol_more,
                                contentDescription = "More Actions",
                                modifier = firstActionModifier("more"),
                                onFocusedChange = { if (it) activeActionLabel = "More Actions" },
                                onClick = { activeSheet = DetailsSheet.MORE_ACTIONS },
                            )
                        }

                        // Right-aligned Plex Codec Pills on Movies (exact `movie-details.png`!)
                        if (!isSeriesView && primaryVersion != null) {
                            LumaCodecPillRow(
                                videoPill = videoCodecPill,
                                audioPill = audioCodecPill,
                                subtitlePill = subtitleCodecPill,
                                onVideoClick = { activeSheet = DetailsSheet.QUALITY_PICKER },
                                onAudioClick = { activeSheet = DetailsSheet.AUDIO_PICKER },
                                onSubtitleClick = { activeSheet = DetailsSheet.SUBTITLE_PICKER },
                            )
                        }
                    }

                    Text(
                        text = activeActionLabel.orEmpty(),
                        style = LumaType.Micro.copy(color = LumaColors.TextSecondary),
                        modifier = Modifier.padding(top = 4.dp).height(13.dp),
                    )
                }

                // Cast & Crew — Completely Visible Above the Fold! (`movie-details.png` parity)
                val cast = detail?.cast.orEmpty()
                if (cast.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "Cast & Crew",
                        style = LumaType.ShelfTitle,
                        modifier = Modifier.padding(start = LumaDimens.SafeStart, bottom = 6.dp),
                    )
                    LazyRow(
                        modifier = Modifier.focusProperties { canFocus = false },
                        contentPadding = PaddingValues(start = LumaDimens.SafeStart, end = LumaDimens.SafeEnd, top = 6.dp, bottom = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(LumaDimens.CardGap),
                    ) {
                        itemsIndexed(cast.take(24), key = { idx, p -> "${p.id ?: p.name}-$idx" }) { idx, person ->
                            LumaCastCircle(
                                person = person,
                                imageLoader = imageLoader,
                                onClick = {
                                    selectedPerson = person
                                    personProfile = null
                                    activeSheet = DetailsSheet.PERSON
                                    val mediaKey = detail?.ratingKey
                                    val pid = person.id
                                    if (mediaKey != null && pid != null) {
                                        scope.launch {
                                            runCatching { api.person(session, mediaKey, pid) }
                                                .onSuccess { personProfile = it }
                                        }
                                    }
                                },
                                modifier = Modifier.onPreviewKeyEvent { ev ->
                                    if (idx == 0 && ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionLeft) {
                                        onOpenSidebar()
                                        true
                                    } else {
                                        false
                                    }
                                },
                            )
                        }
                    }
                }
            }
            }

            // Ensure top stays pinned at y = 0 when first opening Details (never center-scroll Episode off hero!)
            LaunchedEffect(lookupKey, episodes, episodeKeyboardFocus) {
                if (isSeriesView && (!episodeKeyboardFocus || episodes.isEmpty() || activeSheet != null)) return@LaunchedEffect
                detailScroll.scrollTo(0)
                if (episodes.isNotEmpty()) episodeRow.scrollToItem(episodeFocusIndex)
                runCatching { primaryActionFocus.requestFocus() }
            }
        }

        // --- Floating Right Sheets (Pure Black Plex Style — Back key dismisses, ZERO back buttons!) ---
        when (activeSheet) {
            DetailsSheet.MORE_ACTIONS -> {
                LumaFloatingSheet(
                    title = "More Actions",
                    onDismiss = { activeSheet = null },
                ) {
                    Column(
                        modifier = Modifier.verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        if (primaryVersion != null) {
                            LumaSheetRow(
                                label = "Audio Stream",
                                trailing = audioCodecPill,
                                iconRes = R.drawable.symbol_audio,
                                onClick = { activeSheet = DetailsSheet.AUDIO_PICKER },
                            )
                            LumaSheetRow(
                                label = "Subtitles",
                                trailing = subtitleCodecPill,
                                iconRes = R.drawable.symbol_subtitles,
                                onClick = { activeSheet = DetailsSheet.SUBTITLE_PICKER },
                            )
                            val qualityLabel = QUALITY_OPTIONS
                                .firstOrNull { it.value == (titleChoices.quality ?: "original") }
                                ?.let { stringResource(it.label).substringBefore(" (").trim() }
                                ?: "Original"
                            LumaSheetRow(
                                label = "Quality",
                                trailing = qualityLabel,
                                iconRes = R.drawable.symbol_settings,
                                onClick = { activeSheet = DetailsSheet.QUALITY_PICKER },
                            )
                        }
                        if (roomsEnabled && playableKey != null) {
                            LumaSheetRow(
                                label = "Watch Together",
                                iconRes = R.drawable.symbol_group,
                                onClick = {
                                    activeSheet = null
                                    onStartWatchTogether(playableKey, playableTarget?.title ?: effectiveTitle)
                                },
                            )
                        }
                        LumaSheetRow(
                            label = "Add to Watchtower List",
                            iconRes = R.drawable.symbol_list,
                            onClick = {
                                activeSheet = DetailsSheet.ADD_TO_LIST
                                scope.launch { runCatching { api.lists(session) }.onSuccess { watchtowerLists = it.items } }
                            },
                        )
                        if (detail?.ratingKey != null) {
                            LumaSheetRow(
                                label = "Add to Playlist",
                                iconRes = R.drawable.symbol_plus,
                                onClick = {
                                    activeSheet = DetailsSheet.ADD_TO_PLAYLIST
                                    scope.launch { runCatching { api.playlists(session) }.onSuccess { plexPlaylists = it.items } }
                                },
                            )
                        }
                        if (primaryVersion != null) {
                            LumaSheetRow(
                                label = "File Info",
                                iconRes = R.drawable.symbol_info,
                                onClick = { activeSheet = DetailsSheet.FILE_INFO },
                            )
                        }
                        if (extras != null) {
                            LumaSheetRow(
                                label = "More Ways to Watch",
                                iconRes = R.drawable.symbol_grid,
                                onClick = { activeSheet = DetailsSheet.MORE_WAYS },
                            )
                        }
                        if (requestsEnabled && (detail?.guids?.tmdb != null || externalFallback?.external?.id != null)) {
                            LumaSheetRow(
                                label = "Request Options",
                                iconRes = R.drawable.symbol_requests,
                                onClick = { activeSheet = DetailsSheet.REQUEST_OPTIONS },
                            )
                            LumaSheetRow(
                                label = "Report Issue",
                                iconRes = R.drawable.symbol_issues,
                                onClick = { activeSheet = DetailsSheet.REPORT_ISSUE },
                            )
                        }
                    }
                }
            }

            DetailsSheet.AUDIO_PICKER -> {
                val tracks = primaryVersion?.audioTracks.orEmpty()
                LumaFloatingSheet(title = "Audio Stream", onDismiss = { activeSheet = null }) {
                    Column(
                        modifier = Modifier.verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        tracks.forEach { track ->
                            val isSelected = selectedAudio?.streamId == track.streamId
                            val chLabel = when (track.channels) {
                                8 -> "7.1"
                                6 -> "5.1"
                                2 -> "Stereo"
                                else -> track.channels?.let { "${it}ch" }
                            }
                            LumaSheetRow(
                                label = track.language ?: track.title,
                                subtitle = track.description?.takeIf { it.isNotBlank() && it != track.title && it != track.language },
                                trailing = listOfNotNull(track.codec?.uppercase(), chLabel).joinToString(" ").ifBlank { null },
                                checked = isSelected,
                                onClick = {
                                    val updated = titleChoices.copy(audio = track.streamId)
                                    titleChoices = updated
                                    playableKey?.let { localPrefs.setTitle(serverMachineId, profileUserId, it, updated) }
                                    activeSheet = null
                                },
                            )
                        }
                    }
                }
            }

            DetailsSheet.SUBTITLE_PICKER -> {
                val tracks = primaryVersion?.subtitleTracks.orEmpty()
                LumaFloatingSheet(title = "Subtitles", onDismiss = { activeSheet = null }) {
                    Column(
                        modifier = Modifier.verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        LumaSheetRow(
                            label = "None (Off)",
                            checked = selectedSubtitle == null,
                            onClick = {
                                val updated = titleChoices.copy(subtitles = SUBTITLES_OFF)
                                titleChoices = updated
                                playableKey?.let { localPrefs.setTitle(serverMachineId, profileUserId, it, updated) }
                                activeSheet = null
                            },
                        )
                        tracks.forEach { track ->
                            val isSelected = selectedSubtitle?.streamId == track.streamId
                            LumaSheetRow(
                                label = track.language ?: track.title,
                                trailing = track.codec?.uppercase(),
                                badges = listOfNotNull(
                                    if (track.forced) "Forced" else null,
                                    if (track.hearingImpaired) "SDH" else null,
                                ),
                                checked = isSelected,
                                onClick = {
                                    val updated = titleChoices.copy(subtitles = track.streamId)
                                    titleChoices = updated
                                    playableKey?.let { localPrefs.setTitle(serverMachineId, profileUserId, it, updated) }
                                    activeSheet = null
                                },
                            )
                        }
                    }
                }
            }

            DetailsSheet.QUALITY_PICKER -> {
                LumaFloatingSheet(title = "Playback Quality", onDismiss = { activeSheet = null }) {
                    Column(
                        modifier = Modifier.verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        QUALITY_OPTIONS.forEach { opt ->
                            val rawLabel = stringResource(opt.label)
                            val primaryLabel = rawLabel.substringBefore(" (").trim()
                            val bitrateLabel = rawLabel.substringAfter(" (", "").removeSuffix(")").takeIf { it.isNotBlank() }
                            val isSelected = (titleChoices.quality ?: "original") == opt.value
                            LumaSheetRow(
                                label = primaryLabel,
                                trailing = bitrateLabel,
                                checked = isSelected,
                                onClick = {
                                    val updated = titleChoices.copy(quality = opt.value)
                                    titleChoices = updated
                                    playableKey?.let { localPrefs.setTitle(serverMachineId, profileUserId, it, updated) }
                                    activeSheet = null
                                },
                            )
                        }
                    }
                }
            }

            DetailsSheet.RATE -> {
                LumaFloatingSheet(
                    title = "Rate $effectiveTitle",
                    subtitle = "Synced with your Plex account and visible to friends on $serverName.",
                    onDismiss = { activeSheet = null },
                ) {
                    val steps = listOf(10.0, 9.0, 8.0, 7.0, 6.0, 5.0, 4.0, 3.0, 2.0, 1.0)
                    Column(
                        modifier = Modifier.verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        steps.forEach { score10 ->
                            val stars = score10 / 2.0
                            val full = stars.toInt()
                            val half = (stars - full) >= 0.5
                            val glyphs = "★".repeat(full) + (if (half) "½" else "")
                            LumaSheetRow(
                                label = "$glyphs  (${"%.1f".format(stars)} / 5)",
                                checked = detail?.userRating == score10,
                                onClick = {
                                    val key = detail?.ratingKey ?: return@LumaSheetRow
                                    scope.launch {
                                        runCatching { api.setRating(session, key, score10) }
                                            .onSuccess {
                                                detail = detail?.copy(userRating = score10)
                                                onToast("Rated ${"%.1f".format(stars)}★")
                                                activeSheet = null
                                            }
                                    }
                                },
                            )
                        }
                        if (detail?.userRating != null) {
                            LumaSheetRow(
                                label = "Clear Rating",
                                onClick = {
                                    val key = detail?.ratingKey ?: return@LumaSheetRow
                                    scope.launch {
                                        runCatching { api.setRating(session, key, null) }
                                            .onSuccess {
                                                detail = detail?.copy(userRating = null)
                                                onToast("Rating cleared")
                                                activeSheet = null
                                            }
                                    }
                                },
                            )
                        }
                    }
                }
            }

            DetailsSheet.FILE_INFO -> {
                val v = primaryVersion
                LumaFloatingSheet(
                    title = "File Info",
                    subtitle = v?.label,
                    width = 340.dp,
                    onDismiss = { activeSheet = null },
                ) {
                    if (v != null) {
                        Column(
                            modifier = Modifier.verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            // Clean 3-column Plex File Info grid (`plex-file.png` parity!)
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                FileInfoStat("Server", serverName)
                                FileInfoStat("Resolution", v.videoResolution?.uppercase() ?: "—")
                                FileInfoStat("Duration", v.durationMs?.let(::formatDurationShort) ?: "—")
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                FileInfoStat("Bitrate", v.bitrateKbps?.let { "${it} kbps" } ?: "—")
                                FileInfoStat("Container", v.container?.uppercase() ?: "—")
                                FileInfoStat("Frame Rate", v.frameRate?.let { "${"%.2f".format(it)} fps" } ?: "—")
                            }
                            val sizeMb = v.parts.sumOf { it.sizeBytes ?: 0L }.takeIf { it > 0L }?.let { it / (1024 * 1024) }
                            if (sizeMb != null) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    FileInfoStat("Size", if (sizeMb > 1024) "${"%.2f".format(sizeMb / 1024.0)} GB" else "$sizeMb MB")
                                    FileInfoStat("Video", v.videoCodec?.uppercase() ?: "—")
                                    FileInfoStat("Audio", v.audioCodec?.uppercase() ?: "—")
                                }
                            }
                            LumaDivider(color = LumaColors.BorderHairline)
                            Text("Video Streams", style = LumaType.NavLabel.copy(fontWeight = FontWeight.Bold))
                            Text(videoCodecPill ?: v.label, style = LumaType.Meta)
                            if (v.audioTracks.isNotEmpty()) {
                                LumaDivider(color = LumaColors.BorderHairline)
                                Text("Audio Streams", style = LumaType.NavLabel.copy(fontWeight = FontWeight.Bold))
                                v.audioTracks.forEach { a ->
                                    Text(
                                        text = "${if (a.selected) "✓ " else ""}${a.language ?: a.title} (${a.codec?.uppercase() ?: "Audio"} ${a.channels ?: ""}ch)",
                                        style = LumaType.Meta.copy(color = if (a.selected) LumaColors.White else LumaColors.TextSecondary),
                                    )
                                }
                            }
                        }
                    }
                }
            }

            DetailsSheet.MORE_WAYS -> {
                val providers = extras?.providers.orEmpty()
                LumaFloatingSheet(
                    title = "More Ways to Watch",
                    subtitle = extras?.region?.let { "Streaming Availability ($it)" },
                    onDismiss = { activeSheet = null },
                ) {
                    Column(
                        modifier = Modifier.verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        if (playableKey != null) {
                            LumaSheetRow(
                                label = serverName,
                                subtitle = videoCodecPill ?: "Available on Watchtower",
                                iconRes = R.drawable.symbol_play_filled,
                                onClick = {
                                    activeSheet = null
                                    launchPlayback()
                                },
                            )
                        }
                        if (providers.isEmpty()) {
                            Text(
                                text = "No external streaming offers found for your region.",
                                style = LumaType.Meta,
                                modifier = Modifier.padding(top = 8.dp),
                            )
                        } else {
                            providers.forEach { prov ->
                                LumaSheetRow(
                                    label = prov.name,
                                    subtitle = prov.offer.replaceFirstChar { it.uppercase() },
                                    onClick = { activeSheet = null },
                                )
                            }
                        }
                    }
                }
            }

            DetailsSheet.ADD_TO_LIST -> {
                LumaFloatingSheet(
                    title = "Add to Watchtower List",
                    onDismiss = { activeSheet = null },
                ) {
                    if (watchtowerLists.isEmpty()) {
                        Text("No lists yet. Create one in My Lists.", style = LumaType.Meta)
                    } else {
                        Column(
                            modifier = Modifier.verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            watchtowerLists.filter { it.canContribute || it.canEdit }.forEach { list ->
                                LumaSheetRow(
                                    label = list.title,
                                    trailing = "${list.itemCount} ${if (list.itemCount == 1) "Item" else "Items"}",
                                    badges = listOf(list.visibility.replaceFirstChar { it.uppercase() }),
                                    iconRes = R.drawable.symbol_list,
                                    onClick = {
                                        scope.launch {
                                            val ext = detail?.external ?: externalFallback?.external ?: detail?.guids?.tmdb?.let {
                                                ExternalId("tmdb", it, if (detail?.type == "show") "tv" else "movie")
                                            }
                                            val body = AddListItemBody(
                                                ratingKey = detail?.ratingKey,
                                                external = ext,
                                                title = effectiveTitle,
                                                year = detail?.year ?: externalFallback?.year,
                                                posterUrl = detail?.posterUrl ?: externalFallback?.posterUrl,
                                            )
                                            runCatching { api.addListItem(session, list.listId, body) }
                                                .onSuccess {
                                                    onToast("Added to ${list.title}")
                                                    activeSheet = null
                                                }
                                                .onFailure { onToast("Couldn't add to ${list.title}") }
                                        }
                                    },
                                )
                            }
                        }
                    }
                }
            }

            DetailsSheet.ADD_TO_PLAYLIST -> {
                LumaFloatingSheet(title = "Add to Playlist", onDismiss = { activeSheet = null }) {
                    if (plexPlaylists.isEmpty()) {
                        Text("No playlists found.", style = LumaType.Meta)
                    } else {
                        Column(
                            modifier = Modifier.verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            plexPlaylists.filter { !it.smart }.forEach { pl ->
                                LumaSheetRow(
                                    label = pl.title,
                                    subtitle = "${pl.itemCount} ${if (pl.itemCount == 1) "Item" else "Items"}",
                                    iconRes = R.drawable.symbol_list,
                                    onClick = {
                                        val key = detail?.ratingKey ?: return@LumaSheetRow
                                        scope.launch {
                                            runCatching { api.addToPlaylist(session, pl.playlistId, key) }
                                                .onSuccess {
                                                    onToast("Added to ${pl.title}")
                                                    activeSheet = null
                                                }
                                        }
                                    },
                                )
                            }
                        }
                    }
                }
            }

            DetailsSheet.REPORT_ISSUE -> {
                val tmdbId = detail?.guids?.tmdb?.toIntOrNull() ?: externalFallback?.external?.id?.toIntOrNull()
                val mediaType = if ((detail?.type ?: externalFallback?.type) in setOf("show", "tv", "series")) "tv" else "movie"
                LumaFloatingSheet(
                    title = "Report Issue",
                    subtitle = "Select what's wrong with $effectiveTitle.",
                    onDismiss = { activeSheet = null },
                ) {
                    val presets = listOf(
                        Triple(1, "Video Problem", "Corrupted frames, freezing, or wrong video quality."),
                        Triple(2, "Audio Problem", "Missing audio, out-of-sync dialogue, or wrong language."),
                        Triple(3, "Subtitle Problem", "Missing subtitles, out of sync, or wrong language."),
                        Triple(4, "Wrong Title / Episode", "Mismatched file, missing episode, or bad metadata."),
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        presets.forEach { (issueType, title, desc) ->
                            LumaSheetRow(
                                label = title,
                                subtitle = desc,
                                iconRes = R.drawable.symbol_issues,
                                onClick = {
                                    if (tmdbId == null) {
                                        onToast("Missing TMDB ID for issue report")
                                        return@LumaSheetRow
                                    }
                                    scope.launch {
                                        runCatching { api.createIssue(session, CreateIssueBody(mediaType, tmdbId, issueType, "$title: $desc")) }
                                            .onSuccess {
                                                onToast("Issue Reported")
                                                activeSheet = null
                                            }
                                            .onFailure { onToast("Couldn't submit issue") }
                                    }
                                },
                            )
                        }
                    }
                }
            }

            DetailsSheet.REQUEST_OPTIONS -> {
                val tmdbId = detail?.guids?.tmdb?.toIntOrNull() ?: externalFallback?.external?.id?.toIntOrNull()
                val mediaType = if ((detail?.type ?: externalFallback?.type) in setOf("show", "tv", "series")) "tv" else "movie"
                val avail = availability
                LumaFloatingSheet(
                    title = "Request $effectiveTitle",
                    subtitle = avail?.status?.replaceFirstChar { it.uppercase() } ?: "Choose quality and seasons",
                    onDismiss = { activeSheet = null },
                ) {
                    Column(
                        modifier = Modifier.verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        LumaSwitchRow(
                            label = "Request in 4K UHD",
                            checked = requestIs4k,
                            onToggle = { requestIs4k = !requestIs4k },
                        )
                        if (mediaType == "tv" && avail != null && avail.seasons.isNotEmpty()) {
                            Text("Seasons", style = LumaType.Meta, modifier = Modifier.padding(top = 6.dp))
                            avail.seasons.forEach { s ->
                                val selected = s.number in selectedSeasonsForRequest
                                LumaSheetRow(
                                    label = "Season ${s.number}",
                                    trailing = s.status.takeUnless { it == "unknown" }?.replaceFirstChar { it.uppercase() },
                                    checked = selected,
                                    onClick = {
                                        selectedSeasonsForRequest = if (selected) {
                                            selectedSeasonsForRequest - s.number
                                        } else {
                                            selectedSeasonsForRequest + s.number
                                        }
                                    },
                                )
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        LumaPillButton(
                            label = if (requestIs4k) "Submit 4K Request" else "Submit Request",
                            primary = true,
                            onClick = {
                                if (tmdbId == null) return@LumaPillButton
                                scope.launch {
                                    val seasonList = if (mediaType == "tv" && selectedSeasonsForRequest.isNotEmpty()) {
                                        selectedSeasonsForRequest.sorted()
                                    } else {
                                        null
                                    }
                                    runCatching {
                                        api.createRequest(session, CreateRequestBody(mediaType, tmdbId, requestIs4k, seasonList))
                                    }.onSuccess { updated ->
                                        availability = updated
                                        onToast("Request submitted")
                                        activeSheet = null
                                    }.onFailure {
                                        onToast(it.message ?: "Request failed")
                                    }
                                }
                            },
                        )
                        avail?.requests?.firstOrNull { it.mine }?.let { mine ->
                            LumaSheetRow(
                                label = "Cancel My Request",
                                onClick = {
                                    scope.launch {
                                        runCatching { api.cancelRequest(session, mine.id) }
                                            .onSuccess {
                                                onToast("Request cancelled")
                                                activeSheet = null
                                            }
                                    }
                                },
                            )
                        }
                    }
                }
            }

            DetailsSheet.PERSON -> {
                val p = selectedPerson
                val prof = personProfile
                LumaFloatingSheet(
                    title = prof?.name ?: p?.name ?: "Person",
                    subtitle = prof?.knownForDepartment ?: p?.role,
                    width = 380.dp,
                    onDismiss = { activeSheet = null },
                ) {
                    Column(
                        modifier = Modifier.verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        if (prof == null) {
                            LumaSpinner(color = LumaColors.Gold, strokeWidth = 2.dp, modifier = Modifier.size(24.dp))
                        } else {
                            if (!prof.biography.isNullOrBlank()) {
                                Text(
                                    text = prof.biography,
                                    style = LumaType.Meta.copy(color = LumaColors.TextPrimary.copy(alpha = 0.88f), lineHeight = 16.sp),
                                    maxLines = 5,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            val credits = (prof.library + prof.knownFor).distinctBy { it.ratingKey ?: it.external?.id ?: it.title }
                            if (credits.isNotEmpty()) {
                                Text("Appearances", style = LumaType.NavLabel.copy(fontWeight = FontWeight.Bold))
                                LazyRow(
                                    modifier = Modifier.focusProperties { canFocus = false },
                                    contentPadding = PaddingValues(top = 6.dp, bottom = 6.dp, start = 4.dp, end = 4.dp),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    itemsIndexed(credits.take(12), key = { _, credit -> credit.ratingKey ?: credit.external?.id ?: credit.title }) { index, credit ->
                                        LumaMediaPoster(
                                            item = credit,
                                            imageLoader = imageLoader,
                                            modifier = if (index == 0) Modifier.attachSheetFirstFocus() else Modifier,
                                            showCaption = true,
                                            onClick = {
                                                activeSheet = null
                                                onOpenMedia(credit)
                                            },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            null -> Unit
        }
    }
}

@Composable
private fun LumaRatingsStrip(
    providerRatings: List<ProviderRating>,
    userRating: Double?,
    memberRatings: List<io.github.jovalle.watchtower.tv.api.MemberRating>,
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        providerRatings.take(4).forEach { r ->
            val src = r.source.lowercase()
            val iconRes = when {
                "imdb" in src -> R.drawable.provider_imdb
                "rotten" in src || src == "rt" || "tomato" in src -> R.drawable.provider_rottentomatoes
                "tmdb" in src -> R.drawable.provider_tmdb
                else -> null
            }
            val valueText = if (r.maxValue == 100) "${r.value.toInt()}%" else "${"%.1f".format(r.value)}"
            Row(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (iconRes != null) {
                    Image(
                        painter = painterResource(iconRes),
                        contentDescription = r.source,
                        modifier = Modifier.height(12.dp),
                    )
                }
                Text(valueText, style = LumaType.Meta.copy(color = LumaColors.TextPrimary))
            }
        }

        if (userRating != null) {
            val stars = (userRating / 2.0).coerceIn(0.0, 5.0)
            val full = stars.toInt()
            val glyphs = "★".repeat(full) + "☆".repeat((5 - full).coerceAtLeast(0))
            Text(glyphs, style = LumaType.Meta.copy(color = LumaColors.Gold))
        }

        // Watchtower Synced Server Member Ratings (inline Plex-style subtle pills!)
        memberRatings.take(2).forEach { m ->
            val stars = m.rating / 2.0
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(4.dp))
                    .background(Color(0x28E5A00D))
                    .border(0.75.dp, LumaColors.Gold.copy(alpha = 0.45f), RoundedCornerShape(4.dp))
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            ) {
                Text(
                    text = "${m.userTitle} ${"%.1f".format(stars)}★",
                    style = LumaType.Micro.copy(color = LumaColors.GoldBright, fontSize = 9.5.sp),
                )
            }
        }
    }
}

@Composable
private fun LumaCodecPillRow(
    videoPill: String?,
    audioPill: String?,
    subtitlePill: String?,
    onVideoClick: () -> Unit,
    onAudioClick: () -> Unit,
    onSubtitleClick: () -> Unit,
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        videoPill?.let { LumaCodecPill(text = it, onClick = onVideoClick) }
        audioPill?.let { LumaCodecPill(text = it, iconRes = R.drawable.symbol_audio, onClick = onAudioClick) }
        subtitlePill?.let { LumaCodecPill(text = it, iconRes = R.drawable.symbol_subtitles, onClick = onSubtitleClick) }
    }
}

@Composable
private fun FileInfoStat(label: String, value: String) {
    Column(modifier = Modifier.width(92.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, style = LumaType.Micro.copy(color = LumaColors.TextMuted))
        Text(value, style = LumaType.NavLabel.copy(fontWeight = FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
