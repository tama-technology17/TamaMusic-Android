package com.tamamusic.data.local

import com.tamamusic.domain.model.Track

/**
 * Pure cache policies shared by the on-device stores. Kept free of Android and
 * JSON types so the rules can be unit tested on the JVM.
 */
object TrackMetadataPolicy {

    private val PLACEHOLDERS = setOf("Tanpa judul", "Artis tidak dikenal")

    fun isRealTitle(value: String?): Boolean =
        !value.isNullOrBlank() && value.trim() !in PLACEHOLDERS

    fun isRealArtist(value: String?): Boolean =
        !value.isNullOrBlank() && value.trim() !in PLACEHOLDERS

    /**
     * Merges [incoming] into [existing]: real values always win, blanks and
     * placeholder strings never overwrite known data.
     */
    fun mergeTracks(existing: Track, incoming: Track): Track {
        require(existing.id == incoming.id) { "Track ids must match to merge" }
        return existing.copy(
            title = incoming.title.takeIf { isRealTitle(it) } ?: existing.title,
            artist = incoming.artist.takeIf { isRealArtist(it) } ?: existing.artist,
            artistId = incoming.artistId ?: existing.artistId,
            album = incoming.album?.takeIf { it.isNotBlank() } ?: existing.album,
            albumId = incoming.albumId ?: existing.albumId,
            artworkUrl = incoming.artworkUrl?.takeIf { it.isNotBlank() } ?: existing.artworkUrl,
            durationSeconds = incoming.durationSeconds?.takeIf { it > 0 }
                ?: existing.durationSeconds,
            explicit = existing.explicit || incoming.explicit,
        )
    }

    /** Fills blank fields of [track] from [cached] (same id) when available.
     *  A real cached artwork also replaces a YouTube-thumbnail placeholder
     *  an earlier import may have stored on [track]. */
    fun enrich(track: Track, cached: Track?): Track {
        if (cached == null || cached.id != track.id) return track
        val trackIsPlaceholder = track.artworkUrl != null &&
            track.artworkUrl.contains("i.ytimg.com/vi/") &&
            track.artworkUrl.endsWith("hqdefault.jpg")
        val cachedIsPlaceholder = cached.artworkUrl != null &&
            cached.artworkUrl.contains("i.ytimg.com/vi/") &&
            cached.artworkUrl.endsWith("hqdefault.jpg")
        val artwork = when {
            track.artworkUrl.isNullOrBlank() -> cached.artworkUrl
            trackIsPlaceholder && !cached.artworkUrl.isNullOrBlank() &&
                !cachedIsPlaceholder -> cached.artworkUrl
            else -> track.artworkUrl
        }
        return track.copy(
            title = track.title.takeIf { isRealTitle(it) } ?: cached.title,
            artist = track.artist.takeIf { isRealArtist(it) } ?: cached.artist,
            artistId = track.artistId ?: cached.artistId,
            album = track.album?.takeIf { it.isNotBlank() } ?: cached.album,
            albumId = track.albumId ?: cached.albumId,
            artworkUrl = artwork,
            durationSeconds = track.durationSeconds?.takeIf { it > 0 } ?: cached.durationSeconds,
            explicit = track.explicit || cached.explicit,
        )
    }

    /**
     * Scores a cached track against a search query for the offline fallback:
     * title hits weigh most, then artist, then album. Returns 0 when no query
     * token matches anything.
     */
    fun offlineSearchScore(track: Track, queryTokens: List<String>): Int {
        if (queryTokens.isEmpty()) return 0
        val title = track.title.lowercase()
        val artist = track.artist.lowercase()
        val album = track.album.orEmpty().lowercase()
        var score = 0
        for (token in queryTokens) {
            if (token in title) score += 3
            if (token in artist) score += 2
            if (token in album) score += 1
        }
        return score
    }

    fun queryTokens(query: String): List<String> =
        query.lowercase()
            .split(Regex("[^\\p{L}\\p{N}]+"))
            .filter { it.length > 1 }
            .distinct()
}

/** Key rules for the search-results cache. */
object SearchCachePolicy {

    fun key(query: String, preferOriginals: Boolean): String {
        val normalized = query.lowercase().trim().replace(Regex("\\s+"), " ")
        return "$normalized|orig=${if (preferOriginals) 1 else 0}"
    }

    fun isFresh(savedAtMs: Long, nowMs: Long, freshForMs: Long): Boolean =
        savedAtMs > 0L && nowMs - savedAtMs in 0..freshForMs

    fun isUsable(savedAtMs: Long, nowMs: Long, maxAgeMs: Long): Boolean =
        savedAtMs > 0L && nowMs - savedAtMs in 0..maxAgeMs
}

/** Negative-cache rule for lyrics lookups that previously found nothing. */
object LyricsMissPolicy {

    fun isFresh(markedAtMs: Long?, nowMs: Long, ttlMs: Long): Boolean {
        if (markedAtMs == null || markedAtMs <= 0L) return false
        val age = nowMs - markedAtMs
        return age in 0..ttlMs
    }
}

/** Bounded LRU trimming used by the in-memory stream cache. */
object LruPolicy {

    fun <K, V> trimToMax(map: LinkedHashMap<K, V>, maxEntries: Int) {
        while (map.size > maxEntries) {
            val eldest = map.keys.firstOrNull() ?: return
            map.remove(eldest)
        }
    }
}
