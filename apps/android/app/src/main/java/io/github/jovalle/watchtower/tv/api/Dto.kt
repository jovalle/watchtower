package io.github.jovalle.watchtower.tv.api

import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable

// Wire DTOs for Watchtower native API v1. Source of truth: apps/web/app/lib/native/contract.ts and
// contracts/native/v1 fixtures. Positions/durations are milliseconds; IDs are server-scoped strings.

@Serializable
data class ErrorEnvelope(val error: ErrorBody)

@Serializable
data class ErrorBody(val code: String, val message: String, val retryable: Boolean, val requestId: String)

@Serializable
data class Page<T>(val items: List<T>, val nextCursor: String?, val totalCount: Int?)

@Serializable
data class Items<T>(val items: List<T>)

@Serializable
data class InstanceResponse(
    val apiVersion: Int,
    val product: String,
    val serverVersion: String,
    val configured: Boolean,
    val features: InstanceFeatures,
    val compatibility: Compatibility,
    val pairing: PairingInfo,
)

// Reserved compatibility field: this branch advertises rooms=false.
@Serializable
data class InstanceFeatures(val pairing: Boolean, val profiles: Boolean, val rooms: Boolean)

@Serializable
data class Compatibility(val minClientVersionCode: Int?, val upgradeMessage: String?)

@Serializable
data class PairingInfo(val verificationPath: String, val platforms: List<String> = listOf("android-tv"))

@Serializable
data class CreateDeviceAuthorizationRequest(
    val deviceName: String,
    val platform: String,
    val model: String?,
    val appVersion: String?,
)

@Serializable
data class DeviceAuthorizationResponse(
    val userCode: String,
    val verificationUri: String,
    val verificationUriComplete: String,
    val pollingSecret: String,
    val expiresInMs: Long,
    val intervalMs: Long,
)

@Serializable
data class PollDeviceAuthorizationRequest(val pollingSecret: String)

/** status: pending | denied | expired | approved. Other fields are present only for their status. */
@Serializable
data class PollDeviceAuthorizationResponse(
    val status: String,
    val intervalMs: Long? = null,
    val expiresInMs: Long? = null,
    val session: DeviceSessionGrant? = null,
    val me: MeResponse? = null,
)

@Serializable
data class DeviceSessionGrant(
    val accessToken: String,
    val tokenType: String,
    val deviceSessionId: String,
    val expiresAtMs: Long,
    val expiresInMs: Long,
    val identityVersion: Long,
)

@Serializable
data class ProfileSummary(
    val userId: String,
    val title: String,
    val restricted: Boolean,
    val owner: Boolean,
    val protected: Boolean,
    @OptIn(ExperimentalSerializationApi::class)
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val thumbUrl: String? = null,
)

@Serializable
data class MeResponse(
    val deviceSessionId: String,
    val identityVersion: Long,
    val expiresAtMs: Long,
    val server: ServerInfo,
    val account: AccountInfo,
    val profile: ProfileSummary,
    val features: MeFeatures,
)

@Serializable
data class ServerInfo(
    val machineId: String,
    val name: String,
    @OptIn(ExperimentalSerializationApi::class)
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val version: String? = null,
    @OptIn(ExperimentalSerializationApi::class)
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val platform: String? = null,
    @OptIn(ExperimentalSerializationApi::class)
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val url: String? = null,
    @OptIn(ExperimentalSerializationApi::class)
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val connectionType: String? = null,
    @OptIn(ExperimentalSerializationApi::class)
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val latencyMs: Long? = null,
    @OptIn(ExperimentalSerializationApi::class)
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val watchtowerVersion: String? = null,
)

@Serializable
data class AccountInfo(val userId: String, val title: String)

// Reserved compatibility field: this branch advertises rooms=false.
@Serializable
data class MeFeatures(val profiles: Boolean, val requests: Boolean, val discovery: Boolean, val rooms: Boolean)

@Serializable
data class DeviceSummary(
    val deviceSessionId: String,
    val name: String,
    val platform: String,
    val model: String?,
    val appVersion: String?,
    val createdAtMs: Long,
    val lastSeenAtMs: Long?,
    val expiresAtMs: Long,
    val current: Boolean,
)

