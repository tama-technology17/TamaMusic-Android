package com.tamamusic.domain.model

/**
 * A single playable song. The id is the YouTube video id returned by InnerTubeX.
 */
data class Track(
    val id: String,
    val title: String,
    val artist: String,
    val artistId: String?,
    val album: String?,
    val albumId: String?,
    val artworkUrl: String?,
    val durationSeconds: Int?,
    val explicit: Boolean = false,
) {
    val durationMs: Long?
        get() = durationSeconds?.takeIf { it > 0 }?.times(1000L)

    val primaryArtist: String
        get() = artist.substringBefore(",").trim().ifBlank { artist }
}

enum class HomeSectionKind {
    RECOMMENDATIONS,
    PERSONALIZED,
    ALBUM,
    ARTIST,
    CHART,
}

enum class ChartRegion {
    GLOBAL,
    INDONESIA,
}

data class HomeSection(
    val title: String,
    val tracks: List<Track>,
    val kind: HomeSectionKind = HomeSectionKind.RECOMMENDATIONS,
    val eyebrow: String? = null,
    val subtitle: String? = null,
    val albumId: String? = null,
    val artistId: String? = null,
    val artworkUrl: String? = null,
    val chartRegion: ChartRegion? = null,
)
