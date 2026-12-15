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
            val forward = sourceVideoId == primaryId
            if (!forward && sourceVideoId != counterpartId) continue
            val targetId = if (forward) counterpartId else primaryId
            if (targetId == sourceVideoId) continue
            val segments = counterpart.parseSegments(forward)
            return MusicVideoCounterpart(
                targetVideoId = targetId,
                positionMap = segments.takeIf { it.isNotEmpty() }?.let(::CounterpartPositionMap),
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
 * Heuristic counterpart pick (Metrolist's secondary strategy): score search
 * results against the song's own metadata and return the best video id, or
 * null when nothing is convincing enough (score below [MIN_CANDIDATE_SCORE]).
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

    fun score(candidate: VideoSearchCandidate): Int {
        var score = 0
        val candidateTitle = normalize(candidate.title)
        if (candidateTitle.contains(songTitle) || songTitle.contains(candidateTitle)) score += 2
        if (songArtist.isNotEmpty() && candidate.artists.any { artistRef ->
            val normalized = normalize(artistRef)
            normalized == songArtist || normalized.contains(songArtist) || songArtist.contains(normalized)
        }) {
            score += 2
        }
        val type = candidate.musicVideoType?.uppercase()
        if (type != null && type != "ATV" && !type.contains("SONG")) score += 2
        val candidateDuration = candidate.durationSeconds?.toLong()
        if (candidateDuration != null && durationSeconds != null) {
            val diff = kotlin.math.abs(candidateDuration - durationSeconds)
            if (diff > 15L) return -1
            if (diff <= 5L) score += 2
        }
        if (candidateTitle.contains("official") && candidateTitle.contains("video")) score += 1
        return score
    }

    return candidates
        .filter { it.videoId != sourceVideoId }
        .map { it to score(it) }
        .filter { (_, candidateScore) -> candidateScore >= MIN_CANDIDATE_SCORE }
        .maxByOrNull { (_, candidateScore) -> candidateScore }
        ?.first
        ?.videoId
}

private const val MIN_CANDIDATE_SCORE = 3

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
