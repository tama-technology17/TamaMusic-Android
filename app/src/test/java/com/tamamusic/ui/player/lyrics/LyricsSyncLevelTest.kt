package com.tamamusic.ui.player.lyrics

import com.tamamusic.domain.model.LyricsDocument
import com.tamamusic.domain.model.LyricsLine
import com.tamamusic.domain.model.LyricsSyncLevel
import com.tamamusic.domain.model.LyricsWord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricsSyncLevelTest {

    private fun wordLine(startMs: Int) = LyricsLine(
        text = "hello world",
        startMs = startMs,
        endMs = startMs + 2_000,
        words = listOf(
            LyricsWord("hello", startMs, startMs + 800),
            LyricsWord("world", startMs + 900, startMs + 2_000),
        ),
    )

    private fun lineOnly(startMs: Int) = LyricsLine(
        text = "plain line",
        startMs = startMs,
        endMs = startMs + 2_000,
    )

    private fun document(vararg lines: LyricsLine, level: LyricsSyncLevel = LyricsSyncLevel.WORD) =
        LyricsDocument(
            trackId = "t1",
            providerId = "test",
            providerName = "Test",
            syncLevel = level,
            lines = lines.toList(),
        )

    @Test
    fun mixedDocumentKeepsWordLevelBelowHalfCoverage() {
        val doc = document(wordLine(0), lineOnly(2_000), lineOnly(4_000), lineOnly(6_000))
        assertEquals(LyricsSyncLevel.WORD, effectiveLevel(doc))
    }

    @Test
    fun wordFillIsDecidedPerLineNotByDocumentCoverage() {
        assertTrue(usesWordFill(wordLine(0), isSynced = true))
        assertFalse(usesWordFill(lineOnly(2_000), isSynced = true))
        assertFalse(usesWordFill(wordLine(0).copy(startMs = null), isSynced = true))
        assertFalse(usesWordFill(wordLine(0), isSynced = false))
    }

    @Test
    fun lineOnlyAndPlainDocumentsKeepTheirLevels() {
        assertEquals(LyricsSyncLevel.LINE, effectiveLevel(document(lineOnly(0))))
        assertEquals(
            LyricsSyncLevel.PLAIN,
            effectiveLevel(document(lineOnly(0), level = LyricsSyncLevel.PLAIN)),
        )
    }

    @Test
    fun syllableLevelIsPreservedWhenWordsExist() {
        assertEquals(
            LyricsSyncLevel.SYLLABLE,
            effectiveLevel(document(wordLine(0), level = LyricsSyncLevel.SYLLABLE)),
        )
    }
}
