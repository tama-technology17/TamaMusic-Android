package com.tamamusic.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RecommendationTest {

    private val now = 1_700_000_000_000L

    private fun track(
        id: String,
        artist: String,
        artistId: String?,
        album: String? = null,
        albumId: String? = null,
    ): Track = Track(
        id = id,
        title = "Song $id",
        artist = artist,
        artistId = artistId,
        album = album,
        albumId = albumId,
        artworkUrl = null,
        durationSeconds = 180,
    )

    private fun event(
        trackId: String,
        artist: String,
        artistId: String,
        playedMs: Long,
        completed: Boolean = false,
        timestampMs: Long = now,
    ): ListeningEvent = ListeningEvent(
        trackId = trackId,
        title = "Song $trackId",
        artist = artist,
        artistId = artistId,
        album = null,
        albumId = null,
        artworkUrl = null,
        durationSeconds = 180,
        playedMs = playedMs,
        durationMs = 180_000L,
        completed = completed,
        timestampMs = timestampMs,
    )

    @Test
    fun completedListeningOutweighsSkips() {
        val profile = TasteEngine.profile(
            listOf(
                event("a1", "Artist A", "UC_A", playedMs = 180_000L, completed = true),
                event("b1", "Artist B", "UC_B", playedMs = 3_000L),
                event("b2", "Artist B", "UC_B", playedMs = 4_000L),
                event("b3", "Artist B", "UC_B", playedMs = 2_000L),
            ),
            nowMs = now,
        )

        assertTrue(profile.hasHistory)
        assertEquals("Artist A", profile.topArtists.first().name)
        assertEquals("UC_A", profile.topArtists.first().id)
        assertEquals("b3", profile.lastTrackId)
    }

    @Test
    fun favoriteSignalBoostsArtistSeed() {
        val favorite = event("f1", "Artist A", "UC_A", playedMs = 0L).copy(signal = SIGNAL_FAVORITE)
        val profile = TasteEngine.profile(listOf(favorite), nowMs = now)

        assertEquals("UC_A", profile.topArtists.first().id)
        assertTrue(profile.favoriteTrackIds.contains("f1"))
    }

    @Test
    fun searchRankerProtectsExactTitleMatch() {
        val exact = track("exact", "Rare Artist", "UC_RARE").copy(title = "Love Song")
        val popular = track("popular", "Artist B", "UC_B").copy(title = "Something Else")
        val profile = TasteProfile(
            artistScores = mapOf("UC_B" to 10.0, "UC_RARE" to -2.0),
        )

        val ranked = SearchRanker.rank(
            query = "Love Song",
            candidates = listOf(
                SearchCandidate(track = popular, apiPosition = 0),
                SearchCandidate(track = exact, apiPosition = 6),
            ),
            profile = profile,
        )

        assertEquals("exact", ranked.first().id)
    }

    @Test
    fun albumGroupingRequiresTwoTracks() {
        val tracks = listOf(
            track("1", "Artist A", "UC_A", album = "Album X", albumId = "MPRE_X"),
            track("2", "Artist A", "UC_A", album = "Album X", albumId = "MPRE_X"),
            track("3", "Artist B", "UC_B", album = "Single Y", albumId = "MPRE_Y"),
        )

        val sections = RecommendationGrouping.albumSections(tracks, emptyMap())

        assertEquals(1, sections.size)
        assertEquals(HomeSectionKind.ALBUM, sections.single().kind)
        assertEquals("Album X", sections.single().title)
        assertEquals("MPRE_X", sections.single().albumId)
        assertEquals(2, sections.single().tracks.size)
    }

    @Test
    fun artistGroupingExcludesSeededArtist() {
        val tracks = listOf(
            track("a1", "Artist A", "UC_A"),
            track("a2", "Artist A", "UC_A"),
            track("a3", "Artist A", "UC_A"),
            track("b1", "Artist B", "UC_B"),
            track("b2", "Artist B", "UC_B"),
            track("b3", "Artist B", "UC_B"),
        )

        val sections = RecommendationGrouping.artistSections(
            tracks = tracks,
            artistScores = emptyMap(),
            excludedArtistIds = setOf("UC_A"),
        )

        assertEquals(1, sections.size)
        assertEquals(HomeSectionKind.ARTIST, sections.single().kind)
        assertEquals("Artist B", sections.single().title)
        assertEquals("UC_B", sections.single().artistId)
    }
}
