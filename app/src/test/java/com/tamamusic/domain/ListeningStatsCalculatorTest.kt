package com.tamamusic.domain

import com.tamamusic.domain.model.DayTrackBucket
import com.tamamusic.domain.model.ListeningStatsCalculator
import com.tamamusic.domain.model.StatsPeriod
import com.tamamusic.util.formatListeningDuration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId

class ListeningStatsCalculatorTest {

    private val zone: ZoneId = ZoneId.of("Asia/Jakarta")

    // 2026-12-14 is a Monday; 2026-12-16 is a Wednesday.
    private val today: LocalDate = LocalDate.of(2026, 12, 16)

    private fun nowMs(date: LocalDate = today): Long =
        date.atTime(12, 0).atZone(zone).toInstant().toEpochMilli()

    private fun bucket(
        date: LocalDate,
        trackId: String = "t1",
        title: String = "Hujan",
        artist: String = "Hujan Band",
        artistId: String? = "artist-1",
        album: String? = "Album A",
        albumId: String? = "album-1",
        plays: Int = 1,
        playedMs: Long = 60_000L,
        completedPlays: Int = 0,
        lastPlayedMs: Long = date.toEpochDay() * 86_400_000L,
        genre: String? = null,
    ) = DayTrackBucket(
        trackId = trackId,
        title = title,
        artist = artist,
        artistId = artistId,
        album = album,
        albumId = albumId,
        artworkUrl = "https://img/$trackId",
        durationSeconds = 200,
        plays = plays,
        playedMs = playedMs,
        completedPlays = completedPlays,
        maxSessionMs = playedMs,
        lastPlayedMs = lastPlayedMs,
        genre = genre,
    )

    private fun snapshot(
        days: Map<LocalDate, List<DayTrackBucket>>,
        period: StatsPeriod,
        date: LocalDate = today,
    ) = ListeningStatsCalculator.snapshot(days, period, zone, nowMs(date))

    @Test
    fun weekStartsOnMonday() {
        val start = ListeningStatsCalculator.periodStart(
            StatsPeriod.THIS_WEEK, today, today,
        )
        assertEquals(LocalDate.of(2026, 12, 14), start)
        assertEquals(DayOfWeek.MONDAY, start.dayOfWeek)
    }

    @Test
    fun monthAndYearStartAtPeriodBoundary() {
        assertEquals(
            LocalDate.of(2026, 12, 1),
            ListeningStatsCalculator.periodStart(StatsPeriod.THIS_MONTH, today, today),
        )
        assertEquals(
            LocalDate.of(2026, 1, 1),
            ListeningStatsCalculator.periodStart(StatsPeriod.THIS_YEAR, today, today),
        )
    }

    @Test
    fun monthWindowExcludesPreviousMonth() {
        val days = mapOf(
            LocalDate.of(2026, 11, 30) to listOf(
                bucket(LocalDate.of(2026, 11, 30), plays = 9, playedMs = 900_000L),
            ),
            today to listOf(bucket(today, plays = 2, playedMs = 120_000L)),
        )
        val result = snapshot(days, StatsPeriod.THIS_MONTH)
        assertEquals(2, result.totalPlays)
        assertEquals(120_000L, result.totalPlayedMs)
    }

    @Test
    fun totalsSumPlayedMsAndUniqueCountsAcrossDays() {
        val monday = LocalDate.of(2026, 12, 14)
        val tuesday = LocalDate.of(2026, 12, 15)
        val days = mapOf(
            monday to listOf(
                bucket(monday, trackId = "t1", plays = 2, playedMs = 100_000L),
                bucket(
                    monday, trackId = "t2", title = "Pagi", artist = "Band Lain",
                    artistId = "artist-2", album = "Album B", albumId = "album-2",
                    plays = 1, playedMs = 50_000L,
                ),
            ),
            tuesday to listOf(
                bucket(tuesday, trackId = "t1", plays = 3, playedMs = 150_000L),
            ),
        )
        val result = snapshot(days, StatsPeriod.THIS_WEEK)
        assertEquals(6, result.totalPlays)
        assertEquals(300_000L, result.totalPlayedMs)
        assertEquals(2, result.uniqueTracks)
        assertEquals(2, result.uniqueArtists)
        assertEquals(2, result.uniqueAlbums)
        assertEquals("t1", result.topTracks.first().track.id)
        assertEquals(5, result.topTracks.first().plays)
        assertEquals(250_000L, result.topTracks.first().playedMs)
    }

