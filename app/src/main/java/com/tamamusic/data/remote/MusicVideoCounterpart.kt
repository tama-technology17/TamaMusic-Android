package com.tamamusic.data.remote

import com.tamamusic.domain.model.CounterpartPositionMap
import com.tamamusic.domain.model.CounterpartSegment
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** Official music video linked to a song from the /next response. */
internal data class MusicVideoCounterpart(
    val targetVideoId: String,
    val positionMap: CounterpartPositionMap?,
    val targetMusicVideoType: String? = null,
    val direction: String = "fwd",
)

/**
 * Finds the counterpart entry for [sourceVideoId] in a /next response:
 * `playlistPanelVideoWrapperRenderer` items carry a `counterpart` array
 * linking a song to its official music video (and back), with an optional
 * segment map when the edits differ. Ported from Metrolist's parser
 * (GPL-3.0 upstream; this app already ships under the same license).
 */
internal fun parseMusicVideoCounterpart(
    root: JsonObject,
    sourceVideoId: String,
): MusicVideoCounterpart? {
    val found = mutableListOf<MusicVideoCounterpart>()
    for (wrapper in root.findObjects("playlistPanelVideoWrapperRenderer")) {
        val primaryHolder = wrapper["primaryRenderer"] as? JsonObject ?: continue
        val primaryId = primaryHolder.panelVideoId() ?: continue
        val counterparts = wrapper["counterpart"] as? JsonArray ?: continue
        for (entry in counterparts) {
            val counterpart = entry as? JsonObject ?: continue
            val counterpartHolder = counterpart["counterpartRenderer"] as? JsonObject ?: continue
            val counterpartId = counterpartHolder.panelVideoId() ?: continue
            // Two link directions, as in Metrolist's full parser: the song can
            // be the primary panel item (target = counterpart MV) or the
            // counterpart side (target = primary MV). Reverse entries are
            // common and were previously discarded as "not found".
            when (sourceVideoId) {
                primaryId -> {
                    if (counterpartId == sourceVideoId) continue
                    if (!isVideoMusicVideoType(counterpart.findMusicVideoType())) continue
                    val segments = counterpart.parseSegments(forward = true)
                    found += MusicVideoCounterpart(
                        targetVideoId = counterpartId,
                        positionMap = segments.takeIf { it.isNotEmpty() }?.let(::CounterpartPositionMap),
                        targetMusicVideoType = counterpart.findMusicVideoType(),
                        direction = "fwd",
                    )
                }

                counterpartId -> {
                    if (primaryId == sourceVideoId) continue
                    val primaryType = primaryHolder.findMusicVideoType()
                    if (!isVideoMusicVideoType(primaryType)) continue
                    val segments = counterpart.parseSegments(forward = false)
                    found += MusicVideoCounterpart(
                        targetVideoId = primaryId,
                        positionMap = segments.takeIf { it.isNotEmpty() }?.let(::CounterpartPositionMap),
                        targetMusicVideoType = primaryHolder.findMusicVideoType(),
                        direction = "rev",
                    )
                }

                else -> continue
            }
        }
    }
    // Prefer an explicitly official rendition when the panel lists several.
    return found.firstOrNull { isOfficialType(it.targetMusicVideoType) } ?: found.firstOrNull()
}

/** Number of playlist-panel wrappers in a /next response (diagnostics). */
internal fun countPlaylistPanelWrappers(root: JsonObject): Int =
    root.findObjects("playlistPanelVideoWrapperRenderer").count()

private fun isOfficialType(raw: String?): Boolean {
    val type = raw?.uppercase() ?: return false
    return type.contains("OMV") || type.contains("OFFICIAL")
}

private fun JsonObject.panelVideoId(): String? =
    (this["playlistPanelVideoRenderer"] as? JsonObject)
        ?.get("videoId")
        ?.jsonPrimitiveContentOrNull()
        ?.takeIf { it.isNotBlank() }

