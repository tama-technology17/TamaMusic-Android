package com.tamamusic.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricsTest {

    private val request = LyricsRequest(
        trackId = "abc123",
        title = "Hello",
        artist = "Adele",
        album = "25",
        durationMs = 295_000L,
    )

    @Test
    fun metadataMatchesWithinTolerance() {
        assertTrue(
            LyricsValidator.metadataMatches(
                candidateTitle = "Hello (Remastered 2015)",
                candidateArtist = "Adele",
                candidateDurationSeconds = 296.0,
                request = request,
            ),
        )
        assertFalse(
            LyricsValidator.metadataMatches(
                candidateTitle = "Hello",
                candidateArtist = "Adele",
                candidateDurationSeconds = 260.0,
                request = request,
            ),
        )
        assertFalse(
            LyricsValidator.metadataMatches(
                candidateTitle = "Rolling in the Deep",
                candidateArtist = "Adele",
                candidateDurationSeconds = 295.0,
                request = request,
            ),
        )
    }

    @Test
    fun validatorRejectsNonMonotonicTimestamps() {
        val document = LyricsDocument(
            trackId = request.trackId,
            providerId = "test",
            providerName = "Test",
            syncLevel = LyricsSyncLevel.LINE,
            lines = listOf(
                LyricsLine(text = "first", startMs = 2_000, endMs = 3_000),
                LyricsLine(text = "second", startMs = 1_000, endMs = 2_500),
            ),
        )
        assertFalse(LyricsValidator.isValid(document, request))
    }

    @Test
    fun positioningFindsActiveLine() {
        val lines = listOf(
            LyricsLine(text = "one", startMs = 0, endMs = 1_000),
            LyricsLine(text = "two", startMs = 1_000, endMs = 2_000),
            LyricsLine(text = "three", startMs = 2_000, endMs = 3_000),
        )
        assertEquals(1, LyricsPositioning.activeLineIndex(lines, 1_500L))
        assertEquals(-1, LyricsPositioning.activeLineIndex(lines, -1L))
    }
}
