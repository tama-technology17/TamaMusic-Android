package com.tamamusic.player

import org.junit.Assert.assertEquals
import org.junit.Test

class VideoUriTest {

    @Test
    fun streamUriCarriesVideoFlagOnlyWhenRequested() {
        assertEquals("tamamusic://stream/abc123", trackStreamUri("abc123", video = false))
        assertEquals("tamamusic://stream/abc123?video=1", trackStreamUri("abc123", video = true))
    }
}
