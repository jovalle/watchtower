package io.github.jovalle.watchtower.tv.navigation

import kotlinx.serialization.Serializable

/**
 * Shared navigation contract between the catalog UI (owner of the NavHost) and playback.
 * startPositionMs: null resumes from the saved offset, 0 starts over.
 */
@Serializable
data class PlayerRoute(
    val ratingKey: String,
    val mediaId: String? = null,
    val startPositionMs: Long? = null,
    val sleepDeadlineElapsedMs: Long? = null,
    val sleepTimerMinutes: Int? = null,
    val audioStreamId: String? = null,
    val subtitleStreamId: String? = null,
    val subtitlesOff: Boolean = false,
    val quality: String? = null,
    val roomId: String? = null,
    val offline: Boolean = false,
)
