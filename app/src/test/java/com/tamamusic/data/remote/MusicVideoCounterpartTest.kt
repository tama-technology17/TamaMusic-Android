package com.tamamusic.data.remote

import com.tamamusic.domain.model.CounterpartPositionMap
import com.tamamusic.domain.model.CounterpartSegment
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNull
import org.junit.Test

class MusicVideoCounterpartTest {

    private fun wrapperJson(
        primaryId: String,
        counterpartId: String,
        segments: String = "",
    ): JsonObject = Json.parseToJsonElement(
        """
        {"contents":{"playlistPanelVideoWrapperRenderer":{
          "primaryRenderer":{"playlistPanelVideoRenderer":{"videoId":"$primaryId"}},
          "counterpart":[{
            "counterpartRenderer":{"playlistPanelVideoRenderer":{"videoId":"$counterpartId"}},
            "segmentMap":{"segment":[$segments]}
          }]
        }}}
        """.trimIndent(),
    ).jsonObject

    @Test
    fun forwardCounterpartIsFoundWithSegments() {
        val root = wrapperJson(
            primaryId = "song1",
            counterpartId = "mv1",
            segments = """{"primaryVideoStartTimeMilliseconds":0,"counterpartVideoStartTimeMilliseconds":2000,"durationMilliseconds":240000}""",
        )

        val result = parseMusicVideoCounterpart(root, sourceVideoId = "song1")

        assertEquals("mv1", result?.targetVideoId)
        assertEquals(2000L, result?.positionMap?.mapPosition(0L))
        assertEquals(12000L, result?.positionMap?.mapPosition(10_000L))
    }

    @Test
    fun reverseCounterpartIsAcceptedWithReversedSegments() {
        // The requested song sits on the counterpart side of the panel; the
        // MV is the primary. Segments must map song time -> MV time.
        val root = wrapperJson(
            primaryId = "mv1",
            counterpartId = "song1",
            segments = """{"primaryVideoStartTimeMilliseconds":2000,"counterpartVideoStartTimeMilliseconds":0,"durationMilliseconds":240000}""",
        )

        val result = parseMusicVideoCounterpart(root, sourceVideoId = "song1")

        assertEquals("mv1", result?.targetVideoId)
        assertEquals("rev", result?.direction)
        assertEquals(2000L, result?.positionMap?.mapPosition(0L))
        assertEquals(12000L, result?.positionMap?.mapPosition(10_000L))
    }

    @Test
    fun reverseCounterpartIgnoresSongSideTypeGate() {
        // Regression: the type gate must test the TARGET (primary MV) side,
        // never the song's own ATV type on the counterpart side.
        val root = Json.parseToJsonElement(
            """
            {"contents":{"playlistPanelVideoWrapperRenderer":{
              "primaryRenderer":{"playlistPanelVideoRenderer":{"videoId":"mv1"},"musicVideoType":"OMV"},
              "counterpart":[{
                "counterpartRenderer":{"playlistPanelVideoRenderer":{"videoId":"song1"},"musicVideoType":"ATV"}
              }]
            }}}
            """.trimIndent(),
        ).jsonObject

        val result = parseMusicVideoCounterpart(root, sourceVideoId = "song1")

        assertEquals("mv1", result?.targetVideoId)
        assertEquals("OMV", result?.targetMusicVideoType)
    }

    @Test
    fun counterpartTypeIsCaptured() {
        val root = Json.parseToJsonElement(
            """
            {"contents":{"playlistPanelVideoWrapperRenderer":{
              "primaryRenderer":{"playlistPanelVideoRenderer":{"videoId":"song1"}},
              "counterpart":[{
                "counterpartRenderer":{"playlistPanelVideoRenderer":{"videoId":"mv1"}},
                "musicVideoType":"OMV"
              }]
            }}}
            """.trimIndent(),
        ).jsonObject

        val result = parseMusicVideoCounterpart(root, sourceVideoId = "song1")

        assertEquals("mv1", result?.targetVideoId)
        assertEquals("OMV", result?.targetMusicVideoType)
    }

    @Test
    fun officialEntryWinsOverEarlierNonVideoEntry() {
        val root = Json.parseToJsonElement(
            """
            {"contents":{"playlistPanelVideoWrapperRenderer":{
              "primaryRenderer":{"playlistPanelVideoRenderer":{"videoId":"song1"}},
              "counterpart":[
                {"counterpartRenderer":{"playlistPanelVideoRenderer":{"videoId":"atv1"}},"musicVideoType":"ATV"},
                {"counterpartRenderer":{"playlistPanelVideoRenderer":{"videoId":"mv1"}},"musicVideoType":"OMV"}
              ]
            }}}
            """.trimIndent(),
        ).jsonObject

        val result = parseMusicVideoCounterpart(root, sourceVideoId = "song1")

        assertEquals("mv1", result?.targetVideoId)
    }

    @Test
    fun noCounterpartEntryReturnsNull() {
        val root = Json.parseToJsonElement("""{"contents":{"playlistPanelRenderer":{"contents":[]}}}""").jsonObject

        assertNull(parseMusicVideoCounterpart(root, sourceVideoId = "song1"))
    }

    @Test
    fun unrelatedSourceReturnsNull() {
        val root = wrapperJson(primaryId = "other", counterpartId = "mv1")

        assertNull(parseMusicVideoCounterpart(root, sourceVideoId = "song1"))
    }
    fun positionMapHandlesGapsAndEnds() {
        val map = CounterpartPositionMap(
            listOf(
                CounterpartSegment(sourceStartMs = 0L, targetStartMs = 0L, durationMs = 10_000L),
                CounterpartSegment(sourceStartMs = 20_000L, targetStartMs = 30_000L, durationMs = 10_000L),
            ),
        )

        assertEquals(5_000L, map.mapPosition(5_000L))
        // Inside the gap: snap to the next segment's target start.
        assertEquals(30_000L, map.mapPosition(15_000L))
        assertEquals(35_000L, map.mapPosition(25_000L))
        // Past the end: clamp to the last segment end.
        assertEquals(40_000L, map.mapPosition(999_000L))
    }

    @Test
    fun identityLikeDetectsOnlyZeroDeltaContiguousMaps() {
        val identity = CounterpartPositionMap(
            listOf(
                CounterpartSegment(sourceStartMs = 0L, targetStartMs = 0L, durationMs = 10_000L),
                CounterpartSegment(sourceStartMs = 10_000L, targetStartMs = 10_000L, durationMs = 5_000L),
            ),
        )
        val shifted = CounterpartPositionMap(
            listOf(CounterpartSegment(sourceStartMs = 0L, targetStartMs = 2_000L, durationMs = 240_000L)),
        )
        val gapped = CounterpartPositionMap(
            listOf(
                CounterpartSegment(sourceStartMs = 0L, targetStartMs = 0L, durationMs = 10_000L),
                CounterpartSegment(sourceStartMs = 20_000L, targetStartMs = 20_000L, durationMs = 10_000L),
            ),
        )

        assertTrue(identity.isIdentityLike())
        assertFalse(shifted.isIdentityLike())
        assertFalse(gapped.isIdentityLike())
        assertFalse(CounterpartPositionMap(emptyList()).isIdentityLike())
    }
}
