package com.tamamusic.domain.model

/**
 * One shared span between a song and its official music video counterpart:
 * source (song) time [sourceStartMs] plays at target (video) time
 * [targetStartMs] for [durationMs]. Adapted from Metrolist's counterpart
 * segment mapping (GPL-3.0 upstream).
 */
data class CounterpartSegment(
    val sourceStartMs: Long,
    val targetStartMs: Long,
    val durationMs: Long,
)

/** Piecewise song-position → music-video-position mapping. */
data class CounterpartPositionMap(
    val segments: List<CounterpartSegment>,
) {
    fun containsSourcePosition(positionMs: Long): Boolean {
        val position = positionMs.coerceAtLeast(0L)
        return segments.any { segment ->
            val offset = position - segment.sourceStartMs
            offset >= 0 && offset < segment.durationMs
        }
    }

    fun mappedPosition(positionMs: Long): Long? {
        val position = positionMs.coerceAtLeast(0L)
        for (segment in segments) {
            if (position < segment.sourceStartMs) return segment.targetStartMs
            val offset = position - segment.sourceStartMs
            if (offset < segment.durationMs) return segment.targetStartMs + offset
        }
        return segments.lastOrNull()?.let { it.targetStartMs + it.durationMs }
    }

    fun mapPosition(positionMs: Long): Long = mappedPosition(positionMs) ?: positionMs.coerceAtLeast(0L)
}
