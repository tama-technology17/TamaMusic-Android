package com.tamamusic.player

/**
 * Shared, thread-safe holder for the ExoPlayer's current playback position.
 *
 * InnerTubeX's SABR streams use the `playbackPositionMs` supplier for flow
 * control: they wait for the position to advance before requesting more
 * segments, and throttle readahead relative to it. The only correct value is
 * therefore the player's real position — Metrolist feeds it from its progress
 * loop. [MusicService] polls ExoPlayer into this holder; SABR producers in the
 * datasources read it through [supplier].
 */
class SabrPlaybackPosition {

    @Volatile
    var positionMs: Long = 0L
        private set

    fun update(newPositionMs: Long) {
        positionMs = newPositionMs.coerceAtLeast(0L)
    }

    fun supplier(): () -> Long = { positionMs }
}
