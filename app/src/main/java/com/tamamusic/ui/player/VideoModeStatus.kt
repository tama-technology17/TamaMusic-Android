package com.tamamusic.ui.player

/** What the video area of the player should show right now. */
internal enum class VideoModeStatus { OFF, PREPARING, READY, UNAVAILABLE }

/**
 * READY only once the first frame has actually been rendered to the surface.
 * Knowing the video size is not enough: the format can be parsed while no
 * frame ever reaches the surface, and flipping to READY then would cover the
 * artwork with an empty (black) texture. A fallback notice is authoritative.
 */
internal fun videoModeStatus(
    enabled: Boolean,
    firstFrameRendered: Boolean,
    notice: String?,
): VideoModeStatus = when {
    !enabled -> VideoModeStatus.OFF
    notice != null -> VideoModeStatus.UNAVAILABLE
    firstFrameRendered -> VideoModeStatus.READY
    else -> VideoModeStatus.PREPARING
}
