package com.tamamusic.ui.library

import com.tamamusic.domain.model.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaylistOrderTest {

    private fun track(id: String, title: String, artist: String, album: String? = null) =
        Track(id, title, artist, null, album, null, null, 100)

    private val a = track("a", "Blinding Lights", "The Weeknd", "After Hours")
    private val b = track("b", "Levitating", "Dua Lipa", "Future Nostalgia")
    private val c = track("c", "Senja di Jakarta", "Kunto Aji", null)
    private val all = listOf(a, b, c)

    // ---------- reorderTracks ----------

    @Test
    fun moveDownAndUp() {
        assertEquals(listOf("b", "c", "a"), reorderTracks(all, 0, 2).map { it.id })
        assertEquals(listOf("c", "a", "b"), reorderTracks(all, 2, 0).map { it.id })
        assertEquals(listOf("a", "c", "b"), reorderTracks(all, 1, 2).map { it.id })
    }

    @Test
    fun outOfRangeMovesAreNoOps() {
        assertSame(all, reorderTracks(all, -1, 1))
        assertSame(all, reorderTracks(all, 0, 3))
        assertSame(all, reorderTracks(all, 1, 1))
        assertSame(all, reorderTracks(all, 5, 9))
    }

    @Test
    fun originalListNotMutated() {
        reorderTracks(all, 0, 2)
        assertEquals(listOf(a, b, c), all)
    }

    // ---------- filterPlaylistTracks ----------

    @Test
    fun blankQueryReturnsEverything() {
        assertSame(all, filterPlaylistTracks(all, ""))
        assertSame(all, filterPlaylistTracks(all, "   "))
    }

    @Test
    fun matchesTitleArtistAlbumCaseInsensitively() {
        assertEquals(listOf(a), filterPlaylistTracks(all, "blinding"))
        assertEquals(listOf(b), filterPlaylistTracks(all, "DUA LIPA"))
        assertEquals(listOf(a), filterPlaylistTracks(all, "after hours"))
        assertEquals(listOf(c), filterPlaylistTracks(all, "senja"))
    }

    @Test
    fun noMatchReturnsEmpty() {
        assertTrue(filterPlaylistTracks(all, "zzzz").isEmpty())
    }

    @Test
    fun filterPreservesPlaylistOrder() {
        // "a" appears in all three titles/artists in different spots.
        val result = filterPlaylistTracks(all, "a")
        assertEquals(listOf("a", "b", "c"), result.map { it.id })
    }
}
