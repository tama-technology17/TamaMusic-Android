package com.tamamusic.domain.model

import com.tamamusic.util.ArtworkUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ArtworkUrlTest {

    @Test
    fun upgradesLh3SizeSuffix() {
        assertEquals(
            "https://lh3.googleusercontent.com/abc=w1024-h1024-l90-rj",
            ArtworkUrl.upgraded("https://lh3.googleusercontent.com/abc=w544-h544-l90-rj", 1024),
        )
    }

    @Test
    fun leavesOtherUrlsUnchanged() {
        val url = "https://i.ytimg.com/vi/abc123/maxresdefault.jpg"
        assertEquals(url, ArtworkUrl.upgraded(url, 1024))
        assertNull(ArtworkUrl.upgraded(null, 1024))
    }
}
