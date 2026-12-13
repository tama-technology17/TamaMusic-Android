package com.tamamusic.domain.model

data class AlbumPreview(
    val id: String,
    val title: String,
    val artist: String,
    val artworkUrl: String?,
    val year: Int?,
    val explicit: Boolean = false,
)

data class ArtistPreview(
    val id: String,
    val title: String,
    val artworkUrl: String?,
    val subtitle: String?,
)

data class AlbumDetail(
    val album: AlbumPreview,
    val artistId: String?,
    val type: String?,
    val description: String?,
    val tracks: List<Track>,
    val relatedAlbums: List<AlbumPreview>,
)

data class ArtistDetailSection(
    val title: String?,
    val tracks: List<Track>,
    val albums: List<AlbumPreview>,
    val artists: List<ArtistPreview>,
)

data class ArtistDetail(
    val artist: ArtistPreview,
    val description: String?,
    val subscriberCountText: String?,
    val sections: List<ArtistDetailSection>,
) {
    val topTracks: List<Track>
        get() = sections.firstOrNull { it.tracks.isNotEmpty() }?.tracks.orEmpty()
}
