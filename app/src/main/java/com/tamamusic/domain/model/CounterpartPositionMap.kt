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
        for (segment in segments.sortedBy { it.sourceStartMs }) {
            if (position < segment.sourceStartMs) return segment.targetStartMs
            val offset = position - segment.sourceStartMs
            if (offset < segment.durationMs) return segment.targetStartMs + offset
        }
        return segments.lastOrNull()?.let { it.targetStartMs + it.durationMs }
    }

    fun mapPosition(positionMs: Long): Long = mappedPosition(positionMs) ?: positionMs.coerceAtLeast(0L)

    private companion object {
        const val COVERAGE_END_TOLERANCE_MS = 30_000L
    }

    /**
     * True when this map is effectively the identity over its coverage:
     * segments start at 0, are contiguous, and every source start equals its
     * target start. Non-identity maps cannot be honored correctly today
     * (fetch-time mapping does not shift presentation timestamps, and direct
     * streams cannot be mapped at all), so callers must reject them rather
     * than play a drifted video.
     */
    /**
     * True when segments span from 0 to at least [songDurationMs] (with a
     * small end tolerance). Partial maps clamp the SABR supplier at their
     * coverage edge and stall fetching, so they must not be accepted.
     */
    fun coversFromStart(songDurationMs: Long?): Boolean {
        if (segments.isEmpty()) return false
        val sorted = segments.sortedBy { it.sourceStartMs }
        if (sorted.first().sourceStartMs != 0L) return false
        var expectedStart = 0L
        for (segment in sorted) {
            if (segment.sourceStartMs != expectedStart) return false
            expectedStart += segment.durationMs
        }
        if (songDurationMs == null) return true
        return expectedStart >= songDurationMs - COVERAGE_END_TOLERANCE_MS
    }

    /** Largest absolute song->MV shift across segments (0 for identity). */
    fun maxAbsDeltaMs(): Long =
        segments.maxOfOrNull { kotlin.math.abs(it.targetStartMs - it.sourceStartMs) } ?: 0L

    fun isIdentityLike(): Boolean {
        if (segments.isEmpty()) return false
        var expectedStart = 0L
        for (segment in segments.sortedBy { it.sourceStartMs }) {
            if (segment.sourceStartMs != expectedStart || segment.targetStartMs != segment.sourceStartMs) {
                return false
            }
            expectedStart += segment.durationMs
        }
        return true
    }
}
