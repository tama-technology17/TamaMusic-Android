package com.tamamusic.data.download

import com.tamamusic.domain.model.Track
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull

/** One finished audio download plus the metadata needed to play it offline. */
data class OfflineTrack(
    val track: Track,
    val fileName: String,
    val mimeType: String?,
    val sizeBytes: Long,
    val downloadedAtMs: Long,
    val hasLyrics: Boolean,
)

/** Live state of a track in the download queue. */
sealed interface DownloadStatus {
    data object Queued : DownloadStatus
    data class Running(val bytes: Long, val totalBytes: Long?) : DownloadStatus
    data object Failed : DownloadStatus
}

/**
 * Snapshot of the serial download queue for UI/notification consumers.
 *
 * Counters describe the current run and are reset when a new run starts, so
 * a listener that sees [isActive] go from true to false can summarise what
 * just happened without racing a separate event stream.
 */
data class DownloadQueueState(
    val activeTrack: Track? = null,
    val activeStatus: DownloadStatus? = null,
    val pendingCount: Int = 0,
    val completedCount: Int = 0,
    val failedCount: Int = 0,
    val lastFailedTrackTitle: String? = null,
) {
    val isActive: Boolean get() = activeTrack != null || pendingCount > 0
}

/**
 * JSON persistence for the downloads index and the pending queue.
 *
 * Deliberately kotlinx-based (not org.json): `org.json` is a stub in JVM unit
 * tests, and these codecs must be testable without a device. Every decode is
 * total — corrupt or blank input yields an empty list instead of a crash at
 * startup.
 */
object OfflineIndexCodec {
    private const val VERSION = 1
    private val json = Json { ignoreUnknownKeys = true }

    fun encodeEntries(entries: List<OfflineTrack>): String = buildJsonObject {
        put("version", JsonPrimitive(VERSION))
        put(
            "entries",
            buildJsonArray { entries.forEach { add(encodeEntry(it)) } },
        )
    }.toString()

    fun decodeEntries(raw: String?): List<OfflineTrack> {
        val root = parseObject(raw) ?: return emptyList()
        return root.array("entries").mapNotNull { item ->
            (item as? JsonObject)?.let { decodeEntry(it) }
        }
    }

    fun encodeQueue(tracks: List<Track>): String = buildJsonObject {
        put("version", JsonPrimitive(VERSION))
        put(
            "tracks",
            buildJsonArray {
                tracks.filter { it.id.isNotBlank() }.forEach { add(encodeTrack(it)) }
            },
        )
    }.toString()

    fun decodeQueue(raw: String?): List<Track> {
        val root = parseObject(raw) ?: return emptyList()
        return root.array("tracks").mapNotNull { item ->
            (item as? JsonObject)?.let { decodeTrack(it) }
        }
    }

    // -- Track ------------------------------------------------------------

    private fun encodeEntry(entry: OfflineTrack): JsonObject = buildJsonObject {
        put("track", encodeTrack(entry.track))
        put("fileName", JsonPrimitive(entry.fileName))
        put("mimeType", entry.mimeType.asJson())
        put("sizeBytes", JsonPrimitive(entry.sizeBytes))
        put("downloadedAtMs", JsonPrimitive(entry.downloadedAtMs))
        put("hasLyrics", JsonPrimitive(entry.hasLyrics))
    }

    private fun encodeTrack(track: Track): JsonObject = buildJsonObject {
        put("id", JsonPrimitive(track.id))
        put("title", JsonPrimitive(track.title))
        put("artist", JsonPrimitive(track.artist))
        put("artistId", track.artistId.asJson())
        put("album", track.album.asJson())
        put("albumId", track.albumId.asJson())
        put("artworkUrl", track.artworkUrl.asJson())
        put("durationSeconds", track.durationSeconds?.let(::JsonPrimitive) ?: JsonNull)
        put("explicit", JsonPrimitive(track.explicit))
    }

    private fun decodeEntry(item: JsonObject): OfflineTrack? {
        val fileName = item.string("fileName")?.takeIf { it.isNotBlank() } ?: return null
        val track = (item["track"] as? JsonObject)?.let { decodeTrack(it) } ?: return null
        return OfflineTrack(
            track = track,
            fileName = fileName,
            mimeType = item.string("mimeType"),
            sizeBytes = item.long("sizeBytes") ?: 0L,
            downloadedAtMs = item.long("downloadedAtMs") ?: 0L,
            hasLyrics = item.boolean("hasLyrics") ?: false,
        )
    }

    private fun decodeTrack(item: JsonObject): Track? {
        val id = item.string("id")?.takeIf { it.isNotBlank() } ?: return null
        return Track(
            id = id,
            title = item.string("title").orEmpty().ifBlank { "Tanpa judul" },
            artist = item.string("artist").orEmpty().ifBlank { "Artis tidak dikenal" },
            artistId = item.string("artistId"),
            album = item.string("album"),
            albumId = item.string("albumId"),
            artworkUrl = item.string("artworkUrl"),
            durationSeconds = item.long("durationSeconds")?.toInt()?.takeIf { it > 0 },
            explicit = item.boolean("explicit") ?: false,
        )
    }

    // -- Helpers ----------------------------------------------------------

    private fun parseObject(raw: String?): JsonObject? {
        if (raw.isNullOrBlank()) return null
        return runCatching { json.parseToJsonElement(raw) as? JsonObject }.getOrNull()
    }

    private fun JsonObject.array(name: String): List<JsonElement> =
        (this[name] as? JsonArray)?.toList() ?: emptyList()

    private fun JsonObject.string(name: String): String? =
        (this[name] as? JsonPrimitive)?.takeIf { it.isString }?.content

    private fun JsonObject.long(name: String): Long? =
        (this[name] as? JsonPrimitive)?.longOrNull

    private fun JsonObject.boolean(name: String): Boolean? =
        (this[name] as? JsonPrimitive)?.booleanOrNull

    private fun String?.asJson(): JsonElement =
        if (this == null) JsonNull else JsonPrimitive(this)
}

/**
 * Tracks that still need downloading: first occurrence order, no blank ids,
 * no duplicates, skipping what is already downloaded or already queued.
 */
fun pendingDownloads(
    requested: List<Track>,
    downloadedIds: Set<String>,
    queuedIds: Set<String>,
): List<Track> {
    val seen = HashSet<String>()
    return requested.filter { track ->
        val id = track.id
        id.isNotBlank() && id !in downloadedIds && id !in queuedIds && seen.add(id)
    }
}

/** File extension for the mime type announced by the stream provider. */
fun audioExtensionFor(mimeType: String?): String =
    when (mimeType?.substringBefore(';')?.trim()?.lowercase()) {
        "audio/mp4", "audio/x-m4a", "audio/aac" -> "m4a"
        "audio/webm" -> "webm"
        "audio/ogg", "application/ogg" -> "ogg"
        "audio/mpeg" -> "mp3"
        else -> "bin"
    }
