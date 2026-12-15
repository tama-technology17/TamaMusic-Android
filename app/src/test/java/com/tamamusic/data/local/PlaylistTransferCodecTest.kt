package com.tamamusic.data.local

import com.tamamusic.domain.model.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaylistTransferCodecTest {

    private fun track(
        id: String = "abc123XYZ-_",
        title: String = "Hujan, Petir \"Guntur\"",
        artist: String = "Hujan Band",
        album: String? = "Album; Satu",
        artworkUrl: String? = "https://img/1.jpg",
        durationSeconds: Int? = 215,
    ) = Track(id, title, artist, "artist-1", album, "album-1", artworkUrl, durationSeconds)

    private fun library() = LibraryData(
        favorites = listOf(track(id = "fav11111111", title = "Favoritku")),
        playlists = listOf(
            UserPlaylist(
                id = "pl-1",
                name = "Pagi Hari",
                createdAtMs = 1L,
                updatedAtMs = 2L,
                tracks = listOf(track(), track(id = "def456XYZ-_", title = "Pagi")),
            ),
        ),
    )

    @Test
    fun csvRoundTripIsLossless() {
        val parsed = PlaylistTransferCodec.parseCsv(PlaylistTransferCodec.exportCsv(library()))
        assertEquals(0, parsed.skippedRows)
        assertEquals(2, parsed.playlists.size)
        val favorites = parsed.playlists.first()
        assertEquals("Favorit (impor)", favorites.name)
        assertEquals("fav11111111", favorites.tracks.single().id)

        val playlist = parsed.playlists[1]
        assertEquals("Pagi Hari", playlist.name)
        assertEquals(2, playlist.tracks.size)
        val first = playlist.tracks.first()
        assertEquals("abc123XYZ-_", first.id)
        assertEquals("Hujan, Petir \"Guntur\"", first.title)
        assertEquals("Album; Satu", first.album)
        assertEquals("https://img/1.jpg", first.artworkUrl)
        assertEquals(215, first.durationSeconds)
    }

    @Test
    fun detectsFormatFromContentNotName() {
        assertEquals(
            TransferFormat.M3U,
            PlaylistTransferCodec.detectFormat("#EXTM3U\ndata sampah lain"),
        )
        assertEquals(
            TransferFormat.CSV,
            PlaylistTransferCodec.detectFormat("videoId,judul\nabc,xyz"),
        )
        // No header marker: EXTINF pairs still make it an M3U.
        assertEquals(
            TransferFormat.M3U,
            PlaylistTransferCodec.detectFormat(
                "#EXTINF:10,x\nhttps://music.youtube.com/watch?v=abc123XYZ-_",
            ),
        )
    }

    @Test
    fun csvReadsSemicolonDelimiterAndEnglishHeaders() {
        val csv = """
            videoId;title;artist;duration
            abc123XYZ-_;"Lagu; A";Band | Lain;3:45
            """.trimIndent()
        val parsed = PlaylistTransferCodec.parseCsv(csv)
        assertEquals(0, parsed.skippedRows)
        val track = parsed.playlists.single().tracks.single()
        assertEquals("Lagu; A", track.title)
        assertEquals("Band | Lain", track.artist)
        assertEquals(225, track.durationSeconds)
    }

    @Test
    fun csvWithoutHeaderIsStillParsedPositionalRoundTripStyle() {
        // Foreign headless file in our own column order.
        val csv = "abc123XYZ-_,Judul,Artis,Album,200,,pl1,Playlistku,PLAYLIST"
        val parsed = PlaylistTransferCodec.parseCsv(csv)
        assertEquals(0, parsed.skippedRows)
        val playlist = parsed.playlists.single()
        assertEquals("Playlistku", playlist.name)
        assertEquals("abc123XYZ-_", playlist.tracks.single().id)
    }

    @Test
    fun csvSkipsGarbageRowsWithoutFailing() {
        val csv = buildString {
            append("videoId,judul,artis,album,durasiDetik,artworkUrl,playlistId,playlist,lokasi\n")
            append("abc123XYZ-_,Bagus,Band,,100,,,Pagi,PLAYLIST\n")
            append("\n")
            append("bukan id valid!!,Rusak,Band,,100,,,Pagi,PLAYLIST\n")
            append("hanya,satu,kolom\n")
        }
        val parsed = PlaylistTransferCodec.parseCsv(csv)
        assertEquals(2, parsed.skippedRows)
        assertEquals(1, parsed.playlists.single().tracks.size)
    }

    @Test
    fun csvColumnOrderDoesNotMatter() {
        val csv = """
            judul,artis,videoId,playlist,lokasi
            Pagi,Band,abc123XYZ-_,Sore,PLAYLIST
            """.trimIndent()
        val parsed = PlaylistTransferCodec.parseCsv(csv)
        val playlist = parsed.playlists.single()
        assertEquals("Sore", playlist.name)
        assertEquals("Pagi", playlist.tracks.single().title)
    }

    @Test
    fun csvDurationAcceptsClockFormat() {
        val csv = """
            videoId,judul,artis,durasiDetik
            abc123XYZ-_,A,B,1:02:30
            """.trimIndent()
        val parsed = PlaylistTransferCodec.parseCsv(csv)
        assertEquals(3750, parsed.playlists.single().tracks.single().durationSeconds)
    }

    @Test
    fun m3uRoundTripRestoresMetadata() {
        val original = listOf(track())
        val parsed = PlaylistTransferCodec.parseM3u(
            PlaylistTransferCodec.exportM3u("Daftar Pagi", original),
        )
        val playlist = parsed.playlists.single()
        assertEquals("Daftar Pagi", playlist.name)
        val restored = playlist.tracks.single()
        assertEquals("abc123XYZ-_", restored.id)
        assertEquals("Hujan, Petir \"Guntur\"", restored.title)
        assertEquals("Hujan Band", restored.artist)
        assertEquals("Album; Satu", restored.album)
        assertEquals("https://img/1.jpg", restored.artworkUrl)
        assertEquals(215, restored.durationSeconds)
    }

    @Test
    fun m3uRoundTripKeepsPlusAndNewlinesInMetadata() {
        val original = listOf(
            track(
                title = "Chill +\nRemix",
                artist = "Earth, Wind & +",
                album = "Chill +",
            ),
        )
        val parsed = PlaylistTransferCodec.parseM3u(
            PlaylistTransferCodec.exportM3u("Daftar + Pagi", original),
        )
        val playlist = parsed.playlists.single()
        assertEquals("Daftar + Pagi", playlist.name)
        val restored = playlist.tracks.single()
        assertEquals("Chill +\nRemix", restored.title)
        assertEquals("Earth, Wind & +", restored.artist)
        assertEquals("Chill +", restored.album)
    }

    @Test
    fun m3uRoundTripKeepsNonBmpCharactersAlongsideEscapes() {
        val original = listOf(track(title = "\uD83C\uDFB5 +1", artist = "DJ \uD83C\uDFB5+"))
        val parsed = PlaylistTransferCodec.parseM3u(
            PlaylistTransferCodec.exportM3u("Mix", original),
        )
        val restored = parsed.playlists.single().tracks.single()
        assertEquals("\uD83C\uDFB5 +1", restored.title)
        assertEquals("DJ \uD83C\uDFB5+", restored.artist)
    }

    @Test
    fun foreignM3uWithoutTamaMetadataStillImports() {
        val m3u = """
            #EXTM3U
            #EXTINF:187,Some Artist - Some Song
            https://www.youtube.com/watch?v=abc123XYZ-_
            #EXTINF:-1
            https://youtu.be/def456XYZ-_
            """.trimIndent()
        val parsed = PlaylistTransferCodec.parseM3u(m3u, fallbackName = "Dari Luar")
        val playlist = parsed.playlists.single()
        assertEquals("Dari Luar", playlist.name)
        assertEquals(2, playlist.tracks.size)
        assertEquals("Some Song", playlist.tracks[0].title)
        assertEquals("Some Artist", playlist.tracks[0].artist)
        assertEquals(187, playlist.tracks[0].durationSeconds)
        assertEquals("def456XYZ-_", playlist.tracks[1].id)
    }

    @Test
    fun duplicateTracksWithinPlaylistAreRemoved() {
        val csv = """
            videoId,judul,artis,playlist,lokasi
            abc123XYZ-_,Satu,Band,Pagi,PLAYLIST
            abc123XYZ-_,Satu Lagi,Band,Pagi,PLAYLIST
            """.trimIndent()
        val parsed = PlaylistTransferCodec.parseCsv(csv)
        assertEquals(1, parsed.playlists.single().tracks.size)
    }

    @Test
    fun uniqueNameAppendsCounterOnConflict() {
        assertEquals("Pagi", PlaylistTransferCodec.uniquePlaylistName("Pagi", listOf("Sore")))
        assertEquals(
            "Pagi (2)",
            PlaylistTransferCodec.uniquePlaylistName("Pagi", listOf("Pagi", "Sore")),
        )
        assertEquals(
            "Pagi (3)",
            PlaylistTransferCodec.uniquePlaylistName("Pagi", listOf("Pagi", "Pagi (2)")),
        )
    }

    @Test
    fun safeFileNameStripsPathCharacters() {
        assertEquals("Playlistku_1", PlaylistTransferCodec.safeFileName("Playlistku/1"))
        assertEquals("playlist", PlaylistTransferCodec.safeFileName("///"))
    }

    @Test
    fun decodeBytesHandlesUtf16Bom() {
        val bytes = "videoId,judul\nabc123XYZ-_,X".toByteArray(charset("UTF-16LE"))
        val withBom = byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + bytes
        val decoded = PlaylistTransferCodec.decodeBytes(withBom)
        assertTrue(decoded.contains("videoId"))
    }
}
