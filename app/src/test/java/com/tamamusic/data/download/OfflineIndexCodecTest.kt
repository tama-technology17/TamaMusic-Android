package com.tamamusic.data.download

import com.tamamusic.domain.model.Track
import org.junit.Assert.assertEquals
import org.junit.Test

class OfflineIndexCodecTest {
    private val track = Track(
        id = "v1",
        title = "Lagu",
        artist = "Artis",
        artistId = null,
        album = "Album",
        albumId = null,
        artworkUrl = null,
        durationSeconds = 200,
    )

    @Test
    fun entryRoundTripsAllFields() {
        val entry = OfflineTrack(track, "v1.m4a", "audio/mp4", 1_234L, 99L, hasLyrics = true)
        val decoded = OfflineIndexCodec.decodeEntries(OfflineIndexCodec.encodeEntries(listOf(entry)))
        assertEquals(listOf(entry), decoded)
    }

    @Test
    fun corruptIndexDecodesToEmpty() {
        assertEquals(emptyList<OfflineTrack>(), OfflineIndexCodec.decodeEntries("{not json"))
        assertEquals(emptyList<OfflineTrack>(), OfflineIndexCodec.decodeEntries(null))
    }

    @Test
    fun queueRoundTripKeepsOrderAndSkipsBlankIds() {
        val queue = OfflineIndexCodec.decodeQueue(
            OfflineIndexCodec.encodeQueue(listOf(track, track.copy(id = " "))),
        )
        assertEquals(listOf("v1"), queue.map { it.id })
    }

    @Test
    fun corruptQueueDecodesToEmpty() {
        assertEquals(emptyList<Track>(), OfflineIndexCodec.decodeQueue("["))
    }

    @Test
    fun pendingSkipsDownloadedQueuedBlankAndDuplicates() {
        val requested = listOf(track, track.copy(id = "v2"), track, track.copy(id = ""))
        assertEquals(
            listOf("v2"),
            pendingDownloads(requested, downloadedIds = setOf("v1"), queuedIds = emptySet()).map { it.id },
        )
        assertEquals(
            emptyList<String>(),
            pendingDownloads(requested, downloadedIds = emptySet(), queuedIds = setOf("v1", "v2")).map { it.id },
        )
    }

    @Test
    fun extensionFollowsMimeType() {
        assertEquals("m4a", audioExtensionFor("audio/mp4"))
        assertEquals("webm", audioExtensionFor("audio/webm"))
        assertEquals("ogg", audioExtensionFor("audio/ogg"))
        assertEquals("bin", audioExtensionFor(null))
    }
}
