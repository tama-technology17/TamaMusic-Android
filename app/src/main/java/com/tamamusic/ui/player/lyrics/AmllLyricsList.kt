package com.tamamusic.ui.player.lyrics

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.os.SystemClock
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import com.tamamusic.R
import com.tamamusic.data.local.LyricsRomanizationMode
import com.tamamusic.domain.model.LyricsDocument
import com.tamamusic.domain.model.LyricsLine
import com.tamamusic.domain.model.LyricsPositioning
import com.tamamusic.domain.model.LyricsSyncLevel
import com.tamamusic.ui.theme.Cream
import com.tamamusic.ui.theme.Gold
import com.tamamusic.ui.theme.Ink
import com.tamamusic.ui.theme.Muted
import kotlinx.coroutines.delay
import kotlin.math.abs

internal sealed interface LyricsDisplayItem {
    val key: String

    data class LineItem(val index: Int, val line: LyricsLine) : LyricsDisplayItem {
        override val key: String = "line-$index"
    }

    data class BreakItem(val startMs: Int, val endMs: Int) : LyricsDisplayItem {
        override val key: String = "break-$startMs-$endMs"
    }
}

internal fun effectiveLevel(document: LyricsDocument): LyricsSyncLevel {
    if (document.syncLevel == LyricsSyncLevel.PLAIN) return LyricsSyncLevel.PLAIN
    val timedLines = document.lines.filter { it.startMs != null }
    if (timedLines.isEmpty()) return LyricsSyncLevel.PLAIN
    val wordLines = timedLines.count { it.words.isNotEmpty() }
    if (wordLines == 0) return LyricsSyncLevel.LINE
    val coverage = wordLines.toFloat() / timedLines.size.toFloat()
    return if (coverage < 0.5f) {
        LyricsSyncLevel.LINE
    } else if (document.syncLevel == LyricsSyncLevel.SYLLABLE) {
        LyricsSyncLevel.SYLLABLE
    } else {
        LyricsSyncLevel.WORD
    }
}

/**
 * AMLL-style synced lyric list: spring focus scroll to the active line,
 * distance-graded opacity/scale, progressive blur for distant lines on
 * API 31+ and a soft halo glow on the active line (both disabled on
 * low-RAM devices). Playback position comes from the caller's smoothed
 * Media3 clock state; the list never polls the player itself.
 */
