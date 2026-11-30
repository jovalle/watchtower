package io.github.jovalle.watchtower.tv.settings

import io.github.jovalle.watchtower.tv.api.AudioTrack
import io.github.jovalle.watchtower.tv.api.MediaDetail
import io.github.jovalle.watchtower.tv.api.SubtitleTrack
import io.github.jovalle.watchtower.tv.navigation.PlayerRoute
import kotlinx.serialization.Serializable

@Serializable
internal data class TitlePlaybackChoices(
    val mediaId: String? = null,
    val quality: String? = null,
    val audio: String? = null,
    val subtitles: String? = null,
) {
    fun inherit(parent: TitlePlaybackChoices) = TitlePlaybackChoices(
        mediaId ?: parent.mediaId, quality ?: parent.quality, audio ?: parent.audio, subtitles ?: parent.subtitles,
    )

    fun apply(route: PlayerRoute, media: MediaDetail): PlayerRoute {
        val requestedVersion = route.mediaId ?: mediaId
        val version = media.versions.firstOrNull { it.mediaId == requestedVersion } ?: media.versions.firstOrNull()
        val selectedAudio = version?.audioTracks?.firstOrNull { it.streamId == audio || it.preferenceKey() == audio }
            ?: version?.audioTracks?.firstOrNull { audio?.startsWith("audio|") == true && it.preferenceKey().split('|').take(2) == audio.split('|').take(2) }
        val selectedSubtitle = version?.subtitleTracks?.firstOrNull { it.streamId == subtitles || it.preferenceKey() == subtitles }
            ?: version?.subtitleTracks?.firstOrNull { subtitles?.startsWith("subtitle|") == true &&
                it.preferenceKey().split('|').take(4) == subtitles.split('|').take(4) }
        return route.copy(
            mediaId = version?.mediaId ?: requestedVersion,
            quality = route.quality ?: quality,
            audioStreamId = route.audioStreamId ?: selectedAudio?.streamId,
            subtitleStreamId = if (route.subtitlesOff) null else route.subtitleStreamId ?: selectedSubtitle?.streamId,
            subtitlesOff = route.subtitlesOff || (route.subtitleStreamId == null && subtitles == SUBTITLES_OFF),
        )
    }
}

internal const val SUBTITLES_OFF = "off"

internal fun AudioTrack.preferenceKey(): String =
    listOf("audio", languageCode ?: language.orEmpty(), codec.orEmpty(), channels?.toString().orEmpty(), audioDescription).joinToString("|")

internal fun SubtitleTrack.preferenceKey(): String =
    listOf("subtitle", languageCode ?: language.orEmpty(), forced, hearingImpaired, format, codec.orEmpty()).joinToString("|")
