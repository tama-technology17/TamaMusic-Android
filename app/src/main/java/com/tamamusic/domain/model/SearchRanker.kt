package com.tamamusic.domain.model

data class SearchCandidate(
    val track: Track,
    val apiPosition: Int,
    val sourceCount: Int = 1,
)

/**
 * Behavior-aware search ranking. Personalization is a capped boost on top of a
 * strong lexical/API relevance prior, so exact matches for a query the user
 * typed explicitly can never be buried by taste signals.
 */
object SearchRanker {

    fun rank(
        query: String,
        candidates: List<SearchCandidate>,
        profile: TasteProfile,
        preferOriginals: Boolean = true,
    ): List<Track> {
        if (candidates.isEmpty()) return emptyList()
        val penaltyOriginals = preferOriginals &&
            !TrackVersionDetector.queryRequestsVariant(query)

        val tokens = query.lowercase()
            .split(Regex("[^\\p{L}\\p{N}]+"))
            .filter { it.length > 1 }
            .distinct()

        val maxArtist = profile.artistScores.values.filter { it > 0.0 }.maxOrNull() ?: 1.0
        val maxAlbum = profile.albumScores.values.filter { it > 0.0 }.maxOrNull() ?: 1.0
        val maxTrack = profile.trackScores.values.filter { it > 0.0 }.maxOrNull() ?: 1.0

        fun normalized(value: Double, max: Double): Double =
            if (max > 0.0) (value / max).coerceIn(-1.0, 1.0) else 0.0

        fun lexicalScore(track: Track): Double {
            if (tokens.isEmpty()) return 0.0
            val title = track.title.lowercase()
            val artist = track.artist.lowercase()
            val album = track.album?.lowercase().orEmpty()
            var score = 0.0
            tokens.forEach { token ->
                if (token in title) score += 1.4
                if (token in artist) score += 1.2
                if (token in album) score += 0.5
            }
            score /= tokens.size.toDouble()
            // Guardrail: an exact typed title/artist phrase must beat taste boosts.
            val phrase = tokens.joinToString(" ")
            if (tokens.size > 1 && phrase in title) score += 3.0
            if (tokens.size > 1 && phrase in artist) score += 2.0
            return score
        }

        return candidates
            .distinctBy { it.track.id }
            .map { candidate ->
                val track = candidate.track
                val relevancePrior = 2.2 / (1.0 + candidate.apiPosition / 8.0)
                val lexical = lexicalScore(track)
                val artistAffinity = normalized(profile.artistScoreFor(track), maxArtist)
                val albumAffinity = normalized(profile.albumScoreFor(track), maxAlbum)
                val trackAffinity = normalized(profile.trackScoreFor(track), maxTrack)
                val multiSourceBonus = ((candidate.sourceCount - 1).coerceIn(0, 3) * 0.25)
                val variantPenalty = if (penaltyOriginals) {
                    TrackVersionDetector.detect(track).version.rank * 0.9
                } else {
                    0.0
                }
                val score = relevancePrior +
                    lexical +
                    artistAffinity * 1.8 +
                    albumAffinity * 0.7 +
                    trackAffinity * 0.8 +
                    multiSourceBonus -
                    variantPenalty
                candidate to score
            }
            .sortedByDescending { it.second }
            .let { ranked ->
                if (penaltyOriginals) {
                    // Collapse identical uploads of the same recording while
                    // keeping one live, remix, or slowed entry for the chips.
                    ranked.distinctBy { (candidate, _) ->
                        val version = TrackVersionDetector.detect(candidate.track).version
                        "${TrackVersionDetector.workKey(candidate.track)}#${version.rank}"
                    }
                } else {
                    ranked
                }
            }
            .map { it.first.track }
    }
}