    @Test
    fun rankingBreaksTiesByPlayedMsThenRecency() {
        val older = LocalDate.of(2026, 12, 14)
        val days = mapOf(
            older to listOf(
                bucket(
                    older, trackId = "a", title = "A", plays = 2,
                    playedMs = 100_000L, lastPlayedMs = 1_000L,
                ),
                bucket(
                    older, trackId = "b", title = "B", plays = 2,
                    playedMs = 200_000L, lastPlayedMs = 2_000L,
                ),
                bucket(
                    older, trackId = "c", title = "C", plays = 2,
                    playedMs = 200_000L, lastPlayedMs = 3_000L,
                ),
            ),
        )
        val result = snapshot(days, StatsPeriod.THIS_MONTH, older)
        assertEquals(listOf("c", "b", "a"), result.topTracks.map { it.track.id })
    }

    @Test
    fun artistGroupingMergesByArtistIdAcrossNameVariants() {
        val days = mapOf(
            today to listOf(
                bucket(today, trackId = "t1", artist = "Hujan Band", artistId = "artist-1"),
                bucket(
                    today, trackId = "t2", title = "Badai", artist = "Hujan Band ft. Bintang",
                    artistId = "artist-1", plays = 2, playedMs = 30_000L,
                ),
            ),
        )
        val result = snapshot(days, StatsPeriod.THIS_MONTH)
        assertEquals(1, result.uniqueArtists)
        assertEquals(1, result.topArtists.size)
        assertEquals(3, result.topArtists.first().plays)
    }

    @Test
    fun albumNullIsSkippedInAlbumRankingButCountedAsTrack() {
        val days = mapOf(
            today to listOf(bucket(today, album = null, albumId = null)),
        )
        val result = snapshot(days, StatsPeriod.THIS_MONTH)
        assertEquals(1, result.uniqueTracks)
        assertEquals(0, result.uniqueAlbums)
        assertTrue(result.topAlbums.isEmpty())
        assertEquals(1, result.topTracks.size)
    }

    @Test
    fun completionRateAndAveragePerDay() {
        val days = mapOf(
            today to listOf(
                bucket(today, plays = 4, playedMs = 160_000L, completedPlays = 3),
            ),
        )
        val result = snapshot(days, StatsPeriod.THIS_MONTH)
        assertEquals(0.75f, result.completionRate, 0.001f)
        // December 1..16 inclusive is 16 elapsed days.
        assertEquals(10_000L, result.avgPlayedMsPerDay)
    }

    @Test
    fun mostActiveDayIsTheHighestPlayedDay() {
        val monday = LocalDate.of(2026, 12, 14)
        val tuesday = LocalDate.of(2026, 12, 15)
        val days = mapOf(
            monday to listOf(bucket(monday, playedMs = 60_000L)),
            tuesday to listOf(bucket(tuesday, playedMs = 600_000L)),
        )
        val result = snapshot(days, StatsPeriod.THIS_WEEK)
        assertEquals(tuesday, result.mostActiveDay?.date)
        assertEquals(600_000L, result.mostActiveDay?.playedMs)
    }

