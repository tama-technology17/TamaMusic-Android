package com.tamamusic.domain.model

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** Calendar windows offered on the statistics page. */
enum class StatsPeriod {
    THIS_WEEK,
    THIS_MONTH,
    THIS_YEAR,
    ALL,
}

/**
 * Accumulated listening for one track on one calendar day. Written by
 * `ListeningStatsStore` beside the raw listening history; the raw history is
 * capped at 200 events, so these buckets are what make month/year totals
 * possible without growing that store.
 *
 * [genre] stays null until a source actually provides genre metadata;
 * nothing here ever guesses a genre from titles or artist names.
 */
data class DayTrackBucket(
    val trackId: String,
    val title: String,
    val artist: String,
    val artistId: String?,
    val album: String?,
    val albumId: String?,
    val artworkUrl: String?,
    val durationSeconds: Int?,
    val plays: Int,
    val playedMs: Long,
    val completedPlays: Int,
    val maxSessionMs: Long,
    val lastPlayedMs: Long,
    val genre: String? = null,
) {
    fun toTrack(): Track = Track(
        id = trackId,
        title = title.ifBlank { "Tanpa judul" },
        artist = artist.ifBlank { "Artis tidak dikenal" },
        artistId = artistId,
        album = album,
        albumId = albumId,
        artworkUrl = artworkUrl,
        durationSeconds = durationSeconds,
        explicit = false,
    )

    /** Folds one more play into this bucket, keeping the freshest metadata. */
    fun mergedWith(other: DayTrackBucket): DayTrackBucket {
        require(trackId == other.trackId) { "Cannot merge buckets of different tracks" }
        val freshest = if (other.lastPlayedMs >= lastPlayedMs) other else this
        return copy(
            title = freshest.title.takeIf { it.isNotBlank() } ?: title,
            artist = freshest.artist.takeIf { it.isNotBlank() } ?: artist,
            artistId = freshest.artistId ?: artistId,
            album = freshest.album ?: album,
            albumId = freshest.albumId ?: albumId,
            artworkUrl = freshest.artworkUrl ?: artworkUrl,
            durationSeconds = freshest.durationSeconds ?: durationSeconds,
            plays = plays + other.plays,
            playedMs = playedMs + other.playedMs,
            completedPlays = completedPlays + other.completedPlays,
            maxSessionMs = maxOf(maxSessionMs, other.maxSessionMs),
            lastPlayedMs = maxOf(lastPlayedMs, other.lastPlayedMs),
            genre = freshest.genre ?: genre,
        )
    }
}

data class RankedTrack(
    val track: Track,
    val plays: Int,
    val playedMs: Long,
    val completedPlays: Int,
    val maxSessionMs: Long,
    val lastPlayedMs: Long,
)

data class RankedArtist(
    val name: String,
    val artistId: String?,
    val artworkUrl: String?,
    val plays: Int,
    val playedMs: Long,
    val lastPlayedMs: Long,
)

data class RankedAlbum(
    val title: String,
    val artist: String,
    val albumId: String?,
    val artworkUrl: String?,
    val plays: Int,
    val playedMs: Long,
    val lastPlayedMs: Long,
)

data class RankedGenre(
    val genre: String,
    val plays: Int,
    val playedMs: Long,
    val lastPlayedMs: Long,
)

/** One plotted point of the daily chart. For [StatsPeriod.THIS_YEAR] the
 *  date is the first day of the plotted month. */
data class StatsDailyPoint(
    val date: LocalDate,
    val playedMs: Long,
    val plays: Int,
)