private fun JsonObject.parseSegments(forward: Boolean): List<CounterpartSegment> =
    (this["segmentMap"] as? JsonObject)
        ?.get("segment")
        ?.let { it as? JsonArray }
        .orEmpty()
        .mapNotNull { element ->
            val segment = element as? JsonObject ?: return@mapNotNull null
            val primary = segment["primaryVideoStartTimeMilliseconds"]?.longOrNullValue() ?: return@mapNotNull null
            val counterpart = segment["counterpartVideoStartTimeMilliseconds"]?.longOrNullValue() ?: return@mapNotNull null
            val duration = segment["durationMilliseconds"]?.longOrNullValue()?.takeIf { it > 0L } ?: return@mapNotNull null
            CounterpartSegment(
                sourceStartMs = if (forward) primary else counterpart,
                targetStartMs = if (forward) counterpart else primary,
                durationMs = duration,
            )
        }.sortedBy { it.sourceStartMs }

/** One video search result considered as a music-video candidate. */
data class VideoSearchCandidate(
    val videoId: String,
    val title: String,
    val artists: List<String>,
    val durationSeconds: Int?,
    val musicVideoType: String?,
)

/**
 * Heuristic counterpart picks, aligned with Metrolist's matcher semantics:
 * candidates are scored (official type, exact/contained/fuzzy title, artist,
 * duration closeness, lyric keyword) with hard disqualification for known
 * non-official variants and exclusion of audio-track (ATV) visualizers.
 * A pick is only returned when it is strong enough: an official music
 * video, a lyric video, or a generic video whose core title matches
 * exactly, whose artist list matches, and whose known duration is within
 * [GENERIC_TIER_MAX_DURATION_DIFF_SECONDS] of the song. Anything else
 * returns an empty list so the caller falls back to the song's own stream
 * instead of playing an unrelated video.
 */
internal fun selectMusicVideoCandidate(
    candidates: List<VideoSearchCandidate>,
    sourceVideoId: String,
    title: String,
    artist: String,
    durationSeconds: Long?,
): String? = selectMusicVideoCandidates(candidates, sourceVideoId, title, artist, durationSeconds)
    .firstOrNull()

