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
            // Forward only: the source song is the primary panel item and the
            // counterpart is its music video. The reverse direction (the
            // requested id is itself the MV) needs no lookup -- extracting the
            // requested id already yields the MV stream.
            if (sourceVideoId != primaryId) continue
            if (counterpartId == sourceVideoId) continue
            val type = counterpart.findMusicVideoType()
            if (!isVideoMusicVideoType(type)) continue
            val segments = counterpart.parseSegments(forward = true)
            // A present-but-unparseable segment map means the edits differ in
            // a way we cannot honor; skip this entry instead of assuming
            // identity timing.
            if (counterpart["segmentMap"] != null && segments.isEmpty()) continue
            found += MusicVideoCounterpart(
                targetVideoId = counterpartId,
                positionMap = segments.takeIf { it.isNotEmpty() }?.let(::CounterpartPositionMap),
                targetMusicVideoType = type,
            )
        }
    }
    // Prefer an explicitly official rendition when the panel lists several.
    return found.firstOrNull { isOfficialType(it.targetMusicVideoType) } ?: found.firstOrNull()
}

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
 * Heuristic counterpart pick, aligned with Metrolist's matcher semantics:
 * title must match (exact/contained/fuzzy), artist must match, known
 * non-official variants (karaoke/cover/live/sped-up/...) are disqualified,
 * and only two tiers are ever accepted -- an official music video (OMV)
 * first, then a lyric video. Duration is a compatibility check (unknown on
 * either side is neutral; both known must be within MAX_DURATION_DIFF_SECONDS),
 * never a requirement for metadata fields search results may not carry.
 * Anything else returns null so the caller falls back to the song's own
 * stream instead of playing an unrelated video.
 */
internal fun selectMusicVideoCandidate(
    candidates: List<VideoSearchCandidate>,
    sourceVideoId: String,
    title: String,
    artist: String,
    durationSeconds: Long?,
): String? = selectMusicVideoCandidates(candidates, sourceVideoId, title, artist, durationSeconds)
    .firstOrNull()

/** All acceptable heuristic picks, official tier first (search order preserved). */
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

    fun titleMatches(candidate: VideoSearchCandidate): Boolean {
        val candidateTitle = normalize(candidate.title)
        if (candidateTitle.isEmpty()) return false
        if (candidateTitle.contains(songTitle)) return true
        if (candidateTitle.length >= 3 && songTitle.contains(candidateTitle)) return true
        return levenshteinSimilarity(candidateTitle, songTitle) >= 0.80
    }

    fun artistMatches(candidate: VideoSearchCandidate): Boolean {
        if (songArtist.isEmpty()) return true
        val artistInList = candidate.artists.any { artistRef ->
            val normalized = normalize(artistRef)
            normalized.isNotEmpty() &&
                (normalized == songArtist || normalized.contains(songArtist) || songArtist.contains(normalized))
        }
        return artistInList || normalize(candidate.title).contains(songArtist)
    }

    fun durationCompatible(candidate: VideoSearchCandidate): Boolean {
        val candidateDuration = candidate.durationSeconds?.toLong() ?: return true
        val songDuration = durationSeconds ?: return true
        return kotlin.math.abs(candidateDuration - songDuration) <= MAX_DURATION_DIFF_SECONDS
    }

    fun isDisqualified(candidate: VideoSearchCandidate): Boolean {
        val candidateTitle = normalize(candidate.title)
        return DISQUALIFYING_VARIANTS.any { variant ->
            variant in candidateTitle && variant !in songTitle
        }
    }

    fun isOfficial(candidate: VideoSearchCandidate): Boolean {
        val type = candidate.musicVideoType?.uppercase() ?: return false
        return type.contains("OMV") || type.contains("OFFICIAL")
    }

    fun isLyric(candidate: VideoSearchCandidate): Boolean =
        normalize(candidate.title).contains("lyric")

    val eligible = candidates.filter { candidate ->
        candidate.videoId != sourceVideoId && titleMatches(candidate) &&
            artistMatches(candidate) && durationCompatible(candidate) && !isDisqualified(candidate)
    }
    val official = eligible.filter { isOfficial(it) }
    val lyric = eligible.filter { !isOfficial(it) && isLyric(it) }
    return (official + lyric).map { it.videoId }
}

private const val MAX_DURATION_DIFF_SECONDS = 30L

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
