package com.tamamusic.domain

import com.tamamusic.domain.model.LyricsLine
import com.tamamusic.domain.model.LyricsPositioning
import org.junit.Assert.assertEquals
import org.junit.Test

class LyricsPositioningTest {

    private val lines = listOf(
        LyricsLine(text = "a", startMs = 1_000, endMs = 3_000),
        LyricsLine(text = "b", startMs = 5_000, endMs = 7_000),
        LyricsLine(text = "c", startMs = 5_000, endMs = 8_000),
        LyricsLine(text = "d", startMs = 12_000, endMs = 14_000),
    )

    @Test
    fun beforeFirstLineIsMinusOne() {
        assertEquals(-1, LyricsPositioning.activeLineIndex(lines, 0))
        assertEquals(-1, LyricsPositioning.activeLineIndex(lines, 999))
    }

    @Test
    fun exactTimestampSelectsThatLine() {
        assertEquals(0, LyricsPositioning.activeLineIndex(lines, 1_000))
        assertEquals(2, LyricsPositioning.activeLineIndex(lines, 5_000))
        assertEquals(3, LyricsPositioning.activeLineIndex(lines, 12_000))
    }

    @Test
    fun betweenLinesKeepsPreviousLine() {
        assertEquals(0, LyricsPositioning.activeLineIndex(lines, 4_999))
        assertEquals(2, LyricsPositioning.activeLineIndex(lines, 11_999))
    }

    @Test
    fun duplicateTimestampsSelectLastDuplicate() {
        assertEquals(2, LyricsPositioning.activeLineIndex(lines, 6_000))
    }

    @Test
    fun afterLastLineKeepsLastLine() {
        assertEquals(3, LyricsPositioning.activeLineIndex(lines, 999_999))
    }

    @Test
    fun emptyDocumentIsMinusOne() {
        assertEquals(-1, LyricsPositioning.activeLineIndex(emptyList(), 5_000))
    }

    @Test
    fun untimedLinesNeverBecomeActive() {
        val plain = listOf(
            LyricsLine(text = "a"),
            LyricsLine(text = "b"),
        )
        assertEquals(-1, LyricsPositioning.activeLineIndex(plain, 5_000))
    }

    @Test
    fun precomputedStartsUseSameUpperBound() {
        val starts = longArrayOf(1_000, 5_000, 5_000, 12_000)
        assertEquals(-1, LyricsPositioning.activeIndex(starts, 0))
        assertEquals(0, LyricsPositioning.activeIndex(starts, 1_000))
        assertEquals(2, LyricsPositioning.activeIndex(starts, 6_000))
        assertEquals(3, LyricsPositioning.activeIndex(starts, 60_000))
        assertEquals(-1, LyricsPositioning.activeIndex(longArrayOf(), 1_000))
    }
}
