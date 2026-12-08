package io.github.jovalle.watchtower.tv.rooms

import android.content.Context
import android.icu.text.ListFormatter
import io.github.jovalle.watchtower.tv.R

internal val RoomUiState.lobbyActionLabel: String
    get() = when {
        snapshot?.phase != "lobby" -> "Return to Player"
        isHost -> "Start Watching Now"
        else -> "Get Ready to Watch"
    }

internal val RoomParticipant.lobbyStatusLabel: String
    get() = when {
        !connected -> "Reconnecting"
        error != null -> "Playback unavailable"
        buffering -> "Buffering"
        ready -> "Ready"
        inLobby -> "In lobby"
        else -> "Joined"
    }

internal fun RoomUiState.playbackStatus(context: Context): List<String> {
    val current = snapshot ?: return emptyList()
    val sync = current.sync
    return buildList {
        val message = when {
            sync?.stage == "capturing" -> R.string.room_capture_positions
            sync?.stage == "decision" && sync.needsPosition && isHost -> R.string.room_recovery_choose_position
            sync?.stage == "decision" && sync.needsPosition -> R.string.room_recovery_waiting_for_host
            sync?.stage == "decision" && isHost && participant?.ready != true && readyHostCandidates.isNotEmpty() ->
                R.string.room_recovery_host_handoff
            sync?.stage == "decision" -> R.string.room_recovery_waiting
            current.phase == "preparing" && current.resumeAfterPrepare -> R.string.room_start_queued
            sync?.stage == "aligning" && current.phase == "preparing" -> R.string.room_align_playback
            current.largeDrift && isHost -> R.string.room_large_drift
            else -> null
        }
        message?.let { add(context.getString(it)) }
        if (sync != null && sync.missingParticipantIds.isNotEmpty()) {
            val names = current.participants.filter { it.participantId in sync.missingParticipantIds }.map { it.displayName }
            add(if (names.size == sync.missingParticipantIds.size) {
                context.getString(R.string.room_recovery_missing_viewers, ListFormatter.getInstance().format(names))
            } else {
                context.getString(R.string.room_recovery_missing_unknown)
            })
        }
    }
}

internal val RoomUiState.canResyncPlayback: Boolean
    get() = isHost && status == RoomConnectionStatus.CONNECTED &&
        (snapshot?.phase == "playing" || (snapshot?.phase == "paused" && snapshot.sync?.stage != "decision"))