/** All acceptable heuristic picks, best score first (search order breaks ties). */
internal fun selectMusicVideoCandidates(
    candidates: List<VideoSearchCandidate>,
    sourceVideoId: String,
    title: String,
    artist: String,
    durationSeconds: Long?,
): List<String> {
    fun normalize(value: String): String =
        value.lowercase().replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()

    val songTitle = normalize(title)
    val songArtist = normalize(artist)
    if (songTitle.isEmpty()) return emptyList()
    val coreSongTitle = cleanCoreTitle(songTitle)

    fun titleScore(candidateTitle: String): Int = when {
        candidateTitle == songTitle || cleanCoreTitle(candidateTitle) == coreSongTitle -> SCORE_EXACT_TITLE
        candidateTitle.contains(songTitle) -> SCORE_TITLE_CONTAINS
        candidateTitle.isNotEmpty() && candidateTitle.length >= 3 && songTitle.contains(candidateTitle) -> SCORE_TITLE_CONTAINS
        levenshteinSimilarity(candidateTitle, songTitle) >= 0.80 -> SCORE_TITLE_CONTAINS
        else -> -1
    }

    fun artistListMatches(candidate: VideoSearchCandidate): Boolean {
        if (songArtist.isEmpty()) return true
        return candidate.artists.any { artistRef ->
            val normalized = normalize(artistRef)
            normalized.isNotEmpty() &&
                (normalized == songArtist ||
                    (songArtist.length >= 3 && normalized.contains(songArtist)) ||
                    (normalized.length >= 3 && songArtist.contains(normalized)))
        }
    }

    fun artistMatches(candidate: VideoSearchCandidate): Boolean =
        artistListMatches(candidate) || normalize(candidate.title).contains(songArtist)

    fun durationDiff(candidate: VideoSearchCandidate): Long? {
        val candidateDuration = candidate.durationSeconds?.toLong() ?: return null
        val songDuration = durationSeconds ?: return null
        return kotlin.math.abs(candidateDuration - songDuration)
    }

    fun durationCompatible(candidate: VideoSearchCandidate): Boolean {
        val candidateDuration = candidate.durationSeconds?.toLong() ?: return true
        val songDuration = durationSeconds ?: return true
        return candidateDuration <= songDuration * MAX_VIDEO_DURATION_RATIO ||
            candidateDuration - songDuration <= MAX_VIDEO_DURATION_DELTA_SECONDS
    }

    fun isDisqualified(candidate: VideoSearchCandidate): Boolean {
        val candidateTitle = normalize(candidate.title)
        return DISQUALIFYING_VARIANTS.any { variant ->
            Regex("\\b${Regex.escape(variant)}\\b").containsMatchIn(candidateTitle) &&
                !Regex("\\b${Regex.escape(variant)}\\b").containsMatchIn(songTitle)
        }
    }

    fun typeOf(candidate: VideoSearchCandidate): String =
        candidate.musicVideoType?.uppercase().orEmpty()

    fun isOfficial(candidate: VideoSearchCandidate): Boolean {
        if (isOfficialType(candidate.musicVideoType)) return true
        val normalizedTitle = normalize(candidate.title)
        return normalizedTitle.contains("official") &&
            (normalizedTitle.contains("music video") || normalizedTitle.contains("video")) &&
            artistListMatches(candidate)
    }

    fun isAtv(candidate: VideoSearchCandidate): Boolean =
        typeOf(candidate).let { it.contains("ATV") && !it.contains("OMV") }

    fun isPodcast(candidate: VideoSearchCandidate): Boolean =
        typeOf(candidate).contains("PODCAST")

    fun isLyric(candidate: VideoSearchCandidate): Boolean =
        normalize(candidate.title).contains("lyric")

    fun score(candidate: VideoSearchCandidate): Int {
        var score = 0
        val candidateTitle = normalize(candidate.title)
        val titleScore = titleScore(candidateTitle)
        if (titleScore < 0) return -1
        score += titleScore
        if (isOfficial(candidate)) score += SCORE_OFFICIAL_VIDEO
        else if (typeOf(candidate).isNotEmpty()) score += SCORE_GENERIC_VIDEO
        if (isLyric(candidate)) score += SCORE_LYRIC
        if (artistMatches(candidate)) score += SCORE_ARTIST_MATCH
        val diff = durationDiff(candidate)
        if (diff != null && diff <= MAX_DURATION_DIFF_SECONDS) score += SCORE_DURATION_CLOSE
        return score
    }

    fun accepted(candidate: VideoSearchCandidate, candidateScore: Int): Boolean {
        if (candidateScore < MIN_ACCEPT_SCORE) return false
        if (!artistMatches(candidate)) return false
        if (isOfficial(candidate) || isLyric(candidate)) return true
        // Generic tier: an exact core-title, listed-artist match is trusted
        // without an official mark. Duration only rejects when both sides
        // are known and far apart (search results often omit durations).
        val diff = durationDiff(candidate)
        if (diff != null && diff > GENERIC_TIER_MAX_DURATION_DIFF_SECONDS) return false
        val coreCandidate = cleanCoreTitle(normalize(candidate.title))
            .removePrefix("$songArtist ")
            .trim()
        return coreCandidate == coreSongTitle && artistListMatches(candidate)
    }

    return candidates
        .filter { candidate ->
            candidate.videoId != sourceVideoId && !isAtv(candidate) && !isPodcast(candidate) &&
                durationCompatible(candidate) && !isDisqualified(candidate) && titleScore(normalize(candidate.title)) >= 0
        }
        .map { candidate -> candidate to score(candidate) }
        .filter { (candidate, candidateScore) -> accepted(candidate, candidateScore) }
        .sortedByDescending { (_, candidateScore) -> candidateScore }
        .map { (candidate, _) -> candidate.videoId }
}

private const val SCORE_EXACT_TITLE = 3
private const val SCORE_TITLE_CONTAINS = 2
private const val SCORE_OFFICIAL_VIDEO = 4
private const val SCORE_GENERIC_VIDEO = 1
private const val SCORE_LYRIC = 2
private const val SCORE_ARTIST_MATCH = 3
private const val SCORE_DURATION_CLOSE = 2
private const val MIN_ACCEPT_SCORE = 6
private const val GENERIC_TIER_MAX_DURATION_DIFF_SECONDS = 30L

