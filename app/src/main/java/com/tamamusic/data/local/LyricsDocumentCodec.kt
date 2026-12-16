package com.tamamusic.data.local

import com.tamamusic.domain.model.LyricsDocument
import com.tamamusic.domain.model.LyricsLine
import com.tamamusic.domain.model.LyricsSyncLevel
import com.tamamusic.domain.model.LyricsWord
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject

/**
 * JSON codec for [LyricsDocument], shared by the lyrics cache and the offline
 * downloads folder. kotlinx-based so it is testable in JVM unit tests
 * (`org.json` is a stub there). Field names match the original cache format,
 * so existing cached documents keep decoding.
 */
object LyricsDocumentCodec {
    private val json = Json { ignoreUnknownKeys = true }

    fun encode(document: LyricsDocument): String = buildJsonObject {
        put("trackId", JsonPrimitive(document.trackId))
        put("providerId", JsonPrimitive(document.providerId))
        put("providerName", JsonPrimitive(document.providerName))
        put("syncLevel", JsonPrimitive(document.syncLevel.name))
        put("attribution", document.attribution.asJson())
        put(
            "lines",
            buildJsonArray {
                document.lines.forEach { line ->
                    add(
                        buildJsonObject {
                            put("text", JsonPrimitive(line.text))
                            put("startMs", line.startMs?.let(::JsonPrimitive) ?: JsonNull)
                            put("endMs", line.endMs?.let(::JsonPrimitive) ?: JsonNull)
                            put(
                                "words",
                                buildJsonArray {
                                    line.words.forEach { word ->
                                        add(
                                            buildJsonObject {
                                                put("text", JsonPrimitive(word.text))
                                                put("startMs", JsonPrimitive(word.startMs))
                                                put("endMs", JsonPrimitive(word.endMs))
                                                put("phonetic", word.phonetic.asJson())
                                                put(
                                                    "phoneticSeparatorBefore",
                                                    word.phoneticSeparatorBefore.asJson(),
                                                )
                                            },
                                        )
                                    }
                                },
                            )
                            put("phonetic", line.phonetic.asJson())
                        },
                    )
                }
            },
        )
    }.toString()

    fun decode(raw: String?): LyricsDocument? {        if (raw.isNullOrBlank()) return null
        val root = runCatching { json.parseToJsonElement(raw) as? JsonObject }.getOrNull() ?: return null
        val trackId = root.string("trackId")?.takeIf { it.isNotBlank() } ?: return null
        val providerId = root.string("providerId")?.takeIf { it.isNotBlank() } ?: return null
        val syncLevel = runCatching {
            LyricsSyncLevel.valueOf(root.string("syncLevel") ?: "PLAIN")
        }.getOrDefault(LyricsSyncLevel.PLAIN)
        val lines = root.array("lines").mapNotNull { element ->
            (element as? JsonObject)?.let { decodeLine(it) }
        }
        return LyricsDocument(
            trackId = trackId,
            providerId = providerId,
            providerName = root.string("providerName").orEmpty(),
            syncLevel = syncLevel,
            lines = lines,
            attribution = root.string("attribution")?.takeIf { it.isNotBlank() },
        )
    }

    /**
     * Decodes the legacy DataStore blob format: a JSON array of documents.
     * Used once by [LyricsStore] when migrating to per-file documents.
     */
    fun decodeMany(raw: String?): List<LyricsDocument> {
        if (raw.isNullOrBlank()) return emptyList()
        val array = runCatching { json.parseToJsonElement(raw) as? JsonArray }.getOrNull()
            ?: return emptyList()
        return array.mapNotNull { element -> (element as? JsonObject)?.let { decode(it.toString()) } }
    }

    private fun decodeLine(item: JsonObject): LyricsLine = LyricsLine(
        text = item.string("text").orEmpty(),
        startMs = item.int("startMs"),
        endMs = item.int("endMs"),
        words = item.array("words").mapNotNull { element ->
            (element as? JsonObject)?.let { decodeWord(it) }
        },
        phonetic = item.string("phonetic")?.takeIf { it.isNotBlank() },
    )

    private fun decodeWord(item: JsonObject): LyricsWord = LyricsWord(
        text = item.string("text").orEmpty(),
        startMs = item.int("startMs") ?: 0,
        endMs = item.int("endMs") ?: 0,
        phonetic = item.string("phonetic")?.takeIf { it.isNotBlank() },
        phoneticSeparatorBefore = item.string("phoneticSeparatorBefore")?.takeIf { it.isNotEmpty() },
    )

    private fun JsonObject.array(name: String): List<kotlinx.serialization.json.JsonElement> =
        (this[name] as? JsonArray)?.toList() ?: emptyList()

    private fun JsonObject.string(name: String): String? =
        (this[name] as? JsonPrimitive)?.takeIf { it.isString }?.content

    private fun JsonObject.int(name: String): Int? =
        (this[name] as? JsonPrimitive)?.intOrNull

    private fun String?.asJson() =
        if (this == null) JsonNull else JsonPrimitive(this)
}
