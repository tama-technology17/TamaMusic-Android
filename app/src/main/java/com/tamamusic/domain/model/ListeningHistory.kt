package com.tamamusic.domain.model

import kotlin.math.exp

/** Signal kinds recorded on-device. Playback sessions use [SIGNAL_PLAY]. */
const val SIGNAL_PLAY = "PLAY"
const val SIGNAL_FAVORITE = "FAVORITE"
const val SIGNAL_PLAYLIST_ADD = "PLAYLIST_ADD"
const val SIGNAL_DISLIKE_TRACK = "DISLIKE_TRACK"
const val SIGNAL_DISLIKE_ARTIST = "DISLIKE_ARTIST"

/**
 * One finished listening session or explicit feedback event, recorded locally.
 * The model intentionally has no language/genre/category field: taste is learned
 * purely from behavior and API similarity graphs.
 */
data class ListeningEvent(
    val trackId: String,
    val title: String,
    val artist: String,
    val artistId: String?,
    val album: String?,
    val albumId: String?,
    val artworkUrl: String?,
    val durationSeconds: Int?,
    val playedMs: Long,
    val durationMs: Long,
    val completed: Boolean,
    val timestampMs: Long,
    val sourceTag: String? = null,
    val signal: String = SIGNAL_PLAY,
)

data class ArtistSeed(
    val name: String,
    val id: String?,
    val score: Double,
)

/**
 * Aggregated two-horizon taste profile. Scores are keyed by artist/album id
 * when available, otherwise by normalized name.
 */
data class TasteProfile(
    val artistScores: Map<String, Double> = emptyMap(),
    val albumScores: Map<String, Double> = emptyMap(),
    val trackScores: Map<String, Double> = emptyMap(),
    val topArtists: List<ArtistSeed> = emptyList(),
    val lastTrackId: String? = null,
    val lastTrackIds: List<String> = emptyList(),
    val favoriteTrackIds: Set<String> = emptySet(),
    val dislikedTrackIds: Set<String> = emptySet(),
    val dislikedArtistKeys: Set<String> = emptySet(),
    val recentTrackCounts: Map<String, Int> = emptyMap(),
    val hasHistory: Boolean = false,
) {
    fun artistScoreFor(track: Track): Double = artistScores[track.artistKey()] ?: 0.0

    fun albumScoreFor(track: Track): Double = albumScores[track.albumKey()] ?: 0.0

    fun trackScoreFor(track: Track): Double = trackScores[track.id] ?: 0.0

    fun isDisliked(track: Track): Boolean =
        track.id in dislikedTrackIds || track.artistKey() in dislikedArtistKeys
}

fun Track.artistKey(): String =
    artistId?.takeIf { it.isNotBlank() } ?: "name:${primaryArtist.lowercase()}"

fun Track.albumKey(): String? {
    val albumName = album?.trim()?.lowercase()?.takeIf { it.isNotEmpty() } ?: return null
    return albumId?.takeIf { it.isNotBlank() } ?: "name:$albumName|${primaryArtist.lowercase()}"
}

object TasteEngine {

    /**
     * Builds long-term scores with a ±30 day decay, plus a high-weight tail of
     * the most recent playback events. Explicit feedback signals
     * (favorite/playlist/dislike) are folded into the same score space.
     */
    fun profile(events: List<ListeningEvent>, nowMs: Long = System.currentTimeMillis()): TasteProfile {
        if (events.isEmpty()) return TasteProfile()

        val artistTotals = mutableMapOf<String, Double>()
        val artistNames = mutableMapOf<String, Pair<String, String?>>()
        val albumTotals = mutableMapOf<String, Double>()
        val trackTotals = mutableMapOf<String, Double>()
        val favoriteTrackIds = mutableSetOf<String>()
        val dislikedTrackIds = mutableSetOf<String>()
        val dislikedArtistKeys = mutableSetOf<String>()
        val recentCounts = mutableMapOf<String, Int>()

        val playEvents = events.filter { it.signal == SIGNAL_PLAY }
        val sessionWindowIds = playEvents.asReversed().map { it.trackId }.distinct().take(10).toSet()

        events.forEach { event ->
            var weight = baseWeight(event) * recencyFactor(event.timestampMs, nowMs)
            if (event.signal == SIGNAL_PLAY && event.trackId in sessionWindowIds) {
                weight *= 1.6
            }
            if (weight == 0.0) return@forEach

            val primaryArtist = event.artist.substringBefore(",").trim().ifBlank { event.artist }
            val artistKey = event.artistId?.takeIf { it.isNotBlank() }
                ?: "name:${primaryArtist.lowercase()}"
            artistTotals[artistKey] = (artistTotals[artistKey] ?: 0.0) + weight
            artistNames[artistKey] = primaryArtist to event.artistId
            trackTotals[event.trackId] = (trackTotals[event.trackId] ?: 0.0) + weight

            val albumName = event.album?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
            if (albumName != null) {
                val albumKey = event.albumId?.takeIf { it.isNotBlank() }
                    ?: "name:$albumName|${primaryArtist.lowercase()}"
                albumTotals[albumKey] = (albumTotals[albumKey] ?: 0.0) + weight
            }

            when (event.signal) {
                SIGNAL_FAVORITE -> favoriteTrackIds += event.trackId
                SIGNAL_DISLIKE_TRACK -> dislikedTrackIds += event.trackId
                SIGNAL_DISLIKE_ARTIST -> dislikedArtistKeys += artistKey
            }

            if (event.signal == SIGNAL_PLAY && nowMs - event.timestampMs <= RECENT_WINDOW_MS) {
                recentCounts[event.trackId] = (recentCounts[event.trackId] ?: 0) + 1
            }
        }

        val topArtists = artistTotals.entries
            .map { (key, score) ->
                val (name, id) = artistNames[key] ?: ("Unknown" to null)
                ArtistSeed(name = name, id = id, score = score)
            }
            .filter { it.score > 0.0 }
            .sortedByDescending { it.score }
            .take(5)

        return TasteProfile(
            artistScores = artistTotals,
            albumScores = albumTotals,
            trackScores = trackTotals,
            topArtists = topArtists,
            lastTrackId = playEvents.lastOrNull()?.trackId,
            lastTrackIds = playEvents.asReversed().map { it.trackId }.distinct().take(3),
            favoriteTrackIds = favoriteTrackIds,
            dislikedTrackIds = dislikedTrackIds,
            dislikedArtistKeys = dislikedArtistKeys,
            recentTrackCounts = recentCounts,
            hasHistory = events.any { baseWeight(it) > 0.0 },
        )
    }

