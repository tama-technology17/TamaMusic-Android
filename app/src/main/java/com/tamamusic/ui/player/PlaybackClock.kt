package com.tamamusic.ui.player

import android.os.SystemClock
import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.isActive

/**
 * Smooth playback position driven by frame callbacks. The returned state is
 * meant to be read in draw phase or by small isolated composables (seekbar,
 * karaoke text), so updating it every frame does not recompose the player.
 */
@Composable
fun rememberSmoothedPlaybackPosition(
    positionMs: Long,
    isPlaying: Boolean,
    playbackSpeed: Float,
    trackId: String?,
    durationMs: Long,
): State<Long> {
    val state = remember(trackId) { mutableLongStateOf(positionMs) }
    val basePositionMs = remember(trackId) { mutableLongStateOf(positionMs) }
    val baseTimestampMs = remember(trackId) { mutableLongStateOf(SystemClock.elapsedRealtime()) }

    LaunchedEffect(positionMs, isPlaying, playbackSpeed, trackId) {
        basePositionMs.longValue = positionMs
        baseTimestampMs.longValue = SystemClock.elapsedRealtime()
        if (!isPlaying) {
            state.longValue = positionMs
        }
    }

    LaunchedEffect(isPlaying, trackId) {
        if (!isPlaying) return@LaunchedEffect
        while (isActive) {
            val frameTimeMs = withFrameMillis { it }
            val elapsedMs = (frameTimeMs - baseTimestampMs.longValue).coerceAtLeast(0L)
            val estimated = basePositionMs.longValue + (elapsedMs * playbackSpeed).toLong()
            state.longValue = estimated.coerceIn(
                0L,
                maxOf(durationMs, basePositionMs.longValue),
            )
        }
    }

    return state
}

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
