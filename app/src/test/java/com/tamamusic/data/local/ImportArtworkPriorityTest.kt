package com.tamamusic.data.local

import com.tamamusic.domain.model.AppResult
import com.tamamusic.domain.model.Track
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ImportArtworkPriorityTest {

    private fun track(
        id: String = "abc123XYZ-_",
        title: String = "Blinding Lights",
        artist: String = "The Weeknd",
        artworkUrl: String? = null,
    ) = Track(id, title, artist, null, null, null, artworkUrl, 200)

    private class FakeRepository(
        private val searchResult: List<Track>,
    ) : com.tamamusic.data.repository.MusicRepository {
        override suspend fun homeSections(refreshEpoch: Int) =
            AppResult.Success(emptyList<com.tamamusic.domain.model.HomeSection>())
        override suspend fun searchSongs(query: String): AppResult<List<Track>> =
            AppResult.Success(searchResult)
        override suspend fun albumDetail(albumId: String) =
            AppResult.Failure("unused")
        override suspend fun artistDetail(artistId: String) =
            AppResult.Failure("unused")
        override suspend fun lyricsForTrack(trackId: String) =
            AppResult.Success<String?>(null)
    }

    @Test
    fun videoIdResolvesThroughAppLibraryWithItsArtwork() = runBlocking {
        val appTrack = track(artworkUrl = "https://lh3.googleusercontent.com/app.jpg")
        val matcher = ImportMatcher(FakeRepository(emptyList()))
        val rows = listOf(
            ImportedRow(
                title = "Blinding Lights",
                artist = "The Weeknd",
                videoId = appTrack.id,
            ),
        )
        val previews = matcher.matchAll(rows, listOf(appTrack))
        val preview = previews.single()
        assertEquals(ImportMatchKind.BY_LIBRARY_ID, preview.kind)
        assertEquals("https://lh3.googleusercontent.com/app.jpg", preview.track.artworkUrl)
        assertTrue(preview.isFound)
    }

    @Test
    fun unknownVideoIdFallsBackAfterLibraryAndSearchMiss() = runBlocking {
        val matcher = ImportMatcher(FakeRepository(emptyList()))
        val rows = listOf(
            ImportedRow(
                title = "Lagu Asing Total",
                artist = "Siapa Saja",
                videoId = "asing1234567",
            ),
        )
        val previews = matcher.matchAll(rows, emptyList())
        val preview = previews.single()
        assertEquals(ImportMatchKind.NOT_FOUND, preview.kind)
        // Snapshot keeps the file's own (blank) artwork; thumbnail filling
        // happens only at commit time, as a last resort.
        assertEquals(null, preview.track.artworkUrl)
        assertEquals(
            "https://i.ytimg.com/vi/asing1234567/hqdefault.jpg",
            PlaylistTransferCodec.thumbnailUrlFor(preview.track.id),
        )
    }

    @Test
    fun enrichReplacesThumbnailPlaceholderWithCachedArtwork() {
        val imported = track(artworkUrl = "https://i.ytimg.com/vi/abc123XYZ-_/hqdefault.jpg")
        val cached = track(artworkUrl = "https://lh3.googleusercontent.com/real.jpg")
        val enriched = TrackMetadataPolicy.enrich(imported, cached)
        assertEquals("https://lh3.googleusercontent.com/real.jpg", enriched.artworkUrl)
    }

    @Test
    fun enrichKeepsRealArtworkOverCachedThumbnail() {
        val imported = track(artworkUrl = "https://lh3.googleusercontent.com/imported.jpg")
        val cached = track(artworkUrl = "https://i.ytimg.com/vi/abc123XYZ-_/hqdefault.jpg")
        val enriched = TrackMetadataPolicy.enrich(imported, cached)
        assertEquals("https://lh3.googleusercontent.com/imported.jpg", enriched.artworkUrl)
    }

    @Test
    fun progressReportsTheSongCurrentlyBeingMatched() = runBlocking {
        val matcher = ImportMatcher(FakeRepository(emptyList()))
        val rows = listOf(
            ImportedRow(title = "Satu", artist = "A", videoId = "satu1234567"),
            ImportedRow(title = "Dua", artist = "B", videoId = "dua12345678"),
        )
        val reported = mutableListOf<String>()
        matcher.matchAll(rows, emptyList()) { progress ->
            reported += "${progress.index + 1}/${progress.total} ${progress.title}"
        }
        assertEquals(listOf("1/2 Satu", "2/2 Dua"), reported)
    }
}