@Serializable
data class HomeProfile(
    val profileId: String,
    val title: String,
    val restricted: Boolean,
    val protected: Boolean,
    val admin: Boolean,
    val current: Boolean,
    @OptIn(ExperimentalSerializationApi::class)
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val thumbUrl: String? = null,
)

@Serializable
data class AvatarPreset(val id: String, val label: String, val src: String)

@Serializable
data class AvatarSettings(
    val avatarId: String?,
    val plexThumbUrl: String?,
    val presets: List<AvatarPreset>,
)

@Serializable
data class AvatarSelection(val avatarId: String?)

@Serializable
data class SwitchProfileRequest(val profileId: String, val pin: String?, val expectedIdentityVersion: Long)

@Serializable
data class ExternalId(val provider: String, val id: String, val type: String)

@Serializable
data class MediaSummary(
    val ratingKey: String?,
    val type: String,
    val title: String,
    val year: Int?,
    val posterUrl: String?,
    val backdropUrl: String?,
    val thumbUrl: String?,
    val durationMs: Long?,
    val viewOffsetMs: Long?,
    val viewCount: Int,
    val leafCount: Int?,
    val viewedLeafCount: Int?,
    val contentRating: String?,
    val showTitle: String?,
    val seasonNumber: Int?,
    val episodeNumber: Int?,
    val parentRatingKey: String?,
    val grandparentRatingKey: String?,
    val external: ExternalId?,
    val summary: String? = null,
    val clearLogoUrl: String? = null,
    val artworkColors: ArtworkColors? = null,
    val genres: List<String> = emptyList(),
    val ratings: List<ProviderRating> = emptyList(),
)

@Serializable
data class HomeRow(val id: String, val kind: String, val title: String, val items: List<MediaSummary>)

@Serializable
data class HomeResponse(val hero: List<MediaSummary>, val rows: List<HomeRow>, val errors: List<String>)

@Serializable
data class LibraryRecommendationsResponse(val rows: List<HomeRow>)

@Serializable
data class LibrarySection(val sectionId: String, val type: String, val title: String)

@Serializable
data class LibraryFiltersResponse(val genres: List<String>, val years: List<Int>)

@Serializable
data class Marker(val type: String, val startMs: Long, val endMs: Long, val final: Boolean)

@Serializable
data class MediaChapter(
    val id: String,
    val index: Int,
    val title: String,
    val startMs: Long,
    val endMs: Long,
    val thumbUrl: String? = null,
)

@Serializable
data class AudioTrack(
    val streamId: String,
    val title: String,
    val language: String?,
    val languageCode: String?,
    val codec: String?,
    val channels: Int?,
    val default: Boolean,
    val selected: Boolean,
    val audioDescription: Boolean,
    val description: String? = null,
)

@Serializable
data class SubtitleTrack(
    val streamId: String,
    val title: String,
    val language: String?,
    val languageCode: String?,
    val codec: String?,
    /** text | styled | image | unknown */
    val format: String,
    val external: Boolean,
    val forced: Boolean,
    val hearingImpaired: Boolean,
    val default: Boolean,
    val selected: Boolean,
)

@Serializable
data class MediaPart(
    val partId: String,
    val index: Int,
    val durationMs: Long?,
    val container: String?,
    val sizeBytes: Long?,
)

@Serializable
data class MediaVersion(
    val mediaId: String,
    val label: String,
    val container: String?,
    val videoCodec: String?,
    val videoProfile: String?,
    val videoResolution: String?,
    val width: Int?,
    val height: Int?,
    val frameRate: Double?,
    val bitDepth: Int?,
    val hdr: String?,
    val bitrateKbps: Int?,
    val audioCodec: String?,
    val audioChannels: Int?,
    val durationMs: Long?,
    val parts: List<MediaPart>,
    val audioTracks: List<AudioTrack>,
    val subtitleTracks: List<SubtitleTrack>,
    val aspectRatio: Double? = null,
    val dolbyVisionProfile: Int? = null,
)

@Serializable
data class Person(val name: String, val role: String?, val thumbUrl: String?, val id: String? = null)

@Serializable
data class ProviderRating(val source: String, val kind: String, val value: Double, val maxValue: Int)