    @Test
    fun dailySeriesLengthsFollowThePeriod() {
        val monday = LocalDate.of(2026, 12, 14)
        val days = mapOf(today to listOf(bucket(today)))

        assertEquals(3, snapshot(days, StatsPeriod.THIS_WEEK).dailySeries.size)
        assertEquals(monday, snapshot(days, StatsPeriod.THIS_WEEK).dailySeries.first().date)

        assertEquals(16, snapshot(days, StatsPeriod.THIS_MONTH).dailySeries.size)

        val yearSeries = snapshot(days, StatsPeriod.THIS_YEAR).dailySeries
        assertEquals(12, yearSeries.size)
        assertEquals(LocalDate.of(2026, 12, 1), yearSeries.last().date)
        assertEquals(60_000L, yearSeries.last().playedMs)

        val longHistory = mapOf(LocalDate.of(2026, 1, 1) to listOf(bucket(LocalDate.of(2026, 1, 1))))
        val allSeries = snapshot(longHistory, StatsPeriod.ALL).dailySeries
        assertEquals(30, allSeries.size)
        assertEquals(today, allSeries.last().date)
    }

    @Test
    fun futureDatedBucketsAreIgnored() {
        val tomorrow = today.plusDays(1)
        val days = mapOf(
            today to listOf(bucket(today, plays = 1)),
            tomorrow to listOf(bucket(tomorrow, plays = 99, playedMs = 9_900_000L)),
        )
        val result = snapshot(days, StatsPeriod.THIS_MONTH)
        assertEquals(1, result.totalPlays)
    }

    @Test
    fun genreRankingOnlyCountsRealGenreValues() {
        val days = mapOf(
            today to listOf(
                bucket(today, trackId = "t1", genre = "Pop"),
                bucket(today, trackId = "t2", title = "Lain", genre = "pop", plays = 2),
                bucket(today, trackId = "t3", title = "Tanpa Genre", genre = null, plays = 5),
            ),
        )
        val result = snapshot(days, StatsPeriod.THIS_MONTH)
        assertEquals(1, result.topGenres.size)
        assertEquals(3, result.topGenres.first().plays)
    }

    @Test
    fun mergedBucketSumsCountsAndKeepsFreshestMetadata() {
        val first = bucket(today, title = "Judul Lama", plays = 1, playedMs = 10_000L, lastPlayedMs = 100L)
        val second = bucket(
            today, title = "Judul Baru", plays = 2, playedMs = 20_000L,
            completedPlays = 1, lastPlayedMs = 200L,
        )
        val merged = first.mergedWith(second)
        assertEquals(3, merged.plays)
        assertEquals(30_000L, merged.playedMs)
        assertEquals(1, merged.completedPlays)
        assertEquals(20_000L, merged.maxSessionMs)
        assertEquals("Judul Baru", merged.title)

        // A later but blank title must not erase the known one.
        val blankTitle = second.copy(title = "", lastPlayedMs = 300L)
        assertEquals("Judul Lama", first.mergedWith(blankTitle).title)
    }

    @Test
    fun emptyInputProducesZeroSnapshotWithPeriodStart() {
        val result = snapshot(emptyMap(), StatsPeriod.THIS_MONTH)
        assertEquals(0, result.totalPlays)
        assertEquals(0L, result.totalPlayedMs)
        assertEquals(LocalDate.of(2026, 12, 1), result.startDate)
        assertTrue(result.topTracks.isEmpty())
        assertEquals(null, result.mostActiveDay)
    }

    @Test
    fun listeningDurationFormattingIsFlooredIndonesian() {
        assertEquals("0 menit", formatListeningDuration(0L))
        assertEquals("45 detik", formatListeningDuration(45_000L))
        assertEquals("1 menit", formatListeningDuration(119_999L))
        assertEquals("12 menit", formatListeningDuration(12L * 60_000L))
        assertEquals("1 jam", formatListeningDuration(3_600_000L))
        assertEquals("12 jam 34 menit", formatListeningDuration(12L * 3_600_000L + 34L * 60_000L))
    }
}
