package com.tamamusic.ui.player

/** What the video area of the player should show right now. */
internal enum class VideoModeStatus { OFF, PREPARING, READY, UNAVAILABLE }

/**
 * A fallback notice is authoritative: once the video source failed, the area
 * stays on artwork for that track even if a stale size is still around.
 */
internal fun videoModeStatus(
    enabled: Boolean,
    videoWidth: Int,
    notice: String?,
): VideoModeStatus = when {
    !enabled -> VideoModeStatus.OFF
    notice != null -> VideoModeStatus.UNAVAILABLE
    videoWidth > 0 -> VideoModeStatus.READY
    else -> VideoModeStatus.PREPARING
}
