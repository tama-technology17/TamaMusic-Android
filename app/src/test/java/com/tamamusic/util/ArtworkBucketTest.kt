package com.tamamusic.util

import org.junit.Assert.assertEquals
import org.junit.Test

class ArtworkBucketTest {

    @Test
    fun bucketsRoundUpToNextTagTier() {
        assertEquals(384, ArtworkUrl.bucketFor(0))
        assertEquals(384, ArtworkUrl.bucketFor(-5))
        assertEquals(96, ArtworkUrl.bucketFor(48))
        assertEquals(96, ArtworkUrl.bucketFor(96))
        assertEquals(192, ArtworkUrl.bucketFor(97))
        assertEquals(384, ArtworkUrl.bucketFor(300))
        assertEquals(512, ArtworkUrl.bucketFor(500))
        assertEquals(1024, ArtworkUrl.bucketFor(1024))
        assertEquals(1024, ArtworkUrl.bucketFor(9000))
    }

    @Test
    fun sizedSnapsGoogleArtworkUrlToBucket() {
        val url = "https://lh3.googleusercontent.com/a/abc=s48"
        assertEquals("https://lh3.googleusercontent.com/a/abc=s96", ArtworkUrl.sized(url, 50))
        assertEquals("https://lh3.googleusercontent.com/a/abc=s1024", ArtworkUrl.sized(url, 1024))
    }

    @Test
    fun sizedLeavesUnknownHostsUntouched() {
        val url = "https://example.com/artwork.jpg"
        assertEquals(url, ArtworkUrl.sized(url, 512))
    }
}