data class ListeningStatsSnapshot(
    val period: StatsPeriod,
    val startDate: LocalDate,
    val endDate: LocalDate,
    val totalPlayedMs: Long = 0L,
    val totalPlays: Int = 0,
    val completedPlays: Int = 0,
    val uniqueTracks: Int = 0,
    val uniqueArtists: Int = 0,
    val uniqueAlbums: Int = 0,
    val avgPlayedMsPerDay: Long = 0L,
    val mostActiveDay: StatsDailyPoint? = null,
    val dailySeries: List<StatsDailyPoint> = emptyList(),
    val topTracks: List<RankedTrack> = emptyList(),
    val topArtists: List<RankedArtist> = emptyList(),
    val topAlbums: List<RankedAlbum> = emptyList(),
    val topGenres: List<RankedGenre> = emptyList(),
) {
    val completionRate: Float
        get() = if (totalPlays > 0) completedPlays.toFloat() / totalPlays.toFloat() else 0f

    companion object {
        fun empty(period: StatsPeriod, today: LocalDate): ListeningStatsSnapshot =
            ListeningStatsSnapshot(
                period = period,
                startDate = ListeningStatsCalculator.periodStart(period, today, today),
                endDate = today,
            )
    }
}

/**
 * Pure aggregation over per-day track buckets. No Android types, no clock
 * reads beyond the [nowMs] parameter, so every boundary rule is unit-tested.
 *
 * Definitions used across the page:
 * - "waktu didengar" is the sum of actually played milliseconds, never the
 *   nominal track duration;
 * - one "putar" is one recorded session (the store only keeps sessions of
 *   at least 5 seconds, matching `PlayerManager`);
 * - rankings sort by plays, then played time, then most recent play.
 */
object ListeningStatsCalculator {

    const val TOP_LIMIT = 5
    const val ALL_CHART_DAYS = 30

    fun periodStart(period: StatsPeriod, today: LocalDate, earliest: LocalDate): LocalDate =
        when (period) {
            // Monday-start week computed from ISO day-of-week directly:
            // locale week data for id_ID starts on Sunday, which is not the
            // convention "minggu ini" uses for Indonesian users.
            StatsPeriod.THIS_WEEK ->
                today.minusDays((today.dayOfWeek.value - 1).toLong())
            StatsPeriod.THIS_MONTH -> today.withDayOfMonth(1)
            StatsPeriod.THIS_YEAR -> today.withDayOfYear(1)
            StatsPeriod.ALL -> earliest
        }

