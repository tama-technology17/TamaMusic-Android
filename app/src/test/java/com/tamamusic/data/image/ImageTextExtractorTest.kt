package com.tamamusic.data.image

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ImageTextExtractorTest {

    private fun line(
        text: String,
        left: Int,
        top: Int,
        right: Int,
        bottom: Int,
    ) = OcrLine(text = text, left = left, top = top, right = right, bottom = bottom)

    private fun rowLines(
        top: Int,
        bottom: Int,
        vararg cells: Triple<Int, Int, String>,
    ) = cells.map { (left, right, text) -> line(text, left, top, right, bottom) }

    @Test
    fun extractsFourByFourGridInReadingOrderAndSkipsHeaderAndUiNoise() {
        val page = OcrPage(
            width = 690,
            height = 1568,
            lines = buildList {
                add(line("10.27", 28, 24, 100, 54))
                add(line("41%", 620, 24, 670, 54))
                add(line("TOP 16 LAGU INGGRIS YANG SERING GW", 105, 250, 585, 282))
                add(line("PUTAR BERULANG KALI TAPI GA NGEOBOSENIN", 130, 288, 560, 320))

                // Row 1
                addAll(rowLines(336, 358, Triple(38, 178, "i wanna be yours"), Triple(226, 356, "no.1 party anthem")))
                add(line("somebody's", 452, 330, 552, 350))
                add(line("pleasure", 470, 352, 534, 372))
                add(line("we don't", 600, 330, 678, 350))
                add(line("talk anymore", 592, 352, 686, 372))

                // Row 2
                addAll(
                    rowLines(
                        486,
                        508,
                        Triple(82, 126, "tek it"),
                        Triple(238, 330, "without me"),
                        Triple(452, 514, "breathe"),
                        Triple(578, 682, "hard 2 face reality"),
                    ),
                )

                // Row 3
                addAll(rowLines(632, 654, Triple(54, 130, "ghost"), Triple(222, 322, "about you"), Triple(432, 548, "back to friends")))
                add(line("this side", 594, 626, 678, 646))
                add(line("of paradise", 588, 648, 684, 668))

                // Row 4
                addAll(
                    rowLines(
                        780,
                        802,
                        Triple(28, 152, "a little death"),
                        Triple(210, 358, "a new kind of love"),
                        Triple(442, 530, "the cut that"),
                        Triple(570, 646, "payphone"),
                    ),
                )
                add(line("always bleeds", 426, 802, 558, 822))
                add(line("1x", 610, 1474, 642, 1504))
            },
        )

        val songs = ImageTextExtractor.extract(page)

        assertEquals(
            listOf(
                "i wanna be yours",
                "no.1 party anthem",
                "somebody's pleasure",
                "we don't talk anymore",
                "tek it",
                "without me",
                "breathe",
                "hard 2 face reality",
                "ghost",
                "about you",
                "back to friends",
                "this side of paradise",
                "a little death",
                "a new kind of love",
                "the cut that always bleeds",
                "payphone",
            ),
            songs.map { it.title },
        )
    }

    @Test
    fun singleColumnLinesStaySeparateEntries() {
        val page = OcrPage(
            width = 1080,
            height = 1920,
            lines = listOf(
                line("Hindia - Evaluasi", 80, 400, 620, 440),
                line("Tulus - Hati-Hati di Jalan", 80, 610, 700, 650),
                line("Nadin Amizah - Bertaut", 80, 820, 650, 860),
            ),
        )

        val songs = ImageTextExtractor.extract(page)

        assertEquals(
            listOf(
                "Evaluasi" to "Hindia",
                "Hati-Hati di Jalan" to "Tulus",
                "Bertaut" to "Nadin Amizah",
            ),
            songs.map { it.title to it.artist },
        )
    }

    @Test
    fun parsesTitleByArtistConvention() {
        val page = OcrPage(
            width = 1080,
            height = 1920,
            lines = listOf(
                line("Shape of You by Ed Sheeran", 80, 400, 720, 440),
                line("Tulus | Hati-Hati di Jalan", 80, 610, 720, 650),
                line("Somebody's Pleasure", 80, 820, 480, 860),
            ),
        )

        val songs = ImageTextExtractor.extract(page)

        assertEquals("Shape of You", songs[0].title)
        assertEquals("Ed Sheeran", songs[0].artist)
        assertEquals("Hati-Hati di Jalan", songs[1].title)
        assertEquals("Tulus", songs[1].artist)
        assertEquals("Somebody's Pleasure", songs[2].title)
        assertEquals("", songs[2].artist)
    }

    @Test
    fun removesDuplicateTitles() {
        val page = OcrPage(
            width = 1080,
            height = 1920,
            lines = listOf(
                line("Payphone", 80, 400, 260, 440),
                line("payphone", 600, 400, 780, 440),
                line("Payphone", 80, 700, 260, 740),
            ),
        )

        val songs = ImageTextExtractor.extract(page)

        assertEquals(listOf("Payphone"), songs.map { it.title })
    }

    @Test
    fun removesUiNoiseWithoutDroppingSongs() {
        val page = OcrPage(
            width = 1080,
            height = 1920,
            lines = listOf(
                line("10.27", 28, 24, 100, 54),
                line("41%", 980, 24, 1040, 54),
                line("1x", 1010, 1840, 1040, 1870),
                line("...", 500, 1800, 540, 1820),
                line("24K Magic", 80, 500, 320, 544),
                line("no.1 party anthem", 80, 800, 420, 844),
            ),
        )

        val songs = ImageTextExtractor.extract(page)

        assertEquals(listOf("24K Magic", "no.1 party anthem"), songs.map { it.title })
    }

    @Test
    fun capsExtractedSongsAtLimit() {
        val lines = (0 until 40).map { index ->
            line("Song number $index", 80, 100 + index * 70, 420, 130 + index * 70)
        }
        val page = OcrPage(width = 1080, height = 4000, lines = lines)

        val songs = ImageTextExtractor.extract(page, maxResults = 30)

        assertEquals(30, songs.size)
        assertTrue(songs.first().title == "Song number 0")
        assertEquals("Song number 29", songs.last().title)
    }
}
