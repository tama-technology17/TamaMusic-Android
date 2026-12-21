package com.tamamusic.data.lyrics

import com.tamamusic.domain.model.LyricsRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricsProvidersParseTest {

    private val request = LyricsRequest(
        trackId = "dQw4w9WgXcQ",
        title = "Never Gonna Give You Up",
        artist = "Rick Astley",
        album = "Whenever You Need Somebody",
        durationMs = 213_000L,
    )

    private fun parse(content: String) = parseSyncedDocument(
        content = content,
        request = request,
        providerId = "test",
        providerName = "Test",
        attribution = null,
    )

    @Test
    fun ttmlWordTimingIsParsedAsWordLevel() {
        val ttml = """
            <tt xmlns="http://www.w3.org/ns/ttml"
                xmlns:itunes="http://music.apple.com/lyric-ttml-internal"
                itunes:timing="Word">
              <body>
                <div>
                  <p begin="9.731" end="12.105">
                    <span begin="9.731" end="9.927">The</span>
                    <span begin="9.927" end="10.284">club</span>
                    <span begin="10.284" end="10.570">isn't</span>
                  </p>
                </div>
              </body>
            </tt>
        """.trimIndent()
        val doc = parse(ttml)
        assertNotNull(doc)
        assertEquals(com.tamamusic.domain.model.LyricsSyncLevel.WORD, doc!!.syncLevel)
        val line = doc.lines.first { it.words.isNotEmpty() }
        assertEquals(listOf("The", "club", "isn't"), line.words.map { it.text })
        assertEquals(9_731, line.words.first().startMs)
    }

    @Test
    fun ttmlSyllableTimingStaysSyllableLevel() {
        val ttml = """
            <tt xmlns="http://www.w3.org/ns/ttml"
                xmlns:itunes="http://music.apple.com/lyric-ttml-internal"
                itunes:timing="Syllable">
              <body>
                <div>
                  <p begin="1.000" end="3.000">
                    <span begin="1.000" end="1.500">ka</span>
                    <span begin="1.500" end="2.000">ra</span>
                    <span begin="2.000" end="3.000">oke</span>
                  </p>
                </div>
              </body>
            </tt>
        """.trimIndent()
        val doc = parse(ttml)
        assertNotNull(doc)
        assertEquals(com.tamamusic.domain.model.LyricsSyncLevel.SYLLABLE, doc!!.syncLevel)
    }

    @Test
    fun plainTimedLrcIsLineLevel() {
        val lrc = """
            [00:01.00]Never gonna give you up
            [00:04.00]Never gonna let you down
        """.trimIndent()
        val doc = parse(lrc)
        assertNotNull(doc)
        assertEquals(com.tamamusic.domain.model.LyricsSyncLevel.LINE, doc!!.syncLevel)
        assertTrue(doc.lines.size >= 2)
    }
}