@Composable
internal fun AmllLyricsList(
    document: LyricsDocument,
    positionState: State<Long>,
    offsetMs: Long,
    reduceMotion: Boolean,
    autoScrollPreference: Boolean,
    romanizationMode: LyricsRomanizationMode = LyricsRomanizationMode.OFF,
    onAutoScrollPreferenceChange: (Boolean) -> Unit,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val isLowRam = remember(context) {
        val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        manager?.isLowRamDevice == true
    }
    val apiLevel = Build.VERSION.SDK_INT

    val level = remember(document) { effectiveLevel(document) }
    val isSynced = level != LyricsSyncLevel.PLAIN

    val displayItems = remember(document) {
        val items = mutableListOf<LyricsDisplayItem>()
        var previousEnd = 0
        document.lines.forEachIndexed { index, line ->
            val start = line.startMs
            if (start != null && start - previousEnd > 5_000) {
                items += LyricsDisplayItem.BreakItem(previousEnd, start)
            }
            items += LyricsDisplayItem.LineItem(index, line)
            val end = line.endMs ?: start
            if (end != null && end > previousEnd) previousEnd = end
        }
        items
    }

    val startTimesMs = remember(displayItems) {
        LongArray(displayItems.size) { index ->
            when (val item = displayItems[index]) {
                is LyricsDisplayItem.BreakItem -> item.startMs.toLong()
                is LyricsDisplayItem.LineItem -> item.line.startMs?.toLong() ?: Long.MAX_VALUE
            }
        }
    }

    val activeDisplayIndex by remember(startTimesMs, positionState, offsetMs) {
        derivedStateOf {
            LyricsPositioning.activeIndex(startTimesMs, positionState.value + offsetMs)
        }
    }

    val listState = rememberLazyListState()
    var followPosition by remember(document.trackId, document.providerId) {
        mutableStateOf(autoScrollPreference)
    }
    var resumeAtMs by remember(document.trackId, document.providerId) { mutableLongStateOf(0L) }

    LaunchedEffect(autoScrollPreference) {
        followPosition = autoScrollPreference
        resumeAtMs = 0L
    }

    LaunchedEffect(listState.interactionSource) {
        listState.interactionSource.interactions.collect { interaction ->
            // The resume countdown starts at drag END: counting from drag
            // start snaps the user back mid-scroll on slow manual browsing.
            if (autoScrollPreference && interaction is DragInteraction.Start) {
                followPosition = false
                resumeAtMs = 0L
            }
            if (autoScrollPreference &&
                (interaction is DragInteraction.Stop || interaction is DragInteraction.Cancel)
            ) {
                resumeAtMs = SystemClock.elapsedRealtime() + 3_500L
            }
        }
    }

    LaunchedEffect(followPosition, resumeAtMs, autoScrollPreference) {
        if (!autoScrollPreference) return@LaunchedEffect
        if (!followPosition && resumeAtMs > 0L) {
            while (SystemClock.elapsedRealtime() < resumeAtMs) {
                delay(120L)
            }
            followPosition = true
            resumeAtMs = 0L
        }
    }

    var previousActiveDisplayIndex by remember(document.trackId) { mutableStateOf(-1) }
    LaunchedEffect(activeDisplayIndex, followPosition, isSynced) {
        if (!isSynced || !followPosition || activeDisplayIndex < 0) return@LaunchedEffect
        val previous = previousActiveDisplayIndex
        previousActiveDisplayIndex = activeDisplayIndex
        val distance = if (previous >= 0) abs(activeDisplayIndex - previous) else Int.MAX_VALUE
        val viewportHeight = listState.layoutInfo.viewportSize.height
        val anchorOffset = -amllFocusAnchorOffsetPx(viewportHeight)
        when {
            reduceMotion || previous < 0 || distance > 8 -> {
                listState.scrollToItem(activeDisplayIndex, anchorOffset)
            }

            else -> {
                // NOTE: this Foundation version's animateScrollToItem has no
                // AnimationSpec parameter; the built-in animation is
                // spring-based and interruptible, which matches the AMLL
                // focus behaviour closely enough (verified by API check).
                listState.animateScrollToItem(activeDisplayIndex, anchorOffset)
            }
        }
    }

    Box(modifier = modifier) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(vertical = 26.dp),
        ) {
            itemsIndexed(
                items = displayItems,
                key = { _, item -> item.key },
            ) { displayIndex, item ->
                when (item) {
                    is LyricsDisplayItem.BreakItem -> {
                        BreakDots(
                            startMs = item.startMs,
                            endMs = item.endMs,
                            positionState = positionState,
                            offsetMs = offsetMs,
                        )
                    }

                    is LyricsDisplayItem.LineItem -> {
                        val line = item.line
                        val isActiveLine = displayIndex == activeDisplayIndex
                        val isPastLine = activeDisplayIndex >= 0 && displayIndex < activeDisplayIndex
                        val distance = when {
                            !isSynced -> 0
                            activeDisplayIndex >= 0 -> abs(displayIndex - activeDisplayIndex)
                            else -> displayIndex + 1
                        }
                        val effects = amllEffectsFor(
                            distance = distance,
                            isActive = isActiveLine,
                            isSynced = isSynced,
                            apiLevel = apiLevel,
                            isLowRam = isLowRam,
                            reduceMotion = reduceMotion,
                        )
                        val animatedAlpha by animateFloatAsState(
                            targetValue = effects.alpha,
                            animationSpec = if (reduceMotion) {
                                tween(durationMillis = 0)
                            } else {
                                tween(durationMillis = 240)
                            },
                            label = "lyric-line-alpha",
                        )
                        val animatedScale by animateFloatAsState(
                            targetValue = effects.scale,
                            animationSpec = if (reduceMotion) {
                                tween(durationMillis = 0)
                            } else {
                                spring(dampingRatio = 1f, stiffness = 350f)
                            },
                            label = "lyric-line-scale",
                        )
                        var pressed by remember(item.key) { mutableStateOf(false) }
                        val interactionSource = remember(item.key) { MutableInteractionSource() }
                        LaunchedEffect(interactionSource) {
                            interactionSource.interactions.collect { interaction ->
                                pressed = interaction is PressInteraction.Press
                            }
                        }
                        val startMs = line.startMs
                        val useWordFill = isSynced && line.words.isNotEmpty() &&
                            (level == LyricsSyncLevel.WORD || level == LyricsSyncLevel.SYLLABLE)

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .graphicsLayer {
                                    scaleX = animatedScale * if (pressed) 0.985f else 1f
                                    scaleY = animatedScale * if (pressed) 0.985f else 1f
                                    transformOrigin = TransformOrigin(0f, 0.5f)
                                    alpha = animatedAlpha
                                }
                                .then(
                                    if (effects.blurRadiusDp > 0f) {
                                        Modifier.blur(effects.blurRadiusDp.dp)
                                    } else {
                                        Modifier
                                    },
                                )
                                // Canvas-drawn synced text has no semantics of
                                // its own; expose the line as text for readers.
                                .semantics { text = AnnotatedString(line.text) }
                                .clickable(
                                    interactionSource = interactionSource,
                                    indication = ripple(),
                                    enabled = startMs != null && isSynced,
                                ) {
                                    val start = startMs ?: 0
                                    onSeek((start.toLong() - offsetMs).coerceAtLeast(0L))
                                }
                                .padding(horizontal = 4.dp, vertical = 11.dp),
                        ) {
                            when {
                                useWordFill -> AmllWordText(
                                    line = line,
                                    positionState = positionState,
                                    offsetMs = offsetMs,
                                    syllableLevel = level == LyricsSyncLevel.SYLLABLE,
                                    reduceMotion = reduceMotion,
                                    isActiveLine = isActiveLine,
                                    isPastLine = isPastLine,
                                    glow = effects.glow,
                                    romanizationMode = romanizationMode,
                                )

                                isSynced && startMs != null -> AmllLineSweepText(
                                    line = line,
                                    positionState = positionState,
                                    offsetMs = offsetMs,
                                    isActive = isActiveLine,
                                    isPastLine = isPastLine,
                                    reduceMotion = reduceMotion,
                                    glow = effects.glow,
                                    romanizationMode = romanizationMode,
                                )

                                else -> Text(
                                    text = line.text.ifBlank { " " },
                                    style = lyricTextStyle(),
                                    color = Cream.copy(alpha = 0.9f),
                                )
                            }
                        }
                    }
                }
            }
        }

        if (isSynced && autoScrollPreference && !followPosition) {
            Surface(
                onClick = {
                    followPosition = true
                    resumeAtMs = 0L
                },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 10.dp),
                shape = androidx.compose.foundation.shape.CircleShape,
                color = Gold,
                contentColor = Ink,
            ) {
                Text(
                    text = stringResource(R.string.lyrics_follow_position),
                    style = androidx.compose.material3.MaterialTheme.typography.labelLarge,
                    color = Ink,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 9.dp),
                )
            }
        }
    }
}

@Composable
private fun BreakDots(
    startMs: Int,
    endMs: Int,
    positionState: State<Long>,
    offsetMs: Long,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(30.dp)
            .padding(horizontal = 4.dp)
            .drawWithCache {
                onDrawBehind {
                    val position = positionState.value + offsetMs
                    val total = (endMs - startMs).coerceAtLeast(1)
                    val overall = ((position - startMs).toFloat() / total.toFloat()).coerceIn(0f, 1f)
                    val centerY = size.height / 2f
                    for (index in 0..2) {
                        val segmentProgress = (overall * 3f - index).coerceIn(0f, 1f)
                        val alpha = 0.18f + 0.62f * segmentProgress
                        drawCircle(
                            color = if (segmentProgress > 0f) {
                                Gold.copy(alpha = alpha)
                            } else {
                                Muted.copy(alpha = 0.28f)
                            },
                            radius = 2.5.dp.toPx(),
                            center = Offset(6.dp.toPx() + index * 14.dp.toPx(), centerY),
                        )
                    }
                }
            },
    )
}