/** Titles with decorator phrases removed, for core-title comparisons. */
private fun cleanCoreTitle(normalizedTitle: String): String {
    val decorators = listOf(
        "official music video", "official video", "official lyric video",
        "music video", "lyric video", "lyrics video", "official audios",
        "official audio", "full video", "official", "video", "lyrics", "lyric", "mv", "hd", "hq", "4k",
    )
    var result = normalizedTitle
    for (decorator in decorators) {
        result = result.replace(Regex("\\b${Regex.escape(decorator)}\\b"), " ")
    }
    return result.replace(Regex("\\s+"), " ").trim()
}

private const val MAX_DURATION_DIFF_SECONDS = 30L
private const val MAX_VIDEO_DURATION_RATIO = 2L
private const val MAX_VIDEO_DURATION_DELTA_SECONDS = 90L

private val DISQUALIFYING_VARIANTS = listOf(
    "karaoke",
    "cover",
    "sped up",
    "slowed",
    "reverb",
    "instrumental",
    "bass boosted",
    "not official",
    "fan made",
    "live",
    "remix",
    "nightcore",
    "tribute",
    "parody",
    "tutorial",
    "teaser",
    "trailer",
    "extended",
    "loop",
    "re-recorded",
)

private fun levenshteinSimilarity(s1: String, s2: String): Double {
    if (s1 == s2) return 1.0
    val maxLen = maxOf(s1.length, s2.length)
    if (maxLen == 0) return 1.0
    var previous = IntRange(0, s2.length).map { it }.toIntArray()
    var current = IntArray(s2.length + 1)
    for (i in 1..s1.length) {
        current[0] = i
        for (j in 1..s2.length) {
            val cost = if (s1[i - 1] == s2[j - 1]) 0 else 1
            current[j] = minOf(previous[j] + 1, current[j - 1] + 1, previous[j - 1] + cost)
        }
        val swap = previous
        previous = current
        current = swap
    }
    val distance = previous[s2.length]
    return 1.0 - distance.toDouble() / maxLen.toDouble()
}

/**
 * Whether a raw musicVideoType denotes an actual video rendition (as opposed
 * to an audio-track or podcast entry). Null/unknown is trusted: the /next
 * counterpart linkage itself is YouTube's own song/video pairing. Only
 * confidently non-video types (podcast, audio-track) are rejected -- note
 * "MUSIC_VIDEO_TYPE_ATV" contains "VIDEO", so ATV is checked first.
 */
internal fun isVideoMusicVideoType(raw: String?): Boolean {
    if (raw == null) return true
    val type = raw.uppercase()
    return when {
        type.contains("PODCAST") -> false
        type.contains("OMV") || type.contains("OFFICIAL") -> true
        type.contains("ATV") || type.contains("AUDIO_TRACK") -> false
        type.contains("UGC") || type.contains("LIVE") -> true
        type.contains("VIDEO") -> true
        else -> true
    }
}

private fun JsonObject.findMusicVideoType(): String? = findStringValue(this, "musicVideoType")

private fun findStringValue(element: JsonElement, key: String): String? =
    when (element) {
        is JsonObject ->
            (element[key] as? JsonPrimitive)?.contentOrNull
                ?: element.values.firstNotNullOfOrNull { findStringValue(it, key) }

        is JsonArray -> element.firstNotNullOfOrNull { findStringValue(it, key) }
        else -> null
    }

private fun JsonElement.findObjects(key: String): Sequence<JsonObject> =
    sequence {
        when (this@findObjects) {
            is JsonObject -> {
                (this@findObjects[key] as? JsonObject)?.let { yield(it) }
                this@findObjects.values.forEach { yieldAll(it.findObjects(key)) }
            }

            is JsonArray -> {
                forEach { yieldAll(it.findObjects(key)) }
            }

            else -> return@sequence
        }
    }

private fun JsonElement?.jsonPrimitiveContentOrNull(): String? =
    (this as? JsonPrimitive)?.contentOrNull

// longOrNull is an experimental kotlinx.serialization API in 1.13; use the
// primitive's longOrNull via content parsing to stay on stable surface.
private fun JsonElement.longOrNullValue(): Long? =
    (this as? JsonPrimitive)?.contentOrNull?.toLongOrNull()
