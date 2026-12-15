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