@Serializable
data class ViewingProvider(val id: Int, val name: String, val offer: String)

@Serializable
data class MediaExtras(val trailerId: String?, val providers: List<ViewingProvider>, val providersUnavailable: Boolean, val region: String)

@Serializable
data class MemberRating(
    val userId: String,
    val userTitle: String,
    val rating: Double,
    val updatedAtMs: Long,
)

@Serializable
data class MediaRatingsResponse(
    val ratings: List<ProviderRating> = emptyList(),
    val warnings: List<String> = emptyList(),
    val memberRatings: List<MemberRating> = emptyList(),
)

@Serializable
data class PersonProfile(
    val id: String,
    val name: String,
    val role: String?,
    val thumbUrl: String?,
    val biography: String?,
    val birthday: String?,
    val deathday: String?,
    val placeOfBirth: String?,
    val knownForDepartment: String?,
    val knownFor: List<MediaSummary>,
    val library: List<MediaSummary>,
    val filmography: List<MediaSummary>,
    val warnings: List<String> = emptyList(),
)

@Serializable
data class WatchlistStatusResponse(val onWatchlist: Boolean?)

@Serializable
data class Edition(val ratingKey: String, val editionTitle: String?)

@Serializable
data class Guids(val imdb: String?, val tmdb: String?, val tvdb: String?, val plex: String?)

@Serializable
data class MediaDetail(
    val ratingKey: String?,
    val type: String,
    val title: String,
    val year: Int?,
    val posterUrl: String?,
    val backdropUrl: String?,
    val thumbUrl: String?,
    val durationMs: Long?,
    val viewOffsetMs: Long?,
    val viewCount: Int,
    val leafCount: Int?,
    val viewedLeafCount: Int?,
    val contentRating: String?,
    val showTitle: String?,
    val seasonNumber: Int?,
    val episodeNumber: Int?,
    val parentRatingKey: String?,
    val grandparentRatingKey: String?,
    val external: ExternalId?,
    val summary: String?,
    val tagline: String?,
    val studio: String?,
    val genres: List<String>,
    val directors: List<String>,
    val cast: List<Person>,
    val audienceRating: Double?,
    val criticRating: Double?,
    val userRating: Double?,
    val originallyAvailableAt: String?,
    val editionTitle: String?,
    val editions: List<Edition>,
    val guids: Guids,
    val versions: List<MediaVersion>,
    val markers: List<Marker>,
    val chapters: List<MediaChapter> = emptyList(),
    val onWatchlist: Boolean?,
    val playable: Boolean,
    val clearLogoUrl: String? = null,
    val artworkColors: ArtworkColors? = null,
    val ratings: List<ProviderRating> = emptyList(),
) {
    fun toSummary() = MediaSummary(
        ratingKey, type, title, year, posterUrl, backdropUrl, thumbUrl, durationMs, viewOffsetMs, viewCount,
        leafCount, viewedLeafCount, contentRating, showTitle, seasonNumber, episodeNumber, parentRatingKey,
        grandparentRatingKey, external, summary, clearLogoUrl, artworkColors, genres, ratings,
    )
}

@Serializable
data class AdjacentResponse(val previous: MediaSummary?, val next: MediaSummary?)

@Serializable
data class SearchResponse(val library: List<MediaSummary>, val external: List<MediaSummary>)

@Serializable
data class WatchlistItem(
    val id: String,
    val title: String,
    val type: String,
    val year: Int?,
    val posterUrl: String?,
    val sources: List<String>,
    val ratingKey: String?,
    val plexGuid: String?,
    val external: ExternalId?,
    val imdbId: String?,
    val addedAtMs: Long?,
)

@Serializable
data class WatchlistCounts(val all: Int, val plex: Int, val trakt: Int, val imdb: Int)

@Serializable
data class WatchlistResponse(val items: List<WatchlistItem>, val counts: WatchlistCounts, val errors: List<String>)

@Serializable
data class WatchlistMutationRequest(val ratingKey: String?, val plexGuid: String?)

@Serializable
data class PlaylistSummary(
    val playlistId: String,
    val title: String,
    val itemCount: Int,
    val durationMs: Long?,
    val smart: Boolean,
    val thumbUrl: String?,
)