    fun snapshot(
        days: Map<LocalDate, List<DayTrackBucket>>,
        period: StatsPeriod,
        zone: ZoneId,
        nowMs: Long = System.currentTimeMillis(),
        topLimit: Int = TOP_LIMIT,
    ): ListeningStatsSnapshot {
        val today = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()
        val earliest = days.keys.minOrNull() ?: today
        val start = periodStart(period, today, earliest)

        // Buckets after "today" can only be clock skew; they belong to no
        // closed period yet, so they are not counted anywhere.
        val window = days.entries
            .filter { (date, _) -> !date.isBefore(start) && !date.isAfter(today) }
            .sortedBy { it.key }

        var totalPlayedMs = 0L
        var totalPlays = 0
        var completedPlays = 0

        val trackAgg = LinkedHashMap<String, MutableTrackAgg>()
        val artistAgg = LinkedHashMap<String, MutableArtistAgg>()
        val albumAgg = LinkedHashMap<String, MutableAlbumAgg>()
        val genreAgg = LinkedHashMap<String, MutableGenreAgg>()
        val dayTotals = LinkedHashMap<LocalDate, StatsDailyPoint>()

        window.forEach { (date, buckets) ->
            var dayMs = 0L
            var dayPlays = 0
            buckets.forEach { bucket ->
                totalPlayedMs += bucket.playedMs
                totalPlays += bucket.plays
                completedPlays += bucket.completedPlays
                dayMs += bucket.playedMs
                dayPlays += bucket.plays

                trackAgg.getOrPut(bucket.trackId) { MutableTrackAgg(bucket) }.add(bucket)

                val primary = bucket.artist.substringBefore(",").trim()
                    .ifBlank { bucket.artist }
                val artistKey = bucket.artistId?.takeIf { it.isNotBlank() }
                    ?: "name:${primary.lowercase()}"
                artistAgg.getOrPut(artistKey) { MutableArtistAgg(artistKey, bucket) }.add(bucket)

                val albumName = bucket.album?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
                if (albumName != null) {
                    val albumKey = bucket.albumId?.takeIf { it.isNotBlank() }
                        ?: "name:$albumName|${primary.lowercase()}"
                    albumAgg.getOrPut(albumKey) { MutableAlbumAgg(bucket) }.add(bucket)
                }

                val genre = bucket.genre?.trim()?.takeIf { it.isNotEmpty() }
                if (genre != null) {
                    val genreKey = genre.lowercase()
                    genreAgg.getOrPut(genreKey) { MutableGenreAgg(genre) }.add(bucket)
                }
            }
            dayTotals[date] = StatsDailyPoint(date, dayMs, dayPlays)
        }

        val topTracks = trackAgg.values
            .map { it.toRanked() }
            .sortedWith(trackRankOrder)
            .take(topLimit)
        val topArtists = artistAgg.values
            .map { it.toRanked() }
            .sortedWith(
                compareByDescending<RankedArtist> { it.plays }
                    .thenByDescending { it.playedMs }
                    .thenByDescending { it.lastPlayedMs }
                    .thenBy { it.name.lowercase() },
            )
            .take(topLimit)
        val topAlbums = albumAgg.values
            .map { it.toRanked() }
            .sortedWith(
                compareByDescending<RankedAlbum> { it.plays }
                    .thenByDescending { it.playedMs }
                    .thenByDescending { it.lastPlayedMs }
                    .thenBy { it.title.lowercase() },
            )
            .take(topLimit)
        val topGenres = genreAgg.values
            .map { it.toRanked() }
            .sortedWith(
                compareByDescending<RankedGenre> { it.plays }
                    .thenByDescending { it.playedMs }
                    .thenByDescending { it.lastPlayedMs }
                    .thenBy { it.genre.lowercase() },
            )
            .take(topLimit)

        val elapsedDays = (ChronoUnit.DAYS.between(start, today) + 1L).coerceAtLeast(1L)
        val mostActiveDay = dayTotals.values.maxWithOrNull(
            compareBy<StatsDailyPoint> { it.playedMs }.thenBy { it.date },
        )?.takeIf { it.playedMs > 0L }

        return ListeningStatsSnapshot(
            period = period,
            startDate = start,
            endDate = today,
            totalPlayedMs = totalPlayedMs,
            totalPlays = totalPlays,
            completedPlays = completedPlays,
            uniqueTracks = trackAgg.size,
            uniqueArtists = artistAgg.size,
            uniqueAlbums = albumAgg.size,
            avgPlayedMsPerDay = if (elapsedDays > 0L) totalPlayedMs / elapsedDays else 0L,
            mostActiveDay = mostActiveDay,
            dailySeries = buildDailySeries(period, start, today, earliest, dayTotals),
            topTracks = topTracks,
            topArtists = topArtists,
            topAlbums = topAlbums,
            topGenres = topGenres,
        )
    }

    private val trackRankOrder = compareByDescending<RankedTrack> { it.plays }
        .thenByDescending { it.playedMs }
        .thenByDescending { it.lastPlayedMs }
        .thenBy { it.track.title.lowercase() }

    private fun buildDailySeries(
        period: StatsPeriod,
        start: LocalDate,
        today: LocalDate,
        earliest: LocalDate,
        dayTotals: Map<LocalDate, StatsDailyPoint>,
    ): List<StatsDailyPoint> {
        fun point(date: LocalDate): StatsDailyPoint =
            dayTotals[date] ?: StatsDailyPoint(date, 0L, 0)

        return when (period) {
            StatsPeriod.THIS_WEEK,
            StatsPeriod.THIS_MONTH,
            -> generateSequence(start) { it.plusDays(1) }
                .takeWhile { !it.isAfter(today) }
                .map(::point)
                .toList()

            StatsPeriod.THIS_YEAR -> {
                val firstOfYear = today.withDayOfYear(1)
                (1..today.monthValue).map { month ->
                    val monthStart = firstOfYear.plusMonths((month - 1).toLong())
                    val monthEnd = monthStart.plusMonths(1).minusDays(1)
                    val inMonth = dayTotals.values.filter {
                        !it.date.isBefore(monthStart) && !it.date.isAfter(monthEnd)
                    }
                    StatsDailyPoint(
                        date = monthStart,
                        playedMs = inMonth.sumOf { it.playedMs },
                        plays = inMonth.sumOf { it.plays },
                    )
                }
            }

            StatsPeriod.ALL -> {
                val windowStart = maxOf(earliest, today.minusDays((ALL_CHART_DAYS - 1).toLong()))
                generateSequence(windowStart) { it.plusDays(1) }
                    .takeWhile { !it.isAfter(today) }
                    .map(::point)
                    .toList()
            }
        }
    }

