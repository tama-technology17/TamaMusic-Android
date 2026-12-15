package com.tamamusic.data.local

import com.tamamusic.domain.model.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class CachePoliciesTest {

    private fun track(
        id: String = "v1",
        title: String = "Hujan",
        artist: String = "Hujan Band",
        artistId: String? = "artist-1",
        album: String? = "Album",
        albumId: String? = "album-1",
        artworkUrl: String? = "https://img/1",
        durationSeconds: Int? = 210,
        explicit: Boolean = false,
    ) = Track(id, title, artist, artistId, album, albumId, artworkUrl, durationSeconds, explicit)

    @Test
    fun mergeKeepsKnownValuesWhenIncomingIsBlank() {
        val existing = track()
        val incoming = track(album = null, artworkUrl = null, durationSeconds = null, artistId = null)
        val merged = TrackMetadataPolicy.mergeTracks(existing, incoming)
        assertEquals("Album", merged.album)
        assertEquals("https://img/1", merged.artworkUrl)
        assertEquals(210, merged.durationSeconds)
        assertEquals("artist-1", merged.artistId)
    }

    @Test
    fun mergePrefersIncomingRealValues() {
        val merged = TrackMetadataPolicy.mergeTracks(
            existing = track(album = null, durationSeconds = null),
            incoming = track(title = "Hujan (Remaster)", album = "Album Baru", durationSeconds = 215),
        )
        assertEquals("Hujan (Remaster)", merged.title)
        assertEquals("Album Baru", merged.album)
        assertEquals(215, merged.durationSeconds)
    }

    @Test
    fun mergeNeverOverwritesWithPlaceholders() {
        val merged = TrackMetadataPolicy.mergeTracks(
            existing = track(),
            incoming = track(title = "Tanpa judul", artist = "Artis tidak dikenal"),
        )
        assertEquals("Hujan", merged.title)
        assertEquals("Hujan Band", merged.artist)
    }

    @Test
    fun mergeCombinesExplicitFlag() {
        val merged = TrackMetadataPolicy.mergeTracks(track(explicit = true), track(explicit = false))
        assertTrue(merged.explicit)
    }

    @Test
    fun mergeRejectsDifferentIds() {
        try {
            TrackMetadataPolicy.mergeTracks(track(id = "a"), track(id = "b"))
            fail("expected IllegalArgumentException")
        } catch (expected: IllegalArgumentException) {
            // expected
        }
    }

    @Test
    fun enrichFillsOnlyBlankFields() {
        val sparse = track(album = null, durationSeconds = null, artworkUrl = null)
        val enriched = TrackMetadataPolicy.enrich(sparse, track(album = "Album", durationSeconds = 200))
        assertEquals("Album", enriched.album)
        assertEquals(200, enriched.durationSeconds)
        assertEquals("Hujan", enriched.title)
    }

    @Test
    fun enrichIgnoresDifferentId() {
        val other = track(id = "other", album = "Album Lain")
        val sparse = track(album = null)
        assertNull(TrackMetadataPolicy.enrich(sparse, other).album)
    }

    @Test
    fun offlineScoreWeightsTitleArtistAlbum() {
        val tokens = listOf("hujan")
        // Default fixture matches in both title (3) and artist (2).
        assertEquals(5, TrackMetadataPolicy.offlineSearchScore(track(), tokens))
        assertEquals(0, TrackMetadataPolicy.offlineSearchScore(track(title = "Pagi", artist = "Band", album = "X"), tokens))
        assertEquals(
            2,
            TrackMetadataPolicy.offlineSearchScore(
                track(title = "Pagi", artist = "Hujan Band", album = "X"),
                tokens,
            ),
        )
        assertEquals(
            1,
            TrackMetadataPolicy.offlineSearchScore(
                track(title = "Pagi", artist = "Band", album = "Musim Hujan"),
                tokens,
            ),
        )
    }

    @Test
    fun queryTokensAreNormalized() {
        assertEquals(listOf("hujan", "band"), TrackMetadataPolicy.queryTokens(" Hujan,  BAND! a "))
        assertEquals(emptyList<String>(), TrackMetadataPolicy.queryTokens("   "))
    }

    @Test
    fun searchKeyNormalizesQueryAndPreference() {
        assertEquals("hujan band|orig=1", SearchCachePolicy.key("  Hujan   Band ", preferOriginals = true))
        assertEquals("hujan band|orig=0", SearchCachePolicy.key("hujan band", preferOriginals = false))
    }

    @Test
    fun searchFreshnessBoundaries() {
        val savedAt = 1_000_000L
        assertTrue(SearchCachePolicy.isFresh(savedAt, savedAt + 100L, 1_000L))
        assertTrue(SearchCachePolicy.isFresh(savedAt, savedAt + 1_000L, 1_000L))
        assertFalse(SearchCachePolicy.isFresh(savedAt, savedAt + 1_001L, 1_000L))
        assertFalse(SearchCachePolicy.isFresh(0L, savedAt, 1_000L))
        assertFalse(SearchCachePolicy.isUsable(savedAt, savedAt - 1L, 1_000L))
    }

    @Test
    fun lyricsMissFreshness() {
        assertFalse(LyricsMissPolicy.isFresh(null, 10_000L, 1_000L))
        assertTrue(LyricsMissPolicy.isFresh(9_500L, 10_000L, 1_000L))
        assertFalse(LyricsMissPolicy.isFresh(8_000L, 10_000L, 1_000L))
        assertFalse(LyricsMissPolicy.isFresh(11_000L, 10_000L, 1_000L))
    }

    @Test
    fun lruTrimEvictsEldestAndHonoursAccessOrder() {
        val map = LinkedHashMap<String, Int>(16, 0.75f, true)
        map["a"] = 1
        map["b"] = 2
        map["c"] = 3
        // Touch "a" so "b" becomes the eldest entry.
        map["a"]
        LruPolicy.trimToMax(map, 2)
        assertEquals(listOf("c", "a"), map.keys.toList())
    }

    @Test
    fun audioCacheSizeSnapsToNearestOption() {
        assertEquals(AudioCacheSize.MB_128, AudioCacheSize.fromBytes(100L * 1024 * 1024))
        assertEquals(AudioCacheSize.MB_256, AudioCacheSize.fromBytes(300L * 1024 * 1024))
        assertEquals(AudioCacheSize.MB_512, AudioCacheSize.fromBytes(10_000L * 1024 * 1024))
    }
}
