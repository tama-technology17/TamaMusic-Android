package com.tamamusic.ui.player

import com.tamamusic.ui.player.lyrics.karaokeLineBreaks
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricsLayoutTest {

    @Test
    fun packsSegmentsIntoFittingLines() {
        val breaks = karaokeLineBreaks(
            segmentWidthsPx = listOf(100f, 100f, 100f, 60f),
            maxWidthPx = 250f,
        )
        assertEquals(listOf(listOf(0, 1), listOf(2, 3)), breaks)
    }

    @Test
    fun singleLongLineWrapsInsteadOfOverflowing() {
        // Simulates a long English lyric line: many segments must wrap.
        val breaks = karaokeLineBreaks(
            segmentWidthsPx = List(12) { 90f },
            maxWidthPx = 360f,
        )
        assertEquals(3, breaks.size)
        assertTrue(breaks.all { it.size == 4 })
    }

    @Test
    fun emptyLineHasNoBreaks() {
        assertTrue(karaokeLineBreaks(emptyList(), 300f).isEmpty())
    }

    @Test
    fun oversizedSegmentStaysAloneOnItsLine() {
        val breaks = karaokeLineBreaks(
            segmentWidthsPx = listOf(50f, 500f, 50f),
            maxWidthPx = 300f,
        )
        assertEquals(listOf(listOf(0), listOf(1), listOf(2)), breaks)
    }
}