    private class MutableTrackAgg(seed: DayTrackBucket) {
        var latest: DayTrackBucket = seed
        var plays = 0
        var playedMs = 0L
        var completedPlays = 0
        var maxSessionMs = 0L
        var lastPlayedMs = 0L

        fun add(bucket: DayTrackBucket) {
            plays += bucket.plays
            playedMs += bucket.playedMs
            completedPlays += bucket.completedPlays
            maxSessionMs = maxOf(maxSessionMs, bucket.maxSessionMs)
            if (bucket.lastPlayedMs >= latest.lastPlayedMs) latest = bucket
            lastPlayedMs = maxOf(lastPlayedMs, bucket.lastPlayedMs)
        }

        fun toRanked(): RankedTrack = RankedTrack(
            track = latest.toTrack(),
            plays = plays,
            playedMs = playedMs,
            completedPlays = completedPlays,
            maxSessionMs = maxSessionMs,
            lastPlayedMs = lastPlayedMs,
        )
    }

    private class MutableArtistAgg(
        private val key: String,
        seed: DayTrackBucket,
    ) {
        var latest: DayTrackBucket = seed
        var plays = 0
        var playedMs = 0L
        var lastPlayedMs = 0L

        fun add(bucket: DayTrackBucket) {
            plays += bucket.plays
            playedMs += bucket.playedMs
            if (bucket.lastPlayedMs >= latest.lastPlayedMs) latest = bucket
            lastPlayedMs = maxOf(lastPlayedMs, bucket.lastPlayedMs)
        }

        fun toRanked(): RankedArtist {
            val primary = latest.artist.substringBefore(",").trim()
                .ifBlank { latest.artist }
                .ifBlank { "Artis tidak dikenal" }
            return RankedArtist(
                name = primary,
                artistId = latest.artistId,
                artworkUrl = latest.artworkUrl,
                plays = plays,
                playedMs = playedMs,
                lastPlayedMs = lastPlayedMs,
            )
        }

        @Suppress("unused")
        val unusedKey: String get() = key
    }

    private class MutableAlbumAgg(seed: DayTrackBucket) {
        var latest: DayTrackBucket = seed
        var plays = 0
        var playedMs = 0L
        var lastPlayedMs = 0L

        fun add(bucket: DayTrackBucket) {
            plays += bucket.plays
            playedMs += bucket.playedMs
            if (bucket.lastPlayedMs >= latest.lastPlayedMs) latest = bucket
            lastPlayedMs = maxOf(lastPlayedMs, bucket.lastPlayedMs)
        }

        fun toRanked(): RankedAlbum = RankedAlbum(
            title = latest.album?.trim().orEmpty(),
            artist = latest.artist,
            albumId = latest.albumId,
            artworkUrl = latest.artworkUrl,
            plays = plays,
            playedMs = playedMs,
            lastPlayedMs = lastPlayedMs,
        )
    }

    private class MutableGenreAgg(seedGenre: String) {
        var display: String = seedGenre
        var plays = 0
        var playedMs = 0L
        var lastPlayedMs = 0L

        fun add(bucket: DayTrackBucket) {
            plays += bucket.plays
            playedMs += bucket.playedMs
            bucket.genre?.trim()?.takeIf { it.isNotEmpty() }?.let { display = it }
            lastPlayedMs = maxOf(lastPlayedMs, bucket.lastPlayedMs)
        }

        fun toRanked(): RankedGenre = RankedGenre(display, plays, playedMs, lastPlayedMs)
    }
}
