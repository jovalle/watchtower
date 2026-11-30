package io.github.jovalle.watchtower.tv.offline

internal class OfflineBookmark {
    private var completed = false

    fun reachedEnd() {
        completed = true
    }

    fun seek(positionMs: Long, durationMs: Long) {
        if (positionMs < durationMs) completed = false
    }

    fun position(currentPositionMs: Long): Long = if (completed) 0L else currentPositionMs
}
