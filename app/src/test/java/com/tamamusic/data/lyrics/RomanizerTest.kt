package com.tamamusic.data.lyrics

import com.tamamusic.domain.model.LyricsLine
import com.tamamusic.domain.model.LyricsWord
import com.tamamusic.data.local.LyricsRomanizationMode
import com.tamamusic.ui.player.lyrics.shouldUseRuby
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RomanizerTest {

    @Test
    fun hangulUsesRevisedRomanization() {
        assertEquals("hanguk", Romanizer.romanize("한국"))
        // 감사합니다: ㅂ is a released coda -> RR keeps "p" before the nasal.
        assertEquals("gamsahapnida", Romanizer.romanize("감사합니다")?.replace(" ", ""))
        assertEquals("saranghaeyo", Romanizer.romanize("사랑해요")?.replace(" ", ""))
    }

    @Test
    fun hangulLiaisonMovesFinalConsonant() {
        // 먹어요: final ㄱ before vowel-initial syllable -> meo-geo-yo shape.
        assertEquals("meogeoyo", Romanizer.romanize("먹어요")?.replace(" ", ""))
    }

    @Test
    fun kanaUsesHepburn() {
        assertEquals("arigatou", Romanizer.romanize("ありがとう")?.replace(" ", ""))
        assertEquals("gakkou", Romanizer.romanize("がっこう")?.replace(" ", ""))
        assertEquals("kyou", Romanizer.romanize("きょう")?.replace(" ", ""))
        assertEquals("kocchi", Romanizer.romanize("こっち")?.replace(" ", ""))
    }

    @Test
    fun kanjiIsLeftUntouched() {
        val result = Romanizer.romanize("愛してる")
        assertEquals("愛shiteru", result?.replace(" ", ""))
    }

    @Test
    fun latinTextIsNotRomanized() {
        assertNull(Romanizer.romanize("Hello world"))
        assertFalse(Romanizer.needsRomanization("Hello world"))
        assertTrue(Romanizer.needsRomanization("안녕"))
        assertTrue(Romanizer.needsRomanization("こんにちは"))
    }

    @Test
    fun mixedTextOnlyConvertsConvertibleRuns() {
        val result = Romanizer.romanize("I love 한국 forever")!!
        assertTrue(result.startsWith("I love "))
        assertTrue(result.contains("hanguk"))
        assertTrue(result.endsWith("forever"))
    }

    @Test
    fun unassignedJongseongJamoDoesNotCrash() {
        // U+11C3 is unassigned; it must not index past the jongseong tables.
        assertNull(Romanizer.romanize("\u1100\u1161\u11C3"))
    }

    @Test
    fun rubyRequiresPerWordModeAndSixtyPercentCoverage() {
        fun line(vararg phonetics: String?) = LyricsLine(
            text = "x",
            words = phonetics.mapIndexed { index, phonetic ->
                LyricsWord("w$index", index * 100, index * 100 + 100, phonetic = phonetic)
            },
        )

        assertTrue(shouldUseRuby(line("a", "b", "c"), LyricsRomanizationMode.PER_WORD))
        assertTrue(shouldUseRuby(line("a", "b", null, "d", "e"), LyricsRomanizationMode.PER_WORD))
        assertFalse(shouldUseRuby(line("a", null, null), LyricsRomanizationMode.PER_WORD))
        assertFalse(shouldUseRuby(line("a", "b", "c"), LyricsRomanizationMode.BELOW_LINE))
        assertFalse(shouldUseRuby(line("a", "b", "c"), LyricsRomanizationMode.OFF))
        assertFalse(shouldUseRuby(LyricsLine(text = "x"), LyricsRomanizationMode.PER_WORD))
    }
}
