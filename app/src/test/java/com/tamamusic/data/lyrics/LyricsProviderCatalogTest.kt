package com.tamamusic.data.lyrics

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricsProviderCatalogTest {

    @Test
    fun deadProvidersAreReplacedByAvailableNeteaseProvider() {
        assertFalse(LYRICS_PROVIDER_DESCRIPTORS.any { it.id == "simpmusic" || it.id == "lyrically" })
        assertFalse(DEFAULT_LYRICS_ORDER.any { it == "simpmusic" || it == "lyrically" })
        val netease = LYRICS_PROVIDER_DESCRIPTORS.firstOrNull { it.id == PROVIDER_NETEASE }
        assertTrue(netease != null && netease.available)
        assertTrue(PROVIDER_NETEASE in DEFAULT_LYRICS_ORDER)
        assertTrue(LYRICS_PROVIDER_DESCRIPTORS.filter { it.available }.all { it.id in DEFAULT_LYRICS_ORDER })
    }
}
