package com.tamamusic.widget

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull

data class NowPlayingWidgetSnapshot(
    val trackId: String = "",
    val title: String = "",
    val artist: String = "",
    val artworkUrl: String? = null,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val updatedAtMs: Long = 0L,
) {
    val hasTrack: Boolean get() = trackId.isNotBlank() || title.isNotBlank()
}

object NowPlayingWidgetCodec {
    private val json = Json { ignoreUnknownKeys = true }

    fun encode(snapshot: NowPlayingWidgetSnapshot): String = buildJsonObject {
        put("trackId", JsonPrimitive(snapshot.trackId))
        put("title", JsonPrimitive(snapshot.title))
        put("artist", JsonPrimitive(snapshot.artist))
        put("artworkUrl", JsonPrimitive(snapshot.artworkUrl))
        put("isPlaying", JsonPrimitive(snapshot.isPlaying))
        put("isBuffering", JsonPrimitive(snapshot.isBuffering))
        put("positionMs", JsonPrimitive(snapshot.positionMs.coerceAtLeast(0L)))
        put("durationMs", JsonPrimitive(snapshot.durationMs.coerceAtLeast(0L)))
        put("updatedAtMs", JsonPrimitive(snapshot.updatedAtMs.coerceAtLeast(0L)))
    }.toString()

    fun decode(raw: String?): NowPlayingWidgetSnapshot? {
        if (raw.isNullOrBlank()) return null
        val root = runCatching { json.parseToJsonElement(raw) as? JsonObject }.getOrNull() ?: return null
        fun string(name: String): String? =
            (root[name] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull

        fun long(name: String): Long =
            (root[name] as? JsonPrimitive)?.longOrNull?.coerceAtLeast(0L) ?: 0L

        fun bool(name: String): Boolean =
            (root[name] as? JsonPrimitive)?.booleanOrNull ?: false

        return NowPlayingWidgetSnapshot(
            trackId = string("trackId").orEmpty(),
            title = string("title").orEmpty(),
            artist = string("artist").orEmpty(),
            artworkUrl = string("artworkUrl")?.takeIf { it.isNotBlank() },
            isPlaying = bool("isPlaying"),
            isBuffering = bool("isBuffering"),
            positionMs = long("positionMs"),
            durationMs = long("durationMs"),
            updatedAtMs = long("updatedAtMs"),
        )
    }
}

object WidgetFormat {
    fun formatTime(positionMs: Long): String {
        val totalSeconds = positionMs.coerceAtLeast(0L) / 1000L
        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L
        return if (hours > 0L) {
            "%d:%02d:%02d".format(hours, minutes, seconds)
        } else {
            "%d:%02d".format(minutes, seconds)
        }
    }

    fun progressPermille(positionMs: Long, durationMs: Long): Int {
        if (durationMs <= 0L) return 0
        return ((positionMs.coerceAtLeast(0L) * 1000L) / durationMs)
            .coerceIn(0L, 1000L)
            .toInt()
    }

    fun effectivePositionMs(snapshot: NowPlayingWidgetSnapshot, nowMs: Long): Long {
        val base = snapshot.positionMs.coerceAtLeast(0L)
        val advanced = if (snapshot.isPlaying && snapshot.updatedAtMs > 0L) {
            base + (nowMs - snapshot.updatedAtMs).coerceAtLeast(0L)
        } else {
            base
        }
        return if (snapshot.durationMs > 0L) {
            advanced.coerceAtMost(snapshot.durationMs)
        } else {
            advanced
        }
    }
}

object WidgetUpdatePolicy {
    const val PROGRESS_INTERVAL_MS = 15_000L
    private const val SEEK_JUMP_MS = 2_500L

    fun shouldPublish(
        previous: NowPlayingWidgetSnapshot?,
        next: NowPlayingWidgetSnapshot,
        lastPublishedAtMs: Long,
        nowMs: Long,
    ): Boolean {
        if (previous == null) return true
        if (previous.trackId != next.trackId ||
            previous.title != next.title ||
            previous.artist != next.artist ||
            previous.artworkUrl != next.artworkUrl ||
            previous.isPlaying != next.isPlaying ||
            previous.isBuffering != next.isBuffering ||
            previous.durationMs != next.durationMs
        ) {
            return true
        }
        val positionDelta = next.positionMs - previous.positionMs
        if (!next.isPlaying && positionDelta != 0L) return true
        if (next.isPlaying && kotlin.math.abs(positionDelta) > SEEK_JUMP_MS) return true
        return next.isPlaying && nowMs - lastPublishedAtMs >= PROGRESS_INTERVAL_MS
    }
}
