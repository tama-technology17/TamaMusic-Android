package com.tamamusic.data.remote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MusicVideoCandidateTest {

    private fun candidate(
        id: String,
        title: String,
        artists: List<String> = listOf("Olivia Rodrigo"),
        durationSeconds: Int? = null,
        musicVideoType: String? = null,
    ) = VideoSearchCandidate(
        videoId = id,
        title = title,
        artists = artists,
        durationSeconds = durationSeconds,
        musicVideoType = musicVideoType,
    )

    @Test
    fun officialVideoWithMatchingDurationWins() {
        val candidates = listOf(
            candidate("song1", "drivers license", durationSeconds = 242, musicVideoType = "ATV"),
            candidate("mv1", "drivers license (Official Music Video)", durationSeconds = 243, musicVideoType = "OMV"),
            candidate("other", "drivers license cover", durationSeconds = 180, musicVideoType = "OMV"),
        )

        assertEquals(
            "mv1",
            selectMusicVideoCandidate(
                candidates = candidates,
                sourceVideoId = "song1",
                title = "drivers license",
                artist = "Olivia Rodrigo",
                durationSeconds = 242L,
            ),
        )
    }

    @Test
    fun songItselfIsNeverSelected() {
        val candidates = listOf(
            candidate("song1", "drivers license", durationSeconds = 242, musicVideoType = "OMV"),
        )

        assertNull(
            selectMusicVideoCandidate(
                candidates = candidates,
                sourceVideoId = "song1",
                title = "drivers license",
                artist = "Olivia Rodrigo",
                durationSeconds = 242L,
            ),
        )
    }

    @Test
    fun lyricVideoIsAcceptedWhenNoOfficialVideoExists() {
        val candidates = listOf(
            candidate("cover1", "drivers license (Official Music Video)", artists = listOf("Some Cover Band"), durationSeconds = 240, musicVideoType = "OMV"),
            candidate("lyric1", "drivers license (Lyrics)", durationSeconds = 242, musicVideoType = "VIDEO"),
        )

        assertEquals(
            "lyric1",
            selectMusicVideoCandidate(
                candidates = candidates,
                sourceVideoId = "song1",
                title = "drivers license",
                artist = "Olivia Rodrigo",
                durationSeconds = 242L,
            ),
        )
    }

    @Test
    fun genericVideoWithExactMetadataIsAccepted() {
        // No OMV mark and no lyric keyword, but exact core title, listed
        // artist, and identical duration: this is the same recording.
        val candidates = listOf(
            candidate("fan1", "drivers license", durationSeconds = 242, musicVideoType = "UGC"),
        )

        assertEquals(
            "fan1",
            selectMusicVideoCandidate(
                candidates = candidates,
                sourceVideoId = "song1",
                title = "drivers license",
                artist = "Olivia Rodrigo",
                durationSeconds = 242L,
            ),
        )
    }

    @Test
    fun officialVideoWithWrongDurationIsRejected() {
        val candidates = listOf(
            candidate("live1", "drivers license (Official Music Video)", durationSeconds = 600, musicVideoType = "OMV"),
        )

        assertNull(
            selectMusicVideoCandidate(
                candidates = candidates,
                sourceVideoId = "song1",
                title = "drivers license",
                artist = "Olivia Rodrigo",
                durationSeconds = 242L,
            ),
        )
    }

    @Test
    fun officialVideoWithUnknownDurationIsAccepted() {
        val candidates = listOf(
            candidate("mv1", "drivers license (Official Music Video)", durationSeconds = null, musicVideoType = "OMV"),
        )

        assertEquals(
            "mv1",
            selectMusicVideoCandidate(
                candidates = candidates,
                sourceVideoId = "song1",
                title = "drivers license",
                artist = "Olivia Rodrigo",
                durationSeconds = 242L,
            ),
        )
    }

    @Test
    fun karaokeVariantIsDisqualified() {
        val candidates = listOf(
            candidate("k1", "drivers license (Official Karaoke Video)", durationSeconds = 242, musicVideoType = "OMV"),
        )

        assertNull(
            selectMusicVideoCandidate(
                candidates = candidates,
                sourceVideoId = "song1",
                title = "drivers license",
                artist = "Olivia Rodrigo",
                durationSeconds = 242L,
            ),
        )
    }

    @Test
    fun officialVideoWithWrongArtistIsRejected() {
        val candidates = listOf(
            candidate("mv1", "drivers license (Official Music Video)", artists = listOf("Cover Channel"), durationSeconds = 242, musicVideoType = "OMV"),
        )

        assertNull(
            selectMusicVideoCandidate(
                candidates = candidates,
                sourceVideoId = "song1",
                title = "drivers license",
                artist = "Olivia Rodrigo",
                durationSeconds = 242L,
            ),
        )
    }

    @Test
    fun podcastCandidateIsRejected() {
        val candidates = listOf(
            candidate("pod1", "drivers license", durationSeconds = 242, musicVideoType = "PODCAST_EPISODE"),
        )

        assertNull(
            selectMusicVideoCandidate(
                candidates = candidates,
                sourceVideoId = "song1",
                title = "drivers license",
                artist = "Olivia Rodrigo",
                durationSeconds = 242L,
            ),
        )
    }

    @Test
    fun genericVideoWithoutDurationIsAcceptedOnExactMatch() {
        val candidates = listOf(
            candidate("g1", "drivers license", durationSeconds = null, musicVideoType = "VIDEO"),
        )

        assertEquals(
            "g1",
            selectMusicVideoCandidate(
                candidates = candidates,
                sourceVideoId = "song1",
                title = "drivers license",
                artist = "Olivia Rodrigo",
                durationSeconds = 242L,
            ),
        )
    }

    @Test
    fun untypedUndatedExactMatchIsAccepted() {
        val candidates = listOf(
            candidate("g2", "drivers license", durationSeconds = null, musicVideoType = null),
        )

        assertEquals(
            "g2",
            selectMusicVideoCandidate(
                candidates = candidates,
                sourceVideoId = "song1",
                title = "drivers license",
                artist = "Olivia Rodrigo",
                durationSeconds = 242L,
            ),
        )
    }

    @Test
    fun weakMatchesAreRejected() {
        val candidates = listOf(
            candidate("x1", "unrelated karaoke version", artists = listOf("Someone Else"), durationSeconds = 300),
        )

        assertNull(
            selectMusicVideoCandidate(
                candidates = candidates,
                sourceVideoId = "song1",
                title = "drivers license",
                artist = "Olivia Rodrigo",
                durationSeconds = 242L,
            ),
        )
    }
}