    private fun baseWeight(event: ListeningEvent): Double {
        when (event.signal) {
            SIGNAL_DISLIKE_TRACK -> return -4.0
            SIGNAL_DISLIKE_ARTIST -> return -6.0
            SIGNAL_FAVORITE -> return 5.0
            SIGNAL_PLAYLIST_ADD -> return 3.0
        }
        val fraction = if (event.durationMs > 0L) {
            (event.playedMs.toDouble() / event.durationMs.toDouble()).coerceIn(0.0, 1.0)
        } else {
            0.0
        }
        return when {
            event.completed || fraction >= 0.9 -> 3.0
            event.playedMs < 10_000L -> -0.5
            event.playedMs >= 45_000L || fraction >= 0.3 -> 1.5 + fraction
            event.playedMs >= 10_000L -> 0.5 + fraction * 0.5
            else -> 0.1
        }
    }

    private fun recencyFactor(timestampMs: Long, nowMs: Long): Double {
        val ageDays = ((nowMs - timestampMs).coerceAtLeast(0L).toDouble() / 86_400_000.0)
        return exp(-ageDays / 30.0)
    }

    private const val RECENT_WINDOW_MS = 7L * 24L * 60L * 60L * 1000L
}

/**
 * Pure grouping helpers used to turn a flat track pool into album/artist sections.
 * Groups are only created from real tracks, so a group always has playable songs.
 */
object RecommendationGrouping {

    fun albumSections(
        tracks: List<Track>,
        albumScores: Map<String, Double>,
        limit: Int = 3,
        minTracks: Int = 2,
    ): List<HomeSection> {
        val groups = LinkedHashMap<String, MutableList<Track>>()
        tracks.forEach { track ->
            val key = track.albumKey() ?: return@forEach
            groups.getOrPut(key) { mutableListOf() }.add(track)
        }

        return groups.entries
            .filter { it.value.size >= minTracks }
            .sortedWith(
                compareByDescending<Map.Entry<String, MutableList<Track>>> { entry ->
                    albumScores[entry.key] ?: 0.0
                }.thenByDescending { it.value.size }
                    .thenBy { entry -> tracks.indexOfFirst { it.id == entry.value.first().id } },
            )
            .take(limit)
            .map { (key, group) ->
                val first = group.first()
                HomeSection(
                    title = first.album.orEmpty(),
                    tracks = group.distinctBy { it.id }.take(14),
                    kind = HomeSectionKind.ALBUM,
                    subtitle = "${first.artist} · ${group.size} lagu",
                    albumId = first.albumId ?: key.takeIf { it.startsWith("MPRE") },
                    artworkUrl = first.artworkUrl,
                )
            }
    }

    fun artistSections(
        tracks: List<Track>,
        artistScores: Map<String, Double>,
        limit: Int = 3,
        minTracks: Int = 3,
        excludedArtistIds: Set<String?> = emptySet(),
    ): List<HomeSection> {
        val groups = LinkedHashMap<String, MutableList<Track>>()
        tracks.forEach { track ->
            groups.getOrPut(track.artistKey()) { mutableListOf() }.add(track)
        }

        return groups.entries
            .filter { it.value.size >= minTracks }
            .filter { (_, group) -> group.first().artistId !in excludedArtistIds }
            .sortedWith(
                compareByDescending<Map.Entry<String, MutableList<Track>>> { entry ->
                    artistScores[entry.key] ?: 0.0
                }.thenByDescending { it.value.size }
                    .thenBy { entry -> tracks.indexOfFirst { it.id == entry.value.first().id } },
            )
            .take(limit)
            .map { (_, group) ->
                val first = group.first()
                HomeSection(
                    title = first.primaryArtist,
                    tracks = group.distinctBy { it.id }.take(14),
                    kind = HomeSectionKind.ARTIST,
                    subtitle = "${group.size} lagu",
                    artistId = first.artistId,
                    artworkUrl = first.artworkUrl,
                )
            }
    }
}
