package com.tamamusic.data.lyrics

import com.tamamusic.domain.model.LyricsDocument
import com.tamamusic.domain.model.LyricsLine
import com.tamamusic.domain.model.LyricsSyncLevel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricsSyncSelectorTest {

    private fun doc(id: String, level: LyricsSyncLevel) = LyricsDocument(
        trackId = "t1",
        providerId = id,
        providerName = id,
        syncLevel = level,
        lines = listOf(LyricsLine(text = "line", startMs = 0, endMs = 1_000)),
    )

    @Test
    fun higherSyncLevelWinsOverEarlierLineCandidate() {
        val line = doc("first", LyricsSyncLevel.LINE)
        val word = doc("second", LyricsSyncLevel.WORD)
        val chosen = LyricsSyncSelector.choose(LyricsSyncSelector.choose(null, line), word)
        assertEquals("second", chosen.providerId)
        assertEquals(LyricsSyncLevel.WORD, chosen.syncLevel)
    }

    @Test
    fun earlierProviderWinsOnEqualLevel() {
        val first = doc("first", LyricsSyncLevel.LINE)
        val second = doc("second", LyricsSyncLevel.LINE)
        val chosen = LyricsSyncSelector.choose(LyricsSyncSelector.choose(null, first), second)
        assertEquals("first", chosen.providerId)
    }

    @Test
    fun searchStopsOnlyOnceWordSyncIsFound() {
        assertFalse(LyricsSyncSelector.isWordOrBetter(null))
        assertFalse(LyricsSyncSelector.isWordOrBetter(doc("plain", LyricsSyncLevel.PLAIN)))
        assertFalse(LyricsSyncSelector.isWordOrBetter(doc("line", LyricsSyncLevel.LINE)))
        assertTrue(LyricsSyncSelector.isWordOrBetter(doc("word", LyricsSyncLevel.WORD)))
        assertTrue(LyricsSyncSelector.isWordOrBetter(doc("syllable", LyricsSyncLevel.SYLLABLE)))
    }

    @Test
    fun staleDeadManualProviderFallsBackToAutoUnlessExplicitlyForced() {
        assertNull(LyricsSyncSelector.availableManualProviderId("simpmusic", forced = false))
        assertEquals("simpmusic", LyricsSyncSelector.availableManualProviderId("simpmusic", forced = true))
        assertEquals(
            PROVIDER_LRCLIB,
            LyricsSyncSelector.availableManualProviderId(PROVIDER_LRCLIB, forced = false),
        )
        assertNull(LyricsSyncSelector.availableManualProviderId(null, forced = false))
    }
}
