package com.tamamusic.ui.player

import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.isActive

/**
 * Smooth playback position driven by frame callbacks. The returned state is
 * meant to be read in draw phase or by small isolated composables (seekbar,
 * karaoke text), so updating it every frame does not recompose the player.
 *
 * Media3's sampled [positionMs] is the source of truth. Every sample re-anchors
 * the interpolation (the player ticker delivers one every 500 ms), so the
 * karaoke highlight can never stay offset for long. Frame time and anchor use
 * the same clock basis ([System.nanoTime]), otherwise the interpolation freezes
 * or jumps depending on how long the device has been asleep.
 */
@Composable
fun rememberSmoothedPlaybackPosition(
    positionMs: Long,
    isPlaying: Boolean,
    playbackSpeed: Float,
    trackId: String?,
    durationMs: Long,
    isBuffering: Boolean = false,
): State<Long> {
    val state = remember(trackId) { mutableLongStateOf(positionMs) }
    val basePositionMs = remember(trackId) { mutableLongStateOf(positionMs) }
    val baseTimestampMs = remember(trackId) { mutableLongStateOf(monotonicMillis()) }
    val running = isPlaying && !isBuffering
    // Duration can arrive/change mid-track (0 -> real, estimate -> actual)
    // while the frame loop below keeps running; read the latest value
    // instead of the one captured when the loop (re)started.
    val durationState = rememberUpdatedState(durationMs)

    LaunchedEffect(positionMs, isPlaying, isBuffering, playbackSpeed, trackId) {
        val predicted = basePositionMs.longValue +
            ((monotonicMillis() - baseTimestampMs.longValue) * playbackSpeed).toLong()
        val jumped = kotlin.math.abs(predicted - positionMs) > SEEK_SNAP_THRESHOLD_MS
        // Always re-anchor: a sample is fresh truth even when the predicted
        // value is close. Only move the visible position immediately on a
        // pause, buffering stall, or a real seek; small sampling jitter stays
        // invisible because interpolation already lands on the same value.
        basePositionMs.longValue = positionMs
        baseTimestampMs.longValue = monotonicMillis()
        if (!running || jumped) {
            state.longValue = positionMs
        }
    }

    LaunchedEffect(running, playbackSpeed, trackId) {
        if (!running) return@LaunchedEffect
        while (isActive) {
            val frameTimeMs = withFrameMillis { it }
            val elapsedMs = (frameTimeMs - baseTimestampMs.longValue).coerceAtLeast(0L)
            val estimated = basePositionMs.longValue + (elapsedMs * playbackSpeed).toLong()
            state.longValue = estimated.coerceIn(
                0L,
                maxOf(durationState.value, basePositionMs.longValue),
            )
        }
    }

    return state
}

/** Same time base Compose uses for frame callbacks (`System.nanoTime`). */
private fun monotonicMillis(): Long = System.nanoTime() / 1_000_000L

private const val SEEK_SNAP_THRESHOLD_MS = 400L

@Composable
fun rememberReducedMotion(): Boolean {
    val context = LocalContext.current
    return remember {
        runCatching {
            Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f,
            ) == 0f
        }.getOrDefault(false)
    }
}
