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
            // requested id is itself the MV) needs no lookup — extracting the
            // requested id already yields the MV stream.
            if (sourceVideoId != primaryId) continue
            val targetId = counterpartId
            if (targetId == sourceVideoId) continue
            val segments = counterpart.parseSegments(forward = true)
            // A present-but-unparseable segment map means the edits differ in
            // a way we cannot honor; skip this entry instead of assuming
            // identity timing.
            if (counterpart["segmentMap"] != null && segments.isEmpty()) continue
            return MusicVideoCounterpart(
                targetVideoId = targetId,
                positionMap = segments.takeIf { it.isNotEmpty() }?.let(::CounterpartPositionMap),
                targetMusicVideoType = counterpart.findMusicVideoType(),
            )
        }
    }
    return null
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
            val duration = segment["durationMilliseconds"]?.longOrNullValue()?.takeIf { it >= 0L } ?: return@mapNotNull null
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
 * Strict counterpart acceptance for the heuristic path. Only two tiers are
 * ever picked, and only with title+artist match and a duration within
 * [MAX_DURATION_DIFF_SECONDS] of the song: an official music video (OMV)
 * first, then a lyric video. Anything else returns null so the caller falls
 * back to the song's own stream instead of playing an unrelated video.
 */
internal fun selectMusicVideoCandidate(
    candidates: List<VideoSearchCandidate>,
    sourceVideoId: String,
    title: String,
    artist: String,
    durationSeconds: Long?,
): String? {
    fun normalize(value: String): String =
        value.lowercase().replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()

    val songTitle = normalize(title)
    val songArtist = normalize(artist)
    if (songTitle.isEmpty()) return null

    fun titleMatches(candidate: VideoSearchCandidate): Boolean {
        val candidateTitle = normalize(candidate.title)
        return candidateTitle.isNotEmpty() &&
            (candidateTitle.contains(songTitle) || songTitle.contains(candidateTitle))
    }

    fun artistMatches(candidate: VideoSearchCandidate): Boolean {
        if (songArtist.isEmpty()) return true
        return candidate.artists.any { artistRef ->
            val normalized = normalize(artistRef)
            normalized.isNotEmpty() &&
                (normalized == songArtist || normalized.contains(songArtist) || songArtist.contains(normalized))
        }
    }

    fun durationMatches(candidate: VideoSearchCandidate): Boolean {
        val candidateDuration = candidate.durationSeconds?.toLong() ?: return false
        val songDuration = durationSeconds ?: return false
        return kotlin.math.abs(candidateDuration - songDuration) <= MAX_DURATION_DIFF_SECONDS
    }

    fun isOfficial(candidate: VideoSearchCandidate): Boolean {
        val type = candidate.musicVideoType?.uppercase() ?: return false
        return type.contains("OMV") || type.contains("OFFICIAL")
    }

    fun isLyric(candidate: VideoSearchCandidate): Boolean =
        normalize(candidate.title).contains("lyric")

    val eligible = candidates.filter { candidate ->
        candidate.videoId != sourceVideoId && titleMatches(candidate) &&
            artistMatches(candidate) && durationMatches(candidate)
    }
    return eligible.firstOrNull { isOfficial(it) }?.videoId
        ?: eligible.firstOrNull { isLyric(it) }?.videoId
}

private const val MAX_DURATION_DIFF_SECONDS = 3L

/**
 * Whether a raw musicVideoType denotes an actual video rendition (as opposed
 * to an audio-track or podcast entry). Null (unknown) is trusted: the /next
 * counterpart linkage itself is YouTube's own song↔video pairing.
 */
internal fun isVideoMusicVideoType(raw: String?): Boolean {
    if (raw == null) return true
    val type = raw.uppercase()
    return when {
        type.contains("PODCAST") -> false
        type.contains("OMV") || type.contains("OFFICIAL") -> true
        type.contains("UGC") || type.contains("LIVE") -> true
        type.contains("VIDEO") -> true
        else -> false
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
