package com.tamamusic.ui.player.lyrics

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tamamusic.data.local.LyricsRomanizationMode
import com.tamamusic.domain.model.LyricsLine
import com.tamamusic.ui.theme.Muted
import com.tamamusic.ui.theme.Cream
import com.tamamusic.ui.theme.Gold
import kotlin.math.PI
import kotlin.math.sin

@Composable
internal fun lyricTextStyle(): TextStyle = MaterialTheme.typography.bodyLarge.copy(
    fontSize = 20.sp,
    lineHeight = 30.sp,
    fontWeight = FontWeight.SemiBold,
    letterSpacing = 0.sp,
)

private data class KaraokeSegment(
    val text: String,
    val startMs: Int,
    val endMs: Int,
    val layout: TextLayoutResult,
    val rubyLayout: TextLayoutResult? = null,
) {
    /** Horizontal footprint: with ruby the slot is as wide as the wider of
     *  word and romanisation, so nothing overflows its neighbour. */
    val slotWidthPx: Float
        get() = maxOf(layout.size.width.toFloat(), rubyLayout?.size?.width?.toFloat() ?: 0f)
}

/**
 * Greedy line packing: returns groups of segment indices that fit within
 * [maxWidthPx]. A single segment wider than the container stays alone on its
 * own line (callers split oversized segments by character first).
 */
internal fun karaokeLineBreaks(segmentWidthsPx: List<Float>, maxWidthPx: Float): List<List<Int>> {
    if (segmentWidthsPx.isEmpty() || maxWidthPx <= 0f) return emptyList()
    val lines = mutableListOf<List<Int>>()
    var current = mutableListOf<Int>()
    var used = 0f
    segmentWidthsPx.forEachIndexed { index, width ->
        if (current.isNotEmpty() && used + width > maxWidthPx) {
            lines += current.toList()
            current = mutableListOf()
            used = 0f
        }
        current += index
        used += width
    }
    if (current.isNotEmpty()) lines += current
    return lines
}

/**
 * AMLL-style word-by-word mask for one timed line.
 *
 * The inactive cases draw a single static colour and never read
 * [positionState], so off-screen and neighbour lines cost nothing per
 * frame on low-end devices; only the active line subscribes to the
 * playback position. Word timestamps are always the provider's own.
 */
/** Ruby needs most words to carry a phonetic, otherwise it looks broken. */
internal fun shouldUseRuby(line: LyricsLine, mode: LyricsRomanizationMode): Boolean {
    if (mode != LyricsRomanizationMode.PER_WORD) return false
    val words = line.words.filter { it.text.isNotEmpty() }
    if (words.isEmpty()) return false
    val withPhonetic = words.count { !it.phonetic.isNullOrBlank() }
    return withPhonetic.toFloat() / words.size.toFloat() >= 0.6f
}

