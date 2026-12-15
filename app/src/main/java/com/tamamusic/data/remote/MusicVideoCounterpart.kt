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
