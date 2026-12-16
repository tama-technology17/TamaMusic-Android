package com.tamamusic.data.local

import com.tamamusic.domain.model.LyricsDocument
import com.tamamusic.domain.model.LyricsLine
import com.tamamusic.domain.model.LyricsSyncLevel
import com.tamamusic.domain.model.LyricsWord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LyricsDocumentCodecTest {

    @Test
    fun documentRoundTripsWordsAndProvider() {
        val document = LyricsDocument(
            trackId = "v1",
            providerId = "lrclib",
            providerName = "LRCLIB",
            syncLevel = LyricsSyncLevel.WORD,
            lines = listOf(
                LyricsLine(
                    text = "halo dunia",
                    startMs = 0,
                    endMs = 900,
                    words = listOf(
                        LyricsWord("ha", 0, 400, phonetic = "ha", phoneticSeparatorBefore = null),
                        LyricsWord("lo", 400, 900, phonetic = "lo", phoneticSeparatorBefore = "'"),
                    ),
                    phonetic = "halo dunia",
                ),
            ),
            attribution = "LRCLIB",
        )
        val decoded = LyricsDocumentCodec.decode(LyricsDocumentCodec.encode(document))
        assertEquals(document, decoded)
    }

    @Test
    fun untimedLinesSurviveRoundTrip() {
        val document = LyricsDocument(
            trackId = "v2",
            providerId = "plain",
            providerName = "Plain",
            syncLevel = LyricsSyncLevel.PLAIN,
            lines = listOf(LyricsLine("tanpa waktu")),
        )
        assertEquals(document, LyricsDocumentCodec.decode(LyricsDocumentCodec.encode(document)))
    }

    @Test
    fun invalidDocumentReturnsNull() {
        assertNull(LyricsDocumentCodec.decode("{}"))
        assertNull(LyricsDocumentCodec.decode("{not json"))
        assertNull(LyricsDocumentCodec.decode(null))
    }

    @Test
    fun legacyDocumentArrayDecodesValidEntries() {
        val first = LyricsDocument(
            trackId = "v1",
            providerId = "a",
            providerName = "A",
            syncLevel = LyricsSyncLevel.PLAIN,
            lines = listOf(LyricsLine("satu")),
        )
        val second = first.copy(trackId = "v2", providerId = "b")
        val raw = "[" + LyricsDocumentCodec.encode(first) + "," +
            LyricsDocumentCodec.encode(second) + ",{}]"
        assertEquals(listOf(first, second), LyricsDocumentCodec.decodeMany(raw))
    }

    @Test
    fun invalidLegacyArrayDecodesToEmpty() {
        assertEquals(emptyList<LyricsDocument>(), LyricsDocumentCodec.decodeMany("[{"))
        assertEquals(emptyList<LyricsDocument>(), LyricsDocumentCodec.decodeMany(null))
    }
}