@Serializable
data class PlaylistItem(
    val ratingKey: String?,
    val type: String,
    val title: String,
    val year: Int?,
    val posterUrl: String?,
    val backdropUrl: String?,
    val thumbUrl: String?,
    val durationMs: Long?,
    val viewOffsetMs: Long?,
    val viewCount: Int,
    val leafCount: Int?,
    val viewedLeafCount: Int?,
    val contentRating: String?,
    val showTitle: String?,
    val seasonNumber: Int?,
    val episodeNumber: Int?,
    val parentRatingKey: String?,
    val grandparentRatingKey: String?,
    val external: ExternalId?,
    val playlistItemId: String,
    val summary: String? = null,
    val clearLogoUrl: String? = null,
    val artworkColors: ArtworkColors? = null,
    val genres: List<String> = emptyList(),
    val ratings: List<ProviderRating> = emptyList(),
)

@Serializable
data class CollectionSummary(val collectionId: String, val title: String, val itemCount: Int, val thumbUrl: String?)

@Serializable
data class WatchtowerListItem(
    val itemId: String,
    val ratingKey: String? = null,
    val external: ExternalId? = null,
    val type: String,
    val title: String,
    val year: Int? = null,
    val posterUrl: String? = null,
    val addedByUserId: String = "",
    val addedByTitle: String = "",
    val addedAtMs: Long = 0L,
)

@Serializable
data class WatchtowerListSummary(
    val listId: String,
    val title: String,
    val description: String? = null,
    val visibility: String = "private",
    val ownerUserId: String = "",
    val ownerTitle: String = "",
    val itemCount: Int = 0,
    val thumbUrls: List<String> = emptyList(),
    val canEdit: Boolean = false,
    val canContribute: Boolean = false,
    val createdAtMs: Long = 0L,
    val updatedAtMs: Long = 0L,
)

@Serializable
data class WatchtowerListDetail(
    val listId: String,
    val title: String,
    val description: String? = null,
    val visibility: String = "private",
    val ownerUserId: String = "",
    val ownerTitle: String = "",
    val itemCount: Int = 0,
    val thumbUrls: List<String> = emptyList(),
    val canEdit: Boolean = false,
    val canContribute: Boolean = false,
    val createdAtMs: Long = 0L,
    val updatedAtMs: Long = 0L,
    val items: List<WatchtowerListItem> = emptyList(),
)

@Serializable
data class CreateListBody(val title: String, val description: String? = null, val visibility: String = "private")

@Serializable
data class UpdateListBody(
    val title: String? = null,
    val description: String? = null,
    val visibility: String? = null,
    val orderedItemIds: List<String>? = null,
)

@Serializable
data class AddListItemBody(
    val ratingKey: String? = null,
    val external: ExternalId? = null,
    val title: String? = null,
    val year: Int? = null,
    val posterUrl: String? = null,
)

@Serializable
data class CreatePlaylistBody(val title: String, val ratingKey: String? = null)

@Serializable
data class RatingKeyBody(val ratingKey: String)

@Serializable
data class RatingBody(val rating: Double?)

@Serializable
data class Preferences(
    val autoSkipIntro: Boolean,
    val autoPlayNextEpisode: Boolean,
    val showContinueWatching: Boolean,
    val showRecentlyAdded: Boolean,
    val showTrending: Boolean,
    val showCollections: Boolean,
    val discoveryDisabled: Boolean,
)

@Serializable
data class RequestEntry(val id: Int, val status: String, val is4k: Boolean, val mine: Boolean)

@Serializable
data class SeasonAvailability(val number: Int, val status: String, val status4k: String)

@Serializable
data class RequestAvailability(
    val status: String,
    val status4k: String,
    val requests: List<RequestEntry>,
    val seasons: List<SeasonAvailability>,
    val canRequest: Boolean? = null,
    val ratingKey: String? = null,
)

@Serializable
data class CreateRequestBody(
    val type: String,
    val tmdbId: Int,
    val is4k: Boolean = false,
    @OptIn(ExperimentalSerializationApi::class)
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val seasons: List<Int>? = null,
)

