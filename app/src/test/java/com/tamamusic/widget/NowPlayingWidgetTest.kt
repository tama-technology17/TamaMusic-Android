package com.tamamusic.widget

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NowPlayingWidgetTest {

    private val snapshot = NowPlayingWidgetSnapshot(
        trackId = "dQw4w9WgXcQ",
        title = "Never Gonna Give You Up",
        artist = "Rick Astley",
        artworkUrl = "https://example.com/art.jpg",
        isPlaying = true,
        isBuffering = false,
        positionMs = 42_000L,
        durationMs = 213_000L,
        updatedAtMs = 1_000_000L,
    )

    @Test
    fun codecRoundTripsSnapshot() {
        assertEquals(snapshot, NowPlayingWidgetCodec.decode(NowPlayingWidgetCodec.encode(snapshot)))
    }

    @Test
    fun codecHandlesEmptyAndInvalidInput() {
        assertNull(NowPlayingWidgetCodec.decode(null))
        assertNull(NowPlayingWidgetCodec.decode(""))
        assertNull(NowPlayingWidgetCodec.decode("not json"))
        val empty = NowPlayingWidgetSnapshot()
        assertEquals(empty, NowPlayingWidgetCodec.decode(NowPlayingWidgetCodec.encode(empty)))
        assertFalse(empty.hasTrack)
        assertTrue(snapshot.hasTrack)
    }

    @Test
    fun formatTimePadsSecondsAndHandlesUnknown() {
        assertEquals("0:00", WidgetFormat.formatTime(-5L))
        assertEquals("0:07", WidgetFormat.formatTime(7_000L))
        assertEquals("1:05", WidgetFormat.formatTime(65_000L))
        assertEquals("3:33", WidgetFormat.formatTime(213_000L))
        assertEquals("1:00:05", WidgetFormat.formatTime(3_605_000L))
    }

    @Test
    fun progressIsClampedToThousandths() {
        assertEquals(0, WidgetFormat.progressPermille(-1L, 200_000L))
        assertEquals(0, WidgetFormat.progressPermille(10_000L, 0L))
        assertEquals(500, WidgetFormat.progressPermille(100_000L, 200_000L))
        assertEquals(1000, WidgetFormat.progressPermille(300_000L, 200_000L))
    }

    @Test
    fun effectivePositionAdvancesOnlyWhilePlaying() {
        val playing = snapshot.copy(positionMs = 10_000L, updatedAtMs = 1_000L)
        assertEquals(19_000L, WidgetFormat.effectivePositionMs(playing, nowMs = 10_000L))
        assertEquals(
            213_000L,
            WidgetFormat.effectivePositionMs(playing, nowMs = 999_999L),
        )
        val paused = playing.copy(isPlaying = false)
        assertEquals(10_000L, WidgetFormat.effectivePositionMs(paused, nowMs = 10_000L))
        // A clock that moved backwards never rewinds playback position.
        assertEquals(10_000L, WidgetFormat.effectivePositionMs(playing, nowMs = 0L))
    }

    @Test
    fun publisherSkipsUnchangedPlayingTicksButPublishesStateAndPeriodicProgress() {
        val lastPublishedAt = 100_000L
        val next = snapshot.copy(positionMs = 42_500L, updatedAtMs = 101_000L)

        assertFalse(
            WidgetUpdatePolicy.shouldPublish(
                previous = snapshot,
                next = next,
                lastPublishedAtMs = lastPublishedAt,
                nowMs = 101_000L,
            ),
        )
        assertTrue(
            WidgetUpdatePolicy.shouldPublish(
                previous = snapshot,
                next = next.copy(isPlaying = false),
                lastPublishedAtMs = lastPublishedAt,
                nowMs = 101_000L,
            ),
        )
        assertTrue(
            WidgetUpdatePolicy.shouldPublish(
                previous = snapshot,
                next = next.copy(title = "Another Song"),
                lastPublishedAtMs = lastPublishedAt,
                nowMs = 101_000L,
            ),
        )
        assertTrue(
            WidgetUpdatePolicy.shouldPublish(
                previous = snapshot,
                next = next.copy(positionMs = 90_000L),
                lastPublishedAtMs = lastPublishedAt,
                nowMs = 101_000L,
            ),
        )
        assertTrue(
            WidgetUpdatePolicy.shouldPublish(
                previous = snapshot,
                next = next,
                lastPublishedAtMs = lastPublishedAt,
                nowMs = lastPublishedAt + WidgetUpdatePolicy.PROGRESS_INTERVAL_MS,
            ),
        )
    }
}
