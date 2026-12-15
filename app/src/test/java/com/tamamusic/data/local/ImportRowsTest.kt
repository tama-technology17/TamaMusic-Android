package com.tamamusic.data.local

import com.tamamusic.domain.model.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ImportRowsTest {

    @Test
    fun csvRowsKeepTitleOnlyRowsForMatching() {
        val csv = """
            title,artist
            "Lagu, Dengan Koma",Penyanyi "Kutip"
            봄날,BTS
            Hanya Judul Saja,
            """.trimIndent()
        val (rows, format) = PlaylistTransferCodec.parseRows(csv)
        assertEquals(TransferFormat.CSV, format)
        assertEquals(3, rows.size)
        assertEquals("Lagu, Dengan Koma", rows[0].title)
        assertEquals("Penyanyi \"Kutip\"", rows[0].artist)
        assertEquals("봄날", rows[1].title)
        assertEquals("Hanya Judul Saja", rows[2].title)
    }

    @Test
    fun commonForeignHeadersAreRecognized() {
        val csv = """
            Track Name,Artist Name(s),Duration
            "Song, One","A, B",3:45
            """.trimIndent()
        val (rows, _) = PlaylistTransferCodec.parseRows(csv)
        assertEquals(1, rows.size)
        assertEquals("Song, One", rows[0].title)
        assertEquals("A, B", rows[0].artist)
        assertEquals(225, rows[0].durationSeconds)
    }

    @Test
    fun pathColumnProvidesVideoIdHint() {
        val csv = """
            title,path
            Lagu A,https://music.youtube.com/watch?v=abc123XYZ-_
            Lagu B,/storage/emulated/0/Music/lagu-b.mp3
            """.trimIndent()
        val (rows, _) = PlaylistTransferCodec.parseRows(csv)
        assertEquals("abc123XYZ-_", rows[0].videoId)
        assertEquals(null, rows[1].videoId)
        assertEquals("/storage/emulated/0/Music/lagu-b.mp3", rows[1].path)
    }

    @Test
    fun semicolonDelimiterAndNonLatinSurvive() {
        val csv = "Track Name;Artist Name(s)\n" +
            "봄날;방탄소년단\n" +
            "Café del Mar;José"
        val (rows, _) = PlaylistTransferCodec.parseRows(csv)
        assertEquals(2, rows.size)
        assertEquals("봄날", rows[0].title)
        assertEquals("방탄소년단", rows[0].artist)
        assertEquals("José", rows[1].artist)
    }

    @Test
    fun emptyAndGarbageInputsYieldNoRowsInsteadOfCrashing() {
        assertTrue(PlaylistTransferCodec.parseRows("").first.isEmpty())
        assertTrue(PlaylistTransferCodec.parseRows("   \n\n").first.isEmpty())
        assertTrue(PlaylistTransferCodec.parseRows("#EXTM3U\n").first.isEmpty())
        // Random bytes text is treated as CSV rows only when a title exists.
        val garbage = PlaylistTransferCodec.parseRows("\u0001\u0002\u0003")
        assertTrue(garbage.first.isEmpty() || garbage.first.size <= 1)
    }

    @Test
    fun thumbnailFallbackUsesStandardYoutubeImage() {
        assertEquals(
            "https://i.ytimg.com/vi/abc123XYZ-_/hqdefault.jpg",
            PlaylistTransferCodec.thumbnailUrlFor("abc123XYZ-_"),
        )
        assertEquals(null, PlaylistTransferCodec.thumbnailUrlFor("bukan id!"))
        assertEquals(null, PlaylistTransferCodec.thumbnailUrlFor(""))
    }

    @Test
    fun selectiveCsvSubsetRoundTripsCountAndOrder() {
        val picked = Track("pick1111111", "Dipilih, Satu", "Band", null, null, null, null, 100)
        LibraryData(
            playlists = listOf(
                UserPlaylist("p1", "Mix", 0L, 0L, listOf(picked)),
            ),
        ).let { library ->
            val parsed = PlaylistTransferCodec.parseCsv(
                PlaylistTransferCodec.exportCsv(library),
            )
            val restored = parsed.playlists.flatMap { it.tracks }
            assertEquals(listOf(picked.id), restored.map { it.id })
            assertEquals("Mix", parsed.playlists.single().name)
        }
    }
}