@Serializable
data class CreateIssueBody(val type: String, val tmdbId: Int, val issueType: Int, val message: String)

@Serializable
data class UpdateIssueBody(val action: String, val message: String? = null)

@Serializable
data class DiscoverItem(
    val tmdbId: Int,
    val type: String,
    val title: String,
    val year: Int? = null,
    val posterUrl: String? = null,
    val backdropUrl: String? = null,
    val summary: String? = null,
    val status: String = "unknown",
    val ratingKey: String? = null,
)

@Serializable
data class DiscoverRow(val id: String, val title: String, val items: List<DiscoverItem>)

@Serializable
data class DiscoverResponse(val rows: List<DiscoverRow> = emptyList(), val errors: List<String> = emptyList())

@Serializable
data class NotificationItem(
    val id: String,
    val title: String,
    val state: String,
    val type: String? = null,
    val tmdbId: Int? = null,
    val ratingKey: String? = null,
    val posterUrl: String? = null,
    val createdAtMs: Long,
    val read: Boolean,
)

@Serializable
data class NotificationsResponse(
    val items: List<NotificationItem> = emptyList(),
    val unreadCount: Int = 0,
    val error: String? = null,
)

@Serializable
data class MarkNotificationsReadBody(val markRead: String)

@Serializable
data class ActiveStreamsResponse(val items: List<ActiveStream>, val canViewAll: Boolean = false)

@Serializable
data class ActiveStream(
    val id: String,
    val title: String,
    val viewer: String? = null,
    val player: String? = null,
    val product: String? = null,
    val state: String? = null,
    val positionMs: Long? = null,
    val durationMs: Long? = null,
    val bandwidthKbps: Int? = null,
    val location: String? = null,
    val relayed: Boolean? = null,
    val secure: Boolean? = null,
    val decision: String? = null,
    val videoDecision: String? = null,
    val audioDecision: String? = null,
    val subtitleDecision: String? = null,
    val sourceVideoCodec: String? = null,
    val sourceAudioCodec: String? = null,
    val sourceHeight: Int? = null,
    val videoCodec: String? = null,
    val audioCodec: String? = null,
    val audioChannels: Int? = null,
    val height: Int? = null,
    val container: String? = null,
    val protocol: String? = null,
    val hardwareTranscode: Boolean? = null,
    val transcodeSpeed: Double? = null,
    val transcodeThrottled: Boolean? = null,
)

@Serializable
data class DeviceCapabilities(
    val schemaVersion: Int = 1,
    val device: CapabilityDevice,
    val display: CapabilityDisplay,
    val video: List<VideoCapability>,
    val audio: List<AudioCapability>,
    val containers: List<String>,
    val subtitles: List<String>,
    val audioOutput: AudioOutputCapability,
    val maxVideoBitrateKbps: Int?,
)

@Serializable
data class CapabilityDevice(val manufacturer: String, val model: String, val sdkInt: Int)

@Serializable
data class CapabilityDisplay(val widthPx: Int, val heightPx: Int, val refreshRatesHz: List<Double>, val hdrTypes: List<String>)

@Serializable
data class VideoCapability(
    val codec: String,
    val profiles: List<String>,
    val maxWidth: Int,
    val maxHeight: Int,
    val maxFrameRate: Double?,
    val maxBitrateKbps: Int?,
    val tenBit: Boolean,
    val hdrTypes: List<String>,
)

@Serializable
data class AudioCapability(val codec: String, val maxChannels: Int, val passthrough: Boolean)

@Serializable
data class AudioOutputCapability(val type: String, val maxChannels: Int)

@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class PlaybackRequest(
    val ratingKey: String,
    val mediaId: String?,
    val startPositionMs: Long?,
    val audioStreamId: String?,
    val subtitleStreamId: String?,
    val subtitlesOff: Boolean,
    val quality: String,
    val forceTranscode: Boolean,
    val capabilities: DeviceCapabilities,
    val replacesPlaybackId: String?,
    /** start | quality_change | track_change | seek_reload | decoder_fallback | part_change | retry */
    val reason: String,
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val target: String? = null,
)

@Serializable
data class MediaIdentity(val serverMachineId: String, val ratingKey: String, val mediaId: String, val partId: String)

