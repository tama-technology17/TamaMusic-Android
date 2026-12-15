package com.tamamusic.ui.player.lyrics

/**
 * Visual treatment of one lyric line in the AMLL-style renderer.
 *
 * [blurRadiusDp] is only ever non-zero on API 31+ (Compose `Modifier.blur`
 * silently renders unblurred below that) and never on low-RAM devices.
 */
internal data class AmllLineEffects(
    val alpha: Float,
    val scale: Float,
    val blurRadiusDp: Float,
    val glow: Boolean,
)

/**
 * Distance-graded effects: the active line is full strength, neighbours
 * step down in opacity/scale, and distance adds a capped blur (API 31+,
 * non-low-RAM only). Unsynced documents render uniformly.
 */
internal fun amllEffectsFor(
    distance: Int,
    isActive: Boolean,
    isSynced: Boolean,
    apiLevel: Int,
    isLowRam: Boolean,
    reduceMotion: Boolean,
): AmllLineEffects {
    if (!isSynced) {
        return AmllLineEffects(alpha = 0.9f, scale = 1f, blurRadiusDp = 0f, glow = false)
    }
    if (isActive) {
        return AmllLineEffects(
            alpha = 1f,
            scale = 1f,
            blurRadiusDp = 0f,
            glow = !isLowRam && !reduceMotion,
        )
    }
    val blurEnabled = apiLevel >= BLUR_MIN_API && !isLowRam
    return when (distance) {
        1 -> AmllLineEffects(0.74f, 0.985f, 0f, glow = false)
        2 -> AmllLineEffects(0.55f, 0.975f, if (blurEnabled) 2f else 0f, glow = false)
        3 -> AmllLineEffects(0.42f, 0.97f, if (blurEnabled) 3.5f else 0f, glow = false)
        4 -> AmllLineEffects(0.34f, 0.965f, if (blurEnabled) 5f else 0f, glow = false)
        else -> AmllLineEffects(0.28f, 0.96f, if (blurEnabled) MAX_BLUR_DP else 0f, glow = false)
    }
}

/** Sung fraction of one word/syllable window. Timestamps always come from
 *  the provider document; reduce-motion snaps instead of interpolating. */
internal fun amllWordProgress(
    positionMs: Long,
    startMs: Int,
    endMs: Int,
    reduceMotion: Boolean,
): Float {
    if (reduceMotion) return if (positionMs >= endMs) 1f else 0f
    val duration = (endMs - startMs).coerceAtLeast(1)
    return ((positionMs - startMs).toFloat() / duration.toFloat()).coerceIn(0f, 1f)
}

/**
 * End of the bright sung region including the soft trailing edge, as a
 * fraction of the segment width. The solid part ends at [progress]; the
 * remaining [softEdgeFraction] fades out with a gradient.
 */
internal fun amllMaskEndFraction(progress: Float, softEdgeFraction: Float): Float =
    if (progress <= 0f) 0f else (progress + softEdgeFraction).coerceIn(0f, 1f)

/** Focus anchor: the active line rests about a third down the viewport. */
internal fun amllFocusAnchorOffsetPx(viewportHeightPx: Int): Int =
    if (viewportHeightPx > 0) (viewportHeightPx * FOCUS_ANCHOR_FRACTION).toInt() else 0

internal const val BLUR_MIN_API = 31
internal const val MAX_BLUR_DP = 6f
internal const val SOFT_EDGE_FRACTION = 0.14f

private const val FOCUS_ANCHOR_FRACTION = 0.34f