@Composable
internal fun AmllWordText(
    line: LyricsLine,
    positionState: State<Long>,
    offsetMs: Long,
    syllableLevel: Boolean,
    reduceMotion: Boolean,
    isActiveLine: Boolean,
    isPastLine: Boolean,
    glow: Boolean,
    romanizationMode: LyricsRomanizationMode = LyricsRomanizationMode.OFF,
) {
    val measurer = rememberTextMeasurer()
    val textStyle = lyricTextStyle()
    val rubyStyle = MaterialTheme.typography.labelSmall.copy(
        fontSize = 11.sp,
        lineHeight = 14.sp,
        letterSpacing = 0.2.sp,
    )
    val density = LocalDensity.current
    val rubyEnabled = remember(line, romanizationMode) {
        shouldUseRuby(line, romanizationMode)
    }

    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val maxWidthPx = with(density) { maxWidth.toPx() }.coerceAtLeast(1f)

        val packed = remember(line, textStyle, rubyStyle, maxWidthPx, rubyEnabled) {
            val segments = mutableListOf<KaraokeSegment>()
            line.words.forEach { word ->
                if (word.text.isEmpty()) return@forEach
                val whole = measurer.measure(word.text, textStyle)
                val ruby = if (rubyEnabled) {
                    word.phonetic?.takeIf { it.isNotBlank() }?.let { measurer.measure(it, rubyStyle) }
                } else {
                    null
                }
                val rubyWidth = ruby?.size?.width?.toFloat() ?: 0f
                if (maxOf(whole.size.width.toFloat(), rubyWidth) <= maxWidthPx) {
                    segments += KaraokeSegment(word.text, word.startMs, word.endMs, whole, ruby)
                } else {
                    var charStart = 0
                    val totalChars = word.text.length
                    while (charStart < totalChars) {
                        var charEnd = charStart + 1
                        while (charEnd < totalChars) {
                            val candidate = word.text.substring(charStart, charEnd + 1)
                            if (measurer.measure(candidate, textStyle).size.width.toFloat() > maxWidthPx) break
                            charEnd++
                        }
                        val chunkText = word.text.substring(charStart, charEnd)
                        val chunkLayout = measurer.measure(chunkText, textStyle)
                        val fromFraction = charStart.toFloat() / totalChars.toFloat()
                        val toFraction = charEnd.toFloat() / totalChars.toFloat()
                        val chunkDuration = (word.endMs - word.startMs).toFloat()
                        segments += KaraokeSegment(
                            text = chunkText,
                            startMs = word.startMs + (chunkDuration * fromFraction).toInt(),
                            endMs = word.startMs + (chunkDuration * toFraction).toInt(),
                            layout = chunkLayout,
                        )
                        charStart = charEnd
                    }
                }
            }

            val widths = segments.map { it.slotWidthPx }
            val breaks = karaokeLineBreaks(widths, maxWidthPx)
            val visualLines = breaks.map { indices -> indices.map { segments[it] } }
            val rubyHeightPx = with(density) { 16.dp.toPx() }
            val baseHeightPx = (segments.maxOfOrNull { it.layout.size.height } ?: 1).toFloat()
            val lineHeightPx = if (rubyEnabled) baseHeightPx + rubyHeightPx else baseHeightPx
            Triple(visualLines, lineHeightPx, rubyHeightPx)
        }
        val visualLines = packed.first
        val lineHeightPx: Float = packed.second
        val rubyHeightPx: Float = packed.third
        val topPadPx = with(density) { 4.dp.toPx() }
        val bottomPadPx = with(density) { 3.dp.toPx() }
        val totalHeightPx = topPadPx + lineHeightPx * visualLines.size.coerceAtLeast(1) + bottomPadPx
        val glowOffsetPx = with(density) { 1.2.dp.toPx() }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(with(density) { totalHeightPx.toDp() })
                .drawWithCache {
                    // Only the active line subscribes to playback position.
                    val position = if (isActiveLine) positionState.value + offsetMs else -1L
                    onDrawBehind {
                        visualLines.forEachIndexed { lineIndex, segments ->
                            var x = 0f
                            val rowY = topPadPx + lineIndex * lineHeightPx
                            val baseY = rowY + rubyHeightPx
                            segments.forEach { segment ->
                                val segmentWidth = segment.slotWidthPx
                                val wordX = x + (segmentWidth - segment.layout.size.width.toFloat()) / 2f
                                val ruby = segment.rubyLayout
                                if (!isActiveLine) {
                                    val color = if (isPastLine) {
                                        Cream.copy(alpha = 0.8f)
                                    } else {
                                        Cream.copy(alpha = 0.55f)
                                    }
                                    drawText(segment.layout, topLeft = Offset(wordX, baseY), color = color)
                                    ruby?.let { rubyLayout ->
                                        drawText(
                                            rubyLayout,
                                            topLeft = Offset(
                                                x + (segmentWidth - rubyLayout.size.width.toFloat()) / 2f,
                                                rowY,
                                            ),
                                            color = Muted.copy(alpha = 0.75f),
                                        )
                                    }
                                    x += segmentWidth
                                    return@forEach
                                }

                                val progress = amllWordProgress(
                                    position, segment.startMs, segment.endMs, reduceMotion,
                                )
                                val active = position in segment.startMs..segment.endMs
                                val lift = if (syllableLevel && !reduceMotion && active) {
                                    -(sin(PI * progress.toDouble()) * 1.5.dp.toPx()).toFloat()
                                } else {
                                    0f
                                }
                                val y = baseY + lift
                                val rubyX = x + (segmentWidth - (ruby?.size?.width?.toFloat() ?: 0f)) / 2f
                                val rubyColor = if (progress >= 1f) Gold else Muted.copy(alpha = 0.8f)
                                ruby?.let { rubyLayout ->
                                    drawText(rubyLayout, topLeft = Offset(rubyX, rowY), color = rubyColor)
                                }

                                if (glow) {
                                    val halo = Gold.copy(alpha = 0.16f)
                                    drawText(segment.layout, topLeft = Offset(wordX - glowOffsetPx, y), color = halo)
                                    drawText(segment.layout, topLeft = Offset(wordX + glowOffsetPx, y), color = halo)
                                    drawText(segment.layout, topLeft = Offset(wordX, y - glowOffsetPx), color = halo)
                                    drawText(segment.layout, topLeft = Offset(wordX, y + glowOffsetPx), color = halo)
                                }

                                // Dim base, then the sung mask: solid bright up
                                // to the word progress, soft gradient edge after.
                                // The mask spans the glyph width; the ruby slot
                                // only centres the word inside its column.
                                val glyphWidth = segment.layout.size.width.toFloat()
                                drawText(
                                    segment.layout,
                                    topLeft = Offset(wordX, y),
                                    color = Cream.copy(alpha = 0.55f),
                                )
                                if (progress > 0f) {
                                    val solidWidth = glyphWidth * progress
                                    clipRect(left = wordX, right = wordX + solidWidth) {
                                        drawText(segment.layout, topLeft = Offset(wordX, y), color = Gold)
                                    }
                                    val maskEnd = wordX + glyphWidth * amllMaskEndFraction(
                                        progress, SOFT_EDGE_FRACTION,
                                    )
                                    if (maskEnd > wordX + solidWidth) {
                                        clipRect(left = wordX + solidWidth, right = maskEnd) {
                                            drawText(
                                                segment.layout,
                                                brush = Brush.horizontalGradient(
                                                    colors = listOf(Gold, Gold.copy(alpha = 0f)),
                                                    startX = wordX + solidWidth,
                                                    endX = maskEnd,
                                                ),
                                                topLeft = Offset(wordX, y),
                                            )
                                        }
                                    }
                                }
                                x += segmentWidth
                            }
                        }
                    }
                },
        )
    }
}