@Serializable
data class PlexDecision(val video: String?, val audio: String?, val subtitle: String?)

@Serializable
data class PlaybackPart(val partId: String, val index: Int, val startMs: Long, val durationMs: Long, val url: String?)

@Serializable
data class TimelineMapping(
    /** absolute | offset_relative | unknown */
    val mapping: String,
    val requestedOffsetMs: Long,
)

@Serializable
data class Delivery(
    /** file | hls */
    val type: String,
    /** direct_play | direct_stream | transcode */
    val method: String,
    val plexDecision: PlexDecision?,
    val mimeType: String,
    val parts: List<PlaybackPart>,
    val activePartIndex: Int,
    val timeline: TimelineMapping,
)

@Serializable
data class SourceInfo(
    val videoCodec: String?,
    val width: Int?,
    val height: Int?,
    val hdr: String?,
    val bitrateKbps: Int?,
    val audioCodec: String?,
    val audioChannels: Int?,
    val container: String?,
)

@Serializable
data class QualityOption(val id: String, val label: String, val maxBitrateKbps: Int?, val resolution: String?)

@Serializable
data class TranscodeTarget(val maxBitrateKbps: Int?, val resolution: String?)

@Serializable
data class QualityInfo(val requested: String, val options: List<QualityOption>, val transcodeTarget: TranscodeTarget?)

@Serializable
data class PlaybackTracks(
    val audio: List<AudioTrack>,
    val subtitles: List<SubtitleTrack>,
    val selectedAudioStreamId: String?,
    val selectedSubtitleStreamId: String?,
    /** none | embedded | sidecar | burned */
    val subtitleDelivery: String,
    val sidecarUrl: String?,
)

@Serializable
data class Autoplay(val autoSkipIntro: Boolean, val autoPlayNextEpisode: Boolean)

@Serializable
data class PlaybackDescriptor(
    val playbackId: String,
    val expiresInMs: Long,
    val media: MediaIdentity,
    val item: MediaSummary,
    val durationMs: Long,
    val startPositionMs: Long,
    val resumeSource: String,
    val delivery: Delivery,
    val source: SourceInfo,
    val quality: QualityInfo,
    val tracks: PlaybackTracks,
    val markers: List<Marker>,
    val chapters: List<MediaChapter> = emptyList(),
    val nextItem: MediaSummary?,
    val previousItem: MediaSummary?,
    val queue: List<MediaSummary> = emptyList(),
    val autoplay: Autoplay,
    val heartbeatIntervalMs: Long,
    val timelineIntervalMs: Long,
    val diagnostics: List<String>,
)

@Serializable
data class TimelineRequest(val state: String, val positionMs: Long, val durationMs: Long, val sequence: Long)

@Serializable
data class TimelineResponse(val accepted: Boolean)

@Serializable
data class StopPlaybackRequest(val positionMs: Long?, val durationMs: Long?, val sequence: Long?)


@Serializable
data class ServicePage<T>(val items: List<T>, val page: Int, val pages: Int, val totalResults: Int)

@Serializable
data class RequestSummary(
    val id: Int, val type: String, val tmdbId: Int, val title: String,
    val posterUrl: String?, val ratingKey: String?, val status: String,
    val is4k: Boolean, val createdAt: String,
)

@Serializable
data class IssueSummary(
    val id: Int, val type: String, val tmdbId: Int, val title: String,
    val posterUrl: String?, val ratingKey: String?, val status: String,
    val issueType: Int, val message: String, val createdAt: String,
)

@Serializable
data class IssueComment(val id: Int, val message: String, val createdAt: String, val author: String?)

@Serializable
data class IssueDetail(
    val id: Int, val type: String, val tmdbId: Int, val title: String,
    val posterUrl: String?, val ratingKey: String?, val status: String,
    val issueType: Int, val message: String, val createdAt: String,
    val comments: List<IssueComment>,
)

@Serializable
data class LibraryLetter(val letter: String, val cursor: String)

@Serializable
data class LibraryLettersResponse(val letters: List<LibraryLetter>)

@Serializable
data class ArtworkColors(val topLeft: String, val topRight: String, val bottomRight: String, val bottomLeft: String)
