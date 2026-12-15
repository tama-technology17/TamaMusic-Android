package com.tamamusic.domain

import com.tamamusic.domain.model.OriginalityFilter
import com.tamamusic.domain.model.SearchCandidate
import com.tamamusic.domain.model.SearchRanker
import com.tamamusic.domain.model.TasteProfile
import com.tamamusic.domain.model.Track
import com.tamamusic.domain.model.TrackVersion
import com.tamamusic.domain.model.TrackVersionDetector
import com.tamamusic.domain.model.versionInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TrackVersionTest {

    private fun track(
        id: String,
        title: String,
        artist: String = "Hujan",
        album: String? = "Album",
        duration: Int? = 210,
    ) = Track(
        id = id,
        title = title,
        artist = artist,
        artistId = "artist-1",
        album = album,
        albumId = "album-1",
        artworkUrl = null,
        durationSeconds = duration,
    )

    @Test
    fun plainTitleIsOriginal() {
        assertEquals(
            TrackVersion.ORIGINAL,
            track("1", "Hujan di Bulan Juni").versionInfo().version,
        )
    }

    @Test
    fun bracketedVariantKeywordsAreDetected() {
        assertEquals(
            TrackVersion.LIVE,
            track("1", "Hujan (Live at Jakarta)").versionInfo().version,
        )
        assertEquals(
            TrackVersion.SLOWED,
            track("2", "Hujan [Slowed + Reverb]").versionInfo().version,
        )
        assertEquals(
            TrackVersion.ACOUSTIC,
            track("3", "Hujan (Acoustic Version)").versionInfo().version,
        )
        assertEquals(
            TrackVersion.KARAOKE,
            track("4", "Hujan - Karaoke Version").versionInfo().version,
        )
        assertEquals(
            TrackVersion.COVER,
            track("5", "Hujan - Cover by Another Band").versionInfo().version,
        )
        assertEquals(
            TrackVersion.REMIX,
            track("6", "Hujan (DJ Remix)").versionInfo().version,
        )
    }

    @Test
    fun keywordOutsideModifierSegmentDoesNotCount() {
        assertEquals(
            TrackVersion.ORIGINAL,
            track("1", "Live and Let Die").versionInfo().version,
        )
        assertEquals(
            TrackVersion.ORIGINAL,
            track("2", "Remix Kehidupan").versionInfo().version,
        )
    }

    @Test
    fun remasterStillCountsAsOriginal() {
        val info = track("1", "Hujan (Remastered 2024)").versionInfo()
        assertEquals(TrackVersion.REMASTER, info.version)
        assertTrue(info.version.countsAsOriginal)
    }

    @Test
    fun uploadNoiseDoesNotChangeVersion() {
        assertEquals(
            TrackVersion.ORIGINAL,
            track("1", "Hujan (Official Music Video)").versionInfo().version,
        )
        assertEquals(
            TrackVersion.ORIGINAL,
            track("2", "Hujan (Official Lyric Video)").versionInfo().version,
        )
    }

    @Test
    fun originalityFilterKeepsStudioRecording() {
        val slowed = track("2", "Hujan (Slowed + Reverb)")
        val live = track("3", "Hujan - Live")
        val original = track("1", "Hujan")
        val filtered = OriginalityFilter.preferOriginals(listOf(slowed, live, original))
        assertEquals(listOf("1"), filtered.map { it.id })
    }

    @Test
    fun originalityFilterKeepsFirstOrderForDistinctWorks() {
        val first = track("1", "Hujan")
        val second = track("2", "Pagi")
        val filtered = OriginalityFilter.preferOriginals(listOf(first, second))
        assertEquals(listOf("1", "2"), filtered.map { it.id })
    }

    @Test
    fun queryRequestingVariantDisablesPenalty() {
        assertTrue(TrackVersionDetector.queryRequestsVariant("hujan remix"))
        assertTrue(TrackVersionDetector.queryRequestsVariant("hujan slowed"))
        assertFalse(TrackVersionDetector.queryRequestsVariant("hujan"))
    }

    @Test
    fun searchPrefersOriginalOverHigherRankedVariant() {
        val remix = track("remix", "Hujan (Remix)")
        val original = track("original", "Hujan")
        val candidates = listOf(
            SearchCandidate(remix, apiPosition = 0),
            SearchCandidate(original, apiPosition = 4),
        )
        val ranked = SearchRanker.rank("hujan", candidates, TasteProfile())
        assertEquals("original", ranked.first().id)
    }

    @Test
    fun searchPenaltyCanBeDisabledByPreference() {
        val remix = track("remix", "Hujan (Remix)")
        val original = track("original", "Hujan")
        val candidates = listOf(
            SearchCandidate(remix, apiPosition = 0),
            SearchCandidate(original, apiPosition = 4),
        )
        val ranked = SearchRanker.rank(
            query = "hujan",
            candidates = candidates,
            profile = TasteProfile(),
            preferOriginals = false,
        )
        assertEquals("remix", ranked.first().id)
    }

    @Test
    fun searchCollapsesDuplicateUploadsOfSameRecording() {
        val first = track("a", "Hujan")
        val upload = track("b", "Hujan (Official Video)")
        val live = track("c", "Hujan (Live)")
        val ranked = SearchRanker.rank(
            query = "hujan",
            candidates = listOf(
                SearchCandidate(first, apiPosition = 0),
                SearchCandidate(upload, apiPosition = 1),
                SearchCandidate(live, apiPosition = 2),
            ),
            profile = TasteProfile(),
        )
        // One original upload and one live entry remain.
        assertEquals(2, ranked.size)
        assertTrue(ranked.any { it.id == "c" })
    }
}
