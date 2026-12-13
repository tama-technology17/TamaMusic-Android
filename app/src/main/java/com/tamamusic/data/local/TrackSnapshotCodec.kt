package com.tamamusic.data.local

import com.tamamusic.domain.model.Track
import org.json.JSONObject

/** JSON snapshot codec for [Track] so library/cache stores can persist metadata. */
object TrackSnapshotCodec {

    fun encode(track: Track): JSONObject = JSONObject()
        .put("id", track.id)
        .put("title", track.title)
        .put("artist", track.artist)
        .put("artistId", track.artistId ?: JSONObject.NULL)
        .put("album", track.album ?: JSONObject.NULL)
        .put("albumId", track.albumId ?: JSONObject.NULL)
        .put("artworkUrl", track.artworkUrl ?: JSONObject.NULL)
        .put("durationSeconds", track.durationSeconds ?: JSONObject.NULL)
        .put("explicit", track.explicit)

    fun decode(item: JSONObject?): Track? {
        if (item == null) return null
        val id = item.optString("id")
        if (id.isBlank()) return null
        return Track(
            id = id,
            title = item.optString("title").ifBlank { "Tanpa judul" },
            artist = item.optString("artist").ifBlank { "Artis tidak dikenal" },
            artistId = item.optStringOrNull("artistId"),
            album = item.optStringOrNull("album"),
            albumId = item.optStringOrNull("albumId"),
            artworkUrl = item.optStringOrNull("artworkUrl"),
            durationSeconds = if (item.isNull("durationSeconds")) {
                null
            } else {
                item.optInt("durationSeconds").takeIf { it > 0 }
            },
            explicit = item.optBoolean("explicit"),
        )
    }

    private fun JSONObject.optStringOrNull(name: String): String? =
        if (isNull(name)) null else optString(name).takeIf { it.isNotBlank() }
}