/**
 * Line-level sweep for documents without word timings. Same mask treatment
 * as [AmllWordText] but across the whole line by character progress; no
 * word timestamps are invented.
 */
@Composable
internal fun AmllLineSweepText(
    line: LyricsLine,
    positionState: State<Long>,
    offsetMs: Long,
    isActive: Boolean,
    isPastLine: Boolean,
    reduceMotion: Boolean,
    glow: Boolean,
    romanizationMode: LyricsRomanizationMode = LyricsRomanizationMode.OFF,
) {
    val measurer = rememberTextMeasurer()
    val textStyle = lyricTextStyle()
    val romanStyle = MaterialTheme.typography.bodySmall.copy(
        fontSize = 13.sp,
        lineHeight = 18.sp,
        letterSpacing = 0.2.sp,
    )
    val density = LocalDensity.current
    val showBelow = romanizationMode == LyricsRomanizationMode.BELOW_LINE &&
        !line.phonetic.isNullOrBlank()

    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val maxWidthPx = with(density) { maxWidth.toPx() }.toInt().coerceAtLeast(1)
        val layout = remember(line.text, textStyle, maxWidthPx) {
            measurer.measure(
                line.text,
                textStyle,
                constraints = Constraints(maxWidth = maxWidthPx),
            )
        }
        val romanLayout = remember(line.phonetic, romanStyle, maxWidthPx, showBelow) {
            if (showBelow) {
                measurer.measure(
                    line.phonetic.orEmpty(),
                    romanStyle,
                    constraints = Constraints(maxWidth = maxWidthPx),
                )
            } else {
                null
            }
        }
        val glowOffsetPx = with(density) { 1.2.dp.toPx() }
        val romanGapPx = with(density) { 2.dp.toPx() }
        val romanHeightPx = romanLayout?.size?.height?.toFloat() ?: 0f
        val totalHeightPx = layout.size.height.toFloat() +
            if (romanLayout != null) romanGapPx + romanHeightPx else 0f

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(with(density) { totalHeightPx.toDp() })
                .drawWithCache {
                    val position = if (isActive) positionState.value + offsetMs else -1L
                    onDrawBehind {
                        if (!isActive) {
                            val color = if (isPastLine) {
                                Cream.copy(alpha = 0.78f)
                            } else {
                                Cream.copy(alpha = 0.62f)
                            }
                            drawText(layout, color = color)
                            romanLayout?.let { roman ->
                                drawText(
                                    roman,
                                    topLeft = Offset(0f, layout.size.height.toFloat() + romanGapPx),
                                    color = Muted.copy(alpha = 0.75f),
                                )
                            }
                            return@onDrawBehind
                        }

                        val start = line.startMs ?: 0
                        val end = line.endMs ?: start
                        val progress = amllWordProgress(position, start, end, reduceMotion)

                        if (glow) {
                            val halo = Gold.copy(alpha = 0.14f)
                            drawText(layout, topLeft = Offset(-glowOffsetPx, 0f), color = halo)
                            drawText(layout, topLeft = Offset(glowOffsetPx, 0f), color = halo)
                            drawText(layout, topLeft = Offset(0f, -glowOffsetPx), color = halo)
                            drawText(layout, topLeft = Offset(0f, glowOffsetPx), color = halo)
                        }

                        romanLayout?.let { roman ->
                            drawText(
                                roman,
                                topLeft = Offset(0f, layout.size.height.toFloat() + romanGapPx),
                                color = Gold.copy(alpha = 0.75f),
                            )
                        }
                        drawText(layout, color = Cream.copy(alpha = 0.62f))
                        val totalChars = line.text.length.coerceAtLeast(1)
                        for (lineIndex in 0 until layout.lineCount) {
                            val lineStartChar = layout.getLineStart(lineIndex).toFloat()
                            val lineEndChar = layout.getLineEnd(lineIndex).toFloat()
                            val lineChars = (lineEndChar - lineStartChar).coerceAtLeast(1f)
                            val lineProgress = ((progress * totalChars - lineStartChar) / lineChars)
                                .coerceIn(0f, 1f)
                            if (lineProgress > 0f) {
                                val left = layout.getLineLeft(lineIndex)
                                val lineWidth = layout.getLineRight(lineIndex) - left
                                val solidRight = left + lineWidth * lineProgress
                                clipRect(left = left, right = solidRight) {
                                    drawText(layout, color = Gold)
                                }
                                val softWidth = lineWidth * SOFT_EDGE_FRACTION
                                val softRight = (solidRight + softWidth).coerceAtMost(
                                    left + lineWidth,
                                )
                                if (softRight > solidRight) {
                                    clipRect(left = solidRight, right = softRight) {
                                        drawText(
                                            layout,
                                            brush = Brush.horizontalGradient(
                                                colors = listOf(Gold, Gold.copy(alpha = 0f)),
                                                startX = solidRight,
                                                endX = softRight,
                                            ),
                                        )
                                    }
                                }
                            }
                        }
                    }
                },
        )
    }
}
